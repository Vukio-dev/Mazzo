-- What `.github/workflows/backup.yml` runs every day against the hosted project. It runs from `main`, so it cannot count on a
-- table whose migration may not be published yet.
do $$
begin
    if to_regclass('public.reports') is not null then
        delete from public.reports where reviewed < now() - interval '1 year';
    end if;
    if to_regclass('public.deleted_suspensions') is not null then
        delete from public.deleted_suspensions where deleted < now() - interval '1 year';
    end if;
    -- A row only matters for 10 minutes, and whoever notifies nobody else never deletes their own.
    if to_regclass('public.notified') is not null then
        delete from public.notified where sent < now() - interval '1 day';
    end if;
end
$$;
