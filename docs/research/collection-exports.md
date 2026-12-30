# What OP.TCG and Grandfolio can export

Research for [What OP.TCG and Grand Folio can export](https://github.com/Vukio-dev/Mazzo/issues/170), done on 2026-12-31. The latest versions then were OP.TCG 9.2 (Android and iPhone) and Grandfolio 1.0.9 (Android) and 1.0.10 (iPhone).

Nobody ran either app for this research. It uses only public pages: no APK was opened, no account was created and no private server was called. The last section says what to check on a phone.

## Answer

| | OP.TCG | Grandfolio |
|---|---|---|
| Exports the Collection | **No.** The developer said so in May 2026, and players were still asking for it in November | **Yes, as a CSV file**, from Profile, since 1.0.7 |
| Free or paid | Does not apply | Paid ("Pro") |
| iPhone | No export in any release note from 6.4 to 9.2 | Confirmed by the release notes |
| Android | No, by the developer's own reply on Google Play | Very likely, but no public page says it |
| Format | Does not apply | CSV. **Columns unknown**: no sample or description was found |
| Fits Mazzo's identity of a Printing | Does not apply | Unknown until someone sees a file. It should separate alternate arts and reprints, but its numbering may not be the English one |

So nothing was found in OP.TCG for Mazzo to read. Grandfolio has a file, for the players who pay there.

## Kinds of source

- **Primary**: the developer's own words, in a store listing, release notes, a reply to a review, their website, terms or privacy policy.
- **Player**: a review. It shows what that person found, on that date.
- **Inferred**: a conclusion of this research. No source says it.

## OP.TCG

By Lops TCG (Mikhael Lopez), France. [Google Play](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=en), [App Store](https://apps.apple.com/us/app/op-tcg/id6584513689), [website](https://optcg.app/).

### Confirmed

| Claim | Source |
|---|---|
| "There is currently no CSV export feature, as we focus on improving features directly inside the app." | Primary: reply of 2 May 2026 to a [review that asks for it](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=en&reviewId=341b6853-0bdf-4088-8269-b84ddd079787) |
| Players still missed it later: "it does not offer a way to export it" (28 September), "poderia ter uma forma de exportar em csv a coleção" (11 November) and "no data export function" (17 November 2026). | Player: [1](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=en&reviewId=34ce404c-a4ea-40ad-b2bc-df1151d1182a), [2](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=pt&reviewId=7cb77e69-b17c-4ecd-a8e9-cd2e55d79222), [3](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=en&reviewId=913d200c-9402-4d98-9689-dee5e6b9c060) |
| Paying did not add it: a subscriber asked for an Excel file in February 2026. | Player: [review in Italian](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=it&reviewId=b0a8e82d-ece7-4f88-9d79-08cf7b24e972) |
| No release note from 6.4 (June 2025) to 9.2 (December 2026) mentions exporting the Collection. | Primary: version history on the [App Store](https://apps.apple.com/us/app/op-tcg/id6584513689) |
| "Import and export" in the listing is about **decks**. They use the Egman format since 7.0, and can be exported as an image since 9.0. | Primary: the same version history and listing |
| Friends can browse each other's Collection, but inside the app. | Primary: the [website](https://optcg.app/), "Friends & trading" and FAQ |

The reviews are from before 9.2, which came out in December. Its notes do not mention an export either.

### Its terms

From the [terms](https://optcg.app/terms) of 26 May 2026 and the [privacy policy](https://optcg.app/privacy) of 13 November 2026:

- **Section 20.3 promises an export only if the service closes.** During a notice period of at least 90 days, players "will be able to export their collection and saved data in a usable format (e.g. CSV or JSON), via a feature provided in the Application or upon request".
- The privacy policy recognizes the right to data portability (GDPR, article 20) and answers by email within a month. So a player can ask for their data today. Which file they would get is not known.
- Sections 8.2, 16.1 and 21.6 forbid scraping, and reusing its card database, prices or decks for commercial purposes or in a competing service. Nothing says what a player may do with a copy of their own Collection.

### How it names Printings

This only matters if an export appears one day. On its public card pages:

- The language is separate from the Printing, as EN, FR and JP on one page ([example](https://optcg.app/cards/op07-023-caribou-r1/)).
- Some pages end in Bandai's suffix: [`op07-023-caribou-r1`](https://optcg.app/cards/op07-023-caribou-r1/) is `OP07-023_r1`, and [`op01-016-nami-p8`](https://optcg.app/cards/op01-016-nami-p8/) is the manga art of PRB-01, which is `OP01-016_p8` in English.
- Others use names of their own: [`op01-016-nami-st31`](https://optcg.app/cards/op01-016-nami-st31/), [`op01-016-nami-sp`](https://optcg.app/cards/op01-016-nami-sp/), and [`op01-016-nami-op1`](https://optcg.app/cards/op01-016-nami-op1/) for a "pre-errata" version. These need a table to match Mazzo's.
- In November 2024 the developer said that the "reverse" cards of PRB-01 are not listed apart, but marked in the information of the card ([reply](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=en&reviewId=22c62631-16e3-44a6-9295-c98637341182)).

## Grandfolio

By AristiDevs (Arístides Guimerá), Spain. The name is one word. [Google Play](https://play.google.com/store/apps/details?id=com.aristidevs.optcgtracker&hl=en), [App Store](https://apps.apple.com/us/app/id6798271181), [website](https://grandfolio.app/).

### Confirmed

| Claim | Source |
|---|---|
| "New: export your collection as a CSV file from Profile (Pro)". | Primary: notes of 1.0.7, 30 September 2026, in the version history on the [App Store](https://apps.apple.com/us/app/id6798271181) |
| What it sells there is the "Grand Line Pass": 4.99 USD a month, 34.99 USD a year or 34.99 USD for life. | Primary: the same page, "In-App Purchases" |
| It keeps quantity, condition and language for the entries of a Collection. | Primary: [privacy policy](https://grandfolio.app/privacy/), section 2, and [collection page](https://grandfolio.app/one-piece-tcg-collection-tracker/) |
| Alternate arts and reprints are separate entries: "Base, parallel, special, and reprint variants". | Primary: the same [collection page](https://grandfolio.app/one-piece-tcg-collection-tracker/) |
| Its catalogue is English and Japanese. | Primary: the "EN + JP database" label in the screenshots on [Google Play](https://play.google.com/store/apps/details?id=com.aristidevs.optcgtracker&hl=en) |
| Sharing a deck makes an image with a QR code and a link. That is a deck, not the Collection. | Primary: notes of 1.0.8 on the App Store, and "What's new" on Google Play |

### Inferred

- **"Pro" is the Grand Line Pass.** No page says it in those words, but it is the only thing the app sells on the App Store.
- **Android has the export too.** Google Play shows only the latest notes, which are about decks, so the line about the CSV is not there. But Android is on 1.0.9, a later number than the 1.0.7 that brought it to the iPhone, and both stores announce the decks with the same text. The developer's Gundam app also sells "CSV export" in its Pro version [on Google Play](https://play.google.com/store/apps/details?id=com.aristidevs.gdtcg&hl=en).
- **The file probably says which Printing each row is**, because the app keeps them apart. How it writes it is not known.

### Its terms

From the [terms](https://grandfolio.app/terms/) of 5 August 2026 and the [privacy policy](https://grandfolio.app/privacy/) of 14 October 2026:

- Neither mentions the CSV, or says what a player may do with their exported data.
- Sections 8 and 9 of the terms forbid copying, scraping or extracting datasets from the app's content, or making a competing database from it. They do not say whether that reaches a file that the app itself gives to the player.
- The privacy policy recognizes the right to a portable copy, by email.
- Without an account, the Collection is only on the phone.

### Matching it with Mazzo

Mazzo identifies a Printing by its language and Bandai's id ([ADR 0001](../adr/0001-printing-identity.md)), and today it has English Printings only. Each row would have to give this:

| Mazzo needs | What Grandfolio is known to keep | Risk |
|---|---|---|
| Language | Language of each entry | Japanese Copies have no Printing in Mazzo |
| Card number | Yes, such as `OP01-016` | None seen |
| Bandai's suffix (`_p1`, `_r1`) | A version of the Card. Its website names them "Standard", "Parallel 7 (alt art) · PRB01" or "Reprint in ST24" | **The number may not be the English one.** See below |
| Quantity | Yes | The same Printing may take several rows, one per condition, to be added up |

The risk is real, because the same number can mean another art in another language. On the website, the parallels of [`OP01-016`](https://grandfolio.app/cards/op01-016/) that came in PRB-01 and ST-31 are numbers 7 and 8. Bandai's ids, read from a [public copy of its lists](https://github.com/buhbbl/punk-records/tree/b093efc701d65e999e010bdbc0d69475ac740aeb), are:

| Nami `OP01-016` in | Grandfolio's website | Bandai, English | Bandai, Japanese and Asian English |
|---|---|---|---|
| PRB-01 | Parallel 7 | `_p8` | `_p7` |
| ST-31 | Parallel 8 | `_p9` | `_p8` |

Taking its "7" as `_p7` would give the player another Printing. The card number together with the product (PRB01, ST31) does find the right one in this example, but not always: a product can have several Printings of one Card, as EB-01 has of [`EB01-006`](https://grandfolio.app/cards/eb01-006/). It is not known whether the app and its CSV number them like the website.

## Not found

"Not found" does not mean that it does not exist.

- A real CSV from Grandfolio, its columns, separator or encoding.
- Any page about Grandfolio's export, other than those App Store notes.
- Whether Grandfolio has a free trial that includes it. The terms speak of a "trial or introductory offer" in general.
- Whether OP.TCG imports a Collection. One [player](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=en&reviewId=34ce404c-a4ea-40ad-b2bc-df1151d1182a) says so, but no official page does, and in September 2025 the developer spoke of it as [something they could do](https://play.google.com/store/apps/details?id=com.mikhaellopez.optcg&hl=fr&reviewId=5aae179c-6b9f-401d-90f1-b4a0680916b8).
- Plans to add an export to OP.TCG.
- Public code of either app, in a search of GitHub.

Not consulted: the developers' social networks and chat servers, and old copies of the pages, because the Internet Archive refused the requests. Google Play shows only a part of the reviews, and 133 of OP.TCG were searched, in 16 languages.

## What to check on a phone

### OP.TCG (free version)

1. Note the version in the settings.
2. Look for "export", "share", "CSV", "backup" or "download" in the profile, the settings, the Collection, the statistics, the binders and the favourite lists, including their menus. The "download" in the settings may be only the card images.
3. If a favourite list or a binder can be shared, share one with two cards and note whether it gives text, an image or a link.
4. Look at what OP.TCG PLUS offers before paying, in case it lists an export. If none of this appears, OP.TCG does not export.

### Grandfolio

1. **Before paying**: note the version, open Profile and look for the CSV export. Note its exact name, whether it asks for Pro, the price, and whether there is a free trial that includes it.
2. Add this Collection by hand. It does not matter whether the cards are really owned. With it, one file answers almost everything:

   | Card in Grandfolio | Copies | Mazzo's Printing | What it tells |
   |---|---|---|---|
   | `OP01-016`, English, regular | 2 | `OP01-016` | The simplest row |
   | `OP01-016`, English, regular, in another condition | 1 | `OP01-016` | Whether conditions make separate rows |
   | `OP01-016`, English, manga art of PRB-01 | 1 | `OP01-016_p8` | Whether it writes 7 or 8, or the product |
   | `OP01-016`, English, ST-31 | 3 | `OP01-016_p9` | The same |
   | `OP07-023`, English, regular | 1 | `OP07-023` | To compare with the next one |
   | `OP07-023`, English, reprint of ST-24 | 4 | `OP07-023_r1` | How it names a reprint |
   | `OP01-016`, Japanese, regular | 1 | None | How it names the language |
   | Any promo, `P-…` | 1 | Its own | How it names promos |

3. Export it. Note whether it saves a file or opens the share menu, the name and extension of the file, and whether other apps can receive it.
4. **Keep the original file**, without opening and saving it in a spreadsheet, which could change it. Then read it as text and note:
   - The header, and whether it changes with the language of the app (export once in Spanish and once in English).
   - The separator, the quotes and the encoding.
   - Which column identifies the Printing, and whether it is Bandai's id, an id of its own, a link to a picture or only a name.
   - Whether the language and the quantity have a column, and whether equal cards take one row or several.
   - Whether it includes wishlist cards or cards with 0 Copies.
5. Check whether it works without an account and without connection.
6. If an iPhone is at hand, export the same Collection there and compare the two files.
