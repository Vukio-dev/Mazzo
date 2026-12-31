-- Names of players and of Communities that could pass for empty, or for another one, are refused with status 422.
-- The functions that write a name check it, and no constraint does: the names stored before stay, and whoever has one can go on.

-- Fails if the name, without the spaces at its ends, has control or invisible characters, or nothing to see. A joiner stays where
-- writing needs it: between emoji, between Arabic letters (the non-joiner) and after a virama. So do the tags of a flag.
create function public.check_name(new_name text) returns void
language plpgsql immutable set search_path = '' as $$
declare
    emoji constant text := '\u2194-\u21AA\u2300-\u23FF\u2600-\u27BF\u2B00-\u2BFF\U0001F000-\U0001FAFF';
    arabic constant text := '\u0620-\u06FF\u0750-\u077F\u08A0-\u08FF';
    name text := btrim(new_name);
begin
    name := regexp_replace(name, '\U0001F3F4[\U000E0030-\U000E0039\U000E0061-\U000E007A]+\U000E007F', U&'\+01F3F4', 'g');
    name := regexp_replace(name, '([' || emoji || '\uFE0F])\u200D(?=[' || emoji || '])', '\1', 'g');
    name := regexp_replace(name, '([' || arabic || '])\u200C(?=[' || arabic || '])', '\1', 'g');
    name := regexp_replace(name, '([\u094D\u09CD\u0A4D\u0ACD\u0B4D\u0BCD\u0C4D\u0CCD\u0D4D\u0DCA])[\u200C\u200D]', '\1', 'g');

    -- Controls, format characters, spaces other than the common and the Japanese one, letters that show nothing, and those
    -- without a meaning of their own.
    if name ~ ('[\u0001-\u001F\u007F-\u00A0\u00AD\u034F\u0600-\u0605\u061C\u06DD\u070F\u0890\u0891\u08E2\u115F\u1160\u1680'
            || '\u17B4\u17B5\u180E\u2000-\u200F\u2028-\u202F\u205F-\u206F\u2800\u3164\uE000-\uF8FF\uFEFF\uFFA0\uFFF0-\uFFFC\uFFFE\uFFFF'
            || '\U00016FE4\U0001D159\U000F0000-\U0010FFFF\U000110BD\U000110CD\U00013430-\U0001343F\U0001BCA0-\U0001BCA3\U0001D173-\U0001D17A'
            || '\U000E0000-\U000E00FF\U000E01F0-\U000E0FFF]')
        or name ~ '^\u3000|\u3000$'
        -- Nothing but spaces and variation selectors. An empty name is for the checks of the tables.
        or name <> '' and name !~ '[^ \u3000\u180B-\u180D\u180F\uFE00-\uFE0F\U000E0100-\U000E01EF]'
    then
        raise exception using errcode = 'PT422', message = 'The name has characters that are not allowed, or nothing to see';
    end if;
end
$$;

revoke execute on function public.check_name from public, anon, authenticated;

-- The three below are as before, and check the name.

create or replace function public.change_name_v2(new_name text) returns void
language sql security definer set search_path = '' as $$
    select public.require_terms();
    select public.check_name(new_name);
    insert into public.players (id, name) values (auth.uid(), btrim(new_name))
    on conflict (id) do update set name = excluded.name, is_name_removed = false;
$$;

create or replace function public.create_community_v2(new_id uuid, new_name text) returns text
language plpgsql security definer set search_path = '' as $$
declare
    has_room boolean;
begin
    perform public.require_terms();
    perform public.check_name(new_name);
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

create or replace function public.rename_community_v2(community uuid, new_name text) returns text
language plpgsql security definer set search_path = '' as $$
begin
    perform public.require_terms();
    perform public.check_name(new_name);
    perform from public.communities as c where c.id = rename_community_v2.community for update;
    if not public.runs_community(community) then
        return 'Changed';
    end if;
    update public.communities as c set name = btrim(new_name), is_name_removed = false where c.id = rename_community_v2.community;
    return 'Done';
end
$$;
