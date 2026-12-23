-- The Collections that a player can see: those of their current Friends, and nobody else's.

-- For each of the caller's Friends, their name and the quantities that changed after the version in `versions`, which has
-- the last one that the device downloaded of each Friend, by id. Those that are not there come whole. A single query, so
-- that the version and the quantities are of the same moment.
create function public.get_friend_collections(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object(
        'player', p.id,
        'name', coalesce(p.name, ''),
        'version', p.version,
        'owned', (
            select coalesce(jsonb_agg(jsonb_build_object('language', o.language, 'printing', o.printing, 'quantity', o.quantity)), '[]')
            from public.owned as o
            where o.player = p.id and o.version > coalesce((versions ->> p.id::text)::bigint, 0)
        )
    )), '[]')
    from public.friend_requests as sent
    join public.friend_requests as received on received.sender = sent.receiver and received.receiver = sent.sender
    join public.players as p on p.id = sent.receiver
    where sent.sender = auth.uid();
$$;

revoke execute on function public.get_friend_collections from public, anon;
grant execute on function public.get_friend_collections to authenticated;
