# Identify a Printing by language plus official id

A One Piece Printing is identified by its language together with the id from Bandai's official card list, such as English `OP01-001_p1`. The id alone is not enough: the same suffix can mean different art in different languages (the manga-art Chopper is `EB01-006_p2` in English and `EB01-006_p1` in French). Collections and Trades refer to Printings by this identity, so changing it later would mean migrating players' data.

## Considered Options

- **Our own stable id**: independent of Bandai's numbering, but every Printing would need a mapping maintained by hand.
- **Merging reprints that look identical**, such as `OP07-023` and `OP07-023_r1`: simpler for the player, but needs our own list of which reprints look alike. They stay separate, and a player who cannot tell records the original.

## Consequences

- If the source renames or drops an id, owned Copies are affected. How to handle that is still open.
- Matching the same art across languages would need separate data.
