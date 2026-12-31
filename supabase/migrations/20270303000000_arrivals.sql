-- The cards on the way that arrive become Copies, with a single change.
drop function public.store_on_the_way(jsonb, bigint);
-- Counts the changes of the caller that were not counted before, in order. It never fails because of what they say: what it
-- cannot read or is over a limit is skipped, and a quantity stops at 0 and at 10000. An arrival, with `isArrival`, moves as many
-- as `change` to the Copies, as far as they are on the way and fit there, and leaves the rest where it was. `new_copies` are the
-- Copy changes sent with them.
create function public.store_on_the_way(new_changes jsonb, new_version bigint, new_copies jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    new_change record;
    counted bigint;
    printings bigint;
    copy_rows bigint;
    before integer;
    copies_before integer;
    moved integer;
begin
    if jsonb_array_length(new_changes) = 0 then
        return;
    end if;
    select count(*) into counted from public.on_the_way_changes where player = me;
    select count(*) into printings from public.on_the_way where player = me;
    -- Once, because counting them again for each arrival would take too long in a large Collection.
    select count(*) into copy_rows from (
        select language, printing from public.owned where player = me
        union
        select value ->> 'language', value ->> 'printing' from jsonb_array_elements(new_copies)
    ) as rows;
    for new_change in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'change')::integer as copies, coalesce(value ->> 'isArrival' = 'true', false) as is_arrival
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
        if new_change.is_arrival then
            select quantity into copies_before from public.owned
            where player = me and language = new_change.language and printing = new_change.printing;
            moved := greatest(0, least(new_change.copies, coalesce(before, 0), 10000 - coalesce(copies_before, 0)));
            -- A new row of Copies must leave room for those of the Copy changes, or `keep_limits` would fail the whole sync.
            continue when moved = 0 or copies_before is null and copy_rows >= 30000;
            if copies_before is null then
                copy_rows := copy_rows + 1;
            end if;
            update public.on_the_way set quantity = quantity - moved, version = new_version
            where player = me and language = new_change.language and printing = new_change.printing;
            perform public.change_owned(me, new_change.language, new_change.printing, moved, new_version);
            continue;
        end if;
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

revoke execute on function public.store_on_the_way from public, anon, authenticated;

-- As before, and the answer also brings, changed or not, the quantities of each Printing of an arrival: the phone moved them
-- already, maybe more than the server did.
create or replace function public.sync_account_v2(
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
    arrived jsonb;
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
    perform public.store_on_the_way(coalesce(new_on_the_way, '[]'), latest, new_changes);
    perform public.count_changes(new_changes, latest);
    perform public.store_decks(new_decks, latest);
    perform public.store_marks(new_marks, latest);
    -- Only if something was sent: a player at a limit still downloads.
    if latest > player.version then
        perform public.keep_limits(me);
    end if;

    select coalesce(jsonb_agg(jsonb_build_object(
        'language', a.language, 'printing', a.printing,
        'copies', coalesce(o.quantity, 0), 'onTheWay', coalesce(w.quantity, 0)
    )), '[]') into arrived
    from (
        select distinct value ->> 'language' as language, value ->> 'printing' as printing
        from jsonb_array_elements(new_on_the_way)
        where value ->> 'isArrival' = 'true' and value ->> 'language' is not null and value ->> 'printing' is not null
    ) as a
    left join public.owned as o on o.player = me and o.language = a.language and o.printing = a.printing
    left join public.on_the_way as w on w.player = me and w.language = a.language and w.printing = a.printing;

    return jsonb_build_object(
        'refused', false,
        'name', player.name,
        'isNameRemoved', player.is_name_removed,
        'suspension', player.suspension,
        'version', latest,
        'owned', public.owned_since(me, since) || (
            select coalesce(jsonb_agg(jsonb_build_object(
                'language', value -> 'language', 'printing', value -> 'printing', 'quantity', value -> 'copies'
            )), '[]') from jsonb_array_elements(arrived)
        ),
        'onTheWay', public.on_the_way_since(me, since) || (
            select coalesce(jsonb_agg(jsonb_build_object(
                'language', value -> 'language', 'printing', value -> 'printing', 'quantity', value -> 'onTheWay'
            )), '[]') from jsonb_array_elements(arrived)
        ),
        'decks', public.decks_since(me, since),
        'kept', public.kept_since(me, since),
        'trades', public.trades_since(me, since),
        'removed', public.removed_since(me, since),
        'rejected', rejected
    );
end
$$;
