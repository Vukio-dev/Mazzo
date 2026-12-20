"""Build the Mazzo logo masters (symbol, small-size cut, lockups).

Run from anywhere: python3 brand/logo/build.py
Needs Inkscape once, to turn the Rubik ExtraBold wordmark into outlines (src/wordmark.svg is cached).
"""
import math, re, subprocess
from pathlib import Path

HERE = Path(__file__).parent
SRC = HERE / "src"
EMBER, ROAST, PAPER = "#E4572E", "#2A1A12", "#FFF3E6"
HEAD = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="{}">'


def rpoly(pts, r):
    """Closed polygon with every corner softened by a quadratic fillet of radius ~r."""
    n, out = len(pts), []
    for i in range(n):
        (px, py), (x, y), (nx, ny) = pts[i-1], pts[i], pts[(i+1) % n]
        a, b = math.hypot(px-x, py-y), math.hypot(nx-x, ny-y)
        k1, k2 = min(r, a/2)/a, min(r, b/2)/b
        p1, p2 = (x + (px-x)*k1, y + (py-y)*k1), (x + (nx-x)*k2, y + (ny-y)*k2)
        out.append(f"{'M' if i == 0 else 'L'}{p1[0]:.2f} {p1[1]:.2f} Q{x:.2f} {y:.2f} {p2[0]:.2f} {p2[1]:.2f}")
    return " ".join(out) + " Z"


def symbol(t=26, notch=22, r=9, z_top=100):
    """The M: a 75° trapezoid with a 45° V notch; between its legs a standard Z (even stroke t, 45° diagonal)
    whose bottom bar opens through the baseline, as in the sketch."""
    top, bot, half = 60, 198, 70
    dx = (bot - top) / math.tan(math.radians(75))  # 75° sides
    bar = bot - t                                  # top of the (open) bottom bar
    run = bar - (z_top + t)                        # 45°: horizontal run = height
    d = t * math.sqrt(2)                           # horizontal width of a 45° band of thickness t
    x0, x1 = 128 - (run + d) / 2, 128 + (run + d) / 2
    pts = [(128 - half - dx, bot), (128 - half, top), (128 - notch, top), (128, top + notch), (128 + notch, top),
           (128 + half, top), (128 + half + dx, bot),
           (x1, bot), (x1, bar), (x1 - run, bar), (x1, z_top + t), (x1, z_top),     # right leg, Z bottom bar
           (x0, z_top), (x0, z_top + t), (x1 - d, z_top + t), (x0, bar), (x0, bot)]  # Z top bar, diagonal, left leg
    return rpoly(pts, r)


def svg(name, body, vb="0 0 256 256"):
    (SRC / name).write_text(HEAD.format(vb) + body + "</svg>\n")


if __name__ == "__main__":
    SRC.mkdir(exist_ok=True)
    svg("mazzo-symbol.svg", f'<path fill="{EMBER}" d="{symbol()}"/>')
    # small-size cut (≤ 32 px): heavier Z, deeper notch, tighter corners so the counters stay open
    svg("mazzo-symbol-small.svg", f'<path fill="{EMBER}" d="{symbol(t=32, notch=26, r=6, z_top=96)}"/>')


def lockups():
    """Wordmark outlines (src/wm.svg, made once with Inkscape from Rubik ExtraBold 'mazzo') + horizontal/stacked lockups."""
    path = re.search(r'<path\s+d="([^"]+)"', (SRC / "wm.svg").read_text()).group(1)
    sym = re.search(r"<path[^>]*/>", (SRC / "mazzo-symbol.svg").read_text()).group(0)
    x0, y0, bw, bh = 7.28, 75.8, 449.42, 75.6   # wordmark bbox in wm.svg

    def word(c, s, x, y):
        return f'<path fill="{c}" transform="translate({x - x0*s:.2f} {y - y0*s:.2f}) scale({s})" d="{path}"/>'

    s = 1.25; w, h = bw*s, bh*s; tx = 270
    for name, sy, c in (("mazzo-horizontal.svg", sym, ROAST), ("mazzo-horizontal-reversed.svg", sym.replace(EMBER, PAPER), PAPER)):
        svg(name, sy + word(c, s, tx, 129 - h/2), f"0 0 {int(tx + w + 20)} 256")
    svg("mazzo-wordmark.svg", word(ROAST, s, 0, 0), f"0 0 {w:.0f} {h:.0f}")
    svg("mazzo-stacked.svg", f'<g transform="translate(122 0)">{sym}</g>' + word(ROAST, 1.0, (500 - bw)/2, 232), "0 0 500 320")


if (SRC / "wm.svg").exists():
    lockups()
