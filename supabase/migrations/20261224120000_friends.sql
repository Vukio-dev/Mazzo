-- The personal codes, the requests and the Friends.

-- Five characters that are hard to confuse: no I, L, O or U.
create function public.new_code() returns text
language plpgsql security definer set search_path = '' as $$
declare
    random_bytes bytea;
    made text;
begin
    loop
        -- Unlike random(), nobody can predict it. Its first bytes are all random.
        random_bytes := uuid_send(gen_random_uuid());
        select 'MZ-' || string_agg(substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', get_byte(random_bytes, i) % 32 + 1, 1), '')
        into made from generate_series(0, 4) as i;
        exit when not exists (select from public.players as p where p.code = made);
    end loop;
    return made;
end
$$;

alter table public.players add column code text unique;
update public.players set code = public.new_code();
alter table public.players alter column code set default public.new_code(), alter column code set not null;

-- Two players are Friends when each one has asked the other, and accepting is asking back. So only the two of them
-- together can become Friends, even if they do it at the same time.
create table public.friend_requests (
    sender uuid not null references public.players on delete cascade,
    receiver uuid not null references public.players on delete cascade,
    primary key (sender, receiver),
    check (sender <> receiver)
);

create index on public.friend_requests (receiver);

alter table public.friend_requests enable row level security;
revoke all on public.friend_requests from anon, authenticated;

-- The caller's code, their Friends and their requests without an answer.
create function public.get_friends() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    insert into public.players (id) values (me) on conflict do nothing;
    return (
        with others as (
            select p.id, p.name, sent.sender is not null as is_sent, received.sender is not null as is_received
            from public.players as p
            left join public.friend_requests as sent on sent.sender = me and sent.receiver = p.id
            left join public.friend_requests as received on received.sender = p.id and received.receiver = me
            where sent.sender is not null or received.sender is not null
        ), rows as (
            select is_sent, is_received, lower(name) as position, id,
                jsonb_build_object('player', id, 'name', coalesce(name, '')) as player
            from others
        )
        select jsonb_build_object(
            'code', (select code from public.players where id = me),
            'friends', coalesce(jsonb_agg(player order by position, id) filter (where is_sent and is_received), '[]'),
            'received', coalesce(jsonb_agg(player order by position, id) filter (where not is_sent), '[]'),
            'sent', coalesce(jsonb_agg(player order by position, id) filter (where not is_received), '[]')
        ) from rows
    );
end
$$;

-- The player with a code, except the caller. It takes the code in any case, with or without its start, with the letters
-- that look like a digit, and at the end of a longer text.
create function public.player_with_code(typed_code text) returns public.players
language sql stable security definer set search_path = '' as $$
    select * from public.players
    where code = 'MZ-' || right(translate(upper(regexp_replace(typed_code, '[^a-zA-Z0-9]', '', 'g')), 'OIL', '011'), 5)
        and name is not null and id <> auth.uid();
$$;

-- Their name, or null if there is nobody.
-- shortcut: a signed-in player could try codes until one works, and would see a name. Limit the tries if Mazzo ever leaves
-- the small group it is for.
create function public.find_player(typed_code text) returns text
language sql stable security definer set search_path = '' as $$
    select name from public.player_with_code(typed_code);
$$;

-- All of these return what get_friends does. This one returns null if there is nobody with that code.
create function public.request_friend(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    other constant uuid := (public.player_with_code(typed_code)).id;
begin
    if other is null then
        return null;
    end if;
    if not exists (select from public.players where id = auth.uid() and name is not null) then
        raise exception 'A player needs a name to ask another one';
    end if;
    insert into public.friend_requests (sender, receiver) values (auth.uid(), other) on conflict do nothing;
    return public.get_friends();
end
$$;

-- Makes the answers to a request between the caller and another player wait for each other. Otherwise accepting it while
-- it is cancelled would leave a request in the other direction, which nobody sent.
create function public.lock_requests(other uuid) returns void
language sql security definer set search_path = '' as $$
    select pg_advisory_xact_lock(hashtextextended(least(auth.uid(), other)::text || greatest(auth.uid(), other)::text, 0));
$$;

create function public.accept_request(sender uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(accept_request.sender);
    insert into public.friend_requests (sender, receiver)
    select r.receiver, r.sender from public.friend_requests as r
    where r.sender = accept_request.sender and r.receiver = auth.uid()
    on conflict do nothing;
    select public.get_friends();
$$;

create function public.decline_request(sender uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(decline_request.sender);
    delete from public.friend_requests as r
    where r.sender = decline_request.sender and r.receiver = auth.uid()
        and not exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends();
$$;

create function public.cancel_request(receiver uuid) returns jsonb
language sql security definer set search_path = '' as $$
    select public.lock_requests(cancel_request.receiver);
    delete from public.friend_requests as r
    where r.sender = auth.uid() and r.receiver = cancel_request.receiver
        and not exists (select from public.friend_requests as b where b.sender = r.receiver and b.receiver = r.sender);
    select public.get_friends();
$$;

create function public.replace_code() returns jsonb
language sql security definer set search_path = '' as $$
    update public.players set code = public.new_code() where id = auth.uid();
    select public.get_friends();
$$;

revoke execute on function public.new_code, public.player_with_code, public.lock_requests, public.get_friends, public.find_player,
    public.request_friend, public.accept_request, public.decline_request, public.cancel_request, public.replace_code
    from public, anon, authenticated;
grant execute on function public.get_friends, public.find_player, public.request_friend, public.accept_request,
    public.decline_request, public.cancel_request, public.replace_code to authenticated;
