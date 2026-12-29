-- Communities: private groups that players join by asking with a code, once whoever runs them accepts.

-- Eight characters like those of the Friend code. Of the last eight bytes, only two bits are fixed, which `% 32` leaves out.
create function public.new_community_code() returns text
language plpgsql security definer set search_path = '' as $$
declare
    random_bytes bytea;
    made text;
begin
    loop
        random_bytes := uuid_send(gen_random_uuid());
        select 'MC-' || string_agg(substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', get_byte(random_bytes, i) % 32 + 1, 1), '')
        into made from generate_series(8, 15) as i;
        exit when not exists (select from public.communities as c where c.code = made);
    end loop;
    return made;
end
$$;

create table public.communities (
    id uuid primary key default gen_random_uuid(),
    name text not null check (name = btrim(name) and char_length(name) between 1 and 40),
    code text not null unique default public.new_community_code()
);

create table public.community_members (
    community uuid references public.communities on delete cascade,
    player uuid references public.players on delete cascade,
    role text not null default 'Member' check (role in ('Owner', 'Admin', 'Member')),
    -- The order in which they joined.
    position bigint generated always as identity,
    primary key (community, player)
);

create index on public.community_members (player);
create unique index on public.community_members (community) where role = 'Owner';

create table public.join_requests (
    community uuid references public.communities on delete cascade,
    player uuid references public.players on delete cascade,
    -- The order in which they asked.
    position bigint generated always as identity,
    primary key (community, player)
);

create index on public.join_requests (player);

alter table public.communities enable row level security;
alter table public.community_members enable row level security;
alter table public.join_requests enable row level security;
revoke all on public.communities, public.community_members, public.join_requests from anon, authenticated;

-- Everything that changes a Community locks its row first and then those of players, so that no two wait for each other.

-- The Community with a code, or null. Locks it, and counts the failed try. The code can be at the end of a longer text.
create function public.community_with_code(typed_code text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    found_id uuid;
begin
    select id into found_id from public.communities
    where code = 'MC-' || right(translate(upper(regexp_replace(typed_code, '[^a-zA-Z0-9]', '', 'g')), 'OIL', '011'), 8)
    for update;
    perform public.limit_tries(found_id is not null);
    return found_id;
end
$$;

-- Whether the caller can answer the requests of that Community.
create function public.runs_community(community uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select from public.community_members as m
        where m.community = runs_community.community and m.player = auth.uid() and m.role <> 'Member'
    );
$$;

-- Whether the caller, in or out of that Community, sees that member in it. Whoever runs it sees them all.
create function public.sees_member(community uuid, other uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select public.can_see(sees_member.other) or public.runs_community(sees_member.community);
$$;

-- Whether the caller can be in one more, counting the requests. Locks their row, so that several at once cannot pass the limit.
create function public.has_room_for_community() returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    perform from public.players where id = me and name is not null for update;
    if not found then
        raise exception 'A player needs a name to be in a Community';
    end if;
    return (select count(*) from public.community_members where player = me)
        + (select count(*) from public.join_requests where player = me) < 10;
end
$$;

-- Who becomes the Owner when the one that there is leaves the role.
create function public.next_owner(community uuid) returns uuid
language sql stable security definer set search_path = '' as $$
    select m.player from public.community_members as m
    where m.community = next_owner.community and m.role <> 'Owner'
    order by m.position limit 1;
$$;

-- Takes a member out of a Community, however it happens. It gives the role of Owner to the next one, and deletes the Community
-- when there is none.
create function public.take_out(community uuid, who uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare
    old_role text;
begin
    perform from public.communities as c where c.id = take_out.community for update;
    delete from public.community_members as m
    where m.community = take_out.community and m.player = take_out.who
    returning m.role into old_role;
    if old_role = 'Owner' then
        update public.community_members as m set role = 'Owner'
        where m.community = take_out.community and m.player = public.next_owner(take_out.community);
    end if;
    delete from public.communities as c
    where c.id = take_out.community
        and not exists (select from public.community_members as m where m.community = take_out.community and m.role = 'Owner');
end
$$;

-- The Communities of the caller with their members, in the order in which they joined, and those that the caller asked to join.
-- The requests come only to those who can answer them. Of another player there is never more than the id, the name and the role.
create function public.get_communities_v2() returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select jsonb_build_object(
        'communities', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', c.id,
                'name', c.name,
                'code', c.code,
                'members', (
                    select jsonb_agg(
                        jsonb_build_object('player', p.id, 'name', coalesce(p.name, ''), 'role', m.role) order by m.position
                    )
                    from public.community_members as m join public.players as p on p.id = m.player
                    where m.community = c.id and public.sees_member(c.id, m.player)
                ),
                'requests', (
                    select coalesce(jsonb_agg(
                        jsonb_build_object('player', p.id, 'name', coalesce(p.name, '')) order by r.position
                    ), '[]')
                    from public.join_requests as r join public.players as p on p.id = r.player
                    where r.community = c.id and public.runs_community(c.id) and public.can_see(r.player)
                )
            ) order by lower(c.name), c.id), '[]')
            from public.community_members as mine join public.communities as c on c.id = mine.community
            where mine.player = auth.uid()
        ),
        'asked', (
            select coalesce(jsonb_agg(jsonb_build_object('id', c.id, 'name', c.name) order by lower(c.name), c.id), '[]')
            from public.join_requests as r join public.communities as c on c.id = r.community
            where r.player = auth.uid()
        )
    );
$$;

