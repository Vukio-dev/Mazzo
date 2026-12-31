-- Limits on the notifications. Only the push is left out: what the player did works as before.

-- When each player last notified another one of each kind of thing. `receiver` has no foreign key on purpose: it would lock
-- the receiver's row out of the usual order, players by id, and could deadlock with a sync.
create table public.notified (
    sender uuid not null references public.players on delete cascade,
    receiver uuid not null,
    kind text not null,
    sent timestamptz not null,
    primary key (sender, receiver, kind)
);

alter table public.notified enable row level security;
revoke all on public.notified from anon, authenticated;

-- As before, and at most once every 10 minutes for the same receiver and kind.
create or replace function public.notify_player(receiver uuid, kind text, extra jsonb default '{}') returns void
language plpgsql security definer set search_path = '' as $$
begin
    if public.can_see(receiver) then
        -- So that the table stays tiny.
        delete from public.notified as n where n.sender = auth.uid() and n.sent <= now() - interval '10 minutes';
        insert into public.notified (sender, receiver, kind, sent)
        values (auth.uid(), notify_player.receiver, notify_player.kind, now())
        on conflict do nothing;
        if found then
            perform public.send_push(receiver, jsonb_build_object(
                'kind', notify_player.kind,
                'name', (select coalesce(name, '') from public.players where id = auth.uid())
            ) || extra);
        end if;
    end if;
end
$$;

-- When the phone last registered, to keep the latest ones.
alter table public.phones add column registered timestamptz not null default now();

-- As before, and the player keeps only their 5 latest phones.
create or replace function public.register_phone_v2(fid text, sign_in text) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    insert into public.players (id) values (auth.uid()) on conflict do nothing;
    insert into public.phones (fid, player, sign_in) values (register_phone_v2.fid, auth.uid(), register_phone_v2.sign_in)
    on conflict (fid) do update set player = excluded.player, sign_in = excluded.sign_in, registered = now();
    delete from public.phones where player = auth.uid() and phones.fid not in (
        select p.fid from public.phones as p where p.player = auth.uid() order by p.registered desc, p.fid limit 5
    );
$$;

-- Those that players already have over the limit.
delete from public.phones where fid in (
    select p.fid from (
        select phones.fid, row_number() over (partition by player order by registered desc, phones.fid) as place from public.phones
    ) as p
    where p.place > 5
);
