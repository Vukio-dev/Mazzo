# A price for each Printing

Research for [issue #105](https://github.com/Vukio-dev/Mazzo/issues/105). Checked 2026-12-26. It builds on [Card price sources and their terms](https://github.com/Vukio-dev/Mazzo/blob/research/price-sources/docs/research/price-sources.md). Not legal advice.

## Conclusion

**Yes, for about 85% of the English Printings, at no cost and with almost no extra work by hand.**

- A product can be matched to a Printing by expansion, card number and order of product id. That covers 4,420 of 5,187 Printings, including nearly all alternate arts from boosters.
- Order alone is not safe. Two small rules raise the matches found right in a sample from 84% to 99%.
- The other 15%, mostly promos, cannot be matched safely. They need the "from X" wording, or a list kept by hand.
- For "what would I get if I sold these", use `avg30` minus the 5% commission, and call it an estimate.

## What was measured

Data: Cardmarket's [price guide](https://downloads.s3.cardmarket.com/productCatalog/priceGuide/price_guide_18.json) of 2026-12-26, its product list of 2026-12-22 (the maintainer's download, not published here) and the English data of [punk-records](https://github.com/buhbbl/punk-records) at `b093efc7`.

The product list has only a product id, name, category, expansion, "metacard" and date. **The names have no "(V.2)"**: every version of `OP01-016` is called "Nami (OP01-016)". The site numbers versions in its addresses, but the file does not.

### How many match

Each of the 62 official booster and deck products was paired with the English expansion that shares the most card numbers with it. All 62 pairs have matching names. Then, for each Card in each product, the ids were counted on both sides:

| Printings | Case | Result |
|---:|---|---|
| 2,459 | One Printing and one product | Matched |
| 1,961 | Several, with the same count on both sides | Matched by order |
| 196 | Boosters and decks where the counts differ, or with no product | Unmatched |
| 572 | "Promotion card" and "Other Product Card" | Unmatched |

The rows add up to 5,188 because one Printing is sold in two products.

- 68 of the 196 are ST-37 and ST-38: the official list has two versions of each Card and Cardmarket has one.
- 43 of the 196 have no product at all in that expansion. Most are reprints in the decks ST-15 to ST-20.
- Of the 572, 64 have equal counts in the "Promos" expansion, but nothing confirms them. "Other Product Card" mixes many products, and Cardmarket spreads promos over many expansions.

### How many are right

[Limitless](https://onepiece.limitlesstcg.com/cards/OP01-016) shows a picture and Cardmarket's price for each version. Its prices equal `trend` in the same day's guide to the cent, which reveals the product id. Its picture was then compared with Bandai's to find the Printing. For Printings that are alone in their product, the 103 sampled all had the expected price. The picture check covered 160 random groups matched by order (272 Printings):

| Group | Order only | With both rules | Pictures too alike to tell |
|---|---:|---:|---:|
| Boosters and decks | 165 of 175 | 173 of 175 | 0 |
| PRB-01 | 8 of 39 | 38 of 39 | 27 |
| PRB-02 | 47 of 47 | 47 of 47 | 11 |
| **Total** | **220 of 261** | **258 of 261** | **38** |

The rules:

1. **In PRB-01, products added after 2024-11-07 go first.** Cardmarket added many plain reprints months later, so they have the highest ids although Bandai lists them first (`_r1`).
2. **Elsewhere, the cheapest product is the regular Printing**, if the group has one. Sometimes the alternate art was added first, as with `OP02-051`.

Limits of this check:

- Cards from PRB-01 and PRB-02 were sampled more than their share, so the totals are not the exact rate for the whole Catalogue.
- The rules were written after seeing the errors in this same sample, so 99% is optimistic.
- It trusts Limitless to link the right product.
- The three errors left are between alternate arts, where they cost most: `OP05-074_p5` gets €939 instead of €14, and `OP09-051_p2` and `_p3` swap €1,632 and €122.
- Limitless's own suffixes are not Bandai's. Its `OP01-016_p8` is Bandai's `OP01-016_p10`. **Never join the two by id.**

**A short check by hand covers the costly errors.** Only 64 of the 890 booster and deck groups have three or more versions and one above €50. A person can compare those with the pictures on Limitless.

### Why it matters

In the 972 Cards with more than one matched Printing, the dearest costs a median of 31 times the cheapest. One price per Card is no estimate at all for alternate arts.

## Other datasets that link them

| Source | Link | Verdict |
|---|---|---|
| Limitless | Picture and Cardmarket link for each version | Good for checking by hand. No API or reuse terms were found ([legal page](https://limitlesstcg.com/legal)), so do not build the job on it |
| CardTrader API | `card_market_ids` in each product, according to search extracts of its [reference](https://www.cardtrader.com/en/docs/api/full) | Not checked: the page refuses automated reading and the API needs an account's token |
| [alltcgapi.com](https://alltcgapi.com/one-piece-tcg-api) | Own id for each Printing, with Cardmarket ids and prices in euros | Not tested: needs an account. Its ids are not Bandai's (`OP01-001a`), so the matching problem stays. Its author advertised it in [#6](https://github.com/Vukio-dev/Mazzo/issues/6) |
| [TCGCSV](https://tcgcsv.com/docs) | TCGplayer products, in US dollars | No Cardmarket ids mentioned, and the wrong market |

## Terms

- **Cardmarket files:** nothing new is needed compared with today's prices. Cardmarket says that "anyone can import and incorporate the data into their own applications" ([article](https://insight.cardmarket.com/en/Articles/scryfall-x-cardmarket)). Its terms ask for prior written agreement to show prices, in the section about the API, and do not mention the files. The quotes and both language versions are in the [earlier research](https://github.com/Vukio-dev/Mazzo/blob/research/price-sources/docs/research/price-sources.md#terms-on-display-caching-and-redistribution).
- **Our own table** from Printing to product id would publish part of Cardmarket's list. No term found covers that. The job can work it out each day from the private file, and the repo then needs only corrections.
- **punk-records:** already the Catalogue's source, so nothing changes.

## Which figure to use

Cardmarket's [definitions](https://apiv2.cardmarket.com/ws/documentation/API_2.0:PriceGuide), written for its old API file:

| Field | Meaning | For "what would I get" |
|---|---|---|
| `low` | Lowest price on the market | Too low: a median of 40% of `trend`. The definition has no minimum condition |
| `trend` | "The trend price as shown at the website"; no formula given | What a seller sees on the site, but it jumps on dear cards |
| `avg7`, `avg30` | Average sale price over the last 7 or 30 days | **`avg30`**: real sales, and the steadiest |

- `avg30` and `trend` agree for the typical Printing (median ratio 1.0). They exist for all but one of the 4,484 pairs with equal counts.
- They part on dear cards. One Copy of each adds up to €239,000 by `trend` and €189,000 by `avg30`. `OP13-118_p3` alone is €22,917 against €14,568.
- `avg30` is slow for a Set that has just come out, when prices usually fall (inferred, not measured).
- Neither separates language or condition, because the file has no field for them. A worn Copy earns less.

**Fees.** The [fee table](https://www.cardmarket.com/en/Policies/Fees) charges the seller 5% of each article, rounded up to the cent, with a maximum of €100. The buyer pays the trustee service. This was read in search extracts, because the page refuses automated reading, and the extract may be old. So:

> estimate = `avg30` − 5%, at least €0.01 for each Copy

Over half of the matched Printings have a `trend` under €0.20. Few people would sell those one by one, so the total overstates what a real sale brings.

## What it would take

- `english-expansions.json` also needs the official product of each expansion, or the job can pair them by shared card numbers as done here. The work for each new Set stays the same as in [prices.md](../prices.md).
- `prices` needs a price for each Printing beside the one for each Card, which the shopping list still uses.
- A small file of corrections, for the pairs that a person finds wrong.
- The Glossary says that a Price "belongs to the Card, never to a Printing". That has to change, or the new figure needs another name.

## Not verified

- The current fee table, in a browser.
- CardTrader's ids for One Piece.
- The 64 promos with equal counts.
- That a match made by count stays right when Cardmarket adds a product later, as it did in PRB-01. Saving each pair once made, and reporting changes, would show it.
