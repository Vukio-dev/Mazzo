-- A Trade that both Friends record counts once.
-- Counts the caller's new changes, in order, stores their new versions of Decks, applies their new Trades, and returns the
-- quantities, the Decks and the Trades that changed after the version `since`. The last version of a Deck to arrive wins,
-- but nothing brings back a deleted one.
-- A device that is not part of the account yet sends all its Copies and Decks with `joining`. If the account already has
-- some of either, it is refused and nothing changes.
-- What a Trade moves are the changes with its id in `trade`, each of which also makes the opposite change to the Friend.
-- Those `rejected`, which are the ones with someone who is not a Friend, change nothing.
-- Nor do those `held`, which may be the same as an `other` one that the Friend recorded. Only the device of the recorder
-- keeps them, and sends them again each time. They apply once their `toldApart` has every one like that, which is what the
-- recorder said are not the same, or once those are undone. The changes to a Printing that come after one of a held Trade
-- wait with it, because they may depend on it: with fewer Copies here they would stop at 0.
-- shortcut: a later Trade or undo of the same Printing does not wait. Hold it too if that leaves wrong quantities.
-- The changes with `isUndo` ask to undo the Trade in `trade`, all of it with the first one. The server knows what it moved,
-- so their Copies do not matter. An undo is `rejected` too if they are no longer Friends, but not if it was undone before.
-- Apps from before the Decks or the Trades do not send `new_decks` or `new_trades`. Those that cannot ask do not send
-- `toldApart`, and nothing of theirs is held.
create or replace function public.sync_collection(
    new_changes jsonb, since bigint, joining boolean, new_decks jsonb default '[]', new_trades jsonb default '[]'
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    player_name text;
    latest bigint;
    new_change record;
    new_trade record;
    accepted uuid[] := '{}';
    rejected uuid[] := '{}';
    held jsonb := '[]';
    same uuid;
    -- The Printings that the held ones move.
    waiting jsonb := '[]';
    traded_with uuid;
    version_there bigint;
    lost integer;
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
            'trades', '[]'::jsonb, 'rejected', '[]'::jsonb, 'held', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks) > 0 then
        latest := latest + 1;
        update public.players set version = latest where id = me;
    end if;

    for new_trade in
        select (value ->> 'id')::uuid as id, (value ->> 'friend')::uuid as friend,
            least(to_timestamp((value ->> 'date')::bigint / 1000.0), now()) as recorded, value -> 'toldApart' as told_apart
        from jsonb_array_elements(new_trades)
    loop
        -- Applied before, and the answer got lost.
        continue when exists (select from public.trades where id = new_trade.id and recorder = me);
        if exists (select from public.trades where id = new_trade.id)
            or not public.is_friend(new_trade.friend)
            or not exists (select from jsonb_array_elements(new_changes) where (value ->> 'trade')::uuid = new_trade.id)
        then
            rejected := rejected || new_trade.id;
            continue;
        end if;
        -- 3 days, because each one records it at the table or in the next few days. Groups often meet every week, so with 7
        -- it would also ask about what they traded the time before. Between the two Trades, and not until now, because one
        -- recorded offline can arrive much later. The one closest in time is the most likely.
        select t.id into same from public.trades as t
        where t.recorder = new_trade.friend and t.friend = me and t.undone_by is null
            and t.recorded between new_trade.recorded - interval '3 days' and new_trade.recorded + interval '3 days'
            and not new_trade.told_apart ? t.id::text
            and exists (
                select from public.trade_copies as c join jsonb_array_elements(new_changes) as mine
                    on c.language = mine ->> 'language' and c.printing = mine ->> 'printing'
                    -- What the Friend gives, the caller gets.
                    and c.is_given = ((mine ->> 'change')::integer > 0)
                where c.trade = t.id and (mine ->> 'trade')::uuid = new_trade.id
            )
            -- Undone below, in this same call.
            and not exists (
                select from jsonb_array_elements(new_changes)
                where (value ->> 'isUndo')::boolean and (value ->> 'trade')::uuid = t.id
            )
        order by greatest(t.recorded - new_trade.recorded, new_trade.recorded - t.recorded), t.id
        limit 1;
        if found then
            held := held || jsonb_build_object('trade', new_trade.id, 'other', same);
            continue;
        end if;
        update public.players set version = version + 1 where id = new_trade.friend;
        insert into public.trades (id, recorder, friend, recorder_name, friend_name, recorded, recorder_version, friend_version)
        select new_trade.id, me, id, coalesce(player_name, ''), coalesce(name, ''), new_trade.recorded, latest, version
        from public.players where id = new_trade.friend;
        accepted := accepted || new_trade.id;
    end loop;

    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies, (value ->> 'trade')::uuid as trade,
            coalesce((value ->> 'isUndo')::boolean, false) as is_undo
        from jsonb_array_elements(new_changes) with ordinality
        order by ordinality
    loop
        if new_change.is_undo then
            select * into undone from public.trades where id = new_change.trade and me in (recorder, friend);
            -- By any of the two, or by another row of this undo.
            continue when undone.undone_by is not null or new_change.trade = any (rejected);
            traded_with := case when undone.recorder = me then undone.friend else undone.recorder end;
            if undone.id is null or not public.is_friend(traded_with) then
                rejected := rejected || new_change.trade;
                continue;
            end if;
            update public.players set version = version + 1 where id = traded_with returning version into version_there;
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
        if held @> jsonb_build_array(jsonb_build_object('trade', new_change.trade)) then
            waiting := waiting || jsonb_build_array(jsonb_build_array(new_change.language, new_change.printing));
        end if;
        continue when new_change.trade is null
            and waiting @> jsonb_build_array(jsonb_build_array(new_change.language, new_change.printing));
        -- Only those of a Trade accepted just now, so that nothing is ever added to an older one.
        continue when new_change.trade is not null and new_change.trade <> all (accepted);
        insert into public.collection_changes (player, id) values (me, new_change.id) on conflict do nothing;
        continue when not found;
        lost := public.change_owned(me, new_change.language, new_change.printing, new_change.copies, latest);
        continue when new_change.trade is null;
        select friend, friend_version into traded_with, version_there from public.trades where id = new_change.trade;
        lost := lost + public.change_owned(
            traded_with, new_change.language, new_change.printing, -new_change.copies, version_there
        );
        insert into public.trade_copies (trade, is_given, language, printing, quantity, removed)
        values (
            new_change.trade, new_change.copies < 0, new_change.language, new_change.printing, abs(new_change.copies), lost
        );
    end loop;

    -- Such as one whose changes were counted before. The app cannot read a Trade without Copies.
    if exists (
        select from unnest(accepted) as a (id) where not exists (select from public.trade_copies as c where c.trade = a.id)
    ) then
        raise exception 'A Trade moves at least one Copy';
    end if;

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
            where (t.recorder = me and t.recorder_version > since) or (t.friend = me and t.friend_version > since)
        ),
        'rejected', to_jsonb(rejected),
        'held', held
    );
end
$$;
