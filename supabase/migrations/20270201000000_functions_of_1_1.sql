-- The functions of 1.1.0, which end in `_v2`, so that the server can tell it from 1.0.x. They do what those of 1.0.x did. The
-- names without it are for the versions before 1.1.0, until 6 months after its release:
-- - Those that act on other players, except recording a Trade, and the one that changes the name are gone. Calling them fails,
--   which those versions show as having no connection.
-- - The rest answer in the form that those versions read, whatever their `_v2` answers. They cannot read anything else.

-- The parts of `sync_account_v2`, each on its own so that it can change without the others.

-- Whether a device that is not part of the account of `who` yet cannot join it, because both have Copies or Decks.
create function public.refuses_to_join(who uuid, new_changes jsonb, new_decks jsonb) returns boolean
language sql stable security definer set search_path = '' as $$
    select (
            jsonb_array_length(new_changes) > 0
            or exists (select from jsonb_array_elements(new_decks) where jsonb_typeof(value -> 'content') = 'object')
        )
        and (
            exists (select from public.owned where player = who and quantity > 0)
            or exists (select from public.decks where player = who and content is not null)
        )
        -- With any of them already counted, this is a retry of a device that did join.
        and not exists (
            select from public.collection_changes
            where player = who
                and id in (select (value ->> 'id')::uuid from jsonb_array_elements(new_changes || new_decks))
        );
$$;

-- Records a Trade of the caller, unless it was before. False if it is rejected: the one with someone who is not a Friend,
-- without Copies, or with the id of a Trade that someone else recorded. The caller has both players locked.
create function public.record_trade(new_trade jsonb, new_version bigint) returns boolean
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
        or not public.is_friend(its_friend)
        -- The app cannot read a Trade without Copies.
        or coalesce(jsonb_array_length(new_trade -> 'copies'), 0) = 0
    then
        return false;
    end if;
    update public.players set version = version + 1 where id = its_friend;
    insert into public.trades (id, recorder, friend, recorder_name, friend_name, recorded, recorder_version, friend_version, state)
    select its_id, me, f.id, coalesce(r.name, ''), coalesce(f.name, ''),
        least(to_timestamp((new_trade ->> 'date')::bigint / 1000.0), now()), new_version, f.version, 'Pending'
    from public.players as r, public.players as f where r.id = me and f.id = its_friend;
    insert into public.trade_copies (trade, is_given, language, printing, quantity)
    select its_id, (value ->> 'isGiven')::boolean, value ->> 'language', value ->> 'printing', (value ->> 'quantity')::integer
    from jsonb_array_elements(new_trade -> 'copies');
    return true;
end
$$;

-- Counts the changes to the Collection of the caller that were not counted before, in order.
create function public.count_changes(new_changes jsonb, new_version bigint) returns void
language plpgsql security definer set search_path = '' as $$
declare
    new_change record;
begin
    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies
        from jsonb_array_elements(new_changes) with ordinality
        order by ordinality
    loop
        insert into public.collection_changes (player, id) values (auth.uid(), new_change.id) on conflict do nothing;
        continue when not found;
        perform public.change_owned(auth.uid(), new_change.language, new_change.printing, new_change.copies, new_version);
    end loop;
end
$$;

-- Stores the versions of Decks of the caller that were not stored before, in order. The last one to arrive wins, but nothing
-- brings back a deleted Deck.
create function public.store_decks(new_decks jsonb, new_version bigint) returns void
language plpgsql security definer set search_path = '' as $$
declare
    new_deck record;
begin
    for new_deck in
        select (value ->> 'id')::uuid as id, (value ->> 'deck')::uuid as deck, nullif(value -> 'content', 'null') as content
        from jsonb_array_elements(new_decks) with ordinality
        order by ordinality
    loop
        insert into public.collection_changes (player, id) values (auth.uid(), new_deck.id) on conflict do nothing;
        continue when not found;
        insert into public.decks as d (player, id, content, version)
        values (auth.uid(), new_deck.deck, new_deck.content, new_version)
        on conflict (player, id)
        do update set content = excluded.content, version = excluded.version where d.content is not null;
    end loop;
