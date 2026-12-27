-- Each player can delete an undone Trade from their own history. The other one keeps it until they delete it too.

-- Which of the two players deleted it. Not their ids, which would outlive a deleted account.
alter table public.trades
    add column recorder_deleted boolean not null default false,
    add column friend_deleted boolean not null default false;

-- The same as before, but a Trade that `who` deleted counts as removed.
create or replace function public.trades_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', t.id,
        'friend', case when t.recorder = who then t.friend else t.recorder end,
        'friendName', case when t.recorder = who then t.friend_name else t.recorder_name end,
        'isMine', t.recorder = who,
        'state', t.state,
        'undo', case
            when t.undone_by = who then 'ByPlayer'
            when t.undone_by is not null then 'ByFriend'
            when t.undo_asked_by = who then case when t.undo_declined then 'Declined' else 'AskedByPlayer' end
            when t.undo_asked_by is not null and not t.undo_declined then 'AskedByFriend'
        end,
        'date', floor(extract(epoch from t.recorded) * 1000)::bigint,
        'copies', (
            select jsonb_agg(jsonb_build_object(
                'isGiven', c.is_given = (t.recorder = who), 'language', c.language, 'printing', c.printing,
                'quantity', c.quantity, 'removed', c.removed
            ))
            from public.trade_copies as c where c.trade = t.id
        ),
        'isProposed', t.is_proposed,
        'isTurn', public.has_turn(t, who),
        'isAgreed', t.is_agreed,
        'version', t.version,
        'previous', (
            select coalesce(jsonb_agg(value || jsonb_build_object('isGiven', (value ->> 'isGiven')::boolean = (t.recorder = who))), '[]')
            from jsonb_array_elements(t.previous_copies)
        )
    )), '[]')
    from public.trades as t
    where ((t.recorder = who and t.recorder_version > since) or (t.friend = who and t.friend_version > since))
        and t.state <> 'Removed' and not (t.state = 'Declined' and public.has_turn(t, who))
        and not case when t.recorder = who then t.recorder_deleted else t.friend_deleted end;
$$;

create or replace function public.removed_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(t.id), '[]') from public.trades as t
    where ((t.recorder = who and t.recorder_version > since) or (t.friend = who and t.friend_version > since))
        and (t.state = 'Removed' or (t.state = 'Declined' and public.has_turn(t, who))
            or case when t.recorder = who then t.recorder_deleted else t.friend_deleted end);
$$;

-- Deletes an undone Trade from the history of the caller, on all their phones. False if it was not undone. Repeating it is not
-- an error, nor is it if the Trade is gone for both, because the other player deleted their account.
create function public.delete_undone_trade_v2(trade uuid) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    deleted public.trades;
    latest bigint;
begin
    perform public.require_terms();
    -- Before the Trade, in the same order as when syncing. Nothing changes for the other player.
    perform from public.players where id = me for update;
    select * into deleted from public.trades as t where t.id = delete_undone_trade_v2.trade and me in (t.recorder, t.friend);
    if deleted.undone_by is null then
        return coalesce(deleted.state = 'Removed', false);
    end if;
    if (case when deleted.recorder = me then deleted.recorder_deleted else deleted.friend_deleted end) then
        return true;
    end if;
    update public.players set version = version + 1 where id = me returning version into latest;
    if deleted.recorder = me then
        update public.trades as t set recorder_deleted = true, recorder_version = latest where t.id = deleted.id;
    else
        update public.trades as t set friend_deleted = true, friend_version = latest where t.id = deleted.id;
    end if;
    return true;
end
$$;

revoke execute on function public.delete_undone_trade_v2 from public, anon, authenticated;
grant execute on function public.delete_undone_trade_v2 to authenticated;
