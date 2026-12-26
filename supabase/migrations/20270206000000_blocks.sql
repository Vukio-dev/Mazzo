-- A player can block another one. Neither sees, finds or sends anything to the other until whoever did it takes it back, and
-- the blocked player is not told.
create table public.blocks (
    player uuid references public.players on delete cascade,
    blocked uuid references public.players on delete cascade check (blocked <> player),
    primary key (player, blocked)
);

create index on public.blocks (blocked);

alter table public.blocks enable row level security;
revoke all on public.blocks from anon, authenticated;

-- Whether the caller and the `other` player may see each other. Everything that shows, finds or sends something to another
-- player asks this one.
create function public.can_see(other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select not exists (
        select from public.blocks where (player, blocked) in ((auth.uid(), other), (other, auth.uid()))
    );
$$;

-- As before, except for those who may not see each other.
create or replace function public.is_friend(other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select from public.friend_requests where sender = auth.uid() and receiver = other)
        and exists (select from public.friend_requests where sender = other and receiver = auth.uid())
        and public.can_see(other);
$$;

-- As before, without those that the caller may not see, and with those that they blocked.
create or replace function public.get_friends_v2() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    perform public.require_terms();
    insert into public.players (id) values (me) on conflict do nothing;
    return (
        -- Materialized, so that it asks `can_see` only about these and not about every player.
        with others as materialized (
            select p.id, p.name, sent.sender is not null as is_sent, received.sender is not null as is_received
            from public.players as p
            left join public.friend_requests as sent on sent.sender = me and sent.receiver = p.id
            left join public.friend_requests as received on received.sender = p.id and received.receiver = me
            where sent.sender is not null or received.sender is not null
        ), rows as (
            select is_sent, is_received, lower(name) as position, id,
                jsonb_build_object('player', id, 'name', coalesce(name, '')) as player
            from others where public.can_see(id)
        )
        select jsonb_build_object(
            'code', (select code from public.players where id = me),
            'friends', coalesce(jsonb_agg(player order by position, id) filter (where is_sent and is_received), '[]'),
            'received', coalesce(jsonb_agg(player order by position, id) filter (where not is_sent), '[]'),
            'sent', coalesce(jsonb_agg(player order by position, id) filter (where not is_received), '[]'),
            'blocked', (
                select coalesce(
                    jsonb_agg(jsonb_build_object('player', p.id, 'name', coalesce(p.name, '')) order by lower(p.name), p.id), '[]'
                )
                from public.blocks as b join public.players as p on p.id = b.blocked where b.player = me
            )
        ) from rows
    );
end
$$;

-- As before, without those that the caller may not see.
create or replace function public.get_friend_collections_v2(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select coalesce(jsonb_agg(jsonb_build_object(
        'player', p.id,
        'name', coalesce(p.name, ''),
        'version', p.version,
        'owned', public.owned_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'kept', public.kept_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'hasAcceptedTerms', coalesce(p.terms_version >= public.required_terms(), false)
    )), '[]')
    from public.friend_requests as sent
    join public.friend_requests as received on received.sender = sent.receiver and received.receiver = sent.sender
    join public.players as p on p.id = sent.receiver
    where sent.sender = auth.uid() and public.can_see(sent.receiver);
$$;

-- As before, but the code of someone that the caller may not see is one that nobody has, also for the count of failed tries.
create or replace function public.player_with_code(typed_code text) returns public.players
language plpgsql security definer set search_path = '' as $$
declare
    found_player public.players;
begin
    select * into found_player from public.players
    where code = public.written_code(typed_code) and name is not null and id <> auth.uid() and public.can_see(id);
    perform public.limit_tries(found_player.id is not null);
    return found_player;
end
$$;

-- The same, except that it tells the caller who it is if they blocked them. `find_code_owner` leaves that out.
create or replace function public.find_code_owner_v2(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    answer jsonb;
begin
    perform public.require_terms();
    with owner as (
        select p.id, p.name, jsonb_build_object('player', p.id, 'name', p.name) as player,
            exists (select from public.friend_requests where sender = auth.uid() and receiver = p.id) as is_sent,
            exists (select from public.friend_requests where sender = p.id and receiver = auth.uid()) as is_received,
            exists (select from public.blocks where blocks.player = auth.uid() and blocked = p.id) as is_blocked
        from public.players as p
        where p.code = public.written_code(typed_code) and (p.name is not null or p.id = auth.uid())
    )
    select case
        when id = auth.uid() then jsonb_build_object('type', 'self')
        when is_blocked then jsonb_build_object('type', 'blocked', 'player', player)
        when not public.can_see(id) then null
        when is_sent and is_received then jsonb_build_object('type', 'friend', 'player', player)
        when is_sent then jsonb_build_object('type', 'sent', 'player', player)
        when is_received then jsonb_build_object('type', 'received', 'player', player)
        else jsonb_build_object('type', 'none', 'name', name)
    end into answer from owner;
    perform public.limit_tries(answer is not null);
    return answer;
end
$$;

-- As before, and it asks again after waiting, in case the other player blocked the caller meanwhile.
create or replace function public.request_friend_v2(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    other uuid;
begin
    perform public.require_terms();
    other := (public.player_with_code(typed_code)).id;
    if other is null then
        return null;
    end if;
    if not exists (select from public.players where id = auth.uid() and name is not null) then
        raise exception 'A player needs a name to ask another one';
    end if;
    perform public.lock_requests(other);
    if not public.can_see(other) then
        return null;
    end if;
    insert into public.friend_requests (sender, receiver) values (auth.uid(), other) on conflict do nothing;
    return public.get_friends_v2();
end
$$;

-- As before, and nothing to those who may not see the caller.
create or replace function public.notify_player(receiver uuid, kind text, extra jsonb default '{}') returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not public.can_see(receiver) then
        return;
    end if;
    perform net.http_post(
        url := address.decrypted_secret,
        headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', secret.decrypted_secret),
        body := jsonb_build_object(
            'kind', notify_player.kind,
            'name', (select coalesce(name, '') from public.players where id = auth.uid()),
            'phones', phones.found
        ) || extra,
        -- The function asks Google for a key and then sends each push, which can take longer than the 2 seconds by default.
        timeout_milliseconds := 20000
    )
    from vault.decrypted_secrets as address, vault.decrypted_secrets as secret, (
        select jsonb_agg(jsonb_build_object('fid', fid, 'signIn', sign_in)) as found
        from public.phones where player = notify_player.receiver
    ) as phones
    where address.name = 'push_url' and secret.name = 'push_secret' and phones.found is not null;
exception when others then
    raise warning 'No push: %', sqlerrm;
end
$$;

-- Blocks any player, a Friend or not. It also ends the friendship, or removes the requests between them, and what waited for an
-- answer. Repeating it is not an error.
create function public.block_player_v2(other uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.lock_requests(block_player_v2.other);
    -- In the same order as when syncing, so that no Trade is recorded or answered meanwhile.
    select from public.players where id in (auth.uid(), block_player_v2.other) order by id for update;
    -- First, so that nothing below notifies them.
    insert into public.blocks (player, blocked)
    select auth.uid(), id from public.players where id = block_player_v2.other and id <> auth.uid()
    on conflict do nothing;
    delete from public.friend_requests as r
    where (r.sender, r.receiver) in ((auth.uid(), block_player_v2.other), (block_player_v2.other, auth.uid()));
    select public.end_waiting_trades(block_player_v2.other);
    select public.get_friends_v2();
$$;

-- Lets them see each other again, unless the other one blocked the caller too. What blocking removed does not come back.
create function public.unblock_player_v2(other uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.require_terms();
    delete from public.blocks where player = auth.uid() and blocked = unblock_player_v2.other;
    select public.get_friends_v2();
$$;

revoke execute on function public.can_see, public.block_player_v2, public.unblock_player_v2 from public, anon, authenticated;
grant execute on function public.block_player_v2, public.unblock_player_v2 to authenticated;
