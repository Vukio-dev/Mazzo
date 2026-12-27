-- What the maintainer can do, in the dashboard, about a player who goes against the terms of use: remove their name, and suspend
-- them. A Suspended player and the others are not there for each other until it is lifted, and nothing is deleted.
alter table public.players
    -- Why they are Suspended, which they are shown, or null.
    add column suspension text check (btrim(suspension) <> ''),
    -- Until they choose another one.
    add column is_name_removed boolean not null default false;

create function public.is_suspended(who uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select from public.players where id = who and suspension is not null);
$$;

-- As before, and nobody and a Suspended player may see each other.
create or replace function public.can_see(other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select not exists (
        select from public.blocks where (player, blocked) in ((auth.uid(), other), (other, auth.uid()))
    ) and not public.is_suspended(auth.uid()) and not public.is_suspended(other);
$$;

-- Whether the caller may see the other player of a Trade of theirs. If not, it is hidden while it is pending, and so is a
-- request to undo it.
create function public.can_see_other(trade public.trades) returns boolean
language sql stable security definer set search_path = '' as $$
    select public.can_see(case when trade.recorder = auth.uid() then trade.friend else trade.recorder end);
$$;

-- As before, without the pending Trades and the requests to undo that are hidden.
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

create or replace function public.removed_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(t.id), '[]') from public.trades as t
    where ((t.recorder = who and t.recorder_version > since) or (t.friend = who and t.friend_version > since))
        and (t.state = 'Removed' or (t.state = 'Declined' and public.has_turn(t, who))
            or case when t.recorder = who then t.recorder_deleted else t.friend_deleted end
            or (t.state = 'Pending' and not public.can_see_other(t)));
$$;

-- As before, and nobody answers a hidden Trade.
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
    if accepting and not public.is_friend(case when answered.recorder = me then answered.friend else answered.recorder end) then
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

