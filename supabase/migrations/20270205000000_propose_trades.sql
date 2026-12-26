-- A Trade can also be proposed before it happens (ADR 0007). `recorder` is then who proposed it, and `recorded` when, until it
-- is accepted.

-- The Trades from before were all recorded and wait for the Friend, as these defaults say. An export from before lacks the
-- columns too.
alter table public.trades
    add column is_proposed boolean not null default false,
    -- Whose move it is while the Trade is pending: the recorder's or the Friend's. Afterwards, who accepted or declined it.
    add column is_recorder_turn boolean not null default false,
    add column is_agreed boolean not null default false,
    -- Which version of its Copies it has. Every answer names the one that the player saw.
    add column version integer not null default 1,
    -- Those of the version before, to mark what is different: `isGiven` by the recorder, `language`, `printing` and `quantity`.
    add column previous_copies jsonb;

-- Whether it is, or was, the turn of `who`, one of its two players.
create function public.has_turn(trade public.trades, who uuid) returns boolean
language sql immutable set search_path = '' as $$
    select trade.is_recorder_turn = (trade.recorder is not distinct from who);
$$;

-- The same as before, and it can also store a proposed Trade, once `propose_trade_v2` has checked it.
drop function public.record_trade(jsonb, bigint);
create function public.record_trade(new_trade jsonb, new_version bigint, proposed boolean default false) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    its_id constant uuid := new_trade ->> 'id';
    its_friend constant uuid := new_trade ->> 'friend';
begin
    -- Recorded before, and the answer got lost.
    if exists (select from public.trades where id = its_id and recorder = me) then
        return true;
    end if;
    if exists (select from public.trades where id = its_id)
        or not public.is_friend(its_friend)
        -- The app cannot read a Trade without Copies.
        or coalesce(jsonb_array_length(new_trade -> 'copies'), 0) = 0
    then
        return false;
    end if;
    update public.players set version = version + 1 where id = its_friend;
    insert into public.trades (
        id, recorder, friend, recorder_name, friend_name, recorded, recorder_version, friend_version, state, is_proposed
    )
    select its_id, me, f.id, coalesce(r.name, ''), coalesce(f.name, ''),
        least(to_timestamp((new_trade ->> 'date')::bigint / 1000.0), now()), new_version, f.version, 'Pending', proposed
    from public.players as r, public.players as f where r.id = me and f.id = its_friend;
    insert into public.trade_copies (trade, is_given, language, printing, quantity)
    select its_id, (value ->> 'isGiven')::boolean, value ->> 'language', value ->> 'printing', (value ->> 'quantity')::integer
    from jsonb_array_elements(new_trade -> 'copies');
    return true;
end
$$;

-- Whether the `giver`, a Friend of the caller, has all the Copies in `asked` and keeps none of them.
create function public.can_be_asked(giver uuid, asked jsonb) returns boolean
language sql stable security definer set search_path = '' as $$
    select not exists (
        select from jsonb_array_elements(asked) as a
        left join public.owned as o
            on o.player = giver and o.language = a.value ->> 'language' and o.printing = a.value ->> 'printing'
        left join public.kept as k
            on k.player = giver and k.language = a.value ->> 'language' and k.printing = a.value ->> 'printing'
        where coalesce(o.quantity, 0) < (a.value ->> 'quantity')::integer or coalesce(k.is_kept, false)
    );
$$;

-- Proposes a Trade to a Friend, in the form in which a sync records one, and says how it went:
-- - `Done`, also if it was proposed before, because the first answer may have got lost.
-- - `NotRelated`: they are not Friends.
-- - `TooMany`: 5 proposals of the caller to that player are pending.
-- - `AlreadyAsked`: another one of those asks for one of the same Printings.
-- - `Unavailable`: the Friend lacks some of the Copies asked for, or keeps them.
-- What the caller offers is not checked, as the phone may not have sent all their Copies yet.
create function public.propose_trade_v2(new_trade jsonb) returns text
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    other constant uuid := new_trade ->> 'friend';
    asked jsonb;
    latest bigint;
