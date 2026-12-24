-- The notifications about Trades: one recorded, accepted, or that a Friend wants to undo. Always for the other one of the two.
create function public.notify_trade() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform public.notify_player(case when new.recorder = auth.uid() then new.friend else new.recorder end, tg_argv[0]);
    return null;
end
$$;

-- Restoring a backup has no player signed in, so it notifies nobody.
create trigger notify_recorded after insert on public.trades
    for each row when (auth.uid() is not null) execute function public.notify_trade('TradeRecorded');

-- Every step of an undo also gives the Trade the state that it already has.
create trigger notify_accepted after update on public.trades
    for each row when (auth.uid() is not null and old.state = 'Pending' and new.state = 'Accepted')
    execute function public.notify_trade('TradeAccepted');

-- Also when it is asked for again after being declined. If both ask, the second one undoes the Trade and leaves no request.
create trigger notify_undo after update on public.trades
    for each row when (
        auth.uid() is not null and new.undo_asked_by is not null and not new.undo_declined
        and (old.undo_asked_by is distinct from new.undo_asked_by or old.undo_declined)
    )
    execute function public.notify_trade('UndoRequested');

revoke execute on function public.notify_trade from public, anon, authenticated;
