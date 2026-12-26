# Where to get cards before Bandai's list has them

Research for [issue #106](https://github.com/Vukio-dev/Mazzo/issues/106), checked on 2026-12-26 with EB-06 (East Blue, 67+1 cards, out on [2027-01-29](https://en.onepiece-cardgame.com/products/eb06.html)). **Measured**: counted in a response that day. **Read**: stated by the linked page. **Inferred**: my conclusion.

## Answer

- **Bandai has no readable EB-06 data yet.** Its card lists have no EB-06, and the previews are pictures on X.
- **The best data a job can read is [TCGCSV](https://tcgcsv.com/docs)**: 25 EB-06 cards in English, with every field and the full text. Technically it is ready. Its rights are not: it republishes TCGplayer's catalogue, and TCGplayer's terms seem to forbid that use. A person has to read them.
- **Typing by hand is realistic**, because Bandai shows about one card a day. It is also the only route that depends on no fan site or shop.
- **Suggested (inferred):** a small file kept by hand, filled from Bandai's previews. TCGCSV can feed it later if its terms turn out fine. In both cases a person approves each card.
- **The gap is about 8 weeks per Set.** EB-06 previews began on Nov 29; the official list should have the Set around Jan 22.

## Sources, for EB-06

| Source | Cards | Form | Speed | May a job use it? |
|---|---|---|---|---|
| Bandai card lists: [EN](https://en.onepiece-cardgame.com/cardlist/), [JP](https://www.onepiece-cardgame.com/cardlist/), [Asia](https://asia-en.onepiece-cardgame.com/cardlist/) | 0 (measured) | HTML | 7 days before release | No robots.txt (404). The footer forbids reproduction without permission |
| Bandai product pages: [EN](https://en.onepiece-cardgame.com/products/eb06.html), [JP](https://www.onepiece-cardgame.com/products/eb06.html) | 0 (measured) | HTML | Not useful so far | Same |
| Bandai on X: [JP](https://x.com/ONEPIECE_tcg), [EN](https://x.com/ONEPIECE_tcg_EN) | 19 up to Dec 17, plus Koby on Dec 18 ([read in a shop's article](https://samuraiswordtokyo.com/blogs/news/one-piece-eb-06-east-blue-revealed-cards-luffy-yasopp-makino), X not opened) | Pictures marked SAMPLE | The origin | Not checked. A person can read them |
| [punk-records](https://github.com/buhbbl/punk-records), Mazzo's source | 0 in 7 languages (measured) | JSON | Same as Bandai's list | Already used |
| **[TCGCSV](https://tcgcsv.com/tcgplayer/68/24946/products)** | **25** (measured) | JSON, one file per Set | 0 to 4 days after the preview | TCGCSV: [yes, once a day from a backend](https://tcgcsv.com/docs). TCGplayer: probably not, see below |
| [OPTCG Records](https://optcgrecords.com/sets/EB-06) | 26 (measured) | Web page and [API](https://optcgrecords.com/api-docs) | Typed by hand, dates unknown | Unclear: [the terms](https://optcgrecords.com/about) allow the API, but its [robots.txt](https://optcgrecords.com/robots.txt) disallows `/api/`. I did not call it |
| [GrandUMI](https://github.com/corazon1999/GrandUMI), a Chinese simulator | 30 (measured) | JSON in git, in Chinese | Batches, 5 since Nov 30 | No licence, so no |
| [OPTCG API](https://optcgapi.com/) | 0 (measured, 404) | JSON | Unknown | Not useful here |
| [Limitless](https://onepiece.limitlesstcg.com/cards) | Set not listed (read) | HTML | Unknown | Not useful here |
| oplaytcg.com | Not opened: it blocks AI crawlers | Unknown | Unknown | See "What only a person can do" |

Other GitHub repos with EB-06 cards ([foilio-catalog](https://github.com/sadesuu/foilio-catalog), [op-tcg-overlay](https://github.com/luciidcreates-bit/op-tcg-overlay), mai-collector) hold only names, rarities or a few numbers. Their ids point to TCGplayer, so they are no extra evidence. The GitHub search may miss repos.

Not checked: the Chinese and Korean official card lists, Discord, Reddit, and API TCG (its robots.txt disallows `/api/`).

## How soon

- **Official list:** the first commit in punk-records is 7 days before the English release for OP-17, EB-05, OP-18 and ST-37 (measured in [its history](https://github.com/buhbbl/punk-records/commits/main/english/packs.json)). Bandai's Japanese and Asian lists give no head start for EB-06.
- **Previews:** Nov 29 for the Leader, then one card a day ([read](https://samuraiswordtokyo.com/blogs/news/one-piece-eb-06-east-blue-revealed-cards-luffy-yasopp-makino)). At that pace not all 68 are shown before the official list arrives (inferred).
- **TCGCSV:** comparing its `modifiedOn` dates with the preview dates gives 0 to 4 days. It rebuilds [once a day, around 20:00 UTC](https://tcgcsv.com/).

## How reliable

**Numbers and stats.** 37 different EB-06 numbers appear across TCGCSV, OPTCG Records and GrandUMI, and 18 are in all three. Cost, power and counter agree wherever a number appears in two or more, with **one exception**:

| EB06-004 | Name | Cost | Power | Rarity |
|---|---|---|---|---|
| [OPTCG Records](https://optcgrecords.com/cards/EB06-004) | Higuma | 1 | 1000 | R |
| GrandUMI | Morgan (摩根) | 5 | 6000 | C |

At least one is wrong, and neither is in TCGCSV. So a number alone does not prove a card.

**Texts.** I compared TCGCSV with the official English list for 214 released cards (EB-05, OP-18, ST-37, ST-38). This measures it after release, so previews may be worse.

- 31 texts differ in more than punctuation or formatting: 17 lack the Trigger, 11 lost a minus sign ("give −2000 power" became "give 2000 power"), and 3 have typos.
- One cost differs: EB05-031 is 5 in TCGCSV and 4 in the official list.
- It writes power 0 where punk-records has nothing.
- EB-06 already has a typo: "trash 2 cards fron from your hand" (EB06-009).

## Official previews and leaks

- **Official previews** are cards that Bandai shows itself. The 19 above are, according to the shop's article, which links each X post. All of them are in TCGCSV, which has 6 more: Koby, also shown on X, and 018, 028, 035, 046 and 056, whose posts I did not confirm.
- **Unclear origin:** 12 numbers are in OPTCG Records or GrandUMI but not in TCGCSV: 002, 004, 011, 012, 015, 020, 026, 027, 036, 047, 053 and 062. GrandUMI cites a [shared Tencent table](https://github.com/corazon1999/GrandUMI/tree/main/changelog-cache/published) and, for one card, a photo from a chat group. They may come from magazines, events or leaks: **I could not tell**.
- **A sign that not all are Bandai's X posts:** GrandUMI had EB06-018 on Dec 17, and TCGCSV on Dec 21 (measured).
- **Risk (inferred, not legal advice):** repeating a preview adds little to what Mazzo already does with official texts. Publishing a leak shows what Bandai has not, and is more likely to bring a complaint. I found no Bandai rule about leaks or card texts in apps. Its [IP notice](https://en.onepiece-cardgame.com/news/02_382.html) is about selling copied goods, but the site forbids reproducing its text without permission.

So only cards that Bandai has shown should enter, each with a link to where it showed them.

## TCGplayer's terms

TCGCSV says [permission is implicit](https://tcgcsv.com/faq), but the data is TCGplayer's. TCGplayer's [terms](https://help.tcgplayer.com/hc/en-us/articles/205004918) and [API terms](https://help.tcgplayer.com/hc/en-us/articles/360061115874) answered 403, and I did not go around it. A search engine's summary says they forbid scraping without permission, and also using data that a third party collected that way. **Not verified.**

## Telling a fake apart, and matching the official card

- **Accept a card** only with a link to Bandai's own preview. Agreement between fan sites is weak evidence, because they may copy each other.
- **Match by card number**, which is what identifies a Card in Mazzo. When punk-records brings that number, its data replaces everything.
- **Warn a person** if the official name differs from the typed one: the number was wrong or the card was fake.
- **Delete, do not keep**, a card whose number is still missing once the official list has its Set.

What the code does today (read in this repo):

- `build.py` keeps every Card of the previous file, even with no Printing. An Unreleased card put in `catalogue.json` would **stay forever**, also a fake one. It needs its own file or an explicit rule.
- `build.py` rejects a card without picture, rarity or product, so these cards cannot go through the same checks.
- The app lets Standard allow a Card that has no block (comment in `Catalogue.kt`). An Unreleased card would therefore look Legal unless something stops it.

## By hand

Realistic. EB-06 brought 25 cards in 25 days (measured in TCGCSV). Each needs about ten short fields and the text, and the English preview has them all. A few minutes per card is a guess, not a measurement. The costs are real: someone must do it most days for about 8 weeks per Set, and the next one, OP-19, is due on [2027-03-05](https://tcgcsv.com/tcgplayer/68/groups). Doing it weekly also works, if players accept the delay.

## What only a person can do

1. Read TCGplayer's two terms pages above, and ask TCGplayer if they are unclear.
2. On oplaytcg.com: how many EB-06 cards it has, whether they show number, stats and text, whether it names its source, and whether its terms or its owner allow reuse. Then ask the owner.
3. Open Bandai's X posts and confirm two or three cards against TCGCSV.
4. Find out where EB06-004 comes from, if fan sources are ever to be used.
