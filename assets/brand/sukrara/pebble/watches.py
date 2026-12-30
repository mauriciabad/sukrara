# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The watches of the banners: our own drawings, no maker's mark, no photo."""
import functools
import io
import math

import resvg_py
from PIL import Image

# its size, where its screen's corner is, how large that is
KINDS = {"rect": ((324, 520), (62, 146), 200), "small": ((256, 440), (56, 136), 144), "slim": ((360, 560), (50, 150), 260), "ring": ((320, 480), (70, 150), 180)}
TONES = {"graphite": ("#8b929c", "#5a616b", "#33383f", "#1b1e22", "#0e1012", "#202328", "#2c3037", "#17191d"),
         "silver": ("#ffffff", "#eef1f4", "#b9c0c8", "#8a929c", "#5c636c", "#23262b", "#30343b", "#191b1f")}
SHEEN = 'stroke="#fff" stroke-opacity=".07"'


def gradient(name, ends, *stops):
    return '<linearGradient id="%s" x1="%d" y1="%d" x2="%d" y2="%d">%s</linearGradient>' % (
        (name,) + ends + ("".join('<stop offset="%s" stop-color="%s" stop-opacity="%s"/>' % (tuple(s) + (1,))[:3] for s in stops),))


def gradients(tone):
    light, a, b, c, dark, strap, strap_light, strap_dark = TONES[tone]
    across, down, up, right = (0, 0, 1, 1), (0, 0, 0, 1), (0, 1, 0, 0), (0, 0, 1, 0)
    shade = ((0, "#000", 0), (1, "#000", .6))
    return "".join((
        gradient("case", across, (0, a), (.45, b), (1, c)), gradient("rim", down, (0, light), (.3, a), (1, dark)), gradient("button", down, (0, light), (.25, b), (1, dark)),
        gradient("strap", right, (0, strap_dark), (.12, strap_light), (.5, strap), (.88, strap_light), (1, strap_dark)),
        gradient("top", down, *shade), gradient("bottom", up, *shade), gradient("glass", across, (0, "#1a1c20"), (1, "#050607"))))


def rect(x, y, w, h, r, fill, more=""):
    return '<rect x="%s" y="%s" width="%s" height="%s" rx="%s" fill="%s" %s/>' % (x, y, w, h, r, fill, more)


def square(kind, dark):
    button = "url(#button)"
    if kind == "rect":
        strap = ("M88 0 H236 V112 Q236 124 250 134 H74 Q88 124 88 112Z", "M88 520 H236 V408 Q236 396 250 386 H74 Q88 396 88 408Z")
        return "".join(['<path d="%s" fill="url(#strap)"/>' % d for d in strap] + [
            rect(88, 40, 148, 80, 0, "url(#top)"), rect(88, 400, 148, 80, 0, "url(#bottom)")] + [rect(286, y, 14, 42, 5, button) for y in (176, 239, 302)] + [
            rect(24, 192, 14, 48, 5, button), rect(33, 117, 258, 286, 54, "url(#rim)"), rect(35, 119, 254, 282, 52, "url(#case)"), rect(43, 127, 238, 266, 45, dark),
            rect(44.5, 128.5, 235, 263, 43.5, "url(#glass)"), rect(44.5, 128.5, 235, 263, 43.5, "none", SHEEN), rect(61, 145, 202, 230, 0, "#000")])
    strap = ("M74 0 H182 V104 Q182 114 194 124 H62 Q74 114 74 104Z", "M74 440 H182 V336 Q182 326 194 316 H62 Q74 326 74 336Z")
    return "".join(['<path d="%s" fill="url(#strap)"/>' % d for d in strap] + [
        rect(74, 50, 108, 66, 0, "url(#top)"), rect(74, 324, 108, 66, 0, "url(#bottom)")] + [rect(221, y, 12, 32, 4, button) for y in (160, 204, 248)] + [
        rect(23, 172, 12, 36, 4, button), rect(31, 111, 194, 218, 42, "url(#rim)"), rect(33, 113, 190, 214, 40, "url(#case)"), rect(40, 120, 176, 200, 34, dark),
        rect(41.5, 121.5, 173, 197, 32.5, "url(#glass)"), rect(41.5, 121.5, 173, 197, 32.5, "none", SHEEN), rect(55, 135, 146, 170, 0, "#000")])


def circular(kind, dark):
    """slim: the screen goes almost to the edge; ring: a small screen in a wide ring"""
    (w, h), _, across = KINDS[kind]
    slim, cx, cy = kind == "slim", w // 2, h // 2
    r, glass, half, long = (150, 141, 72, 38) if slim else (124, 108, 58, 32)
    up = round(math.sqrt(r * r - half * half))  # where the case takes the strap over

    def circle(q, fill, more=""):
        return '<circle cx="%d" cy="%d" r="%s" fill="%s" %s/>' % (cx, cy, q, fill, more)

    def lug(d):
        return '<path d="M%d %d H%d V%d Q%d %d %d %d H%d Q%d %d %d %dZ" fill="url(#strap)"/>' % (
            cx - half, cy - d * cy, cx + half, cy - d * (up + 14), cx + half, cy - d * (up + 4), cx + half + 12, cy - d * (up - 10), cx - half - 12,
            cx - half, cy - d * (up + 4), cx - half, cy - d * (up + 14))

    def button(turned, long):
        return '<g transform="rotate(%d %d %d)">%s</g>' % (turned, cx, cy, rect(cx + r - 5, cy - long / 2, 13, long, 4.5, "url(#button)"))
    return "".join([
        lug(1), lug(-1), rect(cx - half, cy - r - 26, 2 * half, r - up + 26, 0, "url(#top)"), rect(cx - half, cy + up, 2 * half, r - up + 26, 0, "url(#bottom)"),
        button(0, long), button(-26, long), button(26, long), button(180, long + 2), circle(r, "url(#rim)"), circle(r - 2, "url(#case)"),
        "" if slim else circle(r - 7, "none", 'stroke="%s" stroke-opacity=".35" stroke-width="1"' % dark),
        circle(glass + 1.5, dark), circle(glass, "url(#glass)"), circle(glass, "none", SHEEN), circle(across // 2 + 1, "#000")])


@functools.lru_cache(None)
def body(kind, tone, z):
    """[z] pixels of the picture for one of the watch's; drawn four times as large, then smooth"""
    (w, h), dark = KINDS[kind][0], TONES[tone][4]
    svg = '<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d"><defs>%s</defs>%s</svg>' % (
        w, h, gradients(tone), (square if kind in ("rect", "small") else circular)(kind, dark))
    with Image.open(io.BytesIO(bytes(resvg_py.svg_to_bytes(svg_string=svg, zoom=4)))) as im:
        return im.convert("RGBA").resize((w * z, h * z), Image.LANCZOS)
