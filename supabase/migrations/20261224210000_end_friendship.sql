-- Either Friend ends the friendship alone, and becoming Friends again takes a new request. A request without an answer
-- stays: there is nothing to end yet. It returns what get_friends does.
create function public.end_friendship(friend uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(end_friendship.friend);
    delete from public.friend_requests as r
    where (r.sender, r.receiver) in ((auth.uid(), end_friendship.friend), (end_friendship.friend, auth.uid()))
        and exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends();
$$;

revoke execute on function public.end_friendship from public, anon;
grant execute on function public.end_friendship to authenticated;
