-- What the maintainer tells players, and the latest version of the app. The maintainer writes the Notices as rows, from the
-- dashboard, as docs/server.md explains. .github/workflows/announce.yml writes the version. The app only reads both, with
-- the function at the end.

create table public.notices (
    -- The highest one is the newest.
    id bigint generated always as identity primary key,
    es text not null check (es ~ '\S'),
    en text not null check (en ~ '\S'),
    ends timestamptz not null,
    -- The last version that gets it, or null for all.
    highest_version text check (highest_version ~ '^\d{1,4}\.\d{1,4}\.\d{1,4}$'),
    has_update boolean not null default false,
    -- It returns until the player updates, so it has to say which versions are old.
    constraint update_needs_highest_version check (not has_update or highest_version is not null)
);

create table public.latest_version (
    -- So that there is a single row.
    id integer primary key default 0 check (id = 0),
    version text not null check (version ~ '^\d{1,4}\.\d{1,4}\.\d{1,4}$')
);

alter table public.notices enable row level security;
alter table public.latest_version enable row level security;
revoke all on public.notices, public.latest_version from anon, authenticated;
grant select, insert, update on public.latest_version to service_role;

-- The Notices that did not end, the newest first, and the latest version, or null before the first one. It needs no account,
-- and does not ask which version the phone has: the app leaves out the Notices for older ones.
create function public.get_notices() returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_build_object(
        'notices', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', id, 'es', es, 'en', en, 'highestVersion', highest_version, 'hasUpdate', has_update
            ) order by id desc), '[]')
            from public.notices where ends > now()
        ),
        'latestVersion', (select version from public.latest_version)
    );
$$;

revoke execute on function public.get_notices from public;
grant execute on function public.get_notices to anon, authenticated;
