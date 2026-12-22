# Mazzo: Logo Guidelines

<p align="center">
  <img src="src/mazzo-banner.svg" alt="Mazzo logo" width="420">
</p>

## 1. The logo
**Idea**: two fanned cards form an **M**, and the opening between them is a **Z** (maZZo).

![Horizontal, stacked, symbol, wordmark and small cut](versions.png)

| Version | Master | Use it for |
|---|---|---|
| Banner | [`mazzo-banner.svg`](src/mazzo-banner.svg) | README and headers, on any background |
| Horizontal (primary) | [`mazzo-horizontal.svg`](src/mazzo-horizontal.svg) | Website, store graphics |
| Stacked | [`mazzo-stacked.svg`](src/mazzo-stacked.svg) | Square or narrow spaces |
| Symbol | [`mazzo-symbol.svg`](src/mazzo-symbol.svg) | Avatars, in-app use |
| Wordmark | [`mazzo-wordmark.svg`](src/mazzo-wordmark.svg) | Where the symbol already appears nearby |
| Favicon | [`mazzo-favicon.svg`](src/mazzo-favicon.svg) | 32 px and above |
| Favicon, wider gap | [`mazzo-favicon-24.svg`](src/mazzo-favicon-24.svg) | 24 px, and `favicon.svg` |
| Small cut, no gap | [`mazzo-symbol-small.svg`](src/mazzo-symbol-small.svg), [`mazzo-favicon-16.svg`](src/mazzo-favicon-16.svg) | 16 px only |

Files ending in `-dark` are for dark backgrounds. Files ending in `-mono` use a single colour and no tile.

[`dist/`](dist/) holds black and white versions, PNGs and icons. For Google Play, use [`dist/symbol/icon-512.png`](dist/symbol/icon-512.png): it is a full square, and Play rounds the corners.

## 2. Clear space
Keep a clear zone of **¼ of the tile height** on every side. For versions without a tile, use ¼ of the symbol height.

## 3. Minimum size
| Version | Screen | Print |
|---|---|---|
| Horizontal | 120 px wide | 30 mm wide |
| Stacked | 72 px wide | 20 mm wide |
| Symbol | 32 px wide | 8 mm wide |
| Favicon, wider gap | 24 px wide | 6 mm wide |
| Small cut, no gap | 16 px wide | 5 mm wide |

## 4. Colour
| Name | HEX | RGB | Role |
|---|---|---|---|
| Marigold | #FFAE1F | 255, 174, 31 | Primary: tile, accents, symbol on dark |
| Ink | #33111C | 51, 17, 28 | Symbol, wordmark, text, dark backgrounds |
| Paper | #FFF7EA | 255, 247, 234 | Light backgrounds, wordmark on dark |

| Pair | Contrast | Use |
|---|---|---|
| Ink on Marigold | 9.2:1 | Logo and text |
| Ink on Paper | 16:1 | Logo and text |
| Marigold on Ink | 9.2:1 | Logo and text |
| Marigold on white | 1.9:1 | Never for the symbol or text; use the tile |

CMYK and Pantone values still have to be matched with a printer.

## 5. Typography
- **Wordmark**: Gabarito ExtraBold, converted to outlines. Never retype it.
- **Headlines and UI**: Gabarito, SIL Open Font License.

## 6. Don'ts
- Don't stretch, rotate or recolour the logo.
- Don't add shadows, outlines or gradients.
- Don't change the gap between the two cards. Use the supplied small-size files instead.
- Don't change the size or position of the parts of a lockup.
- Don't place it on a busy background without its tile.

## 7. Before launch
The name and symbol have not been through a trademark search.
