# When an Unreleased card turns out to be another one

The phone compares the text that it had of an Unreleased card with the official one: name, effect, Trigger and Traits together, with the measure of likeness of the scanner (0 is nothing in common, 1 the same text). A Trigger that the old text lacked is not compared. Below **0.85** it warns. The code is `TurnedCards.kt`.

## How the limit was set

Measured on 2026-12-31 on the 3004 official cards of the Catalogue. There are no real pairs of unofficial and official text yet, because no Unreleased card had been published. The corrections are the errors that `docs/research/unreleased-cards.md` (branch `research/unreleased-cards`) found in 31 of 214 unofficial texts, put into real cards: 17 lacked the Trigger, 11 lost a minus sign and 3 had typos.

| Correction | Cards | Lowest likeness |
|---|---|---|
| Lacks the Trigger | 540 | 1.000 |
| Lost a minus sign | 411 | 1.000 |
| Typo ("fron from") | 1394 | 0.951 |

The other side is every ordered pair of two different official cards.

| Pair | Pairs | Highest likeness | At 0.85 or more (no warning) |
|---|---|---|---|
| Another name and other Traits | 8887310 | 0.829 (Namule, Portgas.D.Ace) | 0 |
| Same Traits, another name | 85046 | 0.902 (Vinsmoke Niji, Vinsmoke Ichiji) | 22 |
| Same name | 23602 | 1.000 | 16 |

The margin is 0.10 below the lowest typo and 0.02 above the closest two cards that share neither name nor Traits.

## What it does not catch, or catches wrongly

- Two cards of the same name without an effect, with the same Traits, have the same text: no warning.
- Cards that print almost the same, such as two Kin'emon (0.963): no warning.
- An error that the research did not find can warn although the Card is the same. A missing Trait does in 228 of 1510 cards (lowest 0.284), and one wrong letter in the name in 116 of 3004 (lowest 0.362).
