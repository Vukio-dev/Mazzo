# The deck codes of oplaytcg.com

Research for [issue #56](https://github.com/Vukio-dev/Mazzo/issues/56). Checked 2026-12-24. This is not legal advice.

## Conclusion

**The code holds the whole Deck. A phone can read and write it alone, without the site's server.**

- It carries the Leader and, for each Card, the card number and the quantity. It has no name, Format or Printing in the codes seen.
- The encoding below was rebuilt and tested here with three real codes. Each one gave a Leader and exactly 50 cards, passed its checksum, and came out identical when encoded again.
- OPlayTCG does not document it, as far as this research found. It already changed once, so it can change again.
- The site says it also imports lists from other sites, but which text formats is not confirmed.
- **The site refused this research.** Its terms and its own JavaScript were not read. No paste into the site was tried.

## How this was checked

Two requests were made to the site, and then no more:

- [`/robots.txt`](https://oplaytcg.com/robots.txt) answered. It disallows the whole site for several AI crawlers, `ClaudeBot`, `Claude-Web` and `anthropic-ai` among them. For everyone else it disallows `/api/`, `/decks`, `/profile` and `/admin/`, among others.
- The [home page](https://oplaytcg.com/) answered 403 with a Cloudflare "you have been blocked" page.

Everything else comes from other public sources: open source projects, a GitHub issue, and search results. What is marked "search result" was read as a search engine showed it, not on the page itself.

## Confirmed

"Confirmed" here means tested against real codes, or read directly at the source linked.

### The link and the code

A shared deck is `https://oplaytcg.com/deck-builder?d=<code>`, sometimes followed by `&s=copy` ([issue in OPlay-tcg-plus](https://github.com/NomakCooper/OPlay-tcg-plus/issues/1)). The meaning of `s` is unknown.

The bit layout comes from a third-party decoder, [OPTCG-CLAUDE, `oplaytcg.ts`](https://github.com/LudovicLDigital/OPTCG-CLAUDE/blob/5751d362652db31353fe182b6e3d0864ed070e2d/src/lib/oplaytcg.ts).

### Version 2, the current one

`2` + payload + one check character.

The payload is a string of bits, most significant first, cut in groups of 6. Each group is one character of `A-Z a-z 0-9 - _` (the base64url alphabet, values 0 to 63). It is not base64 of bytes. Zeros fill the last group.

| Field | Bits | Value |
|---|---|---|
| Has a Leader | 1 | `1` if a Leader follows |
| Leader | 21 | family (4), set (7), number (10) |
| Number of entries | 7 | distinct Cards, without the Leader |
| Each entry: same set as the previous Card | 1 | `1` = yes, then family and set are left out |
| Each entry: family | 4 | 0 `OP`, 1 `ST`, 2 `EB`, 3 `PRB`, 4 `P` |
| Each entry: set | 7 | `13` for `OP13`; 0 for `P` |
| Each entry: number | 10 | `67` for `OP13-067` |
| Each entry: quantity | 2 | Copies minus 1, so 1 to 4 |

The first entry compares its set with the Leader's.

Check character, over the payload without the leading `2`: start with `t = 7`; for each character `t = (31 * t + its ASCII code) mod 4093`; the result is character `t mod 64` of the alphabet.

In the three real codes the entries are in ascending order of card number, as text (`EB`, `OP`, `P`, `PRB`, `ST`).

### Tests with real codes

| Code published in | Leader | Entries | Main | Checksum | Encoded again |
|---|---|---|---|---|---|
| [OPlay-tcg-plus issue 1](https://github.com/NomakCooper/OPlay-tcg-plus/issues/1) | OP13-003 | 16 | 50 | Correct | Identical |
| [OPlayTCG's post on Threads](https://www.threads.com/@oplaytcg/post/DhJakxwNWj0/video-shanks-gets-new-support-from-eb-a-new-shanks-eb-and-lucky-roux-a-real-match/) (search result) | OP09-001 | 17 | 50 | Correct | Identical |
| [OPTCG-CLAUDE's test](https://github.com/LudovicLDigital/OPTCG-CLAUDE/blob/5751d362652db31353fe182b6e3d0864ed070e2d/src/lib/oplaytcg.test.ts) | EB05-010 | 22 | 50 | Correct | Identical |

The first is the strongest evidence. Its issue also lists 9 Cards that another tool read from the deck on the page, and all 9 match in number and quantity. The full decoding:

```text
2gNAMgIIA-IMEXCRAJASjtAGgOxB4hsROJHEviZAIAGkADXBJADhKgGgA

Leader OP13-003
4 EB04-007   4 EB06-034   2 EB06-036   3 OP09-004   3 OP09-118   2 OP13-007
4 OP13-065   2 OP13-067   4 OP13-068   4 OP13-072   4 OP13-075   3 OP13-076
2 OP16-003   3 P-107      4 ST18-001   2 ST21-003
```

Together the three codes cover the five families, sets with and without a number, repeated and new sets, and quantities 1 to 4.

### Worked example

Computed here, not taken from the site. Leader OP01-001 with 4 OP01-016, 4 OP01-025, 1 P-001 and 2 ST01-012 (an unfinished Deck, to keep it short):

```text
Leader     1 0000 0000001 0000000001      has a Leader, OP, 1, 1
Entries    0000100                        4
OP01-016   1 0000010000 11                same set, 16, 4 Copies
OP01-025   1 0000011001 11                same set, 25, 4 Copies
P-001      0 0100 0000000 0000000001 00   new set, P, 0, 1, 1 Copy
ST01-012   0 0001 0000001 0000001100 01   new set, ST, 1, 12, 2 Copies
Fill       00000

In sixes   100000 000001 000000 000100 001001 000001 000011 100000 110011
           100100 000000 000000 000010 000001 000000 100000 011000 100000
Payload    gBAEJBDgzkAACBAgYg
Check      u
Code       2gBAEJBDgzkAACBAgYgu
```

### No sign that a server is needed

The three codes were decoded offline, with nothing but the code. So the server is not needed to read one, and Mazzo would not have to call `/api/`.

## Not confirmed

- **That the site accepts a code written by Mazzo.** Identical re-encoding makes it likely, but nobody pasted one. This takes a person a minute in a browser.
- **More than 4 Copies of a Card.** Two bits cannot say 5. The [third-party decoder](https://github.com/LudovicLDigital/OPTCG-CLAUDE/blob/5751d362652db31353fe182b6e3d0864ed070e2d/src/lib/oplaytcg.ts#L60-L67) reads a second form for this: family 15, length minus 1 (5 bits), the card number in 7-bit ASCII, and the quantity in 7 bits. No real code with it was found. It matters for Cards whose text allows any number of Copies.
- **Other families.** The same decoder reads family 14 as a prefix spelled out: length minus 1 (2 bits), then 5 bits per letter. No real code with it was found.
- **Printings.** The three codes have none. Whether a code can carry an alternate art, perhaps in the spelled-out form, is unknown.
- **Whether entries must be in order.** Writing them sorted, as the real codes are, avoids the question.
- **Version 1, the old one.** According to the same decoder, it is `1` + base64url of `LEADER|4xOP01-001,2xOP01-002`. No real code was found.
- **Plain text.** The [changelog](https://oplaytcg.com/en/changelog) (search result, v1.15.0, 2026-12-07) says the new code is shorter and on one line, that import also accepts lists from other sites, and that earlier links and QR codes still work. It was not seen which formats those are. `4xOP01-016` lines are only a guess.
- **Plain text out.** Two community extensions exist only to copy a deck from the page as text ([OPlay-tcg-plus](https://github.com/NomakCooper/OPlay-tcg-plus), [oplaytcg-deck-exporter](https://github.com/MarcosSarges/oplaytcg-deck-exporter)). That suggests the site did not export text when they were written, but does not prove it.
- **How the site itself encodes.** Its JavaScript was not read, so "in the browser" is not proven. For Mazzo it makes no difference.
- **Terms and public API.** The terms were not read and no search result showed them. No public API was found; robots.txt disallows `/api/` to every crawler. [open-optcg](https://github.com/daavoo/open-optcg/blob/8ac62d53db1804cae065645607bc2d3e69806def/tools/oplaytcg/README.md) says its use of the site was built with the operators' permission, so they can be asked.

## What this means for Mazzo

- Read and write version 2 on the phone. Never contact the site: copy the code, or let the player open the link in their browser.
- Check the version digit and the check character before reading, and refuse anything else with a clear message. If the site moves to a version 3, only this part stops working.
- Write our own code from the layout above. The project that revealed it has no licence file, so its code should not be copied.
- An imported code has no Deck name and may contain Cards that Mazzo does not know yet.
- Before release, a person should paste a code from Mazzo into the site, and try one Card with more than 4 Copies and one alternate art.
