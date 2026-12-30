# /// script
# requires-python = ">=3.9"
# dependencies = ["pillow>=10"]
# ///
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Sukrara's icon on a Pebble: in solid colours, as its gradient turns into bands on 64 colours.

  uv run tools/brand/pebble_icons.py           writes apps/pebble/<app>/resources/images/ and assets/brand/sukrara/pebble/
  uv run tools/brand/pebble_icons.py --check   fails when they differ from a fresh run

The shapes are the app icon's (assets/brand/sukrara/web/favicon.svg), each in one of Pebble's 64 colours (COLOURS). The app and
both faces have the same ones:

  menu_color.png  25 × 25, the watch's list of apps or faces. A colour watch draws a face's icon as it is and an app's in greys,
                  by how light each colour is: they are apart in both
  menu_bw.png     25 × 25, black on white: the watch turns it over on a selected row, as it does with its own
  setup_bw.png, setup_64.png, setup_84.png   the app's first screen: black and white; 64 colours; those of the large screens
  icon-80.png, icon-144.png                  the store's (Pebble's docs, "App Store Assets"), for the app and the plugin; a face has none
  companion-144.png                          Sukrara for Android in the app's listing: its own icon, as the phone shows it

At 25 px the cube is drawn on the pixel grid, by the code of Garmin's launcher icons, and the dot is larger and has no ring."""
import io
import os
import re
import sys

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "apps/garmin/tools"))
import launcher_icons  # noqa: E402

BRAND = "assets/brand/sukrara/"
LEVELS = (0x00, 0x55, 0xAA, 0xFF)  # a channel, and the see-through, of Pebble's 64 colours
SS = 16  # supersampling
WHITE, BLACK = (255, 255, 255), (0, 0, 0)
# The tile is the colour nearest to the middle of the icon's gradient; the cube's sides and the ring, white at 78, 55 and 45 %
# in the icon, are the steps from it to white
COLOURS = {"tile": (0x00, 0x55, 0xAA), "top": WHITE, "left": (0xAA, 0xFF, 0xFF), "right": (0x55, 0xAA, 0xFF), "ring": (0x55, 0xAA, 0xFF),
           "dot": (0xAA, 0xFF, 0x00)}
ONE_COLOUR = {"tile": BLACK, "top": WHITE, "left": WHITE, "right": WHITE, "ring": WHITE, "dot": WHITE}
MENU = 25
# launcher_icons.PIXEL's numbers for 25 px, the cube's sides 1 px apart: on its tile, and alone
ON_TILE = (4, 6, 6, 6, 9, 0)
ALONE = (5, 8, 8, 7, 11, 0)


def shapes():
    """favicon.svg: its canvas (x, y, side), the tile's corner, the three faces as polygons, the ring and the dot as circles"""
    with open(os.path.join(ROOT, BRAND, "web/favicon.svg"), encoding="utf-8") as f:
        svg = f.read()
    x, y, side, _ = map(float, re.search(r'viewBox="([^"]+)"', svg).group(1).split())
    corner = float(re.search(r'rx="([\d.]+)"', svg).group(1))
    faces, circles = [], []
    for d, rest in re.findall(r'<path d="([^"]+)"([^>]*)', svg):
        s = launcher_icons.shape(d)
        if s[0] == "poly":
            faces.append(s[1])
        else:
            circles.append((s[1:], float((re.search(r'stroke-width="([\d.]+)"', rest) or [0, 0])[1])))
    (ring, width), (dot, _) = circles
    return (x, y, side), corner, faces, (ring, width), dot


def nearest(v):
    return min(LEVELS, key=lambda x: abs(x - v))


