-- The Trades, which change the Collections of two Friends at once. They sync with the Collection, in the same call.

create table public.trades (
    -- The device creates it, so that a retry never applies twice.
    id uuid primary key,
    recorder uuid not null references public.players on delete cascade,
    friend uuid not null references public.players on delete cascade,
    -- As they were then, because the history outlives the friendship and a former Friend learns nothing new.
    recorder_name text not null,
    friend_name text not null,
    recorded timestamptz not null,
    -- The versions of the Collection of each one that brought it.
    recorder_version bigint not null,
    friend_version bigint not null
);

create index on public.trades (recorder);
create index on public.trades (friend);

create table public.trade_copies (
    trade uuid not null references public.trades on delete cascade,
    -- By the recorder.
    is_given boolean not null,
    language text not null,
    printing text not null,
    -- The receiver gets them all. The limit keeps a Friend from filling a Collection until it no longer syncs.
    quantity integer not null check (quantity between 1 and 10000),
    -- How many the giver had to lose, so that undoing the Trade does not add extra Copies.
    removed integer not null check (removed between 0 and quantity),
    primary key (trade, is_given, language, printing)
);

alter table public.trades enable row level security;
alter table public.trade_copies enable row level security;
revoke all on public.trades, public.trade_copies from anon, authenticated;

-- Adds `copies` to a Collection, or takes away as many as there are if negative, and returns how many it took away. The
-- caller has the row of the `owner` locked.
create function public.change_owned(owner uuid, its_language text, its_printing text, copies integer, new_version bigint)
returns integer
language plpgsql security definer set search_path = '' as $$
declare
    before constant integer := coalesce(
        (select quantity from public.owned where player = owner and language = its_language and printing = its_printing), 0
    );
    after constant integer := greatest(0, before + copies);
begin
    insert into public.owned (player, language, printing, quantity, version)
    values (owner, its_language, its_printing, after, new_version)
    on conflict (player, language, printing) do update set quantity = excluded.quantity, version = excluded.version;
    return greatest(0, before - after);
end
$$;

revoke execute on function public.change_owned from public, anon, authenticated;

drop function public.sync_collection(jsonb, bigint, boolean, jsonb);

-- Counts the caller's new changes, in order, stores their new versions of Decks, applies their new Trades, and returns the
-- quantities, the Decks and the Trades that changed after the version `since`. The last version of a Deck to arrive wins,
-- but nothing brings back a deleted one.
-- A device that is not part of the account yet sends all its Copies and Decks with `joining`. If the account already has
-- some of either, it is refused and nothing changes.
-- What a Trade moves are the changes with its id in `trade`, each of which also makes the opposite change to the Friend.
-- Those `rejected`, which are the ones with someone who is not a Friend, change nothing.
-- Apps from before the Decks or the Trades do not send `new_decks` or `new_trades`.
create function public.sync_collection(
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
    traded_with uuid;
    version_there bigint;
    lost integer;
begin
    insert into public.players (id) values (me) on conflict do nothing;
    -- Locked until the end, so that two devices never take the same version. Always in the same order, so that two Friends
    -- who record at once wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select (value ->> 'friend')::uuid from jsonb_array_elements(new_trades))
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
            'trades', '[]'::jsonb, 'rejected', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks) > 0 then
        latest := latest + 1;
        update public.players set version = latest where id = me;
    end if;

    for new_trade in
        select (value ->> 'id')::uuid as id, (value ->> 'friend')::uuid as friend,
            to_timestamp((value ->> 'date')::bigint / 1000.0) as recorded
        from jsonb_array_elements(new_trades)
    loop
        -- Applied before, and the answer got lost.
        continue when exists (select from public.trades where id = new_trade.id and recorder = me);
        if exists (select from public.trades where id = new_trade.id)
            or not exists (select from public.friend_requests where sender = me and receiver = new_trade.friend)
            or not exists (select from public.friend_requests where sender = new_trade.friend and receiver = me)
            or not exists (select from jsonb_array_elements(new_changes) where (value ->> 'trade')::uuid = new_trade.id)
        then
            rejected := rejected || new_trade.id;
            continue;
        end if;
        update public.players set version = version + 1 where id = new_trade.friend;
        insert into public.trades (id, recorder, friend, recorder_name, friend_name, recorded, recorder_version, friend_version)
        select new_trade.id, me, id, coalesce(player_name, ''), coalesce(name, ''), least(new_trade.recorded, now()), latest, version
        from public.players where id = new_trade.friend;
        accepted := accepted || new_trade.id;
    end loop;

    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies, (value ->> 'trade')::uuid as trade
        from jsonb_array_elements(new_changes) with ordinality
        order by ordinality
    loop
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
        'rejected', to_jsonb(rejected)
    );
end
$$;

revoke execute on function public.sync_collection from public, anon;
grant execute on function public.sync_collection to authenticated;
