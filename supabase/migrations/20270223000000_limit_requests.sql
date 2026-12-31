-- Limits on how much each player can ask of the server. No honest player gets near them.

create schema limits;
grant usage on schema limits to anon, authenticated, service_role;

-- Each holds until when, in milliseconds since 1970, its players have used up their time. Sequences, because a rollback
-- does not undo `setval`, so a call that fails counts too. Shared by hash, so that there is none to create or delete for
-- each player.
do $$
begin
    for n in 0..511 loop
        execute format('create sequence limits.bucket_%s', n);
    end loop;
end
$$;

create function limits.bucket() returns regclass
language sql stable security definer set search_path = '' as $$
    select ('limits.bucket_' || (hashtextextended(auth.uid()::text, 0) & 511))::regclass;
$$;

create function limits.spend(cost bigint) returns void
language plpgsql security definer set search_path = '' as $$
declare
    mine regclass;
begin
    if auth.uid() is null then
        return;
    end if;
    mine := limits.bucket();
    -- So that requests at the same time are all counted. It is the first lock of a request, so there is no deadlock.
    perform pg_advisory_xact_lock(mine::oid::bigint);
    perform setval(
        mine,
        greatest((extract(epoch from clock_timestamp()) * 1000)::bigint, coalesce(pg_sequence_last_value(mine), 0)) + cost
    );
end
$$;

-- PostgREST calls it before each request.
create function limits.check_request() returns void
language plpgsql security definer set search_path = '' as $$
declare
    mine regclass;
begin
    -- Functions that only read run in a read-only transaction: they write nothing, and cannot count.
    if auth.uid() is null or current_setting('transaction_read_only') = 'on' then
        return;
    end if;
    mine := limits.bucket();
    perform pg_advisory_xact_lock(mine::oid::bigint);
    -- What is owed is checked before adding the cost, so that a single big request of an honest player always gets in
    -- and is never stuck forever. A refused one is not charged.
    if coalesce(pg_sequence_last_value(mine), 0) > (extract(epoch from clock_timestamp()) * 1000)::bigint + 60000 then
        raise exception using errcode = 'PT429', message = 'Too many requests';
    end if;
    -- 240 requests at once, and then 4 a second.
    perform limits.spend(250);
end
$$;

revoke execute on function limits.bucket, limits.spend, limits.check_request from public, anon, authenticated;
grant execute on function limits.check_request to anon, authenticated, service_role;

alter role authenticator set pgrst.db_pre_request = 'limits.check_request';
notify pgrst, 'reload config';

-- As before, and what was sent takes time.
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
    -- A millisecond for each 100 bytes sent. Spent before storing, because it counts even if the call fails.
    -- `concat` skips a null, which would otherwise make the whole cost null.
    perform limits.spend(octet_length(concat(new_changes, new_decks, new_trades, new_marks)) / 100);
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

-- As before, and it refuses too many rows before storing them, not after.
create or replace function public.change_trade_v2(trade uuid, seen integer, new_copies jsonb) returns text
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    changed public.trades;
    is_recorder boolean;
    other uuid;
    before jsonb;
    after jsonb;
    is_same boolean;
    asked jsonb;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = change_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into changed from public.trades as t
    where t.id = change_trade_v2.trade and me in (t.recorder, t.friend) and t.state <> 'Removed';
    if changed.id is null then
        return 'Changed';
    end if;
    is_recorder := changed.recorder is not distinct from me;
    other := case when is_recorder then changed.friend else changed.recorder end;

    -- Both as the recorder sees them.
    select jsonb_agg(jsonb_build_object('isGiven', c.is_given, 'language', c.language, 'printing', c.printing, 'quantity', c.quantity))
    into before from public.trade_copies as c where c.trade = changed.id;
    select jsonb_agg(value || jsonb_build_object('isGiven', (value ->> 'isGiven')::boolean = is_recorder))
    into after from jsonb_array_elements(new_copies);
    is_same := before @> after and after @> before;
    if changed.version = seen + 1 and not public.has_turn(changed, me) and is_same then
        return 'Done';
    end if;
    if changed.version is distinct from seen or changed.state <> 'Pending' or not public.has_turn(changed, me) then
        return 'Changed';
    end if;
    if not public.can_trade(other) then
        return 'NotRelated';
    end if;
    -- The app cannot read a Trade without Copies.
    if after is null or is_same then
        raise exception 'It has no Copies, or nothing different';
    end if;
    -- Before anything is stored, so that a refused change writes nothing.
    if jsonb_array_length(after) > 1000 then
        raise exception 'A Trade has more rows of Copies than the limit';
    end if;

    if changed.is_proposed then
        select jsonb_agg(a.value) into asked from jsonb_array_elements(new_copies) as a
        where not (a.value ->> 'isGiven')::boolean and not exists (
            select from public.trade_copies as c
            where c.trade = changed.id and c.is_given <> is_recorder and c.quantity >= (a.value ->> 'quantity')::integer
                and c.language = a.value ->> 'language' and c.printing = a.value ->> 'printing'
        );
        if exists (
            select from public.trades as t
            join public.trade_copies as c on c.trade = t.id and not c.is_given
            join jsonb_array_elements(asked) as a on c.language = a.value ->> 'language' and c.printing = a.value ->> 'printing'
            where t.recorder = me and t.friend = other and t.is_proposed and t.state = 'Pending' and t.id <> changed.id
        ) then
            return 'AlreadyAsked';
        end if;
        if not public.can_be_asked(other, asked, new_copies) then
            return 'Unavailable';
        end if;
    end if;

    -- Still pending, but new for both.
    perform public.set_trade_state(changed.id, 'Pending');
    update public.trades as t
    set version = t.version + 1, is_recorder_turn = not is_recorder, is_agreed = false, previous_copies = before
    where t.id = changed.id;
    delete from public.trade_copies as c where c.trade = changed.id;
    insert into public.trade_copies (trade, is_given, language, printing, quantity)
    select changed.id, (value ->> 'isGiven')::boolean, value ->> 'language', value ->> 'printing', (value ->> 'quantity')::integer
    from jsonb_array_elements(after);
    return 'Done';
end
$$;

drop trigger limit_copies on public.trade_copies;
drop function public.limit_trade_copies;
