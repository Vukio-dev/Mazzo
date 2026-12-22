# Mazzo

A mobile app where trading card game players keep their collection, build decks, and see which cards they own, which their friends own, and which they still need to buy.

## Language

### Cards

**Card**:
A game piece identified by its card number, regardless of which printing it is. Decks and playsets count Cards.
_Avoid_: Card design, base card

**Printing**:
A specific physical version of a Card, such as the regular one, an alternate art or a reprint. Several Printings share one card number.
_Avoid_: Variant, version, edition

**Copy**:
One physical card that a player owns, always of a specific Printing.
_Avoid_: Unit, item

**Playset**:
The maximum number of Copies of a Card that a deck may contain, counted across all its Printings.
_Avoid_: Full set, complete set

### Players

**Collection**:
All the Copies one player owns.
_Avoid_: Inventory, library, binder

**Friend**:
Another player linked by a mutually accepted request. Friends can see each other's whole Collection.
_Avoid_: Contact, follower

**Trade**:
An exchange of Copies between two Friends that has already happened in person and is recorded so both Collections reflect it.
_Avoid_: Loan, sale, swap

### Decks

**Deck**:
A list of Cards and quantities built by a player to play with. It does not reserve Copies, so several Decks can count on the same ones.
_Avoid_: List, build

**Missing card**:
A Card for which the player owns fewer Copies than a Deck needs. A Friend may own it; otherwise it has to be bought.
_Avoid_: Needed card, wishlist item
