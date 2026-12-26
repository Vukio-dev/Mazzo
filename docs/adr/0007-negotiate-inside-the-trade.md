# Negotiate inside the Trade

A player can propose a Trade before it happens, and the two of them change it in turns until it suits both. It is the same Trade from the first proposal to the history: whoever has the turn accepts it once the Copies have been handed over in person, and only then do both Collections change. This extends [ADR 0006](0006-trades-need-acceptance.md), where a Trade was only ever recorded afterwards, and keeps its rule that nobody changes another player's Collection without permission: sending a version is the permission of one, and accepting it is that of the other.

## Considered Options

- **A separate request that ends in a Trade**: a Trade would still mean only what has already happened, but the players would agree on the same Copies twice, once in the request and once in the Trade.
- **Change the Collections as soon as both agree**: one step less, but they would be wrong until the players meet, and for good if they never do.

## Consequences

- Mazzo cannot know whether the Copies changed hands. It only warns, before accepting a proposed Trade, to do so once they have.
- Whoever has the turn can say that the terms suit them without accepting. Otherwise the other one could not tell a yes from silence until they meet.
- Only the player with the turn can accept, decline or change the Trade, and always the version that they have seen. The other one can only cancel it. All of it needs a connection, except recording a Trade that already happened.
- A Trade keeps whether it was proposed or recorded, because only a proposed one refuses Kept Printings of the other player and warns before accepting.
