# One Piece card data and image sources

Research for [issue #2](https://github.com/Vukio-dev/Mazzo/issues/2). Checked on 2026-12-22 with a small number of live requests. "Measured" means counted or read from a response on that date; "inference" and "not verified" are marked.

## Conclusion

- **Catalogue: use [punk-records](https://github.com/buhbbl/punk-records)**, free JSON extracted from Bandai's official card list. It has every field the issue asks for, in English, French, Japanese and others. The last three boosters were in it one week before release. Import it with a scheduled job into Mazzo's own backend; do not call it from the app.
- **Fallback: run [vegapull](https://github.com/coko7/vegapull) ourselves**, the open-source scraper that produces punk-records, if that repo stalls.
- **Printing identity: official image id** (`OP01-001`, `OP01-001_p1`, `OP01-001_r1`) **plus the site language**. The part before `_` is the card number. Do not assume a suffix means the same art in two languages.
- **Images: link to the official image URLs and cache on the device what the player views.** Do not bundle or re-host them. The app must work without images.
- **No source grants rights to the card text or images.** Bandai's site says nothing may be reproduced without permission, and the free datasets say the content is not theirs to license. This is a tolerated-use risk for a private group and an **open blocker to settle before store publication**.
- **Deck rules** come from the official Comprehensive Rules (section 5-1-2). The **banned/restricted list** is a web page with no official feed, and it includes banned *pairs*, not just single cards.

## Comparison

| Source | Coverage | Printing id | New sets | Format and limits | Cost | Terms |
|---|---|---|---|---|---|---|
| [Official card list](https://en.onepiece-cardgame.com/cardlist/) | Everything numbered, per language site; no DON!! | `number`, `_pN`, `_rN` | Source of the others | HTML, one page per product; no published limit found | Free | [No reproduction without permission](https://en.onepiece-cardgame.com/cardlist/) |
| **[punk-records](https://github.com/buhbbl/punk-records)** | Same as official, 7 site languages; no DON!! | Official | 7 days before release (last 3 boosters) | JSON files in git | Free | AGPL-3.0 on pipeline; content © Bandai and others |
| [koala-kollect-data](https://github.com/hotavocado/koala-kollect-data) | EN, JP, CN, plus DON!! and stamped cards | Own stable key, plus official id | **Stalled since 2026-10-22** | JSONL files in git | Free | CC BY 4.0 on structure only |
| [OPTCG Records](https://optcgrecords.com/api/openapi.json) | 7,901 prints, incl. DON!!, banlist and blocks | Own `pN`/`rN`, **differs from official** | OP-18 present; entered by hand | REST, no key, 120 requests/min | Free | MIT on code; content © Bandai |
| [OPTCG API](https://optcgapi.com/documentation) | English; sets, decks, promos, DON!! | Mostly official-style, plus name suffix | OP-18 present | REST, no key, "no insane amount" of calls | Free | No licence or terms page found |
| [TCGCSV](https://tcgcsv.com/docs) | TCGplayer catalogue: English, DON!!, stamped cards | TCGplayer `productId` | Lists unreleased sets | JSON/CSV, daily; 10,000 requests/day | Free | Backend use only |
| [API TCG](https://docs.apitcg.com/) | Not verified (key needed) | Not verified | Not verified | REST, key required | Not verified | Not verified |
| [Scrydex](https://scrydex.com/pricing) | One Piece in beta | Not verified (key needed) | Not verified | REST, 5,000 credits/month on Starter | From $29/month | [No redistribution or mirroring](https://scrydex.com/terms) |

## Details

### Official card list

- One page returns a whole product, for example [`?series=569118`](https://en.onepiece-cardgame.com/cardlist/?series=569118) for OP-18 (159 Printings, measured). The dropdown lists about 60 products, so a full read is about 60 requests per language.
- Each entry has number, rarity, category, name, cost or life, attribute, power, counter, colour, block icon, type, effect and the product it came from ([example](https://en.onepiece-cardgame.com/cardlist/?freewords=OP01-001)).
- That example shows three Printings of one card: `OP01-001`, `OP01-001_p1`, `OP01-001_p2`.
- There is no official API that I could find. `robots.txt` returns [404](https://en.onepiece-cardgame.com/robots.txt), so it states no crawling rule either way. The footer still forbids reproduction.
- The HTML changes: vegapull needed a [fix on 2026-11-27](https://github.com/coko7/vegapull/blob/main/CHANGELOG.md) after an update to the English site.

### punk-records

- Measured from the [English index](https://raw.githubusercontent.com/buhbbl/punk-records/main/english/index/cards_by_id.json): 5,187 Printings of 3,004 card numbers (3,004 base, 1,771 `_p`, 412 `_r`). [Japanese](https://raw.githubusercontent.com/buhbbl/punk-records/main/japanese/index/cards_by_id.json): 5,341. [French](https://raw.githubusercontent.com/buhbbl/punk-records/main/french/index/cards_by_id.json): 3,213, with older sets incomplete.
- Update speed, first commit of each set against its release date:

  | Set | [In the repo](https://github.com/buhbbl/punk-records/commits/main/english/cards) | [Released](https://tcgcsv.com/tcgplayer/68/groups) |
  |---|---|---|
  | OP-17 | 2026-08-21 | 2026-08-28 |
  | EB-05 | 2026-10-23 | 2026-10-30 |
  | OP-18 | 2026-11-13 | 2026-11-20 |

- Real record ([source](https://raw.githubusercontent.com/buhbbl/punk-records/main/english/cards/569101/OP01-001_p1.json)):

  ```json
  {"id":"OP01-001_p1","name":"Roronoa Zoro","category":"Leader","colors":["Red"],"cost":5,"power":5000,"counter":null,"attributes":["Slash"],"types":["Supernovas","Straw Hat Crew"],"rarity":"Leader","block_number":1,"pack_id":"569101","effect":"[DON!! x1] [Your Turn] All of your Characters gain +1000 power.","trigger":null,"img_full_url":"https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001_p1.png"}
  ```

- Traps for the importer:
  - `cost` holds the **life** of a Leader (Zoro has 5 life, no cost).
  - The index has no effect text or block number; those are in one file per Printing, so download the repo archive instead of thousands of files.
  - The [README](https://github.com/buhbbl/punk-records#readme) schema is older than the data: it describes one file per pack and omits `block_number`.
- It is one person's project with no published schedule. Recent commits are 1 to 7 days apart ([history](https://github.com/buhbbl/punk-records/commits/main)).
- Licence: the README applies AGPL-3.0 to the pipeline source and says most of the data is © Oda/Shueisha, Toei and Bandai Namco. Whether AGPL is also meant to cover the JSON is unclear.

### Other sources

- **koala-kollect-data** has the best identity model: keys that never change, and `designs` that link the same art across languages ([contract](https://github.com/hotavocado/koala-kollect-data/blob/main/CONTRACT.md)). But its [daily import](https://github.com/hotavocado/koala-kollect-data/actions) has failed every day since 2026-10-23, and EB-05, OP-18, ST-37 and ST-38 are [missing](https://github.com/hotavocado/koala-kollect-data/issues/38). Useful as a design reference, not as a feed.
- **OPTCG Records** is the only one found with [banlist](https://optcgrecords.com/api/restrictions/banlist) and [block](https://optcgrecords.com/api/restrictions/blocks) endpoints. New cards are [entered by hand](https://github.com/BileulDevs/OPTCG-Records#readme), and it uses its [own variant numbers](https://github.com/BileulDevs/OPTCG-Records/blob/main/docs/card-data.md), so its ids cannot be joined blindly to official ones.
- **OPTCG API** returns one row per Printing with an image and a USD price ([example](https://optcgapi.com/api/sets/card/OP01-001/)). One person [pays for the server](https://optcgapi.com/documentation) and the [general page](https://optcgapi.com/about/general) mentions daily limits without a figure.
- **TCGCSV** mirrors TCGplayer's catalogue. Its [rules](https://tcgcsv.com/docs) say to sync once a day from a backend and not to call it from user-facing apps. It is the practical source for DON!! cards if Mazzo ever tracks them. TCGplayer itself is [not granting new API access](https://docs.tcgplayer.com/docs/getting-started).
- **API TCG** answers [401 without a key](https://api.apitcg.com/api/one-piece/cards). Its public [One Piece repo](https://github.com/apitcg/one-piece-tcg-data) was last pushed in September 2025.
- **Limitless** has [card pages](https://onepiece.limitlesstcg.com/cards/OP01-001) with images and prices. I found no public card API or terms page; its footer says images and text are copyright of Oda/Shueisha, Toei and/or Bandai.

### Identifying Printings

- `_p` marks alternate art and `_r` marks a reprint in another product, as [OPTCG Records](https://github.com/BileulDevs/OPTCG-Records/blob/main/docs/card-data.md) and [koala-kollect-data](https://github.com/hotavocado/koala-kollect-data/blob/main/CONTRACT.md) read them. Bandai publishes no definition that I could find.
- Suffixes differ by language: the manga-art Chopper is `EB01-006_p2` in English and `EB01-006_p1` in French ([source](https://github.com/BileulDevs/OPTCG-Records/blob/main/docs/card-data.md)).
- koala-kollect-data [reports](https://github.com/hotavocado/koala-kollect-data/blob/main/CONTRACT.md) that ids stayed stable in archived snapshots from 2023 to 2026. I did not re-check that.
- The official list omits [DON!! cards and Release Event stamped cards](https://github.com/hotavocado/koala-kollect-data/blob/main/CONTRACT.md). A player who owns a stamped copy would have to record it as the base Printing.

### Languages

- The game exists in [five languages](https://en.onepiece-cardgame.com/rules/announcements/lang_card_rule.php): Japanese, English, French, Simplified Chinese and Korean. **There are no Spanish cards**, so a Spanish interface would still show English card text.
- In Europe, English and French cards are legal and can be mixed in one deck ([same page](https://en.onepiece-cardgame.com/rules/announcements/lang_card_rule.php)).

### Images and rights

- Official images load directly: 600 x 838 PNG, 41 KB and 153 KB in the two tested ([example](https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001.png)). French ones are [WebP](https://raw.githubusercontent.com/buhbbl/punk-records/main/french/index/cards_by_id.json).
- They are sent with `cross-origin-resource-policy: same-site`, which blocks embedding in a web page on another domain. Native apps are not subject to that browser rule (inference; test in the chosen stack).
- The whole English set would be roughly 0.5 GB (inference from two files), another reason to cache only what is viewed.
- The site footer reads: "All images, text and data on this website may not be reproduced without permission" ([source](https://en.onepiece-cardgame.com/cardlist/)).
- Bandai's [IP notice of 2026-07-10](https://en.onepiece-cardgame.com/news/02_382.html) bans selling or distributing unauthorised goods copied from card designs or using One Piece characters. It does not mention apps.
- I found no Bandai policy that allows, or specifically forbids, card images in fan apps. This is not legal advice.

### Deck construction rules

From the [Comprehensive Rules 1.2.1](https://en.onepiece-cardgame.com/pdf/rule_comprehensive.pdf?20260828) (2026-08-28), section 5-1-2:

1. Exactly 1 Leader, a 50-card deck and a 10-card DON!! deck.
2. The deck holds only Character, Event and Stage cards.
3. Every card must be of a colour included on the Leader.
4. At most 4 cards with the same **card number**, so all Printings count together.
5. Card effects can override these rules. Examples: [OP01-075](https://en.onepiece-cardgame.com/cardlist/?freewords=OP01-075) allows any number of copies, and the Leader [OP12-001](https://en.onepiece-cardgame.com/cardlist/?freewords=OP12-001) forbids cards costing 5 or more. These exist only as effect text, so Mazzo needs a small hand-kept list.

Tournaments add **block rotation** since 2026-04-01 ([announcement](https://en.onepiece-cardgame.com/topics/013.php)):

- *Standard* allows blocks 2 to 5 until March 2027, then 3 to 6. *Extra* allows every block.
- A reprint with a newer block number makes the older Printings of that number legal too, and block "X" cards stay legal. Legality therefore belongs to the **card number**, not the Printing. Exceptions are on an [official list](https://en.onepiece-cardgame.com/news/blockicon-card.html).

### Banned and restricted list

- Published at [en.onepiece-cardgame.com/news/restriction.html](https://en.onepiece-cardgame.com/news/restriction.html), linked from the [rules page](https://en.onepiece-cardgame.com/rules/). It applies to official and sanctioned tournaments.
- In force since 2026-11-27: 6 banned cards, 0 restricted cards and 5 banned pairs (two cards that cannot share a deck, Leaders included).
- Revisions normally come twice a year, but the page says Bandai may act sooner; it lists four in 2026 (April 1, April 10, October 12, November 27).
- Errata are published separately on the [rules page](https://en.onepiece-cardgame.com/rules/), so card text can change after release.

## Left for other tickets

- **#8 (model):** Printing key of language plus official id; legality on the Card; whether DON!! and stamped cards are out of scope for v1.
- **#13 (deck rules):** whether v1 covers block rotation and pairs, and who updates the list. It can be a small hand-edited file on the backend.
- **Store publication:** ask Bandai for permission or legal advice, or ship without official images. Effect text carries the same question.
