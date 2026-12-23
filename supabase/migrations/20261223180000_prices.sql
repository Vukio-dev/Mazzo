-- What each Card costs. The daily job in .github/workflows/prices.yml writes the table, and the app only reads it with
-- the function at the end.

create table public.prices (
    card text primary key check (char_length(card) between 1 and 40),
    -- Of euro.
    cents integer not null check (cents > 0),
    -- When Cardmarket published it. The job deletes those older than 30 days, which the app never gets.
    day date not null
);

alter table public.prices enable row level security;
revoke all on public.prices from anon, authenticated;
grant select, insert, update, delete on public.prices to service_role;

-- The cents that each of the `cards` costs, without those that have no price. It needs no account.
create function public.get_prices(cards text[]) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_object_agg(card, cents), '{}') from public.prices
    where card = any (cards) and day >= current_date - 30;
$$;

revoke execute on function public.get_prices from public;
grant execute on function public.get_prices to anon, authenticated;
