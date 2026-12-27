-- Notifies about the requests to join a Community. Declining, and becoming its Owner or an Admin, notify nobody.

create function public.notify_join_request() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform public.notify_player(m.player, 'JoinRequested', jsonb_build_object('id', c.id, 'community', c.name))
    from public.community_members as m join public.communities as c on c.id = m.community
    where m.community = new.community and m.role <> 'Member';
    return null;
end
$$;

-- Not with `notify_player`, which would say who accepted.
create function public.notify_join_accepted() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform public.send_push(new.player, jsonb_build_object('kind', 'JoinAccepted', 'id', c.id, 'community', c.name))
    from public.communities as c where c.id = new.community and public.can_see(new.player);
    return null;
end
$$;

-- Restoring a backup has no player signed in, so it notifies nobody.
create trigger notify_requested after insert on public.join_requests
    for each row when (auth.uid() is not null) execute function public.notify_join_request();
-- Whoever creates a Community is in it without asking.
create trigger notify_accepted after insert on public.community_members
    for each row when (auth.uid() <> new.player) execute function public.notify_join_accepted();

revoke execute on function public.notify_join_request, public.notify_join_accepted from public, anon, authenticated;
