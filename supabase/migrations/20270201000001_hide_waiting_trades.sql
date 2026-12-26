-- A phone with 1.0.x can no longer answer, cancel or delete a Trade, nor do anything about a request to undo one. This makes it
-- download again those that it already has, and `sync_account` leaves out what it cannot do. They stay as they are for 1.1.0.
-- The server tests run this file again, so it can only do that.
with waiting as (
    select id, recorder, friend from public.trades where state in ('Pending', 'Declined') or undo_asked_by is not null
), raised as (
    update public.players set version = version + 1
    where id in (select unnest(array[recorder, friend]) from waiting)
    returning id, version
)
update public.trades as t
set recorder_version = coalesce((select version from raised where id = t.recorder), recorder_version),
    friend_version = coalesce((select version from raised where id = t.friend), friend_version)
where t.id in (select id from waiting);
