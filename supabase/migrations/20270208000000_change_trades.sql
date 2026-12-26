-- Whoever has the turn in a pending Trade can change it, which passes the turn (ADR 0007).

-- Puts `new_copies`, as the caller sees them, in the place of those in a Trade where it is their turn, and says how it went:
-- - `Done`, also if it was changed so before, because the first answer may have got lost.
-- - `Changed`: it is not at the version `seen`, or does not wait for the caller any more.
-- - `NotRelated`: they are not Friends.
-- - `AlreadyAsked` and `Unavailable`, only if it is proposed: as in `propose_trade_v2`, for what the caller asks for that the
--   other player had not left in the version before.
create function public.change_trade_v2(trade uuid, seen integer, new_copies jsonb) returns text
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    changed public.trades;
    is_recorder boolean;
    other uuid;
    before jsonb;
    after jsonb;
    is_same boolean;
    asked jsonb;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = change_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into changed from public.trades as t
    where t.id = change_trade_v2.trade and me in (t.recorder, t.friend) and t.state <> 'Removed';
    if changed.id is null then
        return 'Changed';
    end if;
    is_recorder := changed.recorder is not distinct from me;
    other := case when is_recorder then changed.friend else changed.recorder end;

    -- Both as the recorder sees them.
    select jsonb_agg(jsonb_build_object('isGiven', c.is_given, 'language', c.language, 'printing', c.printing, 'quantity', c.quantity))
    into before from public.trade_copies as c where c.trade = changed.id;
    select jsonb_agg(value || jsonb_build_object('isGiven', (value ->> 'isGiven')::boolean = is_recorder))
    into after from jsonb_array_elements(new_copies);
    is_same := before @> after and after @> before;
    if changed.version = seen + 1 and not public.has_turn(changed, me) and is_same then
        return 'Done';
    end if;
    if changed.version is distinct from seen or changed.state <> 'Pending' or not public.has_turn(changed, me) then
        return 'Changed';
    end if;
    if not public.is_friend(other) then
        return 'NotRelated';
    end if;
    -- The app cannot read a Trade without Copies.
    if after is null or is_same then
        raise exception 'It has no Copies, or nothing different';
    end if;

    if changed.is_proposed then
        select jsonb_agg(a.value) into asked from jsonb_array_elements(new_copies) as a
        where not (a.value ->> 'isGiven')::boolean and not exists (
            select from public.trade_copies as c
            where c.trade = changed.id and c.is_given <> is_recorder and c.quantity >= (a.value ->> 'quantity')::integer
                and c.language = a.value ->> 'language' and c.printing = a.value ->> 'printing'
        );
        if exists (
            select from public.trades as t
            join public.trade_copies as c on c.trade = t.id and not c.is_given
            join jsonb_array_elements(asked) as a on c.language = a.value ->> 'language' and c.printing = a.value ->> 'printing'
            where t.recorder = me and t.friend = other and t.is_proposed and t.state = 'Pending' and t.id <> changed.id
        ) then
            return 'AlreadyAsked';
        end if;
        if not public.can_be_asked(other, asked) then
            return 'Unavailable';
        end if;
    end if;

    -- Still pending, but new for both.
    perform public.set_trade_state(changed.id, 'Pending');
    update public.trades as t
    set version = t.version + 1, is_recorder_turn = not is_recorder, is_agreed = false, previous_copies = before
    where t.id = changed.id;
    delete from public.trade_copies as c where c.trade = changed.id;
    insert into public.trade_copies (trade, is_given, language, printing, quantity)
    select changed.id, (value ->> 'isGiven')::boolean, value ->> 'language', value ->> 'printing', (value ->> 'quantity')::integer
    from jsonb_array_elements(after);
    return 'Done';
end
$$;

create trigger notify_changed after update on public.trades
    for each row when (auth.uid() is not null and old.version <> new.version) execute function public.notify_trade('TradeChanged');

revoke execute on function public.change_trade_v2 from public, anon, authenticated;
grant execute on function public.change_trade_v2 to authenticated;