end
$$;

-- What of `who` changed after a version: the quantities, the Decks, the Trades as they see them, and the ids of the Trades that
-- they do not see any more.
create function public.owned_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('language', language, 'printing', printing, 'quantity', quantity)), '[]')
    from public.owned where player = who and version > since;
$$;

create function public.decks_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('deck', id, 'content', content)), '[]')
    from public.decks where player = who and version > since;
$$;

create function public.trades_since(who uuid, since bigint) returns jsonb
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
            when t.undo_asked_by = who then case when t.undo_declined then 'Declined' else 'AskedByPlayer' end
            when t.undo_asked_by is not null and not t.undo_declined then 'AskedByFriend'
        end,
        'date', floor(extract(epoch from t.recorded) * 1000)::bigint,
        'copies', (
            select jsonb_agg(jsonb_build_object(
                'isGiven', c.is_given = (t.recorder = who), 'language', c.language, 'printing', c.printing,
                'quantity', c.quantity, 'removed', c.removed
            ))
            from public.trade_copies as c where c.trade = t.id
        )
    )), '[]')
    from public.trades as t
    where (t.recorder = who and t.recorder_version > since and t.state <> 'Removed')
        or (t.friend = who and t.friend_version > since and t.state not in ('Declined', 'Removed'));
$$;

create function public.removed_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(id), '[]') from public.trades
    where (recorder = who and recorder_version > since and state = 'Removed')
        or (friend = who and friend_version > since and state in ('Declined', 'Removed'));
$$;

drop function public.sync_account(jsonb, bigint, boolean, jsonb, jsonb);

-- Counts the caller's new changes, stores their new versions of Decks, records their new Trades, and returns the quantities,
-- the Decks and the Trades that changed after the version `since`.
-- A device that is not part of the account yet sends all its Copies and Decks with `joining`. If the account already has
-- some of either, it is refused and nothing changes.
-- A new Trade changes no Collection until `answer_trade_v2`. Those `rejected` are not recorded. Those `removed` are the ones
-- that the caller does not see any more.
create function public.sync_account_v2(new_changes jsonb, since bigint, joining boolean, new_decks jsonb, new_trades jsonb)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    player_name text;
    latest bigint;
    new_trade jsonb;
    rejected jsonb := '[]';
begin
    insert into public.players (id) values (me) on conflict do nothing;
    -- Locked until the end, so that two devices never take the same version. Always in the same order, so that two Friends
    -- who record at once wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select (value ->> 'friend')::uuid from jsonb_array_elements(new_trades))
    order by id for update;
    select name, version into player_name, latest from public.players where id = me;

    if joining and public.refuses_to_join(me, new_changes, new_decks) then
        return jsonb_build_object(
            'refused', true, 'name', player_name, 'version', 0, 'owned', '[]'::jsonb, 'decks', '[]'::jsonb,
            'trades', '[]'::jsonb, 'removed', '[]'::jsonb, 'rejected', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks || new_trades) > 0 then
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

    return jsonb_build_object(
        'refused', false,
        'name', player_name,
        'version', latest,
        'owned', public.owned_since(me, since),
        'decks', public.decks_since(me, since),
        'trades', public.trades_since(me, since),
        'removed', public.removed_since(me, since),
        'rejected', rejected
    );
end
$$;

drop function
    public.answer_trade(uuid, boolean), public.remove_trade(uuid, boolean), public.request_undo(uuid), public.withdraw_undo(uuid),
    public.answer_undo(uuid, boolean);

-- Accepts a Trade that waits for the caller, which changes both Collections, or declines it. False if it changed meanwhile, so
-- that it does not wait any more. Repeating an answer is not an error, because the first one may not have been confirmed.
create function public.answer_trade_v2(trade uuid, accepting boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    new_state constant text := case when accepting then 'Accepted' else 'Declined' end;
    answered public.trades;
    moved public.trade_copies;
begin
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = answer_trade_v2.trade and t.friend = auth.uid())
    order by id for update;
    select * into answered from public.trades as t where t.id = answer_trade_v2.trade and t.friend = auth.uid();
    if answered.id is null or answered.state <> 'Pending' then
        return coalesce(answered.state = new_state, false);
    end if;
    if accepting and not public.is_friend(answered.recorder) then
        return false;
    end if;

    answered := public.set_trade_state(answered.id, new_state);
    if not accepting then
        return true;
    end if;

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

