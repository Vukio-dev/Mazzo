-- A player can report another one to the maintainer, who reads the Reports in the dashboard and closes them there. Nothing
-- changes between the two, and the reported player is not told.
create table public.reports (
    id bigint generated always as identity primary key,
    -- Null once they delete their account.
    reporter uuid references public.players on delete set null,
    reported uuid not null references public.players on delete cascade check (reported <> reporter),
    -- The one that the reported player had at that moment.
    name text not null,
    reason text not null check (reason in ('OffensiveName', 'Impersonation', 'Harassment', 'Cheating', 'SomethingElse')),
    explanation text not null default '' check (char_length(explanation) <= 500),
    created timestamptz not null default now(),
    -- Both null until the maintainer closes it.
    reviewed timestamptz,
    took_action boolean,
    is_outcome_seen boolean not null default false,
    check (reason <> 'SomethingElse' or explanation <> ''),
    check ((reviewed is null) = (took_action is null))
);

create unique index on public.reports (reporter, reported) where reviewed is null;

alter table public.reports enable row level security;
revoke all on public.reports from anon, authenticated;

-- Reports any player, also one that the caller may not see, because refusing would tell them that they are Blocked. Says 'Done',
-- 'AlreadyReported' if one about the same player waits for its review, or 'TooMany' after 10 in a day.
create function public.report_player_v2(other uuid, reason text, explanation text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    its_name text;
begin
    perform public.require_terms();
    -- In the same order as when syncing. Two Reports of the same player also wait for each other, for the limits.
    perform from public.players where id in (me, other) order by id for update;
    select coalesce(name, '') into its_name from public.players where id = other;
    if not found then
        -- Deleting the account would have deleted the Report too.
        return 'Done';
    end if;
    if exists (select from public.reports where reporter = me and reported = other and reviewed is null) then
        return 'AlreadyReported';
    end if;
    if (select count(*) from public.reports where reporter = me and created > now() - interval '1 day') >= 10 then
        return 'TooMany';
    end if;
    insert into public.reports (reporter, reported, name, reason, explanation)
    values (me, other, its_name, report_player_v2.reason, btrim(report_player_v2.explanation, E' \t\r\n'));
    return 'Done';
end
$$;

-- What the maintainer decided on the caller's Reports, without those that the caller has seen, and never about whom.
create function public.get_report_outcomes_v2() returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select coalesce(jsonb_agg(jsonb_build_object('id', id, 'tookAction', took_action) order by id), '[]')
    from public.reports where reporter = auth.uid() and reviewed is not null and not is_outcome_seen;
$$;

-- The caller has seen those outcomes, so no phone of theirs shows them again.
create function public.see_report_outcomes_v2(ids bigint[]) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    update public.reports set is_outcome_seen = true where id = any (ids) and reporter = auth.uid() and reviewed is not null;
$$;

-- For the maintainer, in the dashboard: closes a Report, and its reporter sees whether it led to anything.
create function public.close_report(report bigint, took_action boolean) returns void
language plpgsql security definer set search_path = '' as $$
begin
    update public.reports set reviewed = now(), took_action = close_report.took_action where id = report and reviewed is null;
    if not found then
        raise exception 'No Report % waits for a review', report;
    end if;
end
$$;

-- Sends `body` to every phone of `receiver`. It must never stop what the caller is doing, so without the two secrets in the
-- Vault it does nothing, and it fails in silence. `pg_net` waits for the commit and never retries.
create function public.send_push(receiver uuid, body jsonb) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform net.http_post(
        url := address.decrypted_secret,
        headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', secret.decrypted_secret),
        body := send_push.body || jsonb_build_object('phones', phones.found),
        -- The function asks Google for a key and then sends each push, which can take longer than the 2 seconds by default.
        timeout_milliseconds := 20000
    )
    from vault.decrypted_secrets as address, vault.decrypted_secrets as secret, (
        select jsonb_agg(jsonb_build_object('fid', fid, 'signIn', sign_in)) as found
        from public.phones where player = send_push.receiver
    ) as phones
    where address.name = 'push_url' and secret.name = 'push_secret' and phones.found is not null;
exception when others then
    raise warning 'No push: %', sqlerrm;
end
$$;

-- As before.
create or replace function public.notify_player(receiver uuid, kind text, extra jsonb default '{}') returns void
language plpgsql security definer set search_path = '' as $$
begin
    if public.can_see(receiver) then
        perform public.send_push(receiver, jsonb_build_object(
            'kind', notify_player.kind,
            'name', (select coalesce(name, '') from public.players where id = auth.uid())
        ) || extra);
    end if;
end
$$;

-- To the account that the secret `maintainer` of the Vault has the id of, whatever there is between them and the caller.
create function public.notify_report() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    -- As text, so that a wrong id notifies nobody instead of failing.
    perform public.send_push(id, '{"kind": "Report"}') from public.players
    where id::text = (select decrypted_secret from vault.decrypted_secrets where name = 'maintainer');
    return null;
exception when others then
    raise warning 'No push: %', sqlerrm;
    return null;
end
$$;

-- Restoring a backup has no player signed in, so it notifies nobody.
create trigger notify_report after insert on public.reports
    for each row when (auth.uid() is not null) execute function public.notify_report();

revoke execute on function public.report_player_v2, public.get_report_outcomes_v2, public.see_report_outcomes_v2, public.close_report,
    public.send_push, public.notify_report from public, anon, authenticated;
grant execute on function public.report_player_v2, public.get_report_outcomes_v2, public.see_report_outcomes_v2 to authenticated;
