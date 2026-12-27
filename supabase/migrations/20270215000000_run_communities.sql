-- Running a Community. All of these lock its row first, so that whoever has just lost a role cannot use it.
-- Each answers Done, also if it was so already, or Changed if the caller may not do it, or no longer.

-- As before, and the Admins go first.
create or replace function public.next_owner(community uuid) returns uuid
language sql stable security definer set search_path = '' as $$
    select m.player from public.community_members as m
    where m.community = next_owner.community and m.role <> 'Owner'
    order by m.role = 'Admin' desc, m.position limit 1;
$$;

create function public.is_owner_of(community uuid, who uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select from public.community_members as m
        where m.community = is_owner_of.community and m.player = is_owner_of.who and m.role = 'Owner'
    );
$$;

create function public.expel_member_v2(community uuid, other uuid) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = expel_member_v2.community for update;
    if not public.runs_community(community) or public.is_owner_of(community, other) then
        return 'Changed';
    end if;
    perform public.take_out(community, other);
    return 'Done';
end
$$;

create function public.set_admin_v2(community uuid, other uuid, is_admin boolean) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = set_admin_v2.community for update;
    if not public.runs_community(community) then
        return 'Changed';
    end if;
    update public.community_members as m set role = case when is_admin then 'Admin' else 'Member' end
    where m.community = set_admin_v2.community and m.player = other and m.role <> 'Owner';
    return case when found then 'Done' else 'Changed' end;
end
$$;

create function public.rename_community_v2(community uuid, new_name text) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = rename_community_v2.community for update;
    if not public.runs_community(community) then
        return 'Changed';
    end if;
    update public.communities as c set name = btrim(new_name) where c.id = rename_community_v2.community;
    return 'Done';
end
$$;

-- The old one stops working.
create function public.replace_community_code_v2(community uuid) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = replace_community_code_v2.community for update;
    if not public.runs_community(community) then
        return 'Changed';
    end if;
    update public.communities as c set code = public.new_community_code() where c.id = replace_community_code_v2.community;
    return 'Done';
end
$$;

create function public.delete_community_v2(community uuid) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform from public.communities as c where c.id = delete_community_v2.community for update;
    if not public.is_owner_of(community, auth.uid()) then
        return 'Changed';
    end if;
    delete from public.communities as c where c.id = delete_community_v2.community;
    return 'Done';
end
$$;

revoke execute on function
    public.is_owner_of, public.expel_member_v2, public.set_admin_v2, public.rename_community_v2,
    public.replace_community_code_v2, public.delete_community_v2
from public, anon, authenticated;
grant execute on function
    public.expel_member_v2, public.set_admin_v2, public.rename_community_v2, public.replace_community_code_v2,
    public.delete_community_v2
to authenticated;