-- As before, and nobody cancels a hidden Trade.
create or replace function public.remove_trade_v2(trade uuid, seen integer, declined boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    old public.trades;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = remove_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into old from public.trades as t
    where t.id = remove_trade_v2.trade and me in (t.recorder, t.friend) and not public.has_turn(t, me) and t.version = seen;
    if old.state = (case when declined then 'Declined' else 'Pending' end) and (declined or public.can_see_other(old)) then
        perform public.set_trade_state(old.id, 'Removed');
        if old.is_agreed and not declined then
            perform public.notify_player(
                case when old.recorder = me then old.friend else old.recorder end, 'TradeCancelled', jsonb_build_object('id', old.id)
            );
        end if;
        return true;
    end if;
    return coalesce(old.state = 'Removed', false);
end
$$;

-- As before, and null if the caller may not see the other player, so that nobody asks to undo it, withdraws that or answers it.
create or replace function public.lock_accepted_trade(trade uuid) returns public.trades
language sql security definer set search_path = '' as $$
    select from public.players
    where id in (
        select unnest(array[t.recorder, t.friend]) from public.trades as t
        where t.id = lock_accepted_trade.trade and auth.uid() in (t.recorder, t.friend)
    )
    order by id for update;
    select * from public.trades as t
    where t.id = lock_accepted_trade.trade and auth.uid() in (t.recorder, t.friend) and t.state = 'Accepted' and public.can_see_other(t);
$$;

-- As before, and the list of those blocked is without whoever is Suspended, and empty for a Suspended caller.
create or replace function public.get_friends_v2() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    perform public.require_terms();
    insert into public.players (id) values (me) on conflict do nothing;
    return (
        -- Materialized, so that it asks `can_see` only about these and not about every player.
        with others as materialized (
            select p.id, p.name, sent.sender is not null as is_sent, received.sender is not null as is_received
            from public.players as p
            left join public.friend_requests as sent on sent.sender = me and sent.receiver = p.id
            left join public.friend_requests as received on received.sender = p.id and received.receiver = me
            where sent.sender is not null or received.sender is not null
        ), rows as (
            select is_sent, is_received, lower(name) as position, id,
                jsonb_build_object('player', id, 'name', coalesce(name, '')) as player
            from others where public.can_see(id)
        )
        select jsonb_build_object(
            'code', (select code from public.players where id = me),
            'friends', coalesce(jsonb_agg(player order by position, id) filter (where is_sent and is_received), '[]'),
            'received', coalesce(jsonb_agg(player order by position, id) filter (where not is_sent), '[]'),
            'sent', coalesce(jsonb_agg(player order by position, id) filter (where not is_received), '[]'),
            'blocked', (
                select coalesce(
                    jsonb_agg(jsonb_build_object('player', p.id, 'name', coalesce(p.name, '')) order by lower(p.name), p.id), '[]'
                )
                from public.blocks as b join public.players as p on p.id = b.blocked
                where b.player = me and p.suspension is null and not public.is_suspended(me)
            )
        ) from rows
    );
end
$$;

-- As before, but nobody has the code of someone Suspended, blocked or not, nor any other one for a Suspended caller.
create or replace function public.find_code_owner_v2(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    answer jsonb;
begin
    perform public.require_terms();
    with owner as (
        select p.id, p.name, jsonb_build_object('player', p.id, 'name', p.name) as player,
            exists (select from public.friend_requests where sender = auth.uid() and receiver = p.id) as is_sent,
            exists (select from public.friend_requests where sender = p.id and receiver = auth.uid()) as is_received,
            exists (select from public.blocks where blocks.player = auth.uid() and blocked = p.id) as is_blocked
        from public.players as p
        where p.code = public.written_code(typed_code) and (p.name is not null or p.id = auth.uid())
    )
    select case
        when id = auth.uid() then jsonb_build_object('type', 'self')
        when public.is_suspended(id) or public.is_suspended(auth.uid()) then null
        when is_blocked then jsonb_build_object('type', 'blocked', 'player', player)
        when not public.can_see(id) then null
        when is_sent and is_received then jsonb_build_object('type', 'friend', 'player', player)
        when is_sent then jsonb_build_object('type', 'sent', 'player', player)
        when is_received then jsonb_build_object('type', 'received', 'player', player)
        else jsonb_build_object('type', 'none', 'name', name)
    end into answer from owner;
    perform public.limit_tries(answer is not null);
    return answer;
end
$$;

-- The next four are as before, but do nothing between two who may not see each other, so that what is hidden returns as it was.
create or replace function public.accept_request_v2(sender uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.lock_requests(accept_request_v2.sender);
    insert into public.friend_requests (sender, receiver)
    select r.receiver, r.sender from public.friend_requests as r
    where r.sender = accept_request_v2.sender and r.receiver = auth.uid() and public.can_see(r.sender)
    on conflict do nothing;
    select public.get_friends_v2();
$$;

create or replace function public.decline_request_v2(sender uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.lock_requests(decline_request_v2.sender);
    delete from public.friend_requests as r
    where r.sender = decline_request_v2.sender and r.receiver = auth.uid() and public.can_see(r.sender)
        and not exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends_v2();
$$;

create or replace function public.cancel_request_v2(receiver uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.lock_requests(cancel_request_v2.receiver);
    delete from public.friend_requests as r
    where r.sender = auth.uid() and r.receiver = cancel_request_v2.receiver and public.can_see(r.receiver)
        and not exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends_v2();
$$;

create or replace function public.end_friendship_v2(friend uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform public.lock_requests(end_friendship_v2.friend);
    -- In the same order as when syncing, so that no Trade is recorded or answered meanwhile.
    perform from public.players where id in (auth.uid(), end_friendship_v2.friend) order by id for update;
    if public.can_see(end_friendship_v2.friend) then
        delete from public.friend_requests as r
        where (r.sender, r.receiver) in ((auth.uid(), end_friendship_v2.friend), (end_friendship_v2.friend, auth.uid()))
            and exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
        perform public.end_waiting_trades(end_friendship_v2.friend);
    end if;
    return public.get_friends_v2();
end
$$;

-- As before, except that a Suspended caller blocks nobody. Whoever has a Trade with a Suspended player in their history can still
-- block them, and it looks the same as with someone who deleted their account.
create or replace function public.block_player_v2(other uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform public.lock_requests(block_player_v2.other);
    -- In the same order as when syncing, so that no Trade is recorded or answered meanwhile.
    perform from public.players where id in (auth.uid(), block_player_v2.other) order by id for update;
    if not public.is_suspended(auth.uid()) then
        -- First, so that nothing below notifies them.
        insert into public.blocks (player, blocked)
        select auth.uid(), id from public.players where id = block_player_v2.other and id <> auth.uid()
        on conflict do nothing;
        delete from public.friend_requests as r
        where (r.sender, r.receiver) in ((auth.uid(), block_player_v2.other), (block_player_v2.other, auth.uid()));
        perform public.end_waiting_trades(block_player_v2.other);
    end if;
    return public.get_friends_v2();
end
$$;

-- As before, and the player has a name again if it was removed.
create or replace function public.change_name_v2(new_name text) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    insert into public.players (id, name) values (auth.uid(), btrim(new_name))
    on conflict (id) do update set name = excluded.name, is_name_removed = false;
$$;

-- As before, with why the player is Suspended, or null, and whether their name was removed. Both come every time.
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

-- The Communities, which a Suspended player does not see, find, create, run or leave, and where nobody sees them. They are still in
-- them, so all of it returns.

create or replace function public.community_with_code(typed_code text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    found_id uuid;
begin
    select id into found_id from public.communities
    where code = 'MC-' || right(translate(upper(regexp_replace(typed_code, '[^a-zA-Z0-9]', '', 'g')), 'OIL', '011'), 8)
        and not public.is_suspended(auth.uid())
    for update;
    perform public.limit_tries(found_id is not null);
    return found_id;
end
$$;

create or replace function public.runs_community(community uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select from public.community_members as m
        where m.community = runs_community.community and m.player = auth.uid() and m.role <> 'Member'
    ) and not public.is_suspended(auth.uid());
$$;

-- As before: whoever runs it sees them all, also those blocked, but nobody Suspended.
create or replace function public.sees_member(community uuid, other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select public.can_see(sees_member.other)
        or (public.runs_community(sees_member.community) and not public.is_suspended(sees_member.other));
$$;

create or replace function public.has_room_for_community() returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    perform from public.players where id = me and name is not null and suspension is null for update;
    if not found then
        raise exception 'A player needs a name to be in a Community, and not to be Suspended';
    end if;
    return (select count(*) from public.community_members where player = me)
        + (select count(*) from public.join_requests where player = me) < 10;
end
$$;

-- As before, and a Suspended player only if there is nobody else.
create or replace function public.next_owner(community uuid) returns uuid
language sql stable security definer set search_path = '' as $$
    select m.player from public.community_members as m
    where m.community = next_owner.community and m.role <> 'Owner'
    order by public.is_suspended(m.player), m.role = 'Admin' desc, m.position limit 1;
$$;

create or replace function public.get_communities_v2() returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select jsonb_build_object(
        'communities', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', c.id,
                'name', c.name,
                'code', c.code,
                'members', (
                    select jsonb_agg(
                        jsonb_build_object('player', p.id, 'name', coalesce(p.name, ''), 'role', m.role) order by m.position
                    )
                    from public.community_members as m join public.players as p on p.id = m.player
                    where m.community = c.id and public.sees_member(c.id, m.player)
                ),
                'requests', (
                    select coalesce(jsonb_agg(
                        jsonb_build_object('player', p.id, 'name', coalesce(p.name, '')) order by r.position
                    ), '[]')
                    from public.join_requests as r join public.players as p on p.id = r.player
                    where r.community = c.id and public.runs_community(c.id) and public.can_see(r.player)
                )
            ) order by lower(c.name), c.id), '[]')
            from public.community_members as mine join public.communities as c on c.id = mine.community
            where mine.player = auth.uid() and not public.is_suspended(auth.uid())
        ),
        'asked', (
            select coalesce(jsonb_agg(jsonb_build_object('id', c.id, 'name', c.name) order by lower(c.name), c.id), '[]')
            from public.join_requests as r join public.communities as c on c.id = r.community
            where r.player = auth.uid() and not public.is_suspended(auth.uid())
        )
    );
$$;

create or replace function public.cancel_join_request_v2(community uuid) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    -- As with everything else that changes it.
    select from public.communities as c where c.id = cancel_join_request_v2.community for update;
    delete from public.join_requests as r
    where r.community = cancel_join_request_v2.community and r.player = auth.uid() and not public.is_suspended(auth.uid());
$$;

create or replace function public.leave_community_v2(community uuid) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.take_out(leave_community_v2.community, auth.uid()) where not public.is_suspended(auth.uid());
$$;

create or replace function public.delete_community_v2(community uuid) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = delete_community_v2.community for update;
    if not public.is_owner_of(community, auth.uid()) or public.is_suspended(auth.uid()) then
        return 'Changed';
    end if;
    delete from public.communities as c where c.id = delete_community_v2.community;
    return 'Done';
end
$$;

-- Makes the phones of `who`, and of everybody with a Trade with them, download those Trades again.
create function public.resend_trades(who uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    -- In the same order as when syncing.
    perform from public.players
    where id = who or id in (select unnest(array[recorder, friend]) from public.trades where who in (recorder, friend))
    order by id for update;
    if not exists (select from public.players where id = who) then
        raise exception 'There is no player %', who;
    end if;
    update public.players set version = version + 1
    where id in (select unnest(array[recorder, friend]) from public.trades where who in (recorder, friend));
    update public.trades as t
    set recorder_version = coalesce((select version from public.players where id = t.recorder), recorder_version),
        friend_version = coalesce((select version from public.players where id = t.friend), friend_version)
    where who in (recorder, friend);
end
$$;

-- For the maintainer, in the dashboard, like the two below. The player has to choose another name, and the one removed also goes
-- from the Trades that keep a copy of it.
create function public.remove_name(player uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform public.resend_trades(remove_name.player);
    update public.players set name = null, is_name_removed = true where id = remove_name.player;
    update public.trades set recorder_name = '' where recorder = remove_name.player;
    update public.trades set friend_name = '' where friend = remove_name.player;
end
$$;

-- The player reads the `reason`. Doing it again replaces it.
create function public.suspend_player(player uuid, reason text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if coalesce(btrim(reason), '') = '' then
        raise exception 'The player has to know the reason';
    end if;
    perform public.resend_trades(suspend_player.player);
    update public.players set suspension = btrim(reason) where id = suspend_player.player;
end
$$;

create function public.lift_suspension(player uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform public.resend_trades(lift_suspension.player);
    update public.players set suspension = null where id = lift_suspension.player;
end
$$;

revoke execute on function
    public.is_suspended, public.can_see_other, public.resend_trades, public.remove_name, public.suspend_player, public.lift_suspension
from public, anon, authenticated;
