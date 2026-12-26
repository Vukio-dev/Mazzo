# What each booster can contain

Research for [issue #108](https://github.com/Vukio-dev/Mazzo/issues/108). Checked on 2026-12-26. "Measured" means counted on data that day, "read" means a page says so, and "inferred" is our own reasoning. Not legal advice.

## Conclusion

- **Contents: yes, from the data Mazzo already has.** Product, rarity and the id suffix are enough to list what each of the 24 English boosters can contain. DON!! cards are the only gap found.
- **Odds: only roughly.** Bandai publishes how many different cards of each rarity exist, not how often they appear. Community counts are small. Mazzo can order boosters by an estimate, but should not show an exact percentage.
- **Starter decks are certain, with exceptions.** Every Card of the deck is in the box, but the source does not say how many Copies, and some of the listed Printings come from a random bonus pack.
- **Price: possible with one more manual file.** Cardmarket's open price guide already has sealed products, but naming them needs a list behind a login. Bandai's US retail price is on its product pages.
- **Pictures: no permission found.** They are Bandai's, and its site forbids reproduction. The safe option is a label with the code and name of the booster.

## What a booster can contain

Measured on [punk-records](https://github.com/buhbbl/punk-records/tree/b093efc701d65e999e010bdbc0d69475ac740aeb/english) at commit `b093efc`: 5,188 rows, 5,187 Printings, 3,004 Cards, 24 boosters and 38 starter or ultra decks.

**Keeping only the first product loses almost nothing.** Only one Printing is listed in two products: `OP07-091_p1`, in "Other Product Card" and "Promotion card". No booster is affected, because a reprint gets its own id (`_r1`, `_p2`). `build.py` can stay as it is.

**A Card must be looked up through all its Printings**, not through its Set. `OP01-xxx` Cards also come in PRB-01, for example.

**Rarity alone is not enough.** A `_p` Printing usually keeps the rarity of the regular one, so an alternate art of a Super Rare also says `SuperRare`. This rule separates them for boosters:

| Printing in a booster | Pool |
|---|---|
| No suffix, or `_r` | Ordinary, by its rarity |
| `_p`, `Special` or `TreasureRare` | Hard to pull; do not count it as a normal chance |

Checked against the types that Bandai prints on its pages:

| Booster | Ordinary pool by the rule | Bandai's page |
|---|---|---|
| [OP-01](https://en.onepiece-cardgame.com/products/boosters/op01.php) | 8 L, 45 C, 30 UC, 26 R, 10 SR, 2 SEC | The same |
| [OP-09](https://en.onepiece-cardgame.com/products/boosters/op09/) | 6 L, 45 C, 30 UC, 26 R, 10 SR, 2 SEC | The same, plus 10 Special, 1 Treasure Rare, 1 DON!! |
| [EB-01](https://en.onepiece-cardgame.com/products/boosters/eb01.php) | 3 L, 28 C, 21 R, 8 SR, 1 SEC | The same |
| [PRB-01](https://en.onepiece-cardgame.com/products/boosters/prb01.php) | 1 L, 23 C, 25 UC, 20 R, 29 SR, 8 SEC, 4 Promo | The same but 21 R, plus 30 DON!! |
| [PRB-02](https://en.onepiece-cardgame.com/products/boosters/prb02.php) | 46 C, 29 UC, 41 R, 34 SR, 8 SEC, 15 Promo | The same, plus 6 Special and 30 DON!! |

So the rule misses one Rare of PRB-01, `OP01-016_p8`, which exists there only as `_p`. The newest pages (from OP-13) name the rarities without counts, so they can only be compared by total.

How far boosters reach (measured):

| Cards | Count |
|---|---|
| In at least one booster, in any form | 2,562 |
| In the ordinary pool of at least one booster | 2,541 |
| of those, in the ordinary pool of exactly one booster | 2,344 |
| In a starter or ultra deck | 590 |
| In a deck and in no booster | 362 |
| In neither: all are `P-` promos | 80 |

For most Cards there is therefore only one booster to choose. The real question is which booster covers the most Missing cards.

OP-14 and OP-15 also hold EB-04 Cards, and there is no separate EB-04 booster in the source.

## Cards of each rarity per pack and box

**What Bandai says (read):**

- 12 cards per pack and 24 packs per box, but among the booster pages read only [EB-01](https://en.onepiece-cardgame.com/products/boosters/eb01.php) prints it. Shops repeat it for other boosters ([example](https://danireon.com/blogs/news/how-many-packs-are-in-a-one-piece-booster-box)). That shop gives 20 packs per box for the premium boosters.
- In PRB-02, "every pack contains at least one SR card or better" ([page](https://en.onepiece-cardgame.com/products/boosters/prb02.php)). It is the only guarantee found.
- No odds were found on any of the 24 booster pages. They warn that "multiples of one card may appear".

**What the community counted.** All of it is second hand: [TCGTalk](https://tcgtalk.com/guides/op18-pull-rates-box-opening) sums up openings by unnamed people.

| Set | Sample | Super Rare per box | Secret Rare per box |
|---|---|---|---|
| [OP-18](https://tcgtalk.com/guides/op18-pull-rates-box-opening) | 2 cases, 24 boxes, probably English | 7.25 (87 in 12 boxes) | 0.67 (16 in 24 boxes) |
| [OP-17](https://tcgtalk.com/guides/op17-pull-rates-case-opening) | 3 cases and some boxes, edition not stated | 7 | About 1 in 2 or 3 boxes |
| [OP-16](https://tcgtalk.com/guides/op16-pull-rates-case-opening) | 1 English case | Not counted; 4 in each of two single boxes | 0.42 (5 in 12 boxes) |
| [OP-15](https://tcgtalk.com/guides/op15-pull-rates-case-opening) | 1 English case | Estimated 3 to 4 | 0.08 (1 in 12 boxes) |

**How reliable: low.**

- The same site gives 3 to 4 Super Rares per box for one Set and 7 for another. The lower figure matches [what is said of Japanese boxes](https://onepiece.gg/one-piece-tcg-pull-rates-what-are-the-real-odds-of-hitting-a-rare/), whose packs have 6 cards and not 12, so the editions are probably mixed (inferred).
- Secret Rares go from 1 to 9 in a case. Samples this small cannot give one number per Set.
- No count of Commons, Uncommons, Rares or Leaders in English packs was found.

**What it means for one Card (inferred from OP-18, assuming all Cards of a rarity are equally likely):**

- A given Super Rare: 7.25 per box among 10, so about a 50% chance of at least one in a box, and about 3% in a pack.
- A given Secret Rare: 0.67 per box among 2, so about 28% in a box.
- Four Copies of one Super Rare need about 5 or 6 boxes on average. Buying the single card is normally the sensible way, and Mazzo should say so.

## Starter decks

- Bandai's pages describe a "Constructed Deck x 1 (51 cards)", with fixed Cards ([example](https://en.onepiece-cardgame.com/products/decks/st29.php)).
- **Copies are missing.** The source lists each Printing once, 15 to 19 Cards per deck, and the Bandai pages read give no quantity per Card. "At least one Copy" is safe; more needs a list kept by hand.
- **Bonus packs are random.** ST-13, ST-21, ST-22, ST-29, ST-30, ST-37 and ST-38 include one pack of 3 cards out of 14 to 17 alternate arts. In the source those are the `_p` rows of these decks. This does not matter for a Deck's Missing cards, because the same Cards are in the fixed part.
- In the other decks `_p` Printings are fixed: ST-11 has ten. So the booster rule for `_p` must not be used on decks.
- **Some also include one booster pack:** ST-15 to ST-20 a [PRB-01](https://en.onepiece-cardgame.com/products/decks/st15-20.php), ST-23 to ST-28 an [OP-11](https://en.onepiece-cardgame.com/products/decks/st23.php) and ST-31 to ST-36 an [OP-16](https://en.onepiece-cardgame.com/products/st31.html).
- "Other Product Card" (196 Printings) and "Promotion card" (376) are not products that can be bought by that name. Do not recommend them.
- [Learn Together Deck Set LD-01](https://en.onepiece-cardgame.com/products/decks/ld01.php) and the [Treasure Boosters Set](https://en.onepiece-cardgame.com/products/boosters/treasure-boosters-set.php) are sold, but are not products in the source.

## Sealed prices

- **The open price guide includes sealed products (measured).** The [daily file](https://downloads.s3.cardmarket.com/productCatalog/priceGuide/price_guide_18.json) has 849 products outside the singles category, and 771 of them have a `trend`. Cardmarket [says](https://news.cardmarket.com/en/FoW/adding-non-singles-and-accessories-to-the-price-guide) that it covers boosters and accessories.
- **It has no names, only ids.** The names are in the product list of non-singles, whose download [needs a Cardmarket login](https://github.com/Vukio-dev/Mazzo/issues/9). This research uses nothing from that list.
- **Smallest way (inferred):** the maintainer downloads that list by hand, as for singles, and picks the English id of each booster and deck. About 62 ids in a hand-kept file are enough, plus one for each new product. `prices.yml` already downloads the guide.
- Permission is the same as for card prices, with the same open doubt: see the [price research](https://github.com/Vukio-dev/Mazzo/blob/research/price-sources/docs/research/price-sources.md).
- **Without Cardmarket:** Bandai's pages give a US retail price, such as [$4.99 per pack](https://en.onepiece-cardgame.com/products/boosters/op17/) for OP-17. No euro price was found, and shops may charge something else.

## Pictures

- **Where:** all 24 boosters are in [Bandai's product list](https://en.onepiece-cardgame.com/products/?subcategory=boosters), with pictures. The one downloaded, OP-14, is a WebP of 670 x 670 and 53 KB. Addresses follow no single pattern, so each one would have to be written by hand.
- **Whose:** Bandai's, with art of One Piece's owners. The footer says: "All images, text and data on this website may not be reproduced without permission." No exception for fan apps was found.
- **Same risk as today's card pictures**, which Mazzo already shows from that site. It is not a new kind of risk, but it is more of it, and permission for one does not cover the other.
- **Cardmarket is not a way out:** its [terms](https://help.cardmarket.com/en/general-terms-and-conditions) (10.2) forbid publicly reproducing the contents of the platform. The price files have no pictures.
- **With no permission needed (inferred):** a label drawn by Mazzo with the code and name, such as "OP-09 Emperors in the New World", and a link to Bandai's page.

## Not verified

- Contents and odds against real opened English boxes.
- Whether an old booster is still on sale, and at what price in euros.
- "God packs", which TCGTalk mentions without a reliable rate.
- The quantity of each Card in the starter decks.
