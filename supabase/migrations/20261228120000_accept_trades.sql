-- A Trade changes both Collections only once the other Friend accepts it. Those recorded before were applied, and so are those
-- of an export from before this, which lacks the column. An undone one stays as accepted, with who undid it. A removed one is
-- gone for both, and its row stays so that every phone learns it and a late retry does not record it again.
alter table public.trades
    add column state text not null default 'Accepted' check (state in ('Pending', 'Accepted', 'Declined', 'Removed'));

-- Null until the Trade is accepted.
alter table public.trade_copies alter column removed drop not null;

-- Counts the caller's new changes, in order, stores their new versions of Decks, records their new Trades, and returns the
-- quantities, the Decks and the Trades that changed after the version `since`. The last version of a Deck to arrive wins,
-- but nothing brings back a deleted one.
-- A device that is not part of the account yet sends all its Copies and Decks with `joining`. If the account already has
-- some of either, it is refused and nothing changes.
-- A new Trade changes no Collection until `answer_trade`. Those `rejected`, which are the ones with someone who is not a
-- Friend, are not recorded. Those `removed` are the ones that the caller does not see any more.
-- The changes with `isUndo` ask to undo the Trade in `trade`, all of it with the first one. The server knows what it moved,
-- so their Copies do not matter. An undo is `rejected` too if they are no longer Friends, but not if it was undone before.
create function public.sync_account(new_changes jsonb, since bigint, joining boolean, new_decks jsonb, new_trades jsonb)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    player_name text;
    latest bigint;
    new_change record;
    new_trade record;
    rejected uuid[] := '{}';
    other uuid;
    version_there bigint;
    undone public.trades;
