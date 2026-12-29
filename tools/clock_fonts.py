"""The launcher's own figures (Digits.java) as small fonts for the clock on the lock screen.

    python tools/clock_fonts.py digits.json

The preview of the clock in the phone's list of widgets is a TextClock, and a TextClock needs a font
(the clock itself is a picture, see LockWidgets). digits.json holds the outlines as Digits draws them (points of every
contour for each kind, weight, stretch and figure). Writes app/src/main/res/font/clock_*.ttf and
the layouts app/src/main/res/layout/lock_time_*.xml, which only differ in the font.
"""
import json
import os
import sys

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from shapely import set_precision
from shapely.geometry import Polygon, box
from shapely.ops import unary_union

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res")
KINDS, WEIGHTS = ["round", "square"], {200: "thin", 400: "mid", 700: "bold"}
NAMES = {c: "zero one two three four five six seven eight nine colon".split()[i] for i, c in enumerate("0123456789:")}


def shape(contours, height):
    """Contours filled by the nonzero rule: a line lies over itself, its false edges go."""
    rings = [Polygon(c) for c in contours if len(c) > 3]
    # signed areas: outer edges run one way, holes the other
    def area(c):
        return sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(c, c[1:] + c[:1])) / 2
    pairs = [(area(c), Polygon(c)) for c in contours if len(c) > 3]
    main = max(pairs, key=lambda p: abs(p[0]))[0]
    solid = unary_union([p.buffer(0.01) for a, p in pairs if (a > 0) == (main > 0)])
    holes = [p.buffer(-0.01) for a, p in pairs if (a > 0) != (main > 0)]
    if holes:
        solid = solid.difference(unary_union(holes))
    return set_precision(solid.intersection(box(-500, 0, 2000, height)).simplify(0.35), 1)


def main(path):
    data = json.load(open(path))
    os.makedirs(os.path.join(RES, "font"), exist_ok=True)
    os.makedirs(os.path.join(RES, "layout"), exist_ok=True)
    tmpl = open(os.path.join(RES, "..", "..", "..", "..", "tools", "lock_time.xml.in"), encoding="utf-8").read()
    for k, kind in enumerate(KINDS):
        for w, wn in WEIGHTS.items():
            for t in sorted({d["t"] for d in data}):
                if (kind, wn, t) != ("round", "mid", 150):
                    continue
                name = f"{kind}_{wn}_{t}"
                height = round(700 * t / 100)
                glyphs, adv, cmap = {".notdef": TTGlyphPen(None).glyph(), "space": TTGlyphPen(None).glyph()}, {".notdef": (300, 0), "space": (180, 0)}, {32: "space"}
                for d in data:
                    if (d["k"], d["w"], d["t"]) != (k, w, t):
                        continue
                    s = shape(d["p"], height)
                    pen = TTGlyphPen(None)
                    for g in getattr(s, "geoms", [s]):
                        for ring, cw in [(g.exterior, True)] + [(i, False) for i in g.interiors]:
                            pts = [(round(x), round(height - y)) for x, y in ring.coords[:-1]]
                            a = sum(p[0] * q[1] - q[0] * p[1] for p, q in zip(pts, pts[1:] + pts[:1]))
                            if (a < 0) != cw:
                                pts.reverse()
                            pen.moveTo(pts[0])
                            for p in pts[1:]:
                                pen.lineTo(p)
                            pen.closePath()
                    glyphs[NAMES[d["c"]]] = pen.glyph()
                    adv[NAMES[d["c"]]] = (round(d["a"]), 0)
                    cmap[ord(d["c"])] = NAMES[d["c"]]
                order = [".notdef", "space"] + [NAMES[c] for c in "0123456789:"]
                fb = FontBuilder(1000, isTTF=True)
                fb.setupGlyphOrder(order)
                fb.setupCharacterMap(cmap)
                fb.setupGlyf(glyphs)
                table = fb.font["glyf"]
                fb.setupHorizontalMetrics({g: (adv[g][0], table[g].xMin if hasattr(table[g], "xMin") else 0) for g in order})
                fb.setupHorizontalHeader(ascent=height + 10, descent=-10)
                fb.setupNameTable({"familyName": "fuzkafx clock " + name, "styleName": "Regular"})
                fb.setupOS2(sTypoAscender=height + 10, sTypoDescender=-10, usWinAscent=height + 10, usWinDescent=10, sTypoLineGap=0)
                fb.setupPost(keepGlyphNames=False)
                fb.save(os.path.join(RES, "font", f"clock_{name}.ttf"))
                with open(os.path.join(RES, "layout", f"lock_time_{name}.xml"), "w", encoding="utf-8") as f:
                    f.write(tmpl.replace("@FONT@", f'android:fontFamily="@font/clock_{name}"'))


main(sys.argv[1])
