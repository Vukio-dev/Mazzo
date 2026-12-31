-- The cards that a player has bought but not received yet, as a quantity of each Printing. Only their owner learns them. The app
-- before 1.2.0 knows nothing of them: it sends none, and ignores them in the answer.
create table public.on_the_way (
    player uuid not null references public.players on delete cascade,
    language text not null check (char_length(language) between 1 and 10),
    printing text not null check (char_length(printing) between 1 and 40),
    -- The rows that reach 0 stay, so that the other devices learn it.
    quantity integer not null check (quantity between 0 and 10000),
    version bigint not null,
    primary key (player, language, printing)
);

-- The changes to them already counted. Apart from `collection_changes`, so that they never take a player over its limit, which
-- would fail every sync from then on.
create table public.on_the_way_changes (
    player uuid not null references public.players on delete cascade,
    id uuid not null,
    primary key (player, id)
);

alter table public.on_the_way enable row level security;
alter table public.on_the_way_changes enable row level security;
revoke all on public.on_the_way, public.on_the_way_changes from anon, authenticated;

-- Counts the changes of the caller that were not counted before, in order. It never fails because of what they say: what it
-- cannot read or is over a limit is skipped, and a quantity stops at 0 and at 10000.
create function public.store_on_the_way(new_changes jsonb, new_version bigint) returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    new_change record;
    counted bigint;
    printings bigint;
    before integer;
begin
    if jsonb_array_length(new_changes) = 0 then
        return;
    end if;
    select count(*) into counted from public.on_the_way_changes where player = me;
    select count(*) into printings from public.on_the_way where player = me;
    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies
        from jsonb_array_elements(new_changes) with ordinality
        where pg_input_is_valid(value ->> 'id', 'uuid') and pg_input_is_valid(value ->> 'change', 'integer')
            and char_length(value ->> 'language') between 1 and 10 and char_length(value ->> 'printing') between 1 and 40
        order by ordinality
    loop
        -- shortcut: 200000 changes in the life of an account, and the rest are lost, because the rows have no date and old ones
        -- cannot be deleted. Add one, and delete the old ones, if a player ever gets near.
        exit when counted >= 200000;
        insert into public.on_the_way_changes (player, id) values (me, new_change.id) on conflict do nothing;
        continue when not found;
        counted := counted + 1;
        select quantity into before from public.on_the_way
        where player = me and language = new_change.language and printing = new_change.printing;
        if before is null then
            continue when printings >= 30000;
            printings := printings + 1;
        end if;
        insert into public.on_the_way (player, language, printing, quantity, version)
        values (
            me, new_change.language, new_change.printing,
            least(10000, greatest(0, coalesce(before, 0)::bigint + new_change.copies)), new_version
        )
        on conflict (player, language, printing) do update set quantity = excluded.quantity, version = excluded.version;
    end loop;
end
$$;

-- What `who` has on the way that changed after a version.
create function public.on_the_way_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('language', language, 'printing', printing, 'quantity', quantity)), '[]')
    from public.on_the_way where player = who and version > since;
$$;

-- As before, and what is on the way counts as data of both. Null `new_on_the_way` comes from an app before 1.2.0, which is not
-- asked about what it cannot see.
drop function public.refuses_to_join(uuid, jsonb, jsonb);
create function public.refuses_to_join(who uuid, new_changes jsonb, new_decks jsonb, new_on_the_way jsonb) returns boolean
language sql stable security definer set search_path = '' as $$
    select (
            jsonb_array_length(new_changes) > 0
            or jsonb_array_length(coalesce(new_on_the_way, '[]')) > 0
            or exists (select from jsonb_array_elements(new_decks) where jsonb_typeof(value -> 'content') = 'object')
        )
        and (
            exists (select from public.owned where player = who and quantity > 0)
            or exists (select from public.decks where player = who and content is not null)
            or new_on_the_way is not null and exists (select from public.on_the_way where player = who and quantity > 0)
        )
        -- With any of them already counted, this is a retry of a device that did join.
        and not exists (
            select from public.collection_changes
            where player = who
                and id in (select (value ->> 'id')::uuid from jsonb_array_elements(new_changes || new_decks))
        )
        and not exists (
            select from public.on_the_way_changes
            where player = who
                and id::text in (select value ->> 'id' from jsonb_array_elements(coalesce(new_on_the_way, '[]')))
        );
$$;

revoke execute on function public.store_on_the_way, public.on_the_way_since, public.refuses_to_join from public, anon, authenticated;

-- As before, and it also counts the changes to what is on the way and returns what changed of it.
drop function public.sync_account_v2(jsonb, bigint, boolean, jsonb, jsonb, jsonb);
create function public.sync_account_v2(
    new_changes jsonb, since bigint, joining boolean, new_decks jsonb, new_trades jsonb, new_marks jsonb default '[]',
    new_on_the_way jsonb default null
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
    perform limits.spend(octet_length(concat(new_changes, new_decks, new_trades, new_marks, new_on_the_way)) / 100);
    insert into public.players (id) values (me) on conflict do nothing;
    -- Locked until the end, so that two devices never take the same version. Always in the same order, so that two Friends
    -- who record at once wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select (value ->> 'friend')::uuid from jsonb_array_elements(new_trades))
    order by id for update;
    select * into player from public.players where id = me;
    latest := player.version;

    if joining and public.refuses_to_join(me, new_changes, new_decks, new_on_the_way) then
        return jsonb_build_object(
            'refused', true, 'name', player.name, 'isNameRemoved', player.is_name_removed, 'suspension', player.suspension,
            'version', 0, 'owned', '[]'::jsonb, 'onTheWay', '[]'::jsonb, 'decks', '[]'::jsonb, 'kept', '[]'::jsonb,
            'trades', '[]'::jsonb, 'removed', '[]'::jsonb, 'rejected', '[]'::jsonb
        );
    end if;

    if jsonb_array_length(new_changes || new_decks || new_trades || new_marks || coalesce(new_on_the_way, '[]')) > 0 then
        latest := latest + 1;
        update public.players set version = latest where id = me;
    end if;

    for new_trade in select value from jsonb_array_elements(new_trades) loop
        if not public.record_trade(new_trade, latest) then
            rejected := rejected || jsonb_build_array(new_trade -> 'id');
        end if;
    end loop;
    -- Before the Copies, so that an arrival, which adds some, comes before a change that takes some of them away.
    perform public.store_on_the_way(coalesce(new_on_the_way, '[]'), latest);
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
        'onTheWay', public.on_the_way_since(me, since),
        'decks', public.decks_since(me, since),
        'kept', public.kept_since(me, since),
        'trades', public.trades_since(me, since),
        'removed', public.removed_since(me, since),
        'rejected', rejected
    );
end
$$;

revoke execute on function public.sync_account_v2 from public, anon, authenticated;
grant execute on function public.sync_account_v2 to authenticated;
