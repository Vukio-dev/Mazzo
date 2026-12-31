# Mazzo

A mobile app where trading card game players keep their collection, build decks, and see which cards they own, which their friends own, and which they still need to buy.

## Language

### Cards

**Game**:
A trading card game, such as One Piece. Every Card and every Deck belongs to exactly one Game.
_Avoid_: TCG, franchise

**Card**:
A game piece as its Game's rules identify it, regardless of which Printing it is. In One Piece, that identity is the card number. Decks and Playsets count Cards.
_Avoid_: Card design, base card

**Printing**:
A specific published version of a Card in one language, such as the regular one, an alternate art or a reprint. The same version in another language is another Printing.
_Avoid_: Variant, version, edition

**Set**:
The group a Card belongs to according to its card number, such as OP01 for `OP01-016`. A Card has exactly one Set, even when some of its Printings came out in other products.
_Avoid_: Expansion, pack, Product (what a Printing was sold in)

**Trait**:
A group that a Card says it belongs to, such as Whitebeard Pirates or Navy. A Card can have several, and other Cards refer to them in their effects.
_Avoid_: Type (whether a Card is a Leader, a Character, an Event or a Stage), affiliation, tag

**Product**:
What a Printing was sold in, such as a booster or a starter deck. A booster gives its Cards by luck, and a starter deck always gives the same ones. A Card can come in several.
_Avoid_: Set (what the card number says), expansion, box

**Catalogue**:
Every Card and Printing that Mazzo knows, whoever owns them. A Printing never leaves it, even when the official card list drops it.
_Avoid_: Database, card list, Collection

**Price**:
What one Copy of a Card roughly costs to buy, going by its cheapest English Printing. It belongs to the Card, never to a Printing.
_Avoid_: Value (what a Copy sells for), cost (a One Piece Card's cost is what a player pays to play it)

**Value**:
What one Copy of a Printing roughly sells for, going by its recent sales. A Collection is worth the Value of all its Copies.
_Avoid_: Price (what buying a Card costs)

**Copy**:
One physical card that a player owns, always of a specific Printing. Copies of the same Printing are interchangeable.
_Avoid_: Unit, item

**On the way**:
Said of a quantity of a Printing that a player has bought but not received yet. They are not Copies until they arrive, so they belong to no Collection, and only that player sees them.
_Avoid_: Ordered (one can be bought in person), pending, incoming, Agreed (what a Trade will bring)

**Playset**:
The maximum number of Copies of a Card that a Deck may contain under the Card's own limit, counted across all its Printings. Bans and restrictions do not change it. A Card with no maximum has no Playset.
_Avoid_: Full set, complete set

**Spare**:
A Copy that a player owns beyond a Playset of its Card, counted across all its Printings, also the Kept ones. A Card without a Playset has no Spares.
_Avoid_: Extra (a Format), surplus, duplicate

**Unreleased card**:
A Card known before the official card list has it. Its Copies count as its regular Printing. A Deck can use it, but is not Legal with it.
_Avoid_: Leak, spoiler, preview

### Players

**Collection**:
All the Copies one player owns.
_Avoid_: Inventory, library, binder

**Friend**:
Another player linked by a mutually accepted request. Friends can see each other's whole Collection. Either one can end the friendship alone.
_Avoid_: Contact, follower

**Friend code**:
The short code that identifies a player so that another one can send them a request. The player can replace it, and the old one stops working.
_Avoid_: Personal code, invite code, ID

**Friend link**:
A web link that carries a player's Friend code. Opening it offers to send them a request, and never makes anyone Friends by itself.
_Avoid_: Invitation, invite link

**Avatar**:
The generated face that identifies a player next to their name. It never changes, not even with the name, and nobody chooses theirs.
_Avoid_: Photo, picture (what a Printing has), icon

**Community**:
A private group of players that others join by asking, once its Owner or an Admin accepts them. Its members see each other's Spares that are not Kept, and never the whole Collection unless they are also Friends.
_Avoid_: Group, clan, server

**Community link**:
A web link that carries the code of a Community, which its members share. Opening it offers to ask to join, and never sends a request by itself.
_Avoid_: Invitation, invite link

**Owner**:
The one member of a Community who can delete it and whom nobody can expel. It is whoever created it, until they leave and it passes to another member.
_Avoid_: Creator, leader (a One Piece Card), owner of a Copy (written in lower case)

**Admin**:
A member of a Community who runs it with its Owner: they accept and expel members, and choose the other Admins.
_Avoid_: Moderator, maintainer (who runs Mazzo)

**Kept**:
Said of a Printing whose Copies its owner has marked, all of them together, as not to be given away. Nobody can ask for them, but they still count towards the Playset of their Card.
_Avoid_: Locked, reserved (a Deck reserves nothing), favourite

**Trade**:
An exchange of Copies between two players, in one or both directions, handed over in person. Either one proposes it beforehand or records it afterwards, and each can change it in turn. Both Collections reflect it once the player whose turn it is accepts.
_Avoid_: Loan, sale, swap, Card request, proposal, offer

**Agreed**:
Said of a Trade still to be accepted whose terms suit both players, who have yet to hand the Copies over. It changes no Collection.
_Avoid_: Accepted (the Copies have changed hands), confirmed

**Notice**:
A message that the maintainer writes for players, shown inside Mazzo until it ends or they close it.
_Avoid_: Notification (what the phone shows about Friends, Trades and Communities), announcement, alert

**Blocked**:
Said of a player whom another one has shut out. It ends their friendship if they had one, and neither can see, find or contact the other until whoever did it takes it back. Only the Owner and the Admins of a Community still see a member in its list. The blocked player is not told.
_Avoid_: Banned (a Card's state), expelled (from a Community), Suspended, block (a One Piece Card's block decides its Format)

**Report**:
A player's private message to the maintainer that another one, or a Community, goes against the terms of use. It changes nothing by itself.
_Avoid_: Complaint, flag, suggestion (what players send to improve Mazzo)

**Suspended**:
Said of a player whom the maintainer has cut off from all the others. They keep their own Collection and Decks, and nobody else sees them until it is lifted.
_Avoid_: Banned (a Card's state), Blocked (what one player does to another), deleted

### Decks

**Deck**:
A list of Cards and quantities, arranged in Sections, built by a player to play one Game. It does not reserve Copies, so several Decks can count on the same ones.
_Avoid_: List, build

**Tournament Deck**:
The list of Cards that someone played in a real tournament, as its source published it. It belongs to no player in Mazzo, and saving it makes a Deck.
_Avoid_: Meta deck, generated Deck, suggestion (what players send to the maintainer)

**Section**:
A named part of a Deck defined by its Game. One Piece has two: Leader and Main.
_Avoid_: Zone, board, slot

**Format**:
A named set of rules, defined by a Game, that decides which Cards a Deck may use. Every Deck has one. One Piece has two: Standard and Extra.
_Avoid_: Regulation, mode

**Legal**:
Said of a finished Deck that follows every rule of its Format. A Deck that still lacks cards is unfinished, not illegal.
_Avoid_: Valid, allowed

**Missing card**:
A Card for which the player owns fewer Copies than a Deck needs. It may be on the way already, a Friend may own it, or a member of a Community may offer it as a Spare; otherwise it has to be bought.
_Avoid_: Needed card, wishlist item
