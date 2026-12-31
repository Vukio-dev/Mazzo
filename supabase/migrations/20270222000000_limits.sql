-- Limits on what one player can store and send. No honest player gets near them.

-- What is above the new limit of a quantity goes down, with a new version so that the phones download it.
update public.players set version = version + 1 where id in (select player from public.owned where quantity > 10000);
update public.owned as o set quantity = 10000, version = p.version
from public.players as p where p.id = o.player and o.quantity > 10000;

alter table public.owned
    drop constraint owned_quantity_check,
    add constraint owned_quantity_check check (quantity between 0 and 10000);

alter table public.trade_copies
    add constraint trade_copies_language_check check (char_length(language) between 1 and 10),
    add constraint trade_copies_printing_check check (char_length(printing) between 1 and 40);

-- As before, and a quantity stops at 10000.
create or replace function public.change_owned(owner uuid, its_language text, its_printing text, copies integer, new_version bigint)
returns integer
language plpgsql security definer set search_path = '' as $$
declare
    before constant integer := coalesce(
        (select quantity from public.owned where player = owner and language = its_language and printing = its_printing), 0
    );
    -- It clamps instead of failing, because the phone would repeat a sync that fails forever. As `bigint`, the sum fits.
    after constant integer := least(10000, greatest(0, before::bigint + copies));
begin
    insert into public.owned (player, language, printing, quantity, version)
    values (owner, its_language, its_printing, after, new_version)
    on conflict (player, language, printing) do update set quantity = excluded.quantity, version = excluded.version;
    return greatest(0, before - after);
end
$$;

-- As before, and it also rejects a Trade over the limits.
create or replace function public.record_trade(new_trade jsonb, new_version bigint, proposed boolean default false) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    its_id constant uuid := new_trade ->> 'id';
    its_friend constant uuid := new_trade ->> 'friend';
begin
    -- Recorded before, and the answer got lost.
    if exists (select from public.trades where id = its_id and recorder = me) then
        return true;
    end if;
    if exists (select from public.trades where id = its_id)
        or not (proposed or public.is_friend(its_friend))
        -- The app cannot read a Trade without Copies.
        or coalesce(jsonb_array_length(new_trade -> 'copies'), 0) = 0
        -- The limits of what a player can store, rejected here so that the rest of the sync is saved.
        or jsonb_array_length(new_trade -> 'copies') > 1000
        or (select count(*) from public.trades where recorder = me and friend = its_friend and state = 'Pending') >= 50
        or (select count(*) from public.trades as t join public.trade_copies as c on c.trade = t.id where t.recorder = me)
            + jsonb_array_length(new_trade -> 'copies') > 50000
    then
        return false;
    end if;
    update public.players set version = version + 1 where id = its_friend;
    insert into public.trades (
        id, recorder, friend, recorder_name, friend_name, recorded, recorder_version, friend_version, state, is_proposed
    )
    select its_id, me, f.id, coalesce(r.name, ''), coalesce(f.name, ''),
        least(to_timestamp((new_trade ->> 'date')::bigint / 1000.0), now()), new_version, f.version, 'Pending', proposed
    from public.players as r, public.players as f where r.id = me and f.id = its_friend;
    insert into public.trade_copies (trade, is_given, language, printing, quantity)
    select its_id, (value ->> 'isGiven')::boolean, value ->> 'language', value ->> 'printing', (value ->> 'quantity')::integer
    from jsonb_array_elements(new_trade -> 'copies');
    return true;
end
$$;

