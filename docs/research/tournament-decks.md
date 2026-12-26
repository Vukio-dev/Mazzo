# Where to get tournament Decks

Research for [#107](https://github.com/Vukio-dev/Mazzo/issues/107), done on 2026-12-26. **Measured** means counted in real responses that day, **read** means stated by the source, **inferred** means our conclusion. Nothing here is legal advice.

## Answer

Use the **[Limitless tournament platform API](https://docs.limitlesstcg.com/developer)**. It is free, needs no key, is documented for apps like this one, and gives everything the generator needs. Its weak point is volume, because the biggest organiser takes its lists down after a few days. The others published 364 complete lists in the last three months, but only 32 in the last one, mostly from small events. That may be too few for the generator to find something close to every Collection (inferred).

So it is worth asking two better-stocked sources, which need a yes from their owners first: **ChinoizeCup** (that same organiser) and **One Piece Top Decks**. Do not read either in a job until they answer.

## Comparison

| Source | Recent Decks | Region | Job can read it? | Terms |
|---|---|---|---|---|
| [Limitless platform API](https://docs.limitlesstcg.com/developer/tournaments) | 364 lists in 3 months, without ChinoizeCup | Online and local events, mostly outside Japan (inferred) | Yes: JSON, no key, 50 requests per 5 minutes | Open API; nothing about storing or crediting |
| [ChinoizeCup Stats](https://chinoizecupstats.com/decklists) | 1,500 entries in OP18 | Online | HTML only; `robots.txt` bars `/api/` | No reuse terms: ask |
| [One Piece Top Decks](https://onepiecetopdecks.com/deck-list/) | 342 English and 320 Japanese in the current set | Both, in separate pages | One HTML table per set; `robots.txt` allows it | No reuse terms: ask |
| [Limitless One Piece database](https://onepiece.limitlesstcg.com/tournaments) | None since 26 July 2026 | Official Regionals and Treasure Cups | HTML only, no documented API | No reuse terms |
| [TopDeck.gg API](https://topdeck.gg/docs/tournaments-v2) | Unknown: needs a key | Unknown | JSON, free key with an account | Clearest terms: credit and link required |

## Limitless platform API

**Fields** (measured):

- `GET /api/tournaments?game=OP` gives the event's id, name, date, number of players and `format`.
- `GET /api/tournaments/{id}/standings` gives, for each player, `placing`, `record` (wins, losses, ties), `deck` (the Leader, such as `OP17-039`) and `decklist`: one `leader` plus `character`, `event` and `stage`, each Card with `set`, `number` and `count`. `set` + `-` + `number` is Mazzo's Card number.

**How much and how recent** (measured):

- The newest event was from 23 December. There were 130 events since 26 September.
- Of those, 39 are ChinoizeCup and 91 are not. The 91 gave 364 complete lists, 315 of them different, from 37 events. Only 6 of those events had 16 lists or more. Since 26 November there were just 32 lists, from 3 events.
- All 515 lists read had a Leader and exactly 50 other cards.

**ChinoizeCup's lists disappear** (measured). It had 3,068 of the entries in those three months, but only its two latest events, 3 and 4 days old, still had lists. The other 10 from the last month had none, nor did any of its older ones sampled back to October 2025. Three large events by other organisers from the same period kept all of theirs. Its [event page](https://play.limitlesstcg.com/tournament/6b2262b10b0fde77631df216/details) sends people to ChinoizeCup Stats instead, so the organiser seems to remove them on purpose (inferred). A daily job could copy them in time, but it would be keeping what the organiser withdraws. Ask first.

**Format** (measured). `format` is `EXTRA` for Extra events and usually `null` for the rest, which the site shows as "Standard format". One small event named "EGB", Bandai's [Extra Grand Battle](https://en.onepiece-cardgame.com/events/extra-grand-battle-l-2026.html), also had `null`. There is no field for English or Japanese rules. Some events are not One Piece at all: two were named "Gundam". So check every list against the Catalogue and `DeckChecker` instead of trusting `format`.

**Common and successful** (measured). `deck` and `record` are there even when the list is gone, so each Leader's share and win rate can be computed from every entry: 1,138 in the last month. Exact lists rarely repeat, so popularity means something for a Leader, not for a list. Many Leaders have a tiny sample: of the 33 in the last month's 183 lists, 22 had fewer than 5.

**Terms** (read):

- The [docs](https://docs.limitlesstcg.com/developer) say no key is needed, show third-party sites built on the data, and give "analyzing trends in decklists" as a use. A key is only for a higher limit, webhooks or the deck rules.
- The [terms of service](https://play.limitlesstcg.com/tos) say other users "may also use Your Content subject to these Terms". They do not mention the API, scraping, storing or credit.
- So storing the lists on Mazzo's server is not forbidden, but not expressly granted either (inferred). A short mail to `contact@limitlesstcg.com` would settle it.

**Stability**. The API has no version, promises no uptime and the terms offer the service "as is" (read). `play.limitlesstcg.com/robots.txt` does not exist (measured).

## Sources that need permission

**ChinoizeCup Stats** gets its data [from Limitless](https://chinoizecupstats.com/about) and keeps it. It groups Decks by Leader with [win rate, share and tiers](https://chinoizecupstats.com/methodology). It has no terms page (measured). Contact is through the ChinoizeCup Discord.

**One Piece Top Decks** has the best events: Regionals, Treasure Cups and Japanese shop events, up to 20 December. Each row has the list as text (`1nOP18-001a4nOP13-016…`), date, country, player, placing and event (measured). 657 of the 662 rows add up to 50 cards plus a Leader. It mostly lists top finishes, so it shows what wins, not what is common (inferred). There is one page per set and region, whose address must be added by hand. The [site](https://onepiecetopdecks.com/) shows no licence. In the EU, copying a substantial part of a database can need its maker's permission ([Directive 96/9/EC, article 7](https://eur-lex.europa.eu/eli/dir/1996/9/oj)), and `robots.txt` is not one. Contact: [form](https://onepiecetopdecks.com/contact-us/).

**TopDeck.gg** requires creating an account and a key (without one, the API answers 401). Its [developer terms](https://topdeck.gg/developer-terms) allow showing public event data with a visible credit and link, ask to keep only what the app needs, and forbid selling it or putting the key in an app. We did not sign up, so whether it has enough One Piece Decks is unknown.

## Discarded

- **Bandai**: its [recommended Decks](https://en.onepiece-cardgame.com/feature/deck/) are not tournament results, and the site says that "all images, text and data on this website may not be reproduced without permission".
- **gumgum.gg**: its `robots.txt` bars `/api/` and `/event/`.
- **onepiece.gg, Card Kaizoku, Sealed Dex, TopDecked and Egman's deck builder**: they block AI crawlers or reserve rights in `robots.txt`. Not read further.
- **Open datasets**: two web searches found card data only, no tournament Decks.

## How to use it

- A daily job reads the new events and their standings. At 1 or 2 new events a day it stays far below the limit.
- Keep the Leader, Cards, quantities, placing, record, number of players, date, event name and link. Leave out player names, usernames and countries: the generator does not need them.
- Credit "Tournament data: Limitless" with a link to the event. Nobody requires it, but it is fair and shows where a Deck comes from.
- Remove repeated lists and those that are not Legal today, and keep the last good data if the job fails.
- Expect some Cards that the Catalogue lacks, if an event allows sets not yet out in English.
