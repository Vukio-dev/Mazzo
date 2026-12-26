-- Limits how many codes a player can try, so that nobody collects names by going through them. The `shortcut:` above
-- `find_player`, which asked for this, no longer applies.

create table public.failed_tries (
    player uuid primary key references public.players on delete cascade,
    tries integer not null default 1,
    -- When the first of them was.
    since timestamptz not null default now()
);

alter table public.failed_tries enable row level security;
revoke all on public.failed_tries from anon, authenticated;

-- Every function that takes a code calls this before it answers, with whether anybody has that code. It counts the caller's
-- failed tries, of any kind of code, and after 20 it refuses all of them until an hour after the first one.
create function public.limit_tries(is_found boolean) returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    -- So that tries at the same time cannot pass the limit.
    perform pg_advisory_xact_lock(hashtextextended('tries of ' || me, 0));
    delete from public.failed_tries where player = me and since <= now() - interval '1 hour';
    if exists (select from public.failed_tries where player = me and tries >= 20) then
        -- PostgREST answers it as HTTP 429, which the versions before 1.1.0 show as having no connection.
        raise exception using errcode = 'PT429', message = 'Too many failed tries of a code';
    end if;
    if not is_found then
        insert into public.players (id) values (me) on conflict do nothing;
        insert into public.failed_tries as f (player) values (me) on conflict (player) do update set tries = f.tries + 1;
    end if;
end
$$;

revoke execute on function public.limit_tries from public, anon, authenticated;

-- The player with a code, except the caller. `find_player` and `request_friend_v2` use it, so this limits both.
create or replace function public.player_with_code(typed_code text) returns public.players
language plpgsql security definer set search_path = '' as $$
declare
    found_player public.players;
begin
    select * into found_player from public.players
    where code = public.written_code(typed_code) and name is not null and id <> auth.uid();
    perform public.limit_tries(found_player.id is not null);
    return found_player;
end
$$;

alter function public.find_player(text) volatile;

-- As before, except for the limit. `find_code_owner` calls it, so this limits both.
create or replace function public.find_code_owner_v2(typed_code text) returns jsonb
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.limit_tries(exists (
        select from public.players where code = public.written_code(typed_code) and (name is not null or id = auth.uid())
    ));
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
