-- Two members of a Community can propose Trades to each other without being Friends, asking only for Spares.

alter table public.trades
    -- Whether its two players stopped being Friends, or sharing a Community, after they accepted it. Sharing one again does not let
    -- them undo it, and being Friends again does.
    add column undo_ended boolean not null default false;

-- Those that nobody could undo any more.
update public.trades as t set undo_ended = true
where t.state = 'Accepted' and t.undone_by is null and not (
    exists (select from public.friend_requests where sender = t.recorder and receiver = t.friend)
    and exists (select from public.friend_requests where sender = t.friend and receiver = t.recorder)
);

-- Whether two players are Friends or share a Community, also while they may not see each other.
create function public.are_related(one uuid, other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select one <> other and (
        exists (
            select from public.friend_requests as sent
            join public.friend_requests as received on received.sender = sent.receiver and received.receiver = sent.sender
            where sent.sender = one and sent.receiver = other
        ) or exists (
            select from public.community_members as mine join public.community_members as theirs using (community)
            where mine.player = one and theirs.player = other
        )
    );
$$;

-- Whether the caller and the `other` player can have a Trade that waits for an answer. Recording one still takes `is_friend`.
create function public.can_trade(other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select public.can_see(can_trade.other) and public.are_related(auth.uid(), can_trade.other);
$$;

-- Ends for both what only two related players can go on with: their pending Trades go, and the accepted ones stay, without the
-- requests to undo them, and can no longer be undone. The caller has both players locked. Everything that ends a relation gets
-- here: a friendship or a block calls it, even if the two still share a Community, and leaving one gets here by the trigger below.
drop function public.end_waiting_trades(uuid);
create function public.end_waiting_trades(other uuid, one uuid default auth.uid()) returns void
language sql security definer set search_path = '' as $$
    select public.set_trade_state(t.id, 'Removed') from public.trades as t
    where t.state = 'Pending' and (t.recorder, t.friend) in ((one, other), (other, one));
    -- It raises the versions too.
    select public.set_undo_request(t.id, null, false) from public.trades as t
    where t.state = 'Accepted' and t.undone_by is null and (not t.undo_ended or t.undo_asked_by is not null)
        and (t.recorder, t.friend) in ((one, other), (other, one));
    update public.trades as t set undo_ended = true
    where t.state = 'Accepted' and t.undone_by is null and (t.recorder, t.friend) in ((one, other), (other, one));
$$;

-- However a player stops being in a Community: they leave, are expelled or delete the account, or the Community is deleted.
create function public.end_trades_of_former_members() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    -- In the same order as when syncing, so that no Trade is proposed or answered meanwhile.
    -- shortcut: one proposed while this waits is ended with its other player locked out of order, which at worst fails and can be
    -- repeated. Lock every member, also in `delete_account_v2`, if it ever does.
    perform from public.players where id in (
        select player from gone
        union select unnest(array[t.recorder, t.friend]) from public.trades as t
        join gone on gone.player in (t.recorder, t.friend) where t.state in ('Pending', 'Accepted')
    ) order by id for update;
    perform public.end_waiting_trades(pair.friend, pair.recorder) from (
        select distinct t.recorder, t.friend from public.trades as t
        join gone on gone.player in (t.recorder, t.friend)
        where t.state = 'Pending' or (t.state = 'Accepted' and t.undone_by is null and not t.undo_ended)
    ) as pair where not public.are_related(pair.recorder, pair.friend);
    return null;
end
$$;

create trigger end_trades after delete on public.community_members referencing old table as gone
    for each statement execute function public.end_trades_of_former_members();

-- Whether the `giver` can be asked for the Copies in `asked`, which are those in `whole`, the version with them, that they had not
-- left before. A Friend has to have them and keep none of them. A member has to offer them, counting for each Card all that
-- `whole` asks for, because its Printings share what they offer.
drop function public.can_be_asked(uuid, jsonb);
create function public.can_be_asked(giver uuid, asked jsonb, whole jsonb) returns boolean
language sql stable security definer set search_path = '' as $$
    select case when public.is_friend(giver) then not exists (
        select from jsonb_array_elements(asked) as a
        left join public.owned as o
            on o.player = giver and o.language = a.value ->> 'language' and o.printing = a.value ->> 'printing'
        left join public.kept as k
            on k.player = giver and k.language = a.value ->> 'language' and k.printing = a.value ->> 'printing'
        where coalesce(o.quantity, 0) < (a.value ->> 'quantity')::integer or coalesce(k.is_kept, false)
    ) else not exists (
        select from jsonb_array_elements(asked) as a
        left join jsonb_to_recordset(public.spares_of(giver)) as s (language text, printing text, offered integer, most integer)
            on s.language = a.value ->> 'language' and s.printing = a.value ->> 'printing'
        where coalesce(s.most, 0) < (a.value ->> 'quantity')::integer or s.offered < (
            select sum((w.value ->> 'quantity')::integer) from jsonb_array_elements(whole) as w
            where not (w.value ->> 'isGiven')::boolean
                and split_part(w.value ->> 'printing', '_', 1) = split_part(a.value ->> 'printing', '_', 1)
        )
    ) end;
$$;

-- As before, and also a proposal between two members. `propose_trade_v2` has checked that it can be sent.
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

-- As before, also to a member of a Community of the caller:
-- - `NotRelated`: they are neither Friends nor share a Community.
-- - `Unavailable`: the other player lacks some of the Copies asked for or keeps them or, if only a member, does not offer them.
create or replace function public.propose_trade_v2(new_trade jsonb) returns text
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    other constant uuid := new_trade ->> 'friend';
    asked jsonb;
    latest bigint;
begin
    perform public.require_terms();
    -- In the same order as when syncing, so that neither the limits nor the Copies change meanwhile.
    perform from public.players where id in (me, other) order by id for update;
    if exists (select from public.trades where id = (new_trade ->> 'id')::uuid and recorder = me) then
        return 'Done';
    end if;
    if not public.can_trade(other) then
        return 'NotRelated';
    end if;
    if (
        select count(*) from public.trades where recorder = me and friend = other and is_proposed and state = 'Pending'
    ) >= 5 then
        return 'TooMany';
    end if;
    select jsonb_agg(value) into asked from jsonb_array_elements(new_trade -> 'copies') where not (value ->> 'isGiven')::boolean;
    if exists (
        select from public.trades as t
        join public.trade_copies as c on c.trade = t.id and not c.is_given
        join jsonb_array_elements(asked) as a on c.language = a.value ->> 'language' and c.printing = a.value ->> 'printing'
        where t.recorder = me and t.friend = other and t.is_proposed and t.state = 'Pending'
    ) then
        return 'AlreadyAsked';
    end if;
    if not public.can_be_asked(other, asked, new_trade -> 'copies') then
        return 'Unavailable';
    end if;
    update public.players set version = version + 1 where id = me returning version into latest;
    if not public.record_trade(new_trade, latest, proposed => true) then
        raise exception 'It has no Copies, or the id of a Trade of someone else';
    end if;
    return 'Done';
end
$$;

-- As before, also between two members.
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

-- The next three are as before, also between two members. Whether the Copies are still Spares does not matter any more.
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
    return true;
end
$$;

create or replace function public.check_trade_v2(trade uuid, seen integer) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    checked public.trades;
begin
    perform public.require_terms();
    select * into checked from public.trades as t
    where t.id = check_trade_v2.trade and me in (t.recorder, t.friend) and public.has_turn(t, me) and t.version = seen
        and t.state = 'Pending';
    if checked.id is null or not public.can_trade(case when checked.recorder = me then checked.friend else checked.recorder end) then
        return null;
    end if;
    return (
        select coalesce(jsonb_agg(jsonb_build_object(
            'isGiven', c.is_given = (checked.recorder = me), 'language', c.language, 'printing', c.printing,
            'lacksCopies', c.lacks_copies, 'isKept', c.is_kept
        )), '[]')
        from (
            select c.is_given, c.language, c.printing, coalesce(o.quantity, 0) < c.quantity as lacks_copies,
                coalesce(k.is_kept, false) and not c.was_kept as is_kept
            from public.trade_copies as c
            left join public.owned as o
                on o.player = case when c.is_given then checked.recorder else checked.friend end
                and o.language = c.language and o.printing = c.printing
            left join public.kept as k
                on k.player = case when c.is_given then checked.recorder else checked.friend end
                and k.language = c.language and k.printing = c.printing
            where c.trade = checked.id
        ) as c
        where c.lacks_copies or c.is_kept
    );
end
$$;

create or replace function public.agree_trade_v2(trade uuid, seen integer) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    agreed public.trades;
    other uuid;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = agree_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into agreed from public.trades as t
    where t.id = agree_trade_v2.trade and me in (t.recorder, t.friend) and public.has_turn(t, me) and t.version = seen
        and t.state = 'Pending' and t.is_proposed;
    other := case when agreed.recorder = me then agreed.friend else agreed.recorder end;
    if agreed.id is null or not public.can_trade(other) then
        return false;
    end if;
    if not agreed.is_agreed then
        -- Still pending, but new for both.
        perform public.set_trade_state(agreed.id, 'Pending');
        update public.trades as t set is_agreed = true where t.id = agreed.id;
        perform public.notify_player(other, 'TradeAgreed', jsonb_build_object('id', agreed.id));
    end if;
    return true;
end
$$;

-- As before, also between two members, unless they stopped being related since they accepted it.
create or replace function public.request_undo_v2(trade uuid) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    asked public.trades;
    other uuid;
begin
    perform public.require_terms();
    asked := public.lock_accepted_trade(request_undo_v2.trade);
    if asked.undone_by is not null or (asked.undo_asked_by = me and not asked.undo_declined) then
        return true;
    end if;
    other := case when asked.recorder = me then asked.friend else asked.recorder end;
    if asked.id is null or not public.can_trade(other) or (asked.undo_ended and not public.is_friend(other)) then
        return false;
    end if;
    if asked.undo_asked_by is not null and not asked.undo_declined then
        perform public.undo_trade(asked.id);
    else
        perform public.set_undo_request(asked.id, me, false);
    end if;
    return true;
end
$$;

-- As before, with `Ended` for an accepted Trade that only becoming Friends again would let them undo.
create or replace function public.trades_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', t.id,
        'friend', case when t.recorder = who then t.friend else t.recorder end,
        'friendName', case when t.recorder = who then t.friend_name else t.recorder_name end,
        'isMine', t.recorder = who,
        'state', t.state,
        'undo', case
            when t.undone_by = who then 'ByPlayer'
            when t.undone_by is not null then 'ByFriend'
            when t.undo_asked_by = who and t.undo_declined then 'Declined'
            when t.undo_ended and t.undo_asked_by is null then 'Ended'
            when t.undo_asked_by is null or t.undo_declined or not public.can_see_other(t) then null
            when t.undo_asked_by = who then 'AskedByPlayer'
            else 'AskedByFriend'
        end,
        'date', floor(extract(epoch from t.recorded) * 1000)::bigint,
        'copies', (
            select jsonb_agg(jsonb_build_object(
                'isGiven', c.is_given = (t.recorder = who), 'language', c.language, 'printing', c.printing,
                'quantity', c.quantity, 'removed', c.removed
            ))
            from public.trade_copies as c where c.trade = t.id
        ),
        'isProposed', t.is_proposed,
        'isTurn', public.has_turn(t, who),
        'isAgreed', t.is_agreed,
        'version', t.version,
        'previous', (
            select coalesce(jsonb_agg(value || jsonb_build_object('isGiven', (value ->> 'isGiven')::boolean = (t.recorder = who))), '[]')
            from jsonb_array_elements(t.previous_copies)
        )
    )), '[]')
    from public.trades as t
    where ((t.recorder = who and t.recorder_version > since) or (t.friend = who and t.friend_version > since))
        and t.state <> 'Removed' and not (t.state = 'Declined' and public.has_turn(t, who))
        and not case when t.recorder = who then t.recorder_deleted else t.friend_deleted end
        and not (t.state = 'Pending' and not public.can_see_other(t));
$$;

-- As `request_friend_v2`, to a member of a Community of the caller, without their code. Null if they share none any more.
create function public.request_member_v2(other uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    if not exists (select from public.players where id = auth.uid() and name is not null) then
        raise exception 'A player needs a name to ask another one';
    end if;
    perform public.lock_requests(other);
    if not public.can_trade(other) then
        return null;
    end if;
    insert into public.friend_requests (sender, receiver) values (auth.uid(), other) on conflict do nothing;
    return public.get_friends_v2();
end
$$;

revoke execute on function
    public.are_related, public.can_trade, public.end_waiting_trades, public.end_trades_of_former_members, public.can_be_asked,
    public.request_member_v2
from public, anon, authenticated;
grant execute on function public.request_member_v2 to authenticated;
