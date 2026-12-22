# Card scanning options on mobile

Research for [issue #3](https://github.com/Vukio-dev/Mazzo/issues/3). Checked on 2026-12-22.

## Conclusion

**Read the card number with on-device OCR, then let the player confirm the Printing from the few that share that number.**

- OCR of the card number identifies the *card*, offline, at no cost, on Android and iOS. It can never identify the *Printing* on its own, because Printings of a card share the number.
- Image matching can rank those Printings when the illustration differs. It is a useful second step, not a replacement for the picker.
- **No front-of-card method can be relied on for every Printing.** Some reprints show the same illustration, number, rarity and block icon as the original in Bandai's own images. The player has to choose.
- Third-party services need a connection and an API key, and none of those checked documents telling One Piece Printings apart.
- In the English catalogue, 61% of card numbers have a single Printing, so for them the number settles it.

Accuracy on real photos (sleeves, foil, glare, poor light) is **not known**. It needs a test with physical cards; see [Open questions](#open-questions).

## Comparison

| Approach | Offline | Android / iOS | Cost | Licence | Same-number Printings |
|---|---|---|---|---|---|
| OCR: ML Kit | Yes | Both | Free | Proprietary, Google terms | No |
| OCR: Apple Vision | Not confirmed here | iOS 13+ only | Part of iOS | Apple SDK | No |
| OCR: Tesseract, PaddleOCR | Yes, if embedded | Needs own integration | Free | Apache-2.0 | No |
| Image matching on device | Yes, with the index on the device | Both | Free to run; the image index must be built | Depends on the model | Partly: only if the front looks different |
| Ximilar | No | Any (web API) | From EUR 59/month | Commercial | Not documented |
| CardSight AI | No | Any (web API) | Free up to 750 calls/month | Commercial, restrictive terms | Beta feature, launched for baseball only |
| Generic cloud OCR or vision model | No | Any (web API) | Free tier, then per use | Commercial | OCR: no. Vision model: untested |

## What is printed on the card

Measured on Bandai's [English card list](https://en.onepiece-cardgame.com/cardlist/) (all 64 series filters). It gives each Printing its own ID: the card number, plus a `_pN` or `_rN` suffix.

| Measure | Value |
|---|---|
| Printings listed | 5,187 |
| Distinct card numbers | 3,004 |
| Numbers with one Printing | 1,826 (61%) |
| Numbers with several Printings | 1,178, covering 3,361 Printings |
| Most Printings for one number | 11 (`OP07-021`) |
| Entries with an `_r` suffix | 412, across 377 numbers |

The bottom-right corner shows the card number, the rarity and the block icon. Those extra marks help little:

- Among the 3,361 Printings that share a number, listed rarity plus block icon singles out only 225 (7%).
- **Block icon:** it follows the release period, and only some reprints get an updated one ([Bandai](https://en.onepiece-cardgame.com/topics/013.php)).
- **Star above the rarity:** present on [`OP01-016_p8`](https://en.onepiece-cardgame.com/images/cardlist/card/OP01-016_p8.png), absent on [`OP01-016_p1`](https://en.onepiece-cardgame.com/images/cardlist/card/OP01-016_p1.png), which also has alternate art. A missing star therefore proves nothing.

### Three kinds of same-number Printing

1. **Different illustration.** Image matching has something to work with. Example: [`OP01-016`](https://en.onepiece-cardgame.com/images/cardlist/card/OP01-016.png) and [`OP01-016_p8`](https://en.onepiece-cardgame.com/images/cardlist/card/OP01-016_p8.png).
2. **Same illustration, small printed mark.** `EB01-043` [`_p2`](https://en.onepiece-cardgame.com/images/cardlist/card/EB01-043_p2.png), [`_p3`](https://en.onepiece-cardgame.com/images/cardlist/card/EB01-043_p3.png) and [`_p4`](https://en.onepiece-cardgame.com/images/cardlist/card/EB01-043_p4.png) differ by a "Finalist" or "Champion" stamp. Matching the whole picture will tend to miss this; the stamp area must be checked.
3. **No difference found in the official image.** [`OP07-023`](https://en.onepiece-cardgame.com/images/cardlist/card/OP07-023.png) (OP-07) and [`OP07-023_r1`](https://en.onepiece-cardgame.com/images/cardlist/card/OP07-023_r1.png) (ST-24) show the same art, number, rarity and block icon. The physical cards may differ in foil or finish; the images cannot show that.

### How common is shared artwork?

A random sample of 60 numbers with several Printings was compared, using the upper artwork area of the official images. Two numbers were dropped because their images failed to load.

- In **22 of 58** numbers, at least two Printings had nearly identical artwork (correlation of 0.95 or more).
- All **17** pairs of an original and its `_r` entry scored above 0.94.

This is a rough estimate from clean renders. It measures how alike the artwork is, not how accurate a scanner would be. Bandai also warns that its images [may differ from the actual product](https://en.onepiece-cardgame.com/cardlist/).

## Approaches in detail

### On-device OCR

**ML Kit Text Recognition v2** is the best fit.

- Free, on-device and [available offline](https://developers.google.com/ml-kit/guides), on Android (API 23+) and iOS.
- Android: the bundled model adds about 4 MB per script and architecture. The unbundled one adds about 260 KB but [returns nothing until Google Play services has downloaded it](https://developers.google.com/ml-kit/vision/text-recognition/v2/android). Offline-first points to the bundled model.
- iOS: the model is bundled and adds [about 38 MB per script](https://developers.google.com/ml-kit/vision/text-recognition/v2/ios).
- Characters should be [at least 16x16 pixels](https://developers.google.com/ml-kit/vision/text-recognition/v2/android), and poor focus hurts. The number is tiny, so the scan screen should guide the player to fill the frame.
- Images stay on the device, but ML Kit [sends usage metrics to Google](https://developers.google.com/ml-kit/terms), and the app must tell its users. This matters for store publication.
- Cross-platform wrappers exist for [Flutter](https://pub.dev/packages/google_mlkit_text_recognition) (MIT, iOS 15+) and [React Native](https://www.npmjs.com/package/@react-native-ml-kit/text-recognition) (MIT).

Alternatives:

- **Apple Vision:** [text recognition from iOS 13](https://developer.apple.com/documentation/vision/vnrecognizetextrequest). iOS only, so it would mean a second implementation.
- **[Tesseract](https://github.com/tesseract-ocr/tesseract)** and **[PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR):** Apache-2.0, without Google's terms, but more integration work. Not tested.

The number has a strict format (such as `OP01-016`, `ST10-005`, `P-055`), so a result can be checked against the local catalogue. That rejects impossible readings, but not a misread that is another valid number. Showing the card's name and picture covers that case.

### On-device image matching

The app turns the photo into a vector and compares it with vectors of the catalogue images.

- [MediaPipe Image Embedder](https://developers.google.com/edge/mediapipe/solutions/vision/image_embedder) runs on Android and iOS and includes cosine similarity. Google reports 4 to 10 ms on a Pixel 6. The [code is Apache-2.0](https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE); the licence of the downloadable model files was not checked.
- [DINOv2](https://github.com/facebookresearch/dinov2) is an Apache-2.0 alternative; its smallest model has 21 M parameters. It would need conversion for mobile.
- Avoid MobileCLIP by default: the code is MIT, but [the models use Apple's research terms](https://github.com/apple-aiml-research/ml-mobileclip#license).
- Apple Vision has [image feature prints](https://developer.apple.com/documentation/vision/vngenerateimagefeatureprintrequest), on Apple platforms only.

Running it **after** OCR is much easier than running it alone: it ranks at most 11 candidates instead of 5,187.

Limits:

- It cannot separate kind 3 above, and is weak on kind 2.
- Reference images are needed. Bandai's carry a "SAMPLE" watermark, and its site says images [may not be reproduced without permission](https://en.onepiece-cardgame.com/cardlist/). Whether shipping only vectors is acceptable is a legal question this research does not answer.
- The index must be updated with every set.

### Third-party recognition services

All of them need a connection, so at most they could be an optional extra to an offline-first app. Their keys should sit behind the backend, not in the app.

**Ximilar**

- Supports One Piece. The [documented One Piece output](https://docs.ximilar.com/taxonomy/collectibles) includes set, card number and a foil / non-foil tag. It lists no rarity or alternate-art value.
- The API returns a best match [plus alternatives](https://docs.ximilar.com/collectibles/recognition). Whether these separate Printings is not documented.
- Requires the [Business 100K plan or higher](https://docs.ximilar.com/collectibles/recognition): [EUR 59/month before VAT, 10 credits per card](https://www.ximilar.com/pricing/), so about 10,000 cards a month. This does not fit a near-zero budget.

**CardSight AI**

- [Supports One Piece](https://github.com/CardSightAI/cardsightai-sdk-node) and [reports the printed language](https://cardsight.ai/documentation).
- Parallel detection is [in beta and has launched for baseball](https://github.com/CardSightAI/cardsightai-sdk-node#parallel-variant-detection-beta). Nothing found says it works for One Piece.
- [Free for 750 calls/month, then USD 14.95/month for 5,000](https://cardsight.ai/pricing).
- [The terms](https://cardsight.ai/terms) allow only short-term caching, forbid using the service to build a standalone card database, and let CardSight train on uploaded images. Get legal clarity before using it for a stored Collection.

**Generic cloud services**

- [Google Cloud Vision](https://cloud.google.com/vision/pricing) text detection: 1,000 images a month free, then USD 1.50 per 1,000. It has the same limit as on-device OCR, without working offline.
- A multimodal model such as [Gemini Flash-Lite](https://aistudio.google.com/docs/pricing) has a free tier, whose data is used to improve Google's products. Its ability to tell Printings apart is untested.

### Existing open-source scanners

A GitHub search found small One Piece projects, none established enough to adopt. One example, [OPtcgScanner](https://github.com/gonzalocibeira/OPtcgScanner), uses the same first step: OCR of the card code, then a lookup.

## Suggested flow for v1

1. OCR reads the number; the app checks it against the local catalogue.
2. One Printing: preselect it.
3. Several Printings: show their pictures and let the player pick. Never save a guess silently.
4. No reading: fall back to manual entry.

Leave image matching for later, as a way to sort step 3, once a test shows it helps.

Even with one listed Printing, the card may be missing from the catalogue or in another language, so the player should still be able to change it.

## Open questions

- **OCR accuracy** on physical cards: sleeves, foil, glare, low light, light text on colour.
- **Ranking accuracy** of image matching on real photos, especially stamps and foil.
- **Physical differences** between an original and its `_r` reprint. Compare real pairs, such as `OP07-023`.
- **Ximilar and CardSight** on One Piece Printings. Both need an account to test; none was created.
- **Other languages.** Only the English list was measured. Language was not studied as a Printing attribute.
- **DON!! cards** were not covered. Whether they carry a usable number is unverified.
- **Image rights** for showing or indexing Bandai's images.

## Method and limits

- The counts come from parsing the public card list pages. They count Bandai's listed entries, which may not match how Mazzo ends up defining a Printing.
- The artwork comparison used normalised correlation on downscaled colour crops, with a fixed random seed.
- No app, SDK or paid API was run, and no physical card was photographed.
- TCGplayer's scanner page blocked access, so it is not assessed.
