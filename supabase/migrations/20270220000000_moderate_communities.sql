-- Blocks, Reports and suspensions in Communities, and what the maintainer can do about one.

alter table public.communities
    -- Until whoever runs it chooses another one. Meanwhile the name is empty.
    add column is_name_removed boolean not null default false,
    drop constraint communities_name_check,
    add constraint communities_name_check
        check (name = btrim(name) and char_length(name) <= 40 and is_name_removed = (name = ''));

alter table public.reports
    alter column reported drop not null,
    -- Null too once the Community is gone, because its reporter still has to see the outcome.
    add column community uuid references public.communities on delete set null,
    add check (reported is null or community is null),
    add check (reported is not null or reason in ('OffensiveName', 'Impersonation', 'SomethingElse'));

create unique index on public.reports (reporter, community) where reviewed is null;

-- Stores a Report of the caller about a player or a Community, with the name that it has now. The caller has to be locked, for the
-- limits. Says 'Done', 'AlreadyReported' if one about the same waits for its review, or 'TooMany' after 10 in a day.
create function public.store_report(other uuid, its_community uuid, its_name text, reason text, explanation text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    if exists (
        select from public.reports as r
        where r.reporter = me and (r.reported = other or r.community = its_community) and r.reviewed is null
    ) then
        return 'AlreadyReported';
    end if;
    if (select count(*) from public.reports as r where r.reporter = me and r.created > now() - interval '1 day') >= 10 then
        return 'TooMany';
    end if;
    insert into public.reports (reporter, reported, community, name, reason, explanation)
    values (me, other, its_community, its_name, store_report.reason, btrim(store_report.explanation, E' \t\r\n'));
    return 'Done';
end
$$;

-- As before.
create or replace function public.report_player_v2(other uuid, reason text, explanation text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    its_name text;
begin
    perform public.require_terms();
    -- In the same order as when syncing. Two Reports of the same player also wait for each other, for the limits.
    perform from public.players where id in (auth.uid(), other) order by id for update;
    select coalesce(name, '') into its_name from public.players where id = other;
    if not found then
        -- Deleting the account would have deleted the Report too.
        return 'Done';
    end if;
    return public.store_report(other, null, its_name, reason, explanation);
end
$$;

-- As the one above, about a Community, whether the caller is in it or only has its code. Nobody in it is told.
create function public.report_community_v2(community uuid, reason text, explanation text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    its_name text;
begin
    perform public.require_terms();
    -- Before the player, as everything about a Community does.
    select c.name into its_name from public.communities as c where c.id = report_community_v2.community for update;
    if not found then
        return 'Done';
    end if;
    perform from public.players where id = auth.uid() for update;
    return public.store_report(null, community, its_name, reason, explanation);
end
$$;

-- As before, with its id, to report it.
create or replace function public.find_community_v2(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    found_id uuid;
begin
    perform public.require_terms();
    found_id := public.community_with_code(typed_code);
    return (
        select jsonb_build_object(
            'id', c.id,
            'name', c.name,
            'members', (
                select count(*) from public.community_members as m where m.community = c.id and public.sees_member(c.id, m.player)
            ),
            'isMember', exists (select from public.community_members as m where m.community = c.id and m.player = auth.uid()),
            'hasAsked', exists (select from public.join_requests as r where r.community = c.id and r.player = auth.uid())
        ) from public.communities as c where c.id = found_id
    );
end
$$;

-- As before, and it declines the requests of the blocked player to join a Community that the caller runs. Later ones reach only
-- the others who can answer.
create or replace function public.block_player_v2(other uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    asked uuid[];
begin
    perform public.require_terms();
    -- Before the players, as everything that changes a Community does.
    select array_agg(id) into asked from (
        select c.id from public.communities as c
        where c.id in (select r.community from public.join_requests as r where r.player = block_player_v2.other)
            and public.runs_community(c.id)
        order by c.id for update
    ) as locked;
    perform public.lock_requests(block_player_v2.other);
    -- In the same order as when syncing, so that no Trade is recorded or answered meanwhile.
    perform from public.players where id in (auth.uid(), block_player_v2.other) order by id for update;
    if not public.is_suspended(auth.uid()) then
        -- First, so that nothing below notifies them.
        insert into public.blocks (player, blocked)
        select auth.uid(), id from public.players where id = block_player_v2.other and id <> auth.uid()
        on conflict do nothing;
        delete from public.friend_requests as r
        where (r.sender, r.receiver) in ((auth.uid(), block_player_v2.other), (block_player_v2.other, auth.uid()));
        delete from public.join_requests as r
        where r.player = block_player_v2.other and r.community = any (asked) and public.runs_community(r.community);
        perform public.end_waiting_trades(block_player_v2.other);
    end if;
    return public.get_friends_v2();
end
$$;

-- The next two are as before, but do nothing to a Suspended member, whom nobody sees.
create or replace function public.expel_member_v2(community uuid, other uuid) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = expel_member_v2.community for update;
    if not public.runs_community(community) or public.is_owner_of(community, other) then
        return 'Changed';
    end if;
    if not public.is_suspended(other) then
        perform public.take_out(community, other);
    end if;
    return 'Done';
end
$$;

create or replace function public.set_admin_v2(community uuid, other uuid, is_admin boolean) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = set_admin_v2.community for update;
    if not public.runs_community(community) or public.is_suspended(other) then
        return 'Changed';
    end if;
    update public.community_members as m set role = case when is_admin then 'Admin' else 'Member' end
    where m.community = set_admin_v2.community and m.player = other and m.role <> 'Owner';
    return case when found then 'Done' else 'Changed' end;
end
$$;

-- As before, and it has a name again if it was removed.
create or replace function public.rename_community_v2(community uuid, new_name text) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = rename_community_v2.community for update;
    if not public.runs_community(community) then
        return 'Changed';
    end if;
    update public.communities as c set name = btrim(new_name), is_name_removed = false where c.id = rename_community_v2.community;
    return 'Done';
end
$$;

-- Takes their role from the Suspended members of a Community. The Owner keeps it while everybody else is Suspended too.
create function public.pass_on_role(community uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare
    chosen uuid;
begin
    update public.community_members as m set role = 'Member'
    where m.community = pass_on_role.community and m.role = 'Admin' and public.is_suspended(m.player);
    chosen := public.next_owner(community);
    if chosen is null or public.is_suspended(chosen) then
        return;
    end if;
    update public.community_members as m set role = 'Member'
    where m.community = pass_on_role.community and m.role = 'Owner' and public.is_suspended(m.player);
    if found then
        update public.community_members as m set role = 'Owner' where m.community = pass_on_role.community and m.player = chosen;
    end if;
end
$$;

-- As before, and the player loses their role in each Community, which does not return when it is lifted.
create or replace function public.suspend_player(player uuid, reason text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if coalesce(btrim(reason), '') = '' then
        raise exception 'The player has to know the reason';
    end if;
    -- Before the players, as everything that changes a Community does.
    perform from public.communities as c
    where c.id in (select m.community from public.community_members as m where m.player = suspend_player.player)
    order by c.id for update;
    perform public.resend_trades(suspend_player.player);
    update public.players set suspension = btrim(reason) where id = suspend_player.player;
    perform public.pass_on_role(m.community) from public.community_members as m where m.player = suspend_player.player;
end
$$;

-- As before, and the player becomes the Owner of a Community where everybody else, its Owner too, is still Suspended.
create or replace function public.lift_suspension(player uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform from public.communities as c
    where c.id in (select m.community from public.community_members as m where m.player = lift_suspension.player)
    order by c.id for update;
    perform public.resend_trades(lift_suspension.player);
    update public.players set suspension = null where id = lift_suspension.player;
    perform public.pass_on_role(m.community) from public.community_members as m where m.player = lift_suspension.player;
end
$$;

-- For the maintainer, in the dashboard, like the one below. Whoever runs it can choose another name.
create function public.remove_community_name(community uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    update public.communities as c set name = '', is_name_removed = true where c.id = remove_community_name.community;
    if not found then
        raise exception 'There is no Community %', community;
    end if;
end
$$;

-- Deletes it for all its members. The Reports about it stay.
create function public.close_community(community uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    delete from public.communities as c where c.id = close_community.community;
    if not found then
        raise exception 'There is no Community %', community;
    end if;
end
$$;

revoke execute on function
    public.store_report, public.report_community_v2, public.pass_on_role, public.remove_community_name, public.close_community
from public, anon, authenticated;
grant execute on function public.report_community_v2 to authenticated;