begin
    insert into public.players (id) values (me) on conflict do nothing;
    -- Locked until the end, so that two devices never take the same version. Always in the same order, so that two Friends
    -- who record at once wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select (value ->> 'friend')::uuid from jsonb_array_elements(new_trades))
        or id in (
            select unnest(array[t.recorder, t.friend]) from public.trades as t
            where me in (t.recorder, t.friend)
                and t.id in (select (value ->> 'trade')::uuid from jsonb_array_elements(new_changes) where (value ->> 'isUndo')::boolean)
        )
    order by id for update;
    select name, version into player_name, latest from public.players where id = me;

    if joining
        and (
            jsonb_array_length(new_changes) > 0
            or exists (select from jsonb_array_elements(new_decks) where jsonb_typeof(value -> 'content') = 'object')
        )
        and (
            exists (select from public.owned where player = me and quantity > 0)
            or exists (select from public.decks where player = me and content is not null)
        )
        -- With any of them already counted, this is a retry of a device that did join.
        and not exists (
            select from public.collection_changes
            where player = me
                and id in (select (value ->> 'id')::uuid from jsonb_array_elements(new_changes || new_decks))
        )
    then
        return jsonb_build_object(
            'refused', true, 'name', player_name, 'version', 0, 'owned', '[]'::jsonb, 'decks', '[]'::jsonb,
            'trades', '[]'::jsonb, 'removed', '[]'::jsonb, 'rejected', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks || new_trades) > 0 then
        latest := latest + 1;
        update public.players set version = latest where id = me;
    end if;

    for new_trade in
        select (value ->> 'id')::uuid as id, (value ->> 'friend')::uuid as friend,
            least(to_timestamp((value ->> 'date')::bigint / 1000.0), now()) as recorded, value -> 'copies' as copies
        from jsonb_array_elements(new_trades)
    loop
        -- Recorded before, and the answer got lost.
        continue when exists (select from public.trades where id = new_trade.id and recorder = me);
        if exists (select from public.trades where id = new_trade.id)
            or not public.is_friend(new_trade.friend)
            -- The app cannot read a Trade without Copies.
            or jsonb_array_length(new_trade.copies) = 0
        then
            rejected := rejected || new_trade.id;
            continue;
        end if;
        update public.players set version = version + 1 where id = new_trade.friend;
        insert into public.trades (id, recorder, friend, recorder_name, friend_name, recorded, recorder_version, friend_version, state)
        select new_trade.id, me, id, coalesce(player_name, ''), coalesce(name, ''), new_trade.recorded, latest, version, 'Pending'
        from public.players where id = new_trade.friend;
        insert into public.trade_copies (trade, is_given, language, printing, quantity)
        select new_trade.id, (value ->> 'isGiven')::boolean, value ->> 'language', value ->> 'printing', (value ->> 'quantity')::integer
        from jsonb_array_elements(new_trade.copies);
    end loop;

    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies, (value ->> 'trade')::uuid as trade,
            coalesce((value ->> 'isUndo')::boolean, false) as is_undo
        from jsonb_array_elements(new_changes) with ordinality
        order by ordinality
    loop
        if new_change.is_undo then
            select * into undone from public.trades
            where id = new_change.trade and me in (recorder, friend) and state = 'Accepted';
            -- By any of the two, or by another row of this undo.
            continue when undone.undone_by is not null or new_change.trade = any (rejected);
            other := case when undone.recorder = me then undone.friend else undone.recorder end;
            if undone.id is null or not public.is_friend(other) then
                rejected := rejected || new_change.trade;
                continue;
            end if;
            update public.players set version = version + 1 where id = other returning version into version_there;
            update public.trades
            set undone_by = me,
                recorder_version = case when recorder = me then latest else version_there end,
                friend_version = case when friend = me then latest else version_there end
            where id = undone.id
            returning * into undone;
            -- The giver gets back what they lost, and the receiver loses all. At once for a Printing that moved in both
            -- directions, so that stopping at 0 in between does not leave an extra Copy.
            perform public.change_owned(
                case when is_recorder then undone.recorder else undone.friend end, language, printing,
                sum(case when is_given = is_recorder then removed else -quantity end)::integer,
                case when is_recorder then undone.recorder_version else undone.friend_version end
            )
            from public.trade_copies cross join (values (true), (false)) as side (is_recorder)
            where trade = undone.id
            group by is_recorder, language, printing;
            continue;
        end if;
        insert into public.collection_changes (player, id) values (me, new_change.id) on conflict do nothing;
        continue when not found;
        perform public.change_owned(me, new_change.language, new_change.printing, new_change.copies, latest);
    end loop;

    for new_change in
        select (value ->> 'id')::uuid as id, (value ->> 'deck')::uuid as deck,
            nullif(value -> 'content', 'null') as content
        from jsonb_array_elements(new_decks) with ordinality
        order by ordinality
    loop
        insert into public.collection_changes (player, id) values (me, new_change.id) on conflict do nothing;
        continue when not found;
        insert into public.decks as d (player, id, content, version)
        values (me, new_change.deck, new_change.content, latest)
        on conflict (player, id)
        do update set content = excluded.content, version = excluded.version where d.content is not null;
    end loop;

    return jsonb_build_object(
        'refused', false,
        'name', player_name,
        'version', latest,
        'owned', (
            select coalesce(jsonb_agg(jsonb_build_object('language', language, 'printing', printing, 'quantity', quantity)), '[]')
            from public.owned where player = me and version > since
        ),
        'decks', (
            select coalesce(jsonb_agg(jsonb_build_object('deck', id, 'content', content)), '[]')
            from public.decks where player = me and version > since
        ),
        'trades', (
            -- As the caller sees them.
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', t.id,
                'friend', case when t.recorder = me then t.friend else t.recorder end,
                'friendName', case when t.recorder = me then t.friend_name else t.recorder_name end,
                'isMine', t.recorder = me,
                'state', t.state,
                'isUndoneByMe', t.undone_by = me,
                'date', floor(extract(epoch from t.recorded) * 1000)::bigint,
                'copies', (
                    select jsonb_agg(jsonb_build_object(
                        'isGiven', c.is_given = (t.recorder = me), 'language', c.language, 'printing', c.printing,
                        'quantity', c.quantity, 'removed', c.removed
                    ))
                    from public.trade_copies as c where c.trade = t.id
                )
            )), '[]')
            from public.trades as t
            where (t.recorder = me and t.recorder_version > since and t.state <> 'Removed')
                or (t.friend = me and t.friend_version > since and t.state not in ('Declined', 'Removed'))
        ),
        'removed', (
            select coalesce(jsonb_agg(id), '[]') from public.trades
            where (recorder = me and recorder_version > since and state = 'Removed')
                or (friend = me and friend_version > since and state in ('Declined', 'Removed'))
        ),
        'rejected', to_jsonb(rejected)
    );
end
$$;

