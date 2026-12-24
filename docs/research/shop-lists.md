# Taking a card list to Cardmarket and CardTrader

Research for [issue #57](https://github.com/Vukio-dev/Mazzo/issues/57). Checked 2026-12-24, without accounts. This is a reading of public pages, not legal advice.

## Conclusion

**For both shops, the most automatic way that fits Mazzo's limits is to copy the list and open the shop's page.** No documented address that carries a list was found for either.

- **Cardmarket: ready to design.** Copy `3x Nami OP01-016`, one Card per line, and open `https://www.cardmarket.com/en/OnePiece/Wants`. The player creates or opens a wants list there, chooses to add a deck list, and pastes. The API is closed to new applicants.
- **CardTrader: test before designing.** `https://www.cardtrader.com/en/wishlists/new` has a "Paste text" import, but how it reads One Piece lines is unknown. The API can create a wishlist exactly, but only in the account that owns the token, and Mazzo will not ask players for theirs.
- **`shoppingText` does not fit Cardmarket.** It writes `3x Nami (OP01-016)`, and Cardmarket says not to put brackets around the number. The shop button needs its own line format.

How sure each claim is:

- **Confirmed**: read in the shop's own page.
- **Search extract**: the shop's own page, seen only as extracts in a search engine. CardTrader refused automated requests (HTTP 403), so none of its pages was opened.
- **Third party**: another project's public notes or code.

## Comparison

| | Cardmarket | CardTrader |
|---|---|---|
| Pasted line | `3x Nami OP01-016` (confirmed) | `2 Dream Trawler`, `Island (ELD)` for Magic (third party); One Piece unknown |
| Limits | 150 entries a list, 100 lists a game (confirmed) | Not found |
| Name and number only | Any version (confirmed) | Unknown |
| Language of a pasted line | Not stated | Not stated |
| Page to open | `/en/OnePiece/Wants`, then the player's list | `/en/wishlists/new` |
| List inside the URL | Nothing found | Nothing found |
| API can create the list | Closed to new applicants | Yes, in the token owner's account |

## Cardmarket

### Confirmed

- **Format.** One Card per line: optional amount (`1` or `3x`), name, card number. "Don't put brackets around the card number!" ([One Piece decklists](https://help.cardmarket.com/en/how-to-add-a-one-piece-decklist-to-wants))
- **Any version by default.** `1 Sanji P-034` gives "One copy of Sanji P-034 (any version)". ([same page](https://help.cardmarket.com/en/how-to-add-a-one-piece-decklist-to-wants))
- **One version in particular.** Add the version in parentheses before the expansion: `1x Roronoa Zoro OP01-025 (V.2) Romance Dawn`. Mazzo does not need this, because a Deck holds Cards, not Printings. ([same page](https://help.cardmarket.com/en/how-to-add-a-one-piece-decklist-to-wants))
- **Limits.** "Up to 100 wants lists per game and up to 150 entries per wants list." A One Piece Deck has at most 51 different Cards, so it always fits. ([wants lists](https://help.cardmarket.com/en/wants-list))
- **Feedback.** After pasting, the site lists what was added, what was not found and what was already there. ([One Piece decklists](https://help.cardmarket.com/en/how-to-add-a-one-piece-decklist-to-wants))
- **The paste box belongs to one existing list.** The help screenshot shows "Wants / An Even Better Deck / Add Deck List". So the player must first create or open a list, and Mazzo cannot link straight to the box without knowing that list. ([screenshot](https://images.ctfassets.net/pjhgqryi6myh/598RPYdwohm1D1xgUBLaa1/2c460538f9ebd02bebac0bf54665d143/Add_Decklist_MtG_main.png); the conclusion about links is an inference)
- **Creating a list.** Buying, My Wants, type a name, Add List. ([wants lists](https://help.cardmarket.com/en/wants-list))
- **Language is a filter of each entry.** It can be set when adding a single card ([adding cards](https://help.cardmarket.com/en/add-cards-to-wants)). Entries can also be changed in bulk ([editing cards](https://help.cardmarket.com/en/edit-cards-in-wants)), though that page does not name the filters.
- **API closed.** "Currently, we are not accepting applications", and existing holders may not share credentials with third-party apps. ([API help](https://help.cardmarket.com/en/cardmarket-api)) The terms describe an App Key for commercial developers that works after the user enters name and password, but it is given on request through that same closed API. ([terms, section 9](https://help.cardmarket.com/en/general-terms-and-conditions))

Copying text and opening a public page uses neither the API nor automation. The terms read contain nothing against it.

### Not confirmed

- **The address.** The help centre links to the Magic page, [`/en/Magic/Wants`](https://help.cardmarket.com/en/ShoppingWizard). `/en/OnePiece/Wants` follows the same pattern, and another project uses [`/de/Pokemon/Wants`](https://github.com/ThorfinnThor/cardfolio/blob/3ef69c008383cf58aaa79c149af9600c8db18870/src/domain/cardmarket-handoff.ts#L13). The One Piece address was not opened.
- **The language of a pasted line.** The help never says. The format shows no place for it, so the player probably sets it afterwards.
- **Japanese cards.** Cardmarket keeps [separate Japanese expansions](https://news.cardmarket.com/en/OnePiece/japanese-cards-and-expansions-on-cardmarket). "Any version" may include them, so the cheapest offers could be Japanese copies.
- **Names.** Whether punctuation must match exactly, or what happens if only the number is pasted. The help text writes `Monkey. D. Luffy`, while the [card in its picture](https://images.ctfassets.net/pjhgqryi6myh/3RNJWRiMY85QX4MxHKHajH/a153f2ca7f2b05a96865f6356ec6be88/one_piece_card_name_search.png) says `Monkey.D.Luffy`.
- **A list in the URL.** Nothing found in the help pages or in the projects read.
- **An Android app.** No official one appeared in web or Google Play searches. The link should therefore open in the browser, but this needs a phone to confirm.

## CardTrader

### API

- **It can create wishlists.** `POST /wishlists` "creates a new wishlist for the current user". Name and game id are mandatory; `public` is optional. (Search extract, [API reference](https://www.cardtrader.com/en/docs/api/full/reference))
- **Whose credentials.** A bearer token from the settings page of a CardTrader profile. (Search extract, [API reference](https://www.cardtrader.com/en/docs/api/full/reference)) No sign-in flow for third-party apps was found, so putting the list in a player's account needs that player's token. **The map rules that out.**
- **Two ways to give the cards.** (Search extract, [API reference](https://www.cardtrader.com/en/docs/api/full/reference))
  - Items, with fields such as quantity, blueprint id, name, expansion code, collector number, language and condition.
  - Text "in MTGA format", where "any line that does not match an existing blueprint will be silently ignored".
- **Name alone means any edition**, and a blueprint id means one printing. (Third party, [notes on the reference](https://github.com/wjaros/mtg-manager/blob/783ed1f22552d2d57099cebb1d06a504b477ff7a/docs/ideas/cardtrader.md), for Magic) One Piece reuses names across different Cards, so a name alone would not be enough there.
- **Limit.** 200 requests every 10 seconds. (Search extract, [API reference](https://www.cardtrader.com/en/docs/api/full/reference)) No maximum wishlist size was found.

### Terms

All from search extracts of the [terms of service](https://static.cardtrader.com/en/pages/terms-of-service):

- Third-party apps are expected: "CardTrader provides APIs for the development of apps using our data to create third-party services."
- Use without asking covers "handling your inventory on our personal site or other sale channels".
- Market APIs, "with site data, availability and pricing", are given on request, case by case.
- Users may not "crawl, scrape or spider" the sites without permission.

**Reading (an inference):** an app like Mazzo is not excluded, but creating wishlists for other people is not clearly covered by the consent given in advance. Ask CardTrader in writing before using the API. Copying text and opening a page needs no API.

### Website

- **An import exists.** "You can enter or import your wishlist and add them automatically." (Search extract, [CardTrader Zero](https://www.cardtrader.com/en-EU/pages/zero))
- **Address.** [`/en/wishlists/new`](https://github.com/ThorfinnThor/cardfolio/blob/3ef69c008383cf58aaa79c149af9600c8db18870/src/config/cardtrader.ts) opens the Shop Optimizer, where a list is built. (Third party)
- **Pasted format.** "Paste text" accepts lines like `2 Dream Trawler` and `Island (ELD)`. The same project later checked it by hand for Pokémon, found set codes and numbers unreliable, and dropped it. (Third party, [decisions of 2026-10-21](https://github.com/ThorfinnThor/cardfolio/blob/3ef69c008383cf58aaa79c149af9600c8db18870/docs/decisions.md))
- **One Piece.** A fan tool tells players to paste one same list into both shops, and shows `4 Monkey.D.Luffy (OP-01)` as CardTrader's style. That is weak evidence: it does not say how each line was matched. (Third party, [One Piece TCG Dex](https://sergii2337.github.io/one-piece-tcg-dex/))

### Not confirmed

- Which One Piece lines "Paste text" recognises, and whether it warns about the ones it drops.
- Whether a line with name and number means any version, and in which language.
- Whether the page works signed out, and any size limit.
- Whether the URL can carry a list. The only parameter seen is a referral code.
- An official Android app. None appeared in web or Google Play searches.
- CardTrader's help centre: no article about wishlists was found.

## To check in a browser

About ten minutes, on an Android phone, signed in to both shops.

1. Open <https://www.cardmarket.com/en/OnePiece/Wants>. Note whether it opens a browser or an app, and what it shows when signed out.
2. Create a list, add a deck list and paste the test below. Note what is matched, the version and the language of each entry, and whether Japanese offers appear.
3. Look at the address of the paste page.
4. Open <https://www.cardtrader.com/en/wishlists/new>, choose One Piece and "Paste text", and paste the same test. Note the same things, and whether dropped lines are reported.
5. If CardTrader does not match them, try `3 Nami (OP01) 016`, `3 Nami (OP-01)` and `3 OP01-016`. These are guesses.

```text
3x Nami OP01-016
1x Roronoa Zoro OP01-025
4x Monkey.D.Luffy OP03-070
1x Sanji P-034
```

## Decisions this leaves open

- **If CardTrader's paste fails for One Piece**: leave CardTrader out, link to each Card's page, or ask CardTrader for a sign-in flow or permission.
- **Quiet losses**: if CardTrader drops lines without saying so, Mazzo should tell the player to compare the number of cards.
- **Language**: whether to remind players to set it, since neither shop documents a default for pasted lines.
- **A shared public wishlist**: Mazzo's server could create one with its own token and open its link. Not recommended without CardTrader's permission: players' lists would sit in Mazzo's account, and whether another person can buy from one is unknown.
