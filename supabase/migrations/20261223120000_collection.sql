-- Accounts and the Collection. The app never touches the tables, only the functions at the end.

create table public.players (
    -- Supabase creates it, so it is Mazzo's own and does not depend on how the player signs in.
    id uuid primary key references auth.users on delete cascade,
    -- Null until the player chooses one. Their Google name stays in auth.users, which nobody else can read.
    name text check (name = btrim(name) and char_length(name) between 1 and 40),
    -- Goes up each time the Collection changes, so that a device can ask for what changed since it last did.
    version bigint not null default 0
);

create table public.owned (
    player uuid not null references public.players on delete cascade,
    language text not null check (char_length(language) between 1 and 10),
    printing text not null check (char_length(printing) between 1 and 40),
    -- Rows at 0 stay, so that the other devices learn that the last Copy is gone.
    quantity integer not null check (quantity >= 0),
    version bigint not null,
    primary key (player, language, printing)
);

-- The changes already counted, so that a retry never counts twice.
create table public.collection_changes (
    player uuid not null references public.players on delete cascade,
    id uuid not null,
    primary key (player, id)
);

alter table public.players enable row level security;
alter table public.owned enable row level security;
alter table public.collection_changes enable row level security;
revoke all on public.players, public.owned, public.collection_changes from anon, authenticated;

-- Counts the caller's new changes, in order, and returns their quantities that changed after the version `since`.
-- A device that is not part of the account yet sends all its Copies with `joining`. If the account already has some,
-- it is refused and nothing changes.
create function public.sync_collection(new_changes jsonb, since bigint, joining boolean) returns jsonb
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

    if joining and jsonb_array_length(new_changes) > 0
        and exists (select from public.owned where player = me and quantity > 0)
        -- With any of them already counted, this is a retry of a device that did join.
        and not exists (
            select from public.collection_changes
            where player = me and id in (select (value ->> 'id')::uuid from jsonb_array_elements(new_changes))
        )
    then
        return jsonb_build_object('refused', true, 'name', player_name, 'version', 0, 'owned', '[]'::jsonb);
    end if;

    if jsonb_array_length(new_changes) > 0 then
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

    return jsonb_build_object(
        'refused', false,
        'name', player_name,
        'version', latest,
        'owned', (
            select coalesce(jsonb_agg(jsonb_build_object('language', language, 'printing', printing, 'quantity', quantity)), '[]')
            from public.owned where player = me and version > since
        )
    );
end
$$;

create function public.change_name(new_name text) returns void
language sql security definer set search_path = '' as $$
    insert into public.players (id, name) values (auth.uid(), btrim(new_name))
    on conflict (id) do update set name = excluded.name;
$$;

revoke execute on function public.sync_collection, public.change_name from public, anon;
grant execute on function public.sync_collection, public.change_name to authenticated;
