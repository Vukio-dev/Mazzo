-- What the members of a Community offer each other: their Spares that are not Kept. Only the server works them out, so that nobody
-- receives what they come from.

-- The Playset of each Card that has one. The daily job in .github/workflows/catalogue.yml writes the table.
create table public.copy_limits (
    card text primary key check (char_length(card) between 1 and 40),
    copy_limit integer not null check (copy_limit > 0)
);

alter table public.copy_limits enable row level security;
revoke all on public.copy_limits from anon, authenticated;

-- Leaves only these `limits`, by the number of the Card. Whoever owns a Card with another limit than before gets a new version,
-- because their Spares may have changed too.
create function public.store_copy_limits(limits jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare
    changed text[];
begin
    if limits = '{}' then
        raise exception 'There are no copy limits';
    end if;
    select array_agg(card) into changed
    from (select key as card, value::integer as copy_limit from jsonb_each_text(limits)) as new
    full join public.copy_limits as old using (card)
    where new.copy_limit is distinct from old.copy_limit;
    if changed is null then
        return;
    end if;

    -- In the same order as `sync_account_v2`, so that they wait for each other instead of failing.
    perform from public.players
    where id in (select player from public.owned where split_part(printing, '_', 1) = any (changed))
    order by id for update;
    update public.players set version = version + 1
    where id in (select player from public.owned where split_part(printing, '_', 1) = any (changed));

    delete from public.copy_limits where card = any (changed);
    insert into public.copy_limits (card, copy_limit)
    select key, value::integer from jsonb_each_text(limits) where key = any (changed);
end
$$;

-- What `who` offers: for each Printing that can be asked for, how many Copies of its Card they offer in total and the most that
-- can be of that Printing. A Card offers what exceeds its Playset, counting the Kept Copies, but never one of those.
create function public.spares_of(who uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object(
        'language', language, 'printing', printing, 'offered', offered, 'most', least(offered, quantity)
    )), '[]')
    from (
        select o.language, o.printing, o.quantity, k.printing is not null as is_kept,
            least(
                sum(o.quantity) over its_card - l.copy_limit,
                sum(case when k.printing is null then o.quantity else 0 end) over its_card
            ) as offered
        from public.owned as o
        join public.copy_limits as l on l.card = split_part(o.printing, '_', 1)
        left join public.kept as k
            on k.player = o.player and k.language = o.language and k.printing = o.printing and k.is_kept
        where o.player = who and o.quantity > 0
        window its_card as (partition by l.card)
    ) as copies
    where offered > 0 and not is_kept;
$$;

-- What each of the other members of the Communities of the caller offers, or null if nothing of theirs changed after the version
-- in `versions`, by id. A Friend is not there, because the phone has their Collection. Whoever runs a Community sees members that
-- blocked them or that they blocked, but not what they offer.
create function public.get_spares_v2(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select coalesce(jsonb_agg(jsonb_build_object(
        'player', p.id,
        'version', p.version,
        'spares', case when p.version > coalesce((versions ->> p.id::text)::bigint, -1) then public.spares_of(p.id) end
    )), '[]')
    from public.players as p
    where p.id <> auth.uid()
        and p.id in (
            select theirs.player
            from public.community_members as mine join public.community_members as theirs using (community)
            where mine.player = auth.uid()
        )
        and public.can_see(p.id) and not public.is_friend(p.id);
$$;

revoke execute on function public.store_copy_limits, public.spares_of, public.get_spares_v2 from public, anon, authenticated;
grant execute on function public.store_copy_limits to service_role;
grant execute on function public.get_spares_v2 to authenticated;
