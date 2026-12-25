-- A player can delete their account. Their Trades stay as removed for the other Friend, so that every phone of theirs learns
-- it, but without the name of the player or the Copies.
alter table public.trades
    alter column recorder drop not null,
    alter column friend drop not null,
    drop constraint trades_recorder_fkey,
    drop constraint trades_friend_fkey,
    add constraint trades_recorder_fkey foreign key (recorder) references public.players on delete set null,
    add constraint trades_friend_fkey foreign key (friend) references public.players on delete set null;

-- Deletes the caller's account with everything in it. Repeating it is not an error, because the first answer may have got lost.
create function public.delete_account() returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    -- In the same order as `sync_account`, so that two Friends wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend))
    order by id for update;

    update public.players
    set version = version + 1
    where id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend));
    delete from public.trade_copies where trade in (select id from public.trades where me in (recorder, friend));
    -- Without who undid it, or deleting that player would delete the row too.
    update public.trades as t
    set state = 'Removed', undone_by = null, undo_asked_by = null, undo_declined = false,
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

revoke execute on function public.delete_account from public, anon;
grant execute on function public.delete_account to authenticated;
