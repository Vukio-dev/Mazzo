-- Lets a Friend know that what they ask for would leave a Deck short, without the Deck, its name or how many Copies it uses.

-- For each Card that `who` owns and uses in a Deck, how many Copies they can give without leaving the Deck that uses the most
-- short. Every Deck counts, and so do the Kept Copies.
-- A client can store a Deck with any content, and it must not stop the sync of the Friends: the path leaves out what is wrong.
create function public.in_decks(who uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('card', card, 'canGive', greatest(had.copies - used.copies, 0)::integer)), '[]')
    from (
        select split_part(printing, '_', 1) as card, sum(quantity) as copies
        from public.owned where player = who and quantity > 0 group by 1
    ) as had
    join (
        select card, max(copies) as copies
        from (
            select in_deck ->> 'card' as card, sum((in_deck ->> 'quantity')::numeric) as copies
            from public.decks,
                jsonb_path_query(content, '$.cards[*] ? (@.quantity.type() == "number" && @.quantity > 0)') as in_deck
            where player = who
            group by id, 1
        ) as by_deck
        group by card
    ) as used using (card);
$$;

-- The same as before, with what each Friend can give of the Cards in their Decks: all of it if anything of theirs changed, or
-- null.
create or replace function public.get_friend_collections_v2(versions jsonb) returns jsonb
language sql stable security definer set search_path = '' as $$
    select public.require_terms();
    select coalesce(jsonb_agg(jsonb_build_object(
        'player', p.id,
        'name', coalesce(p.name, ''),
        'version', p.version,
        'owned', public.owned_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'kept', public.kept_since(p.id, coalesce((versions ->> p.id::text)::bigint, 0)),
        'inDecks', case when p.version > coalesce((versions ->> p.id::text)::bigint, 0) then public.in_decks(p.id) end,
        'hasAcceptedTerms', coalesce(p.terms_version >= public.required_terms(), false)
    )), '[]')
    from public.friend_requests as sent
    join public.friend_requests as received on received.sender = sent.receiver and received.receiver = sent.sender
    join public.players as p on p.id = sent.receiver
    where sent.sender = auth.uid() and public.can_see(sent.receiver);
$$;

revoke execute on function public.in_decks from public, anon, authenticated;
