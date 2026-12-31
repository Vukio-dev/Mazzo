-- A suspension stays for a year after the account is deleted, and returns if the same person signs in again. All that is kept is
-- a keyed hash of their Google id and the reason. The key is the Vault secret `suspension_key`, which the maintainer creates:
-- without it, nothing is kept. See docs/server.md.

create extension if not exists pgcrypto with schema extensions;

create table public.deleted_suspensions (
    code bytea primary key,
    reason text not null,
    deleted timestamptz not null default now()
);
alter table public.deleted_suspensions enable row level security;
revoke all on public.deleted_suspensions from anon, authenticated;

-- The hash of the Google id of an account, or null without the key or without a Google sign-in.
create function public.suspension_code(who uuid) returns bytea
language sql stable security definer set search_path = '' as $$
    select extensions.hmac(convert_to(i.provider_id, 'utf8'), convert_to(s.decrypted_secret, 'utf8'), 'sha256')
    from auth.identities as i, vault.decrypted_secrets as s
    where i.user_id = who and i.provider = 'google' and s.name = 'suspension_key';
$$;

-- Keeps the suspension of a player whose account is about to be deleted, if they are Suspended. The maintainer calls it too,
-- before deleting one in the dashboard.
create function public.keep_suspension(who uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare
    its_reason constant text := (select suspension from public.players where id = who);
    its_code constant bytea := public.suspension_code(who);
begin
    if its_reason is null then
        return;
    end if;
    -- It does not stop the deletion, which the player has a right to.
    if its_code is null then
        raise warning 'The suspension of % is not kept: there is no suspension_key, or no Google sign-in', who;
        return;
    end if;
    insert into public.deleted_suspensions (code, reason) values (its_code, its_reason)
    on conflict (code) do update set reason = excluded.reason, deleted = now();
end
$$;

-- A new player with a kept suspension gets it back, and the record goes. However the row in `players` is created, and before
-- the player can reach anybody, which takes that row.
create function public.return_suspension() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
    kept_reason text;
begin
    delete from public.deleted_suspensions
    where code = public.suspension_code(new.id) and deleted > now() - interval '1 year'
    returning reason into kept_reason;
    if kept_reason is not null then
        update public.players set suspension = kept_reason where id = new.id;
    end if;
    return null;
end
$$;

create trigger return_suspension after insert on public.players
for each row execute function public.return_suspension();

revoke execute on function public.suspension_code, public.keep_suspension, public.return_suspension
from public, anon, authenticated;

-- As before, and it keeps the suspension of who is Suspended.
create or replace function public.delete_account_v2() returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    -- Before the players, as everything that changes a Community does, and those that they asked to join too.
    perform from public.communities
    where id in (
        select community from public.community_members where player = me
        union select community from public.join_requests where player = me
    )
    order by id for update;

    -- In the same order as `sync_account_v2`, so that two Friends wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend))
    order by id for update;

    perform public.take_out(community, me) from public.community_members where player = me;

    update public.players
    set version = version + 1
    where id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend));
    delete from public.trade_copies where trade in (select id from public.trades where me in (recorder, friend));
    -- Without who undid it, or deleting that player would delete the row too.
    update public.trades as t
    set state = 'Removed', undone_by = null, undo_asked_by = null, undo_declined = false, previous_copies = null,
        recorder_name = case when recorder = me then '' else recorder_name end,
        friend_name = case when friend = me then '' else friend_name end,
        recorder_version = coalesce((select version from public.players where id = t.recorder), recorder_version),
        friend_version = coalesce((select version from public.players where id = t.friend), friend_version)
    where me in (recorder, friend);
    -- Nobody is left to learn of these.
    delete from public.trades where (recorder = me and friend is null) or (friend = me and recorder is null);

    perform public.keep_suspension(me);
    -- Everything else goes with it.
    delete from auth.users where id = me;
end
$$;
