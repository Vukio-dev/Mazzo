# Mazzo: logo guidelines

## 1. The logo
- **Idea:** two fanned cards that cross. One is yours and the other is your friend's. The gap where they overlap is what you share, and it is where your deck comes from.
- **Versions:** horizontal (primary) · stacked · symbol only · wordmark only.
- **Masters:** `mazzo-symbol.svg`, `mazzo-symbol-small.svg`, `mazzo-horizontal.svg`, `mazzo-horizontal-reversed.svg`, `mazzo-stacked.svg`, `mazzo-wordmark.svg`.
- **Exports:** `dist/` contains the black, white and single-ink versions, the app icon, the favicon and the web set (`dist/symbol/head-snippet.html`).
- The gap is a **real cutout**, not a white shape, so it always shows the background.

## 2. Clear space
Leave **1 × the height of the "o"** of the wordmark free around the logo (or ¼ of the symbol's height when used alone).

## 3. Minimum size
| Version | Screen | Print |
|---|---|---|
| Horizontal | 96 px wide | 25 mm |
| Symbol | 32 px (below that, use `mazzo-symbol-small.svg` / favicon) | 6 mm |

## 4. Color
| Name | HEX | RGB | CMYK (approx.) | Pantone (approx.) |
|---|---|---|---|---|
| Ember (primary) | `#F4562A` | 244 86 42 | 0 65 83 4 | ~171 C |
| Ink | `#231A15` | 35 26 21 | 0 26 40 86 | ~Black 4 C |
| Cream (background) | `#FFF4E6` | 255 244 230 | 0 4 10 0 | — |

Pantone and CMYK values are approximate. Check them against a physical swatch guide before printing.

**Approved combinations:** ember symbol + ink text on white or cream · all white on ember or ink · all ink on cream · all black on white.

**Accessibility:** ember on white has a contrast ratio of 3.4:1. That is fine for the logo and icons, but **not for small text**. For text, use ink on cream (15.7:1) or ember on ink (5.1:1).

## 5. Typography
The wordmark is custom drawn: monoline geometric, with the "z"s at exactly 45°. It is not a font, so do not type it with a keyboard.
For the UI, a geometric sans with an open license is proposed (e.g. Outfit or Plus Jakarta Sans, both OFL). Still to be confirmed.

## 6. Don'ts
Do not stretch · do not rotate (the fan already has its own angle) · do not fill the gap · do not change colors outside the palette · do not add shadows, gradients or holographic shine · do not reorder or resize the parts of the horizontal version · do not use iconography from a specific TCG next to the symbol.

## 7. Delivery notes
- The symbol and wordmark pass `svg_audit.py` with no warnings: no live text, no strokes or rasters, and clean angles (9°/15°/45°).
- `build.py` regenerates the masters. The wordmark is converted to outlines with Inkscape (*stroke to path*).
- Pending: professional trademark search and a test of the icon on a real phone.
