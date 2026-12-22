# Card price sources and their terms

Research for [issue #6](https://github.com/Vukio-dev/Mazzo/issues/6). Checked 2026-12-22. This is a reading of public pages, not legal advice.

## Conclusion

**Yes, Mazzo can plausibly show Cardmarket prices, through the public daily download files and not through the API.**

- **API: closed.** Cardmarket is not accepting applications.
- **Downloads: open.** Cardmarket publishes a price guide and a product catalogue for all games. It says anyone can use them in their own applications without extra permission.
- **Terms: one point to clear up.** The terms never mention the downloads. Their restriction on showing prices elsewhere is, in the binding German text, about data obtained through the API. Ask Cardmarket for written confirmation before publishing on the stores.
- **Matching is the real work.** The files identify a Cardmarket product, not a Printing. The card number can usually be read from the product name, but which artwork is "V.2" cannot. Mazzo needs its own table from Printing to Cardmarket product id.
- **No ready alternative.** No other source checked offers confirmed One Piece prices in euros with clear terms for display.

Suggested shape: a scheduled backend job fetches the files once a day and stores the prices; the app caches them with their date. A Printing with no confident match shows no price.

## Comparison

| Source | European prices for One Piece | Access today | Terms on display and caching |
|---|---|---|---|
| Cardmarket downloads | Yes | Public, free, daily | Cardmarket invites use in applications; no licence text found |
| Cardmarket API | Yes | Closed to new applicants | Own stock only; showing prices elsewhere needs prior consent |
| CardTrader API | Listings from a marketplace; currency is the account's | Token from an account's settings page | Terms for API data not found |
| JustTCG | No, North America only for now | Free and paid plans | Clearest terms: paid plans allow display and server caching |
| Scrydex | Not confirmed; documented example is in USD | From $29/month | No redistribution without written permission |
| TCGplayer API | No, US marketplace | Closed to new applicants | Not examined further |
| TCGCSV (TCGplayer data) | No, USD | Public, free, daily | States that permission is implicit; must be copied, not called from the app |

Sources for each row are in the sections below.

## Cardmarket

### API

- "Currently, we are not accepting applications for access to the Cardmarket API." ([help page](https://help.cardmarket.com/en/cardmarket-api), undated)
- Before that, apps were limited to professional sellers with manual approval, and third-party apps to commercial accounts. ([API docs](https://apiv2.cardmarket.com/ws/documentation/API:Auth_Overview))
- Existing holders may not share credentials with a third-party app, so borrowing someone's access is not an option. ([help page](https://help.cardmarket.com/en/cardmarket-api))
- The API's price guide endpoint was deprecated on 2024-06-05 because the data became available on the website. ([API docs](https://apiv2.cardmarket.com/ws/documentation/API_2.0:PriceGuide))

### Downloadable files

- The price guide and product catalogue are available "for all games" and to all users. The price guide is updated once daily; the catalogue whenever a release is added. ([announcement, 2024-06-05](https://news.cardmarket.com/en/Magic/were-making-the-price-guide-and-product-catalogue-available-for-download))
- They are now on two separate pages, and also cover sealed products and accessories. ([news, 2024-10-28](https://news.cardmarket.com/en/FoW/adding-non-singles-and-accessories-to-the-price-guide))
- **Format, from a third-party client, not from Cardmarket:** JSON files, one per game. One Piece is game 18. Each price row has a product id, average, low, trend, and 1, 7 and 30 day averages, plus foil equivalents. Each file carries its creation time. ([go-cardmarket `downloads.go`](https://github.com/mtgban/go-cardmarket/blob/703b10c3cfeda888d41c6dfdf5a2e84203bc687a/downloads.go), [`types.go`](https://github.com/mtgban/go-cardmarket/blob/703b10c3cfeda888d41c6dfdf5a2e84203bc687a/types.go))
- The currency and the exact One Piece file contents were not checked directly; see [Not verified](#not-verified).

### Terms on display, caching and redistribution

Statements that allow it:

- "Anyone can import and incorporate the data into their own applications, no extra permission or access point necessary." The same article describes "full open access via download instead of an API". It is about Magic and Scryfall, but refers to "all price parameters for all products". ([Cardmarket Insight, 2025-07-15](https://insight.cardmarket.com/en/Articles/scryfall-x-cardmarket))
- "You can always access and download them on demand and use them however you see fit." ([Cardmarket Insight, 2024-03-25](https://insight.cardmarket.com/en/Articles/the-state-of-cardmarket-2024), written before launch)

Statements that restrict it, all in section 9.1 of the General Terms, dated 2026-11-26:

- The English text says that presenting cards and their prices "on external websites" requires prior written agreement, and that "the transfer and use of data for any other purpose is prohibited". It also says it is informal and only the German version counts. ([English terms](https://help.cardmarket.com/en/general-terms-and-conditions))
- The German text ties that consent to the API: "Die Darstellung der Karten und ihrer jeweiligen Preise auf externen Plattformen **über die API**" (emphasis added). ([German terms](https://help.cardmarket.com/de/general-terms-and-conditions))

Reading of the two together (an inference):

- Section 9 governs the API, and the terms do not mention the price guide, the catalogue or downloads. Showing prices from the downloads therefore looks allowed.
- The permission comes from articles, not a licence. It could change, and it says nothing explicit about caching, attribution or passing the data on.
- Storing a daily copy follows naturally from importing a file. Republishing the whole file, for example in this public repository, is not clearly covered, so avoid it.
- Do not scrape product pages. The files make it unnecessary, and the site refused automated requests during this research.

### Mapping products to card numbers and Printings

- **One product per version.** Listings share a card number and differ by a suffix, for example "Monkey.D.Luffy (OP01-024) (V.2)". (Seen in [search results for the product page](https://www.cardmarket.com/en/OnePiece/Products/Singles/Romance-Dawn/MonkeyDLuffy-OP01-024-V2); the page itself could not be opened.)
- **Japanese cards are separate.** Each expansion has a standard and a Japanese version. ([Cardmarket news, 2023-09-18](https://news.cardmarket.com/en/OnePiece/japanese-cards-and-expansions-on-cardmarket)) Language therefore affects which price applies.

The remaining points come from the source code of go-mtgban, an open-source price tool that already matches One Piece. They are evidence from practice, not Cardmarket documentation.

- The catalogue file has a product id, name, category, expansion id, "metacard" id and date added, but [no version or card number field](https://github.com/mtgban/go-cardmarket/blob/703b10c3cfeda888d41c6dfdf5a2e84203bc687a/downloads.go#L192-L200).
- The One Piece product name [normally ends with the card number](https://github.com/mtgban/go-mtgban/blob/91ccb3d85455bbdf6e5b5b353683e7c35d71b2cb/cardmarket/cardmarket.go#L309-L338), so the number can be parsed from it.
- The version suffix is Cardmarket's own ordering, so using it to pick an artwork [is a guess](https://github.com/mtgban/go-mtgban/blob/91ccb3d85455bbdf6e5b5b353683e7c35d71b2cb/cardmarket/onepiecebridge_test.go#L33-L38): V.2 and V.3 can be swapped.
- Promos and DON!! cards need [long hand-kept lists](https://github.com/mtgban/go-mtgban/blob/91ccb3d85455bbdf6e5b5b353683e7c35d71b2cb/cardmarket/onepiece.go) of product ids.

Consequences for Mazzo:

- A card number with a single product in its expansion can be matched automatically.
- Alternate artworks and promos need a curated link or a trusted cross-reference. Showing no price is better than showing a wrong one, because values can differ greatly between artworks.

## Alternatives

### CardTrader

CardTrader's site refused automated fetches, so this section relies on search-index extracts of its [API reference](https://www.cardtrader.com/docs/api/full/reference) and was not read in full.

- Each call uses a token from the settings page of a CardTrader profile.
- It returns marketplace listings with a price in cents "in your currency", not an averaged price guide.
- Its product records ("blueprints") include Cardmarket and TCGplayer ids. **This could help build the Printing table even if its prices are not used.** Whether those ids are filled in for One Piece was not confirmed.
- Terms for reusing the data in an app were not found.

### JustTCG

- Covers One Piece. ([docs](https://justtcg.com/docs))
- North America "is the only region with data"; Europe is planned, with no date. ([regions](https://justtcg.com/docs/api/cards-v2/regions))
- Paid plans may display prices to users and cache them on a server while subscribed. Reselling raw data is forbidden and the free tier is personal, non-commercial only. ([terms, 2026-11-17](https://justtcg.com/terms))
- Free: 1,000 calls a month. Paid: from $19 a month. ([pricing](https://justtcg.com/pricing))
- Worth another look if European data arrives.

### Scrydex

- One Piece cards have variants with their own prices; the documented example is in USD and no market source is named. ([docs](https://scrydex.com/docs/onepiece/cards))
- Plans start at $29 a month and no free tier is listed. ([pricing](https://scrydex.com/pricing))
- Redistributing, mirroring or commercially exploiting the service needs written authorization. ([terms](https://scrydex.com/terms))

### TCGplayer and TCGCSV

- TCGplayer: "We are no longer granting new API access at this time." ([docs](https://docs.tcgplayer.com/docs/getting-started))
- TCGCSV republishes TCGplayer data daily and says permission is implicit. ([FAQ](https://tcgcsv.com/faq)) That is TCGCSV's statement; TCGplayer's agreement to it was not verified.
- Prices are in USD, and apps must serve their own saved copy. ([docs](https://tcgcsv.com/docs)) One Piece coverage was not confirmed there.
- US prices are not a good stand-in for European ones, so this is not recommended as a silent fallback.

## Not verified

- **The One Piece files themselves.** `www.cardmarket.com` refused automated requests (HTTP 401 and 403), including both One Piece download pages, so the files were not fetched. Someone should open the [price guide](https://www.cardmarket.com/en/OnePiece/Data/Price-Guide) and [product list](https://www.cardmarket.com/en/OnePiece/Data/Product-List) pages in a browser and check: login needed or not, any terms shown, currency, and One Piece contents.
- **Automated daily download.** Third-party projects do it, but no Cardmarket statement about scheduled fetching was found.
- **Cardmarket's position on a store-published app.** Not stated anywhere found.
- **CardTrader's API terms** and its One Piece id coverage.
- **PriceCharting** refused automated fetches and was not assessed.
