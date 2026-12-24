-- The phones that get notifications, and the request that leaves for each event. The function in `supabase/functions/push`
-- passes it on to Firebase.

-- The hosted project may lack them.
create extension if not exists pg_net with schema extensions;
create extension if not exists supabase_vault with schema vault;

-- One row for each phone where someone is signed in and Android allows Mazzo's notifications.
create table public.phones (
    -- Firebase's id of the installation.
    fid text primary key check (char_length(fid) between 1 and 200),
    player uuid not null references public.players on delete cascade,
    -- A random value from the phone, which every push brings back, so that it discards those of an account that left it.
    sign_in text not null check (char_length(sign_in) between 1 and 200)
);

create index on public.phones (player);

alter table public.phones enable row level security;
revoke all on public.phones from anon, authenticated;
-- For the Edge Function, which removes those that Firebase no longer knows.
grant select, delete on public.phones to service_role;

-- If another player was signed in on that phone, it is now the caller's.
create function public.register_phone(fid text, sign_in text) returns void
language sql security definer set search_path = '' as $$
    insert into public.players (id) values (auth.uid()) on conflict do nothing;
    insert into public.phones (fid, player, sign_in) values (register_phone.fid, auth.uid(), register_phone.sign_in)
    on conflict (fid) do update set player = excluded.player, sign_in = excluded.sign_in;
$$;

-- Sends to every phone of `receiver` that the caller did something. It must never stop what the caller is doing, so without
-- the two secrets in the Vault it does nothing, and it fails in silence. `pg_net` waits for the commit and never retries.
create function public.notify_player(receiver uuid, kind text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform net.http_post(
        url := address.decrypted_secret,
        headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', secret.decrypted_secret),
        body := jsonb_build_object(
            'kind', notify_player.kind,
            'name', (select coalesce(name, '') from public.players where id = auth.uid()),
            'phones', phones.found
        ),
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

-- Accepting a request is asking back.
create function public.notify_request() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform public.notify_player(new.receiver, case
        when exists (select from public.friend_requests where sender = new.receiver and receiver = new.sender) then 'RequestAccepted'
        else 'RequestReceived'
    end);
    return null;
end
$$;

-- Restoring a backup has no player signed in, so it notifies nobody.
create trigger notify_request after insert on public.friend_requests
    for each row when (auth.uid() is not null) execute function public.notify_request();

-- As before, but it waits for a request from the other player that is on its way, or else neither would count as accepted.
create or replace function public.request_friend(typed_code text) returns jsonb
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
    perform public.lock_requests(other);
    insert into public.friend_requests (sender, receiver) values (auth.uid(), other) on conflict do nothing;
    return public.get_friends();
end
$$;

revoke execute on function public.register_phone, public.notify_player, public.notify_request from public, anon, authenticated;
grant execute on function public.register_phone to authenticated;