-- What a player sees before joining, or null if no Community has the code.
create function public.find_community_v2(typed_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    found_id uuid;
begin
    perform public.require_terms();
    found_id := public.community_with_code(typed_code);
    return (
        select jsonb_build_object(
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

-- Done, or TooMany if the caller has as many as they can. The app chooses the id, so that trying again after the answer was
-- lost creates no other one: it gives the Community the name of the last try.
create function public.create_community_v2(new_id uuid, new_name text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    has_room boolean;
begin
    perform public.require_terms();
    -- Before the player, as everything that changes a Community does.
    perform from public.communities as c where c.id = new_id for update;
    -- It also locks the player, so that two tries wait for each other.
    has_room := public.has_room_for_community();
    -- Before the limit, which the first try may have reached.
    if exists (
        select from public.community_members as m where m.community = new_id and m.player = auth.uid() and m.role = 'Owner'
    ) then
        -- The maintainer may have removed the first name meanwhile.
        update public.communities as c set name = btrim(new_name), is_name_removed = false where c.id = new_id;
        return 'Done';
    end if;
    if not has_room then
        return 'TooMany';
    end if;
    insert into public.communities (id, name) values (new_id, btrim(new_name));
    insert into public.community_members (community, player, role) values (new_id, auth.uid(), 'Owner');
    return 'Done';
end
$$;

-- As the one above, and null if no Community has the code. Asking twice, or being in already, is not an error.
create function public.ask_to_join_v2(typed_code text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    found_id uuid;
begin
    perform public.require_terms();
    found_id := public.community_with_code(typed_code);
    if found_id is null then
        return null;
    end if;
    -- First, because it also locks the player.
    if not public.has_room_for_community()
        and not exists (select from public.join_requests as r where r.community = found_id and r.player = auth.uid())
        and not exists (select from public.community_members as m where m.community = found_id and m.player = auth.uid())
    then
        return 'TooMany';
    end if;
    insert into public.join_requests (community, player)
    select found_id, auth.uid()
    where not exists (select from public.community_members as m where m.community = found_id and m.player = auth.uid())
    on conflict do nothing;
    return 'Done';
end
$$;

create function public.cancel_join_request_v2(community uuid) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    -- As with everything else that changes it.
    select from public.communities as c where c.id = cancel_join_request_v2.community for update;
    delete from public.join_requests as r where r.community = cancel_join_request_v2.community and r.player = auth.uid();
$$;

-- Done, also if it had this answer already; Full if nobody else fits; or Changed if the caller has no such request to answer.
create function public.answer_join_request_v2(community uuid, other uuid, accepting boolean) returns text
language plpgsql security definer set search_path = '' as $$
#variable_conflict use_column
declare
    chosen constant uuid := answer_join_request_v2.community;
begin
    perform public.require_terms();
    -- So that several acceptances at once cannot pass the limit.
    perform from public.communities where id = chosen for update;
    if not public.runs_community(chosen) or not public.can_see(other) then
        return 'Changed';
    end if;
    if exists (select from public.community_members where community = chosen and player = other) then
        return case when accepting then 'Done' else 'Changed' end;
    end if;
    if not exists (select from public.join_requests where community = chosen and player = other) then
        return case when accepting then 'Changed' else 'Done' end;
    end if;
    if accepting and (select count(*) from public.community_members where community = chosen) >= 50 then
        return 'Full';
    end if;
    delete from public.join_requests where community = chosen and player = other;
    if accepting then
        insert into public.community_members (community, player) values (chosen, other);
    end if;
    return 'Done';
end
$$;

-- Leaving one where the caller is not is not an error.
create function public.leave_community_v2(community uuid) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.take_out(leave_community_v2.community, auth.uid());
$$;

-- As before, and it leaves every Community first.
create or replace function public.delete_account_v2() returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    -- Before the players, as everything that changes a Community does, and those that they asked to join too.
    perform from public.communities
    where id in (
        select community from public.community_members where player = me
        union select community from public.join_requests where player = me
    )
    order by id for update;

    -- In the same order as `sync_account_v2`, so that two Friends wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend))
    order by id for update;

    perform public.take_out(community, me) from public.community_members where player = me;

    update public.players
    set version = version + 1
    where id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend));
    delete from public.trade_copies where trade in (select id from public.trades where me in (recorder, friend));
    -- Without who undid it, or deleting that player would delete the row too.
    update public.trades as t
    set state = 'Removed', undone_by = null, undo_asked_by = null, undo_declined = false, previous_copies = null,
        recorder_name = case when recorder = me then '' else recorder_name end,
        friend_name = case when friend = me then '' else friend_name end,
        recorder_version = coalesce((select version from public.players where id = t.recorder), recorder_version),
        friend_version = coalesce((select version from public.players where id = t.friend), friend_version)
    where me in (recorder, friend);
    -- Nobody is left to learn of these.
    delete from public.trades where (recorder = me and friend is null) or (friend = me and recorder is null);

    -- Everything else goes with it.
    delete from auth.users where id = me;
end
$$;

revoke execute on function
    public.new_community_code, public.community_with_code, public.runs_community, public.sees_member,
    public.has_room_for_community, public.next_owner, public.take_out, public.get_communities_v2, public.find_community_v2,
    public.create_community_v2, public.ask_to_join_v2, public.cancel_join_request_v2, public.answer_join_request_v2,
    public.leave_community_v2
from public, anon, authenticated;
grant execute on function
    public.get_communities_v2, public.find_community_v2, public.create_community_v2, public.ask_to_join_v2,
    public.cancel_join_request_v2, public.answer_join_request_v2, public.leave_community_v2
to authenticated;
