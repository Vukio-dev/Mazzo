-- The Decks, which only their player can read. They sync with the Collection, in the same call.

create table public.decks (
    player uuid not null references public.players on delete cascade,
    -- The device creates it, so it is the same on all of them.
    id uuid not null,
    -- The whole Deck as the app writes it. Null once deleted: the row stays, so that the other devices learn it and no
    -- later edit brings the Deck back.
    content jsonb check (jsonb_typeof(content) = 'object' and char_length(content::text) <= 100000),
    version bigint not null,
    primary key (player, id)
);

comment on table public.collection_changes is 'The changes already counted, to the Collection and to the Decks';

alter table public.decks enable row level security;
revoke all on public.decks from anon, authenticated;

drop function public.sync_collection(jsonb, bigint, boolean);

-- Counts the caller's new changes, in order, stores their new versions of Decks, and returns the quantities and the Decks
-- that changed after the version `since`. The last version of a Deck to arrive wins, but nothing brings back a deleted one.
-- A device that is not part of the account yet sends all its Copies and Decks with `joining`. If the account already has
-- some of either, it is refused and nothing changes.
-- Apps from before the Decks do not send `new_decks`.
create function public.sync_collection(new_changes jsonb, since bigint, joining boolean, new_decks jsonb default '[]')
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    player_name text;
    latest bigint;
    new_change record;
begin
    insert into public.players (id) values (me) on conflict do nothing;
    -- Locked until the end, so that two devices never take the same version.
    select name, version into player_name, latest from public.players where id = me for update;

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
            'refused', true, 'name', player_name, 'version', 0, 'owned', '[]'::jsonb, 'decks', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks) > 0 then
        latest := latest + 1;
        update public.players set version = latest where id = me;
    end if;

    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies
        from jsonb_array_elements(new_changes) with ordinality
        order by ordinality
    loop
        insert into public.collection_changes (player, id) values (me, new_change.id) on conflict do nothing;
        continue when not found;
        insert into public.owned as o (player, language, printing, quantity, version)
        values (me, new_change.language, new_change.printing, greatest(0, new_change.copies), latest)
        on conflict (player, language, printing)
        do update set quantity = greatest(0, o.quantity + new_change.copies), version = excluded.version;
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
        )
    );
end
$$;

revoke execute on function public.sync_collection from public, anon;
grant execute on function public.sync_collection to authenticated;
