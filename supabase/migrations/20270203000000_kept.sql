-- The Printings that a player keeps: their Copies are not to be given away. The app before 1.1.0 knows nothing of them, so the
-- functions that it calls neither show nor change them.
create table public.kept (
    player uuid not null references public.players on delete cascade,
    language text not null check (char_length(language) between 1 and 10),
    printing text not null check (char_length(printing) between 1 and 40),
    -- The rows of those no longer Kept stay, so that the other devices and the Friends learn it.
    is_kept boolean not null,
    version bigint not null,
    primary key (player, language, printing)
);

alter table public.kept enable row level security;
revoke all on public.kept from anon, authenticated;

-- Stores the marks of the caller that were not stored before, in order. The last one to arrive wins.
create function public.store_marks(new_marks jsonb, new_version bigint) returns void
language plpgsql security definer set search_path = '' as $$
declare
    new_mark record;
begin
    for new_mark in
        select (value ->> 'id')::uuid as id, value ->> 'language' as language, value ->> 'printing' as printing,
            (value ->> 'isKept')::boolean as is_kept
        from jsonb_array_elements(new_marks) with ordinality
        order by ordinality
    loop
        insert into public.collection_changes (player, id) values (auth.uid(), new_mark.id) on conflict do nothing;
        continue when not found;
        insert into public.kept (player, language, printing, is_kept, version)
        values (auth.uid(), new_mark.language, new_mark.printing, new_mark.is_kept, new_version)
        on conflict (player, language, printing) do update set is_kept = excluded.is_kept, version = excluded.version;
    end loop;
end
$$;

-- The marks of `who` that changed after a version.
create function public.kept_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('language', language, 'printing', printing, 'isKept', is_kept)), '[]')
    from public.kept where player = who and version > since;
$$;

-- The same as before, and it also stores the new marks and returns those that changed. They never count to refuse a device.
drop function public.sync_account_v2(jsonb, bigint, boolean, jsonb, jsonb);
create function public.sync_account_v2(
    new_changes jsonb, since bigint, joining boolean, new_decks jsonb, new_trades jsonb, new_marks jsonb default '[]'
)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    player_name text;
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
    select name, version into player_name, latest from public.players where id = me;

    if joining and public.refuses_to_join(me, new_changes, new_decks) then
        return jsonb_build_object(
            'refused', true, 'name', player_name, 'version', 0, 'owned', '[]'::jsonb, 'decks', '[]'::jsonb, 'kept', '[]'::jsonb,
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
        'name', player_name,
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

-- The same as before, with the marks that changed.
create or replace function public.get_friend_collections_v2(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select coalesce(jsonb_agg(jsonb_build_object(
        'player', p.id,
        'name', coalesce(p.name, ''),
        'version', p.version,
        'owned', public.owned_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'kept', public.kept_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0))
    )), '[]')
    from public.friend_requests as sent
    join public.friend_requests as received on received.sender = sent.receiver and received.receiver = sent.sender
    join public.players as p on p.id = sent.receiver
    where sent.sender = auth.uid();
$$;

revoke execute on function public.store_marks, public.kept_since, public.sync_account_v2 from public, anon, authenticated;
grant execute on function public.sync_account_v2 to authenticated;