def large(n, colours, exact):
    """the icon, n × n: [exact]: only Pebble's colours (its edges too), else as smooth as a phone shows it"""
    (x0, y0, side), corner, faces, ((rx, ry, rr), width), (dx, dy, dr) = shapes()
    k = n * SS / side
    at = lambda x, y: ((x - x0) * k, (y - y0) * k)
    im = Image.new("RGBA", (n * SS, n * SS), (0, 0, 0, 0))
    draw = ImageDraw.Draw(im)
    draw.rounded_rectangle((0, 0, n * SS - 1, n * SS - 1), radius=corner * k, fill=colours["tile"])

    def disc(x, y, r, c):
        draw.ellipse(at(x - r, y - r) + at(x + r, y + r), fill=c)
    disc(rx, ry, rr + width / 2, colours["ring"])
    disc(rx, ry, rr - width / 2, colours["tile"])
    disc(dx, dy, dr, colours["dot"])
    for name, face in zip(("top", "left", "right"), faces):
        draw.polygon([at(*p) for p in face], fill=colours[name])
    im = im.reduce(SS)
    if not exact:
        return im
    px = im.load()
    for x in range(n):
        for y in range(n):
            *c, a = px[x, y]
            if colours is ONE_COLOUR:  # no colour between the two, nor half see-through
                px[x, y] = (WHITE if c[0] > 127 else BLACK) + (255 if a > 127 else 0,)
            else:
                px[x, y] = tuple(map(nearest, c)) + (nearest(a),)
    return im


def small(colours):
    """25 × 25, on the pixel grid: on its tile, or black alone on white"""
    alone = colours is None
    parts = dict(zip(("top", "left", "right", "dot"), launcher_icons.pixel_parts(ALONE if alone else ON_TILE, gap=1)))
    xs, ys = zip(*set().union(*parts.values()))
    ox, oy = (MENU - max(xs) + min(xs) - 1) // 2 - min(xs), (MENU - max(ys) + min(ys) - 1) // 2 - min(ys)
    im = Image.new("RGBA", (MENU, MENU), WHITE + (255,) if alone else (0, 0, 0, 0))
    if not alone:
        ImageDraw.Draw(im).rounded_rectangle((0, 0, MENU - 1, MENU - 1), radius=5, fill=colours["tile"])
    for name, on in parts.items():
        for x, y in on:
            im.putpixel((x + ox, y + oy), (BLACK if alone else colours[name]) + (255,))
    return im


def outputs():
    out = {}
    for app in ("app", "hills", "tilt"):
        at = "apps/pebble/%s/resources/images/" % app
        out[at + "menu_color.png"] = small(COLOURS)
        out[at + "menu_bw.png"] = small(None)
    at = "apps/pebble/app/resources/images/"
    out[at + "setup_bw.png"] = large(64, ONE_COLOUR, True)
    out[at + "setup_64.png"] = large(64, COLOURS, True)
    out[at + "setup_84.png"] = large(84, COLOURS, True)
    for app in ("app", "plugin"):
        for n in (80, 144):
            out[BRAND + "pebble/%s/icon-%d.png" % (app, n)] = large(n, COLOURS, False)
    with Image.open(os.path.join(ROOT, BRAND, "web/icon-512.png")) as phone:
        out[BRAND + "pebble/app/companion-144.png"] = phone.convert("RGBA").resize((144, 144), Image.LANCZOS)
    return out


def main():
    stale = []
    for path, im in outputs().items():
        full = os.path.join(ROOT, path)
        try:
            with Image.open(full) as old:
                same = old.size == im.size and old.convert("RGBA").tobytes() == im.tobytes()
        except FileNotFoundError:
            same = False
        if same:
            continue
        stale.append(path)
        if "--check" not in sys.argv[1:]:
            os.makedirs(os.path.dirname(full), exist_ok=True)
            b = io.BytesIO()
            im.save(b, "PNG", optimize=True)
            with open(full, "wb") as f:
                f.write(b.getvalue())
            print("wrote " + path)
    if stale and "--check" in sys.argv[1:]:
        sys.exit("pebble_icons.py: not what it draws: %s" % ", ".join(stale))


if __name__ == "__main__":
    main()
