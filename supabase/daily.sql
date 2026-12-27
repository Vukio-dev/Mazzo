-- What `.github/workflows/backup.yml` runs every day against the hosted project. It runs from `main`, so it cannot count on a
-- table whose migration may not be published yet.
do $$
begin
    if to_regclass('public.reports') is not null then
        delete from public.reports where reviewed < now() - interval '1 year';
    end if;
end
$$;
