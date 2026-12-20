# Mazzo — Logo Guidelines

## 1. The logo
- **Idea**: a card-shaped **M** with a **Z** (maZZo) cut out of it. The deck sits inside the letter.
- **Versions**: horizontal (primary) · stacked · symbol only · wordmark only.
- **Files**: `src/` has the masters (SVG). `dist/` has black, white and one-colour variants, PNGs, and the favicon and app-icon set.

## 2. Clear space
Keep a clear zone of **½ × the symbol height** on all sides. In the horizontal lockup the gap between symbol and wordmark is the same distance. The zone scales with the logo.

## 3. Minimum size
| Version | Screen | Print |
|---|---|---|
| Horizontal | 96 px wide | 25 mm wide |
| Stacked | 64 px wide | 18 mm wide |
| Symbol | 16 px (use the small-size cut, `mazzo-symbol-small.svg` / favicon files) | 6 mm |

## 4. Colour
| Name | HEX | RGB |
|---|---|---|
| Ember (primary) | #E4572E | 228, 87, 46 |
| Roast (text, wordmark) | #2A1A12 | 42, 26, 18 |
| Paper (reversed, backgrounds) | #FFF3E6 | 255, 243, 230 |

CMYK and Pantone values still need to be matched by the printer.

**Approved pairs**: Ember symbol + Roast wordmark on white or Paper · Paper reversed logo on Roast · white logo on Ember · black logo on white.
On photos, use the white or black version over a calm area.
Ember on white has a contrast of about 3.6:1. Use it for the symbol and large elements, not for small text.

## 5. Typography
- Wordmark: Rubik ExtraBold, converted to outlines (never retype it).
- Product UI and text: Rubik (SIL Open Font License, free for commercial use).

## 6. Don'ts
Don't stretch or squash · don't recolour outside the palette · don't rotate · don't add shadows, outlines or gradients · don't resize the parts of a lockup · don't use the full symbol below 24 px (use the small-size cut) · don't place on busy backgrounds without a container · don't retype the wordmark.

## 7. Notes
- The mark has not been through a trademark search. Run one before launch.
- Rebuild the symbols with `python3 brand/logo/build.py`.
