-- Who has a code and how they are related to the caller, so that the app can give the right answer in each case.

-- How a code is stored, from what a player wrote: in any case, with or without its start, with the letters that look like a
-- digit, and at the end of a longer text.
create function public.written_code(typed_code text) returns text
language sql immutable set search_path = '' as $$
    select 'MZ-' || right(translate(upper(regexp_replace(typed_code, '[^a-zA-Z0-9]', '', 'g')), 'OIL', '011'), 5);
$$;

-- The player with a code, except the caller.
create or replace function public.player_with_code(typed_code text) returns public.players
language sql stable security definer set search_path = '' as $$
    select * from public.players
    where code = public.written_code(typed_code) and name is not null and id <> auth.uid();
$$;

-- Null if nobody has the code. The id is only for Friends and requests, whose players get_friends gives in the same form.
-- find_player stays for the apps from before this.
create function public.find_code_owner(typed_code text) returns jsonb
language sql stable security definer set search_path = '' as $$
    with owner as (
        select p.id, p.name, jsonb_build_object('player', p.id, 'name', p.name) as player,
            exists (select from public.friend_requests where sender = auth.uid() and receiver = p.id) as is_sent,
            exists (select from public.friend_requests where sender = p.id and receiver = auth.uid()) as is_received
        from public.players as p
        where p.code = public.written_code(typed_code) and (p.name is not null or p.id = auth.uid())
    )
    select case
        when id = auth.uid() then jsonb_build_object('type', 'self')
        when is_sent and is_received then jsonb_build_object('type', 'friend', 'player', player)
        when is_sent then jsonb_build_object('type', 'sent', 'player', player)
        when is_received then jsonb_build_object('type', 'received', 'player', player)
        else jsonb_build_object('type', 'none', 'name', name)
    end from owner;
$$;

revoke execute on function public.written_code, public.find_code_owner from public, anon, authenticated;
grant execute on function public.find_code_owner to authenticated;
