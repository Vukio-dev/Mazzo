-- Accepting to undo a Trade notifies the one who asked, as it changes their Collection. Also when both ask, which accepts it.
create trigger notify_undone after update on public.trades
    for each row when (auth.uid() is not null and old.undone_by is null and new.undone_by is not null)
    execute function public.notify_trade('UndoAccepted');