-- Removes for both a Trade that the caller recorded: a pending one, which cancels it, or a `declined` one. False if it was in
-- another state, because the Friend answered meanwhile. Repeating it is not an error, as with an answer.
create function public.remove_trade_v2(trade uuid, declined boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    old_state text;
begin
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = remove_trade_v2.trade and t.recorder = auth.uid())
    order by id for update;
    select t.state into old_state from public.trades as t where t.id = remove_trade_v2.trade and t.recorder = auth.uid();
    if old_state = (case when declined then 'Declined' else 'Pending' end) then
        perform public.set_trade_state(remove_trade_v2.trade, 'Removed');
        return true;
    end if;
    return coalesce(old_state = 'Removed', false);
end
$$;

-- Asks the other Friend to undo an accepted Trade, or undoes it if they had asked too. False if they are no longer Friends.
-- Repeating it is not an error, even if it was undone meanwhile.
create function public.request_undo_v2(trade uuid) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    asked constant public.trades := public.lock_accepted_trade(request_undo_v2.trade);
begin
    if asked.undone_by is not null or (asked.undo_asked_by = me and not asked.undo_declined) then
        return true;
    end if;
    if asked.id is null or not public.is_friend(case when asked.recorder = me then asked.friend else asked.recorder end) then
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

-- Withdraws the caller's request to undo a Trade. False if the Friend answered it meanwhile. Repeating it is not an error.
create function public.withdraw_undo_v2(trade uuid) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    asked constant public.trades := public.lock_accepted_trade(withdraw_undo_v2.trade);
begin
    if asked.id is null or asked.undone_by is not null or (asked.undo_asked_by = auth.uid() and asked.undo_declined) then
        return false;
    end if;
    if asked.undo_asked_by = auth.uid() then
        perform public.set_undo_request(asked.id, null, false);
    end if;
    return true;
end
$$;