begin
    perform public.require_terms();
    -- In the same order as when syncing, so that neither the limits nor the Copies change meanwhile.
    perform from public.players where id in (me, other) order by id for update;
    if exists (select from public.trades where id = (new_trade ->> 'id')::uuid and recorder = me) then
        return 'Done';
    end if;
    if not public.is_friend(other) then
        return 'NotRelated';
    end if;
    if (
        select count(*) from public.trades where recorder = me and friend = other and is_proposed and state = 'Pending'
    ) >= 5 then
        return 'TooMany';
    end if;
    select jsonb_agg(value) into asked from jsonb_array_elements(new_trade -> 'copies') where not (value ->> 'isGiven')::boolean;
    if exists (
        select from public.trades as t
        join public.trade_copies as c on c.trade = t.id and not c.is_given
        join jsonb_array_elements(asked) as a on c.language = a.value ->> 'language' and c.printing = a.value ->> 'printing'
        where t.recorder = me and t.friend = other and t.is_proposed and t.state = 'Pending'
    ) then
        return 'AlreadyAsked';
    end if;
    if not public.can_be_asked(other, asked) then
        return 'Unavailable';
    end if;
    update public.players set version = version + 1 where id = me returning version into latest;
    if not public.record_trade(new_trade, latest, proposed => true) then
        raise exception 'It has no Copies, or the id of a Trade of someone else';
    end if;
    return 'Done';
end
$$;

-- The same as before, with what a Trade holds now. A declined one is only of the player who did not decline it.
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
        and t.state <> 'Removed' and not (t.state = 'Declined' and public.has_turn(t, who));
$$;

create or replace function public.removed_since(who uuid, since bigint) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(t.id), '[]') from public.trades as t
    where ((t.recorder = who and t.recorder_version > since) or (t.friend = who and t.friend_version > since))
        and (t.state = 'Removed' or (t.state = 'Declined' and public.has_turn(t, who)));
$$;