-- Moves a Trade to another state, so that every phone of both players downloads it. The caller has both players locked.
create function public.set_trade_state(trade uuid, new_state text) returns public.trades
language sql security definer set search_path = '' as $$
    update public.players
    set version = version + 1
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = set_trade_state.trade);
    update public.trades as t
    set state = new_state,
        recorder_version = (select version from public.players where id = t.recorder),
        friend_version = (select version from public.players where id = t.friend)
    where t.id = set_trade_state.trade
    returning *;
$$;

revoke execute on function public.set_trade_state from public, anon, authenticated;

-- Accepts a Trade that waits for the caller, which changes both Collections, or declines it. False if it changed meanwhile, so
-- that it does not wait any more. Repeating an answer is not an error, because the first one may not have been confirmed.
create function public.answer_trade(trade uuid, accepting boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    new_state constant text := case when accepting then 'Accepted' else 'Declined' end;
    answered public.trades;
    moved public.trade_copies;
begin
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = answer_trade.trade and t.friend = auth.uid())
    order by id for update;
    select * into answered from public.trades as t where t.id = answer_trade.trade and t.friend = auth.uid();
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
create function public.remove_trade(trade uuid, declined boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    old_state text;
begin
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = remove_trade.trade and t.recorder = auth.uid())
    order by id for update;
    select t.state into old_state from public.trades as t where t.id = remove_trade.trade and t.recorder = auth.uid();
    if old_state = (case when declined then 'Declined' else 'Pending' end) then
        perform public.set_trade_state(remove_trade.trade, 'Removed');
        return true;
    end if;
    return coalesce(old_state = 'Removed', false);
end
$$;

revoke execute on function public.sync_account, public.answer_trade, public.remove_trade from public, anon;
grant execute on function public.sync_account, public.answer_trade, public.remove_trade to authenticated;

-- As before, and it also removes for both the Trades between them that wait for an answer, which nobody could give.
create or replace function public.end_friendship(friend uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(end_friendship.friend);
    -- In the same order as when syncing, so that no Trade is recorded or answered meanwhile.
    select from public.players where id in (auth.uid(), end_friendship.friend) order by id for update;
    delete from public.friend_requests as r
    where (r.sender, r.receiver) in ((auth.uid(), end_friendship.friend), (end_friendship.friend, auth.uid()))
        and exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.set_trade_state(t.id, 'Removed') from public.trades as t
    where t.state = 'Pending'
        and (t.recorder, t.friend) in ((auth.uid(), end_friendship.friend), (end_friendship.friend, auth.uid()));
    select public.get_friends();
$$;

-- For the versions of the app from before a Trade had to be accepted. Their Collection and Decks sync as always, but their new
-- Trades and undos would skip the acceptance, so all are `rejected` except the retries of what was already applied. They would
-- also show any Trade as applied, so they get only those that are.
create or replace function public.sync_collection(
    new_changes jsonb, since bigint, joining boolean, new_decks jsonb default '[]', new_trades jsonb default '[]'
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    rejected jsonb;
    answer jsonb;
begin
    select coalesce(jsonb_agg(id), '[]') into rejected from (
        select value ->> 'id' as id from jsonb_array_elements(new_trades)
        where not exists (
            select from public.trades as t where t.id = (value ->> 'id')::uuid and t.recorder = me and t.state = 'Accepted'
        )
        union
        select value ->> 'trade' from jsonb_array_elements(new_changes)
        where (value ->> 'isUndo')::boolean and not exists (
            select from public.trades as t
            where t.id = (value ->> 'trade')::uuid and me in (t.recorder, t.friend) and t.undone_by is not null
        )
    ) as refused;
    answer := public.sync_account(
        (
            -- In their order. The rest are of a Trade or of an undo.
            select coalesce(jsonb_agg(value order by ordinality), '[]') from jsonb_array_elements(new_changes) with ordinality
            where value ->> 'trade' is null
        ),
        since, joining, new_decks, '[]'
    );
    return answer - 'removed' || jsonb_build_object(
        'trades', (
            select coalesce(jsonb_agg(value - 'state'), '[]') from jsonb_array_elements(answer -> 'trades')
            where value ->> 'state' = 'Accepted'
        ),
        'rejected', case when (answer ->> 'refused')::boolean then '[]' else rejected end,
        'held', '[]'::jsonb
    );
end
$$;
