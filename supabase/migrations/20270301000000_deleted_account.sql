-- A phone learns that its account was deleted on another one, and no record of deleted accounts is kept.

-- As before, and it fails with status 410 if the account of the caller is gone. An account that has not accepted the terms
-- yet has no row in `players`, but it has one in `auth.users`. The versions before 1.2.0 take it as having no connection.
create or replace function public.missing_terms_v2() returns integer
language plpgsql stable security definer set search_path = '' as $$
begin
    if not exists (select from auth.users where id = auth.uid()) then
        raise exception using errcode = 'PT410', message = 'This account was deleted';
    end if;
    return (
        select public.required_terms()
        where not exists (select from public.players where id = auth.uid() and terms_version >= public.required_terms())
    );
end
$$;

-- For a phone whose session expired, so it needs none. It says whether the account exists, and nothing else.
create function public.account_exists(account uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select from auth.users where id = account);
$$;

revoke execute on function public.account_exists from public;
grant execute on function public.account_exists to anon, authenticated;