-- Accepts a Trade where it is the caller's turn, which changes both Collections, or declines it. False if it is not at the
-- version `seen` or does not wait for the caller any more. Repeating an answer is not an error, because the first one may not
-- have been confirmed. A proposed Trade then takes the date of now, when the Copies changed hands.
drop function public.answer_trade_v2(uuid, boolean);
create function public.answer_trade_v2(trade uuid, seen integer, accepting boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    new_state constant text := case when accepting then 'Accepted' else 'Declined' end;
    answered public.trades;
    moved public.trade_copies;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = answer_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select * into answered from public.trades as t
    where t.id = answer_trade_v2.trade and me in (t.recorder, t.friend) and public.has_turn(t, me) and t.version = seen;
    if answered.id is null or answered.state <> 'Pending' then
        return coalesce(answered.state = new_state, false);
    end if;
    if accepting and not public.is_friend(case when answered.recorder = me then answered.friend else answered.recorder end) then
        return false;
    end if;

    answered := public.set_trade_state(answered.id, new_state);
    if not accepting then
        return true;
    end if;
    update public.trades as t set recorded = now() where t.id = answered.id and t.is_proposed;

    -- What the recorder gives goes first, which matters for a Printing that moves in both directions.
    for moved in
        select * from public.trade_copies as c where c.trade = answered.id order by c.is_given desc, c.language, c.printing
    loop
        update public.trade_copies as c
        set removed = public.change_owned(
            case when moved.is_given then answered.recorder else answered.friend end, moved.language, moved.printing, -moved.quantity,
            case when moved.is_given then answered.recorder_version else answered.friend_version end
        )
        where (c.trade, c.is_given, c.language, c.printing) = (moved.trade, moved.is_given, moved.language, moved.printing);
        perform public.change_owned(
            case when moved.is_given then answered.friend else answered.recorder end, moved.language, moved.printing, moved.quantity,
            case when moved.is_given then answered.friend_version else answered.recorder_version end
        );
    end loop;
    return true;
end
$$;

-- Removes for both a Trade where it is not the caller's turn: a pending one, which cancels it, or one that the other player
-- `declined`. False if it is not at the version `seen` or was in another state, because the other player answered meanwhile.
-- Repeating it is not an error, as with an answer.
drop function public.remove_trade_v2(uuid, boolean);
create function public.remove_trade_v2(trade uuid, seen integer, declined boolean) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
    old_state text;
begin
    perform public.require_terms();
    -- In the same order as when syncing.
    perform from public.players
    where id in (select unnest(array[t.recorder, t.friend]) from public.trades as t where t.id = remove_trade_v2.trade and me in (t.recorder, t.friend))
    order by id for update;
    select t.state into old_state from public.trades as t
    where t.id = remove_trade_v2.trade and me in (t.recorder, t.friend) and not public.has_turn(t, me) and t.version = seen;
    if old_state = (case when declined then 'Declined' else 'Pending' end) then
        perform public.set_trade_state(remove_trade_v2.trade, 'Removed');
        return true;
    end if;
    return coalesce(old_state = 'Removed', false);
end
$$;

-- The same as before, with whether each Friend can answer a Trade, which takes a version that shows the terms.
create or replace function public.get_friend_collections_v2(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select coalesce(jsonb_agg(jsonb_build_object(
        'player', p.id,
        'name', coalesce(p.name, ''),
        'version', p.version,
        'owned', public.owned_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'kept', public.kept_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'hasAcceptedTerms', coalesce(p.terms_version >= public.required_terms(), false)
    )), '[]')
    from public.friend_requests as sent
    join public.friend_requests as received on received.sender = sent.receiver and received.receiver = sent.sender
    join public.players as p on p.id = sent.receiver
    where sent.sender = auth.uid();
$$;

-- The same as before, and it also forgets the Copies of the version before.
create or replace function public.delete_account_v2() returns void
language plpgsql security definer set search_path = '' as $$
declare
    me constant uuid := auth.uid();
begin
    -- In the same order as `sync_account_v2`, so that two Friends wait for each other instead of failing.
    perform from public.players
    where id = me or id in (select unnest(array[recorder, friend]) from public.trades where me in (recorder, friend))
    order by id for update;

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

-- The same as before, and the push also carries what is in `extra`, such as the id of the Trade that it is about.
drop function public.notify_player(uuid, text);
create function public.notify_player(receiver uuid, kind text, extra jsonb default '{}') returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform net.http_post(
        url := address.decrypted_secret,
        headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', secret.decrypted_secret),
        body := jsonb_build_object(
            'kind', notify_player.kind,
            'name', (select coalesce(name, '') from public.players where id = auth.uid()),
            'phones', phones.found
        ) || extra,
        -- The function asks Google for a key and then sends each push, which can take longer than the 2 seconds by default.
        timeout_milliseconds := 20000
    )
    from vault.decrypted_secrets as address, vault.decrypted_secrets as secret, (
        select jsonb_agg(jsonb_build_object('fid', fid, 'signIn', sign_in)) as found
        from public.phones where player = notify_player.receiver
    ) as phones
    where address.name = 'push_url' and secret.name = 'push_secret' and phones.found is not null;
exception when others then
    raise warning 'No push: %', sqlerrm;
end
$$;

create or replace function public.notify_trade() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform public.notify_player(
        case when new.recorder = auth.uid() then new.friend else new.recorder end, tg_argv[0], jsonb_build_object('id', new.id)
    );
    return null;
end
$$;

drop trigger notify_recorded on public.trades;
create trigger notify_recorded after insert on public.trades
    for each row when (auth.uid() is not null and not new.is_proposed) execute function public.notify_trade('TradeRecorded');
create trigger notify_proposed after insert on public.trades
    for each row when (auth.uid() is not null and new.is_proposed) execute function public.notify_trade('TradeProposed');
create trigger notify_declined after update on public.trades
    for each row when (auth.uid() is not null and old.state = 'Pending' and new.state = 'Declined')
    execute function public.notify_trade('TradeDeclined');

revoke execute on function
    public.has_turn, public.record_trade, public.can_be_asked, public.propose_trade_v2, public.answer_trade_v2, public.remove_trade_v2,
    public.notify_player
from public, anon, authenticated;
grant execute on function public.propose_trade_v2, public.answer_trade_v2, public.remove_trade_v2 to authenticated;
