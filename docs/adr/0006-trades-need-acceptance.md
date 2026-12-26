# Apply Trades only once the other Friend accepts

Extended by [ADR 0007](0007-negotiate-inside-the-trade.md): a Trade can also be proposed before it happens, and changed until it is accepted.

Either Friend can record a Trade, but it changes neither Collection until the other one accepts it. Then the server changes both at once. Undoing an accepted Trade needs acceptance too. This replaces [ADR 0004](0004-trades-without-confirmation.md): nobody should be able to change another player's Collection without permission, not even a Friend.

## Considered Options

- **Apply at once and let the other Friend undo it** (ADR 0004): both Collections are right without waiting, but a Friend can change yours without asking.
- **Change the recorder's Collection at once and the other on acceptance**: the recorder sees the result sooner, but the two Collections disagree meanwhile, and a decline has to reverse what changed.
- **Undo without acceptance**: simpler, but it also changes the other player's Collection.

## Consequences

- A Trade can wait for as long as the other Friend takes to answer, and both Collections stay out of date meanwhile. A push notification makes that wait shorter.
- Recording works offline. Accepting and declining need a connection, so that nobody accepts a Trade that was already cancelled.
- The server no longer holds a Trade that looks like a duplicate. Mazzo warns whoever is about to accept it instead.
- A Trade is still not refused when the giver lacks the Copies: their quantity stops at 0, and the Trade stores what was actually removed, for undoing it.
- Versions of Mazzo from before this can no longer record or undo Trades, because they would skip the acceptance.