-- Fails if `who` stores more than a player can, which undoes the call. The Catalogue has about 5200 Printings, so no honest
-- player gets there, and with 30000 rows of 10000 Copies no sum of quantities overflows an integer.
create function public.keep_limits(who uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if (select count(*) from public.owned where player = who) > 30000
        or (select count(*) from public.kept where player = who) > 30000
        -- shortcut: 200000 changes in the life of an account, because the rows have no date and old ones cannot be deleted.
        -- Add one, and delete the old ones, if a player ever gets near.
        or (select count(*) from public.collection_changes where player = who) > 200000
        or (select sum(octet_length(content::text)) from public.decks where player = who) > 5000000
    then
        raise exception 'The player stores more than the limit';
    end if;
end
$$;

revoke execute on function public.keep_limits from public, anon, authenticated;

-- As before, and what was sent has to fit in the limits.
create or replace function public.sync_account_v2(
    new_changes jsonb, since bigint, joining boolean, new_decks jsonb, new_trades jsonb, new_marks jsonb default '[]'
)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    player public.players;
    latest bigint;
    new_trade jsonb;
    rejected jsonb := '[]';
begin
    perform public.require_terms();
    insert into public.players (id) values (me) on conflict do nothing;
    -- Locked until the end, so that two devices never take the same version. Always in the same order, so that two Friends
    -- who record at once wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select (value ->> 'friend')::uuid from jsonb_array_elements(new_trades))
    order by id for update;
    select * into player from public.players where id = me;
    latest := player.version;

    if joining and public.refuses_to_join(me, new_changes, new_decks) then
        return jsonb_build_object(
            'refused', true, 'name', player.name, 'isNameRemoved', player.is_name_removed, 'suspension', player.suspension,
            'version', 0, 'owned', '[]'::jsonb, 'decks', '[]'::jsonb, 'kept', '[]'::jsonb,
            'trades', '[]'::jsonb, 'removed', '[]'::jsonb, 'rejected', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks || new_trades || new_marks) > 0 then
        latest := latest + 1;
        update public.players set version = latest where id = me;
    end if;

    for new_trade in select value from jsonb_array_elements(new_trades) loop
        if not public.record_trade(new_trade, latest) then
            rejected := rejected || jsonb_build_array(new_trade -> 'id');
        end if;
    end loop;
    perform public.count_changes(new_changes, latest);
    perform public.store_decks(new_decks, latest);
    perform public.store_marks(new_marks, latest);
    -- Only if something was sent: a player at a limit still downloads.
    if latest > player.version then
        perform public.keep_limits(me);
    end if;

    return jsonb_build_object(
        'refused', false,
        'name', player.name,
        'isNameRemoved', player.is_name_removed,
        'suspension', player.suspension,
        'version', latest,
        'owned', public.owned_since(me, since),
        'decks', public.decks_since(me, since),
        'kept', public.kept_since(me, since),
        'trades', public.trades_since(me, since),
        'removed', public.removed_since(me, since),
        'rejected', rejected
    );
end
$$;

-- As before, and what an accepted Trade moves has to fit in the limits of both.
create or replace function public.answer_trade_v2(trade uuid, seen integer, accepting boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    new_state constant text := case when accepting then 'Accepted' else 'Declined' end;
    answered public.trades;
    moved public.trade_copies;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = answer_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into answered from public.trades as t
    where t.id = answer_trade_v2.trade and me in (t.recorder, t.friend) and public.has_turn(t, me) and t.version = seen;
    if answered.id is null or answered.state <> 'Pending' then
        return coalesce(answered.state = new_state, false);
    end if;
    if not public.can_see_other(answered) then
        return false;
    end if;
    if accepting and not public.can_trade(case when answered.recorder = me then answered.friend else answered.recorder end) then
        return false;
    end if;

    answered := public.set_trade_state(answered.id, new_state);
    if not accepting then
        return true;
    end if;
    update public.trades as t set recorded = now() where t.id = answered.id and t.is_proposed;

    -- What the recorder gives goes first, which matters for a Printing that moves in both directions.
    for moved in
        select * from public.trade_copies as c where c.trade = answered.id order by c.is_given desc, c.language, c.printing
    loop
        update public.trade_copies as c
        set removed = public.change_owned(
            case when moved.is_given then answered.recorder else answered.friend end, moved.language, moved.printing, -moved.quantity,
            case when moved.is_given then answered.recorder_version else answered.friend_version end
        )
        where (c.trade, c.is_given, c.language, c.printing) = (moved.trade, moved.is_given, moved.language, moved.printing);
        perform public.change_owned(
            case when moved.is_given then answered.friend else answered.recorder end, moved.language, moved.printing, moved.quantity,
            case when moved.is_given then answered.friend_version else answered.recorder_version end
        );
    end loop;
    perform public.keep_limits(answered.recorder);
    perform public.keep_limits(answered.friend);
    return true;
end
$$;

-- `record_trade` rejects a Trade over the limit before, so this is for `change_trade_v2`.
create function public.limit_trade_copies() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if exists (
        select from public.trade_copies where trade in (select trade from added) group by trade having count(*) > 1000
    ) then
        raise exception 'A Trade has more rows of Copies than the limit';
    end if;
    return null;
end
$$;

revoke execute on function public.limit_trade_copies from public, anon, authenticated;

create trigger limit_copies after insert on public.trade_copies referencing new table as added
    for each statement execute function public.limit_trade_copies();
