# OPTCGSim deck format

Research for [OPTCGSim deck format](https://github.com/Vukio-dev/Mazzo/issues/55), done on 2026-12-24. The latest OPTCGSim release then was [1.46a](https://optcgsim.com/patch-notes/1-46a-release-st37-st38/).

## Answer

OPTCGSim moves a deck as plain text through the clipboard. There is one Card per line, written `<quantity>x<card number>` with no spaces, and the Leader comes first as an ordinary `1x` line:

```
1xOP01-001
4xOP01-016
3xOP02-015
```

There are no names, headers, Sections or DON!! lines in any sample found. The player uses two buttons in the Deck Editor: "Copy Deck list to Clipboard" and "Import Deck from Clipboard".

OPTCGSim publishes no specification of this format and is closed source. Nobody ran the program for this research. The format rests on samples and on independent tools that agree with each other. What the importer does with anything else is not known.

## Kinds of source

- **Primary**: OPTCGSim's own site, a screenshot of its interface, or a log that it wrote.
- **Sample**: deck text that is said, or appears, to come from OPTCGSim. Someone else published it.
- **Secondary**: guides, and the code of tools that read or write the format. They show what their authors believe or found to work.

## Confirmed

### By a primary source

| Claim | Source |
|---|---|
| The export button reads "Copy Deck list to Clipboard". | Screenshot of OPTCGSim in the [Limitless decklist docs](https://docs.limitlesstcg.com/player/decklists) ([image](https://docs.limitlesstcg.com/assets/decklists-optcgsim.af5b6595.webp)) |
| There are builds for Windows, Mac, Linux, Android and iOS. The iOS one has to be sideloaded. | [optcgsim.com](https://optcgsim.com/) |
| Saved decks are separate files. The site's advice when decks do not show up is to back them all up to another folder and delete them, since a corrupted one can make the whole list fail. | [optcgsim.com](https://optcgsim.com/), "Missing Decks" |
| The Windows version keeps them in a folder called `Decks`. | [1.34a patch notes](https://optcgsim.com/uncategorized/1-34a-release-eb03/) |
| The Linux version reads `Decks/<name>.deck`. | A 1.28a [log written by OPTCGSim](https://github.com/AldoJimenezW/dotfiles/blob/9b5d3032f81697293e565cdb0a5bf777bd7fb3be/unity3d/Batsu/OPTCGSim/Player.log), lines such as `Valid Deck Decks/Kaido Ramp.deck` |
| The Deck Editor warns about illegal characters in a deck's name. The notes do not list them. | [1.36a patch notes](https://optcgsim.com/patch-notes/1-36a-release-op15/) |

### By samples and secondary sources that agree

| Claim | Sources |
|---|---|
| A line is `<quantity>x<card number>`: lower case `x`, no spaces, no name. | Sample: a test labelled "A real deck exported from OPTCGSim" in [OPTCGSimCardArtChooser](https://github.com/commanderpepper/OPTCGSimCardArtChooser/blob/929902176cf84e832cb4b65b0ba9654616322c06/shared/src/commonTest/kotlin/commanderpepper/optcgsimcardartchooser/cards/DeckListTest.kt#L10). Sample: 88 [`.deck` files](https://github.com/ctassa/Decks/tree/ffbd6a1d517ba4677056c0a876f4ebb3bd757992), where every line matches. Secondary: the [silhouette-card-maker parser](https://github.com/Alan-Cha/silhouette-card-maker/blob/3c76a6c36119d241216b085407f4a72dabc5cc05/plugins/one_piece/deck_formats.py), which accepts nothing else for `optcgsim` |
| The Leader is the first line, as `1x`, without a mark. | The same two samples: in all 88 files the first line has quantity 1 and the total is 51. Secondary: [logpose](https://github.com/VTGare/logpose/blob/f6b1155d7c7dc12755610496f8d780a9e42e14b1/internal/deck/deck.go#L287) and the [Nakama sync tool](https://github.com/mpirascnr/Nakama-Sync-Simulator/blob/7407e1cc961b60915648b05c3e65e166d0e5d517/README.md) |
| The rest is not sorted by number. | The same two samples |
| Promos use their plain number, such as `4xP-009`. | Sample: the [`.deck` files](https://github.com/ctassa/Decks/tree/ffbd6a1d517ba4677056c0a876f4ebb3bd757992) |
| DON!! does not appear. | No sample has such a line, and each of the 88 files totals exactly 51. Secondary: a [guide](https://onepieceplayer.com/play-one-piece-card-game-online-optcgsim/) that says the simulator does not need them in the deck |
| The import button reads "Import Deck from Clipboard". The imported deck still has to be named and saved. | Secondary: the same [guide](https://onepieceplayer.com/play-one-piece-card-game-online-optcgsim/), and the [Luke-Mason converter](https://github.com/Luke-Mason/OP-TCG-SIM-Deck-Converter/blob/99f9a2c8ef2b02d21a7a3fde60889a86382f4503/README.md) |
| A `.deck` file holds the same text as the clipboard. | Secondary: [logpose](https://github.com/VTGare/logpose/blob/f6b1155d7c7dc12755610496f8d780a9e42e14b1/internal/deck/deck.go#L287) says so. The [Nakama sync tool](https://github.com/mpirascnr/Nakama-Sync-Simulator/blob/7407e1cc961b60915648b05c3e65e166d0e5d517/src-tauri/src/deckfile.rs#L57) writes the same lines into the `Decks` folder |

The publisher of the 88 `.deck` files does not say how they were made. That OPTCGSim saved them is inferred from their extension and contents.

## Not confirmed

| Question | What is known |
|---|---|
| **Alternate arts** | No sample has a suffix such as `_p1`. Tools that write the format send the plain number on purpose: [Nakama](https://github.com/mpirascnr/Nakama-Sync-Simulator/blob/7407e1cc961b60915648b05c3e65e166d0e5d517/src-tauri/src/deckfile.rs#L25) removes the suffix, and [tcg_viewer](https://github.com/point-onefive/tcg_viewer/blob/b41af812f37587c0d30a833f81271cb76f9470ce/src/lib/deck-types.ts#L36) says simulators import by base number. Art is changed by replacing [image files](https://onepieceplayer.com/play-one-piece-card-game-online-optcgsim/), outside the deck. However, [open-optcg](https://github.com/daavoo/open-optcg/blob/8ac62d53db1804cae065645607bc2d3e69806def/test/optcgsim-bridge.test.ts#L219) handles an id like `op11-009_p1` coming from OPTCGSim, so an export with a suffix cannot be ruled out. Whether the importer accepts one is unknown. |
| **Cards it does not know** | No source says whether the importer skips the line, stops, or shows an error. Cards are [added by hand with each update](https://github.com/DoesExitTactfully/optcgsimfaq/blob/HEAD/index.html) (secondary), so a recent Card can be missing. The Nakama tool leaves out Cards without a number because it [believes](https://github.com/mpirascnr/Nakama-Sync-Simulator/blob/7407e1cc961b60915648b05c3e65e166d0e5d517/src-tauri/src/deckfile.rs#L16) that OPTCGSim cannot read such a line. |
| **Line endings and the last line** | [logpose](https://github.com/VTGare/logpose/blob/f6b1155d7c7dc12755610496f8d780a9e42e14b1/internal/deck/deck.go#L287) writes CRLF and Nakama writes LF, both with a final line break. The `.deck` samples cannot settle it, because their repository [normalizes line endings](https://github.com/ctassa/Decks/blob/ffbd6a1d517ba4677056c0a876f4ebb3bd757992/.gitattributes). |
| **Other ways to write a line** | Unknown for `4 OP01-016`, `4x OP01-016`, names after the number, lower case, blank lines or a repeated Card. The `4 OP01-006` in the [Limitless docs](https://docs.limitlesstcg.com/player/decklists) is an example of what Limitless accepts, not of what OPTCGSim writes. |
| **Leader in another position, or none** | Unknown. |
| **Unfinished decks** | The [guide](https://onepieceplayer.com/play-one-piece-card-game-online-optcgsim/) says the editor holds more than 51 cards. Import and export of a deck with fewer cards, or without a Leader, is not documented. |
| **Clipboard on phones** | One secondary [guide](https://apextcg.app/en/guides/optcg-sim) describes "Import from Clipboard" on Android. Nothing found shows export on Android, or either direction on iOS. |
| **Deck files on Mac, Android and iOS** | No location found. A [mod](https://github.com/daavoo/open-optcg/blob/8ac62d53db1804cae065645607bc2d3e69806def/tools/optcgsim/plugin/OpenOptcgBridge.cs#L571) saves decks as `.txt` in Unity's persistent data folder instead of `Decks/*.deck`, and a [guide](https://tcgswap.ie/guides/import-one-piece-deck-optcgsim-limitless) mentions `.dat`. Both disagree with the log above, and neither explains why. |

## What this means for Mazzo

These are suggestions, not decisions.

- **Export**: the Leader first as `1x<number>`, then Main as `<quantity>x<number>`, one per line, through the clipboard. A Deck holds Cards and not Printings, so nothing is lost by sending plain numbers.
- **Import**: match a quantity, an `x` and a card number on each line, and accept both line endings. Ignoring a `_p<n>` suffix is cheap protection against the open question about alternate arts. Mazzo can tell the Leader by the Card itself, without relying on its position.
- Files are not a good route on a phone: their location there is unknown, and the clipboard needs no permission to another app's storage.

## Samples needed to close the gaps

Someone with OPTCGSim on an Android phone can settle most of it:

1. Export a finished deck and paste it somewhere that shows line endings.
2. Repeat it with an alternate art chosen, if the Deck Editor offers one.
3. Import a list with one invented number, such as `4xOP99-999`, and note what happens to that line and to the rest.
4. Import a list with a `_p1` suffix.
5. Import with LF and with CRLF endings.
6. Export and import a deck with fewer than 50 Main cards, and one without a Leader.