-- Accepts the Friend's request to undo a Trade, which changes both Collections, or declines it. False if it changed meanwhile.
-- Repeating an answer is not an error.
create function public.answer_undo_v2(trade uuid, accepting boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    asked constant public.trades := public.lock_accepted_trade(answer_undo_v2.trade);
begin
    if asked.undone_by is not null then
        return accepting;
    end if;
    if asked.undo_asked_by is null or asked.undo_asked_by = auth.uid() then
        return false;
    end if;
    if asked.undo_declined then
        return not accepting;
    end if;
    if accepting then
        perform public.undo_trade(asked.id);
    else
        perform public.set_undo_request(asked.id, asked.undo_asked_by, true);
    end if;
    return true;
end
$$;

-- These keep their bodies, which do not depend on their names, and who may call them.
alter function public.change_name(text) rename to change_name_v2;
alter function public.get_friends() rename to get_friends_v2;
alter function public.get_friend_collections(jsonb) rename to get_friend_collections_v2;
alter function public.find_code_owner(text) rename to find_code_owner_v2;
alter function public.delete_account() rename to delete_account_v2;
alter function public.get_prices(text[]) rename to get_prices_v2;

drop function
    public.request_friend(text), public.accept_request(uuid), public.decline_request(uuid), public.cancel_request(uuid),
    public.replace_code(), public.end_friendship(uuid), public.register_phone(text, text), public.remove_phone(text);

-- All of these return what `get_friends_v2` does. This one returns null if there is nobody with that code. It waits for a request
-- from the other player that is on its way, or else neither would count as accepted.
create function public.request_friend_v2(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    other constant uuid := (public.player_with_code(typed_code)).id;
begin
    if other is null then
        return null;
    end if;
    if not exists (select from public.players where id = auth.uid() and name is not null) then
        raise exception 'A player needs a name to ask another one';
    end if;
    perform public.lock_requests(other);
    insert into public.friend_requests (sender, receiver) values (auth.uid(), other) on conflict do nothing;
    return public.get_friends_v2();
end
$$;

create function public.accept_request_v2(sender uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(accept_request_v2.sender);
    insert into public.friend_requests (sender, receiver)
    select r.receiver, r.sender from public.friend_requests as r
    where r.sender = accept_request_v2.sender and r.receiver = auth.uid()
    on conflict do nothing;
    select public.get_friends_v2();
$$;

create function public.decline_request_v2(sender uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(decline_request_v2.sender);
    delete from public.friend_requests as r
    where r.sender = decline_request_v2.sender and r.receiver = auth.uid()
        and not exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends_v2();
$$;

create function public.cancel_request_v2(receiver uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(cancel_request_v2.receiver);
    delete from public.friend_requests as r
    where r.sender = auth.uid() and r.receiver = cancel_request_v2.receiver
        and not exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends_v2();
$$;

create function public.replace_code_v2() returns jsonb
language sql security definer set search_path = '' as $$
    update public.players set code = public.new_code() where id = auth.uid();
    select public.get_friends_v2();
$$;

-- Removes for both what waits for an answer that nobody could give once the caller and the `other` player are not Friends: the
-- pending Trades between them, and the requests to undo others, which stay accepted. The caller has both players locked.
create function public.end_waiting_trades(other uuid) returns void
language sql security definer set search_path = '' as $$
    select public.set_trade_state(t.id, 'Removed') from public.trades as t
    where t.state = 'Pending' and (t.recorder, t.friend) in ((auth.uid(), other), (other, auth.uid()));
    select public.set_undo_request(t.id, null, false) from public.trades as t
    where t.undo_asked_by is not null and not t.undo_declined
        and (t.recorder, t.friend) in ((auth.uid(), other), (other, auth.uid()));
$$;

create function public.end_friendship_v2(friend uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(end_friendship_v2.friend);
    -- In the same order as when syncing, so that no Trade is recorded or answered meanwhile.
    select from public.players where id in (auth.uid(), end_friendship_v2.friend) order by id for update;
    delete from public.friend_requests as r
    where (r.sender, r.receiver) in ((auth.uid(), end_friendship_v2.friend), (end_friendship_v2.friend, auth.uid()))
        and exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.end_waiting_trades(end_friendship_v2.friend);
    select public.get_friends_v2();
$$;

-- If another player was signed in on that phone, it is now the caller's.
create function public.register_phone_v2(fid text, sign_in text) returns void
language sql security definer set search_path = '' as $$
    insert into public.players (id) values (auth.uid()) on conflict do nothing;
    insert into public.phones (fid, player, sign_in) values (register_phone_v2.fid, auth.uid(), register_phone_v2.sign_in)
    on conflict (fid) do update set player = excluded.player, sign_in = excluded.sign_in;
$$;

-- Stops the notifications to the phone where the caller signed in with that value: when signing out, and when Mazzo finds
-- them turned off. The phone does not keep Firebase's id, and each sign-in has a value of its own. A phone restored from a
-- backup has that of another one, but no session to call this with until it signs in and gets its own.
create function public.remove_phone_v2(sign_in text) returns void
language sql security definer set search_path = '' as $$
    delete from public.phones where player = auth.uid() and phones.sign_in = remove_phone_v2.sign_in;
$$;

-- What the versions before 1.1.0 still call.

-- Each of the `rows` with only those `keys`.
create function public.only_keys(rows jsonb, keys text[]) returns jsonb
language sql immutable set search_path = '' as $$
    select coalesce(jsonb_agg((select jsonb_object_agg(key, value) from jsonb_each(r.value) where key = any (keys)) order by r.ordinality), '[]')
    from jsonb_array_elements(rows) with ordinality as r;
$$;

-- They can answer no Trade, so they see only the accepted ones, without the requests to undo them. The rest count as removed,
-- also the ones that they record, until they are accepted. `sync_collection`, for even older versions, uses this one.
create function public.sync_account(new_changes jsonb, since bigint, joining boolean, new_decks jsonb, new_trades jsonb)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    answer constant jsonb := public.sync_account_v2(new_changes, since, joining, new_decks, new_trades);
begin
    return jsonb_build_object(
        'refused', answer -> 'refused', 'name', answer -> 'name', 'version', answer -> 'version', 'owned', answer -> 'owned',
        'decks', answer -> 'decks', 'rejected', answer -> 'rejected',
        'trades', (
            select public.only_keys(
                coalesce(jsonb_agg(
                    case when value ->> 'undo' in ('ByPlayer', 'ByFriend') then value else value || '{"undo": null}' end
                ), '[]'),
                '{id,friend,friendName,isMine,state,undo,date,copies}'
            )
            from jsonb_array_elements(answer -> 'trades') where value ->> 'state' = 'Accepted'
        ),
        'removed', (
            select answer -> 'removed' || coalesce(jsonb_agg(value -> 'id'), '[]')
            from jsonb_array_elements(answer -> 'trades') where value ->> 'state' <> 'Accepted'
        )
    );
end
$$;

create function public.get_friends() returns jsonb
language sql security definer set search_path = '' as $$
    select jsonb_build_object(
        'code', answer -> 'code',
        'friends', public.only_keys(answer -> 'friends', '{player,name}'),
        'received', public.only_keys(answer -> 'received', '{player,name}'),
        'sent', public.only_keys(answer -> 'sent', '{player,name}')
    ) from public.get_friends_v2() as answer;
$$;

create function public.get_friend_collections(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.only_keys(public.get_friend_collections_v2(versions), '{player,name,version,owned}');
$$;

create function public.find_code_owner(typed_code text) returns jsonb
language sql security definer set search_path = '' as $$
    select answer from public.find_code_owner_v2(typed_code) as answer
    where answer ->> 'type' in ('self', 'friend', 'sent', 'received', 'none');
$$;

create function public.replace_code() returns jsonb
language sql security definer set search_path = '' as $$
    select public.replace_code_v2();
    select public.get_friends();
$$;

create function public.register_phone(fid text, sign_in text) returns void
language sql security definer set search_path = '' as $$
    select public.register_phone_v2(fid, sign_in);
$$;

create function public.remove_phone(sign_in text) returns void
language sql security definer set search_path = '' as $$
    select public.remove_phone_v2(sign_in);
$$;

create function public.delete_account() returns void
language sql security definer set search_path = '' as $$
    select public.delete_account_v2();
$$;

create function public.get_prices(cards text[]) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.get_prices_v2(cards);
$$;

revoke execute on function
    public.refuses_to_join, public.record_trade, public.count_changes, public.store_decks, public.owned_since, public.decks_since,
    public.trades_since, public.removed_since, public.end_waiting_trades, public.only_keys,
    public.sync_account_v2, public.answer_trade_v2, public.remove_trade_v2, public.request_undo_v2, public.withdraw_undo_v2,
    public.answer_undo_v2, public.request_friend_v2, public.accept_request_v2, public.decline_request_v2, public.cancel_request_v2,
    public.replace_code_v2, public.end_friendship_v2, public.register_phone_v2, public.remove_phone_v2,
    public.sync_account, public.get_friends, public.get_friend_collections, public.find_code_owner, public.replace_code,
    public.register_phone, public.remove_phone, public.delete_account, public.get_prices
from public, anon, authenticated;
grant execute on function
    public.sync_account_v2, public.answer_trade_v2, public.remove_trade_v2, public.request_undo_v2, public.withdraw_undo_v2,
    public.answer_undo_v2, public.request_friend_v2, public.accept_request_v2, public.decline_request_v2, public.cancel_request_v2,
    public.replace_code_v2, public.end_friendship_v2, public.register_phone_v2, public.remove_phone_v2,
    public.sync_account, public.get_friends, public.get_friend_collections, public.find_code_owner, public.replace_code,
    public.register_phone, public.remove_phone, public.delete_account
to authenticated;
grant execute on function public.get_prices to anon, authenticated;
