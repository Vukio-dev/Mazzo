# Apply Trades without confirmation

Replaced by [ADR 0006](0006-trades-need-acceptance.md).

Either Friend can record a Trade, and the server applies it to both Collections without asking the other one, who can undo it at any time. A Trade records something that already happened between two players who accepted each other as Friends, so waiting for approval would mostly leave both Collections wrong while one of them does not open the app.

## Considered Options

- **The other Friend confirms first**: nobody could change your Collection without your approval, but a Trade could stay pending for weeks, and the app would need pending and declined states.

## Consequences

- Accepting a Friend also lets them change your Collection through Trades. The server rejects Trades and undos once the friendship has ended.
- Both Friends may record the same Trade, especially offline. The server holds the second one if it looks like a recent Trade recorded by the other Friend, and asks its recorder whether it is the same. A duplicate outside that time window counts twice until someone undoes it.
- A Trade is not rejected when the giver's Collection lacks the Copies: the giver's quantity stops at 0. Each Trade therefore stores what was actually removed, so that undoing it does not add extra Copies.
- Adding confirmation later would mean reworking the sync.
