-- Whoever has the turn in a proposed Trade can say "Sounds good" before the players meet, which makes it Agreed (ADR 0007).
-- Before that and before accepting any Trade, the app asks what is wrong by now with its Copies.

-- Whether its giver kept that Printing when this version was written.
alter table public.trade_copies add column was_kept boolean not null default false;

-- Here and not in each function that writes a version.
create function public.note_kept() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    new.was_kept := exists (
        select from public.trades as t
        join public.kept as k on k.player = case when new.is_given then t.recorder else t.friend end
        where t.id = new.trade and k.language = new.language and k.printing = new.printing and k.is_kept
    );
    return new;
end
$$;

-- Restoring a backup brings what each one had.
create trigger note_kept before insert on public.trade_copies
    for each row when (auth.uid() is not null) execute function public.note_kept();

-- The Printings in a Trade that waits for the caller whose giver lacks Copies, or keeps them now and did not when the version was
-- written. Null if it is not at the version `seen` or does not wait for the caller any more. Neither stops them from going on.
create function public.check_trade_v2(trade uuid, seen integer) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    checked public.trades;
begin
    perform public.require_terms();
    select * into checked from public.trades as t
    where t.id = check_trade_v2.trade and me in (t.recorder, t.friend) and public.has_turn(t, me) and t.version = seen
        and t.state = 'Pending';
    if checked.id is null or not public.is_friend(case when checked.recorder = me then checked.friend else checked.recorder end) then
        return null;
    end if;
    return (
        select coalesce(jsonb_agg(jsonb_build_object(
            'isGiven', c.is_given = (checked.recorder = me), 'language', c.language, 'printing', c.printing,
            'lacksCopies', c.lacks_copies, 'isKept', c.is_kept
        )), '[]')
        from (
            select c.is_given, c.language, c.printing, coalesce(o.quantity, 0) < c.quantity as lacks_copies,
                coalesce(k.is_kept, false) and not c.was_kept as is_kept
            from public.trade_copies as c
            left join public.owned as o
                on o.player = case when c.is_given then checked.recorder else checked.friend end
                and o.language = c.language and o.printing = c.printing
            left join public.kept as k
                on k.player = case when c.is_given then checked.recorder else checked.friend end
                and k.language = c.language and k.printing = c.printing
            where c.trade = checked.id
        ) as c
        where c.lacks_copies or c.is_kept
    );
end
$$;

-- Makes a proposed Trade Agreed, and the turn stays with the caller. False if it was recorded, is not at the version `seen` or does
-- not wait for the caller any more. Repeating it is not an error, as with an answer.
create function public.agree_trade_v2(trade uuid, seen integer) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    agreed public.trades;
    other uuid;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = agree_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into agreed from public.trades as t
    where t.id = agree_trade_v2.trade and me in (t.recorder, t.friend) and public.has_turn(t, me) and t.version = seen
        and t.state = 'Pending' and t.is_proposed;
    other := case when agreed.recorder = me then agreed.friend else agreed.recorder end;
    if agreed.id is null or not public.is_friend(other) then
        return false;
    end if;
    if not agreed.is_agreed then
        -- Still pending, but new for both.
        perform public.set_trade_state(agreed.id, 'Pending');
        update public.trades as t set is_agreed = true where t.id = agreed.id;
        perform public.notify_player(other, 'TradeAgreed', jsonb_build_object('id', agreed.id));
    end if;
    return true;
end
$$;

-- The same as before, and cancelling an Agreed Trade notifies the other player. Not in a trigger, because ending the friendship or
-- deleting the account removes it too and notifies nobody.
create or replace function public.remove_trade_v2(trade uuid, seen integer, declined boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    old public.trades;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = remove_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into old from public.trades as t
    where t.id = remove_trade_v2.trade and me in (t.recorder, t.friend) and not public.has_turn(t, me) and t.version = seen;
    if old.state = (case when declined then 'Declined' else 'Pending' end) then
        perform public.set_trade_state(old.id, 'Removed');
        if old.is_agreed and not declined then
            perform public.notify_player(
                case when old.recorder = me then old.friend else old.recorder end, 'TradeCancelled', jsonb_build_object('id', old.id)
            );
        end if;
        return true;
    end if;
    return coalesce(old.state = 'Removed', false);
end
$$;

revoke execute on function public.note_kept, public.check_trade_v2, public.agree_trade_v2 from public, anon, authenticated;
grant execute on function public.check_trade_v2, public.agree_trade_v2 to authenticated;
