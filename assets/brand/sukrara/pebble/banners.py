# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The banners: the screen doesn't end at the watch. What stands on it goes on across the banner, drawn by the same arithmetic.

APPS[app](folder, watch, words, z): [words] in English or Spanish, the watch's too, or None for a picture without any; [z]: kit.py."""
import numpy as np
from PIL import Image, ImageDraw

from day import glucose
from kit import (BLACK, FIELD, NIGHT_SKY, WATCHES, WHITE, colour, dissolved, dithered, edge, graph, land, level_of, lines, put, screen, seam)

W, H = 720, 320
# where a watch's screen stands, its body (watches.py), where its case begins
PLACE = {"emery": (464, 46, "rect", 435), "gabbro": (414, 30, "slim", 394), "chalk": (478, 70, "ring", 444)}
PLACE.update({w: (528, 76, "small", 503) for w in WATCHES if w not in PLACE})
WORDS = {
    "en": {"app": ["Glucose, graph and alerts.", "Log insulin and carbs, too."], "one page": ["Glucose, trend and graph.", "The last 3, 2 or 1 hours."],
           "hills": ["The hills are your", "last three hours.", "The sun is now."], "tilt": ["It leans the way", "your glucose goes."]},
    "es": {"app": ["Glucosa, gráfica y alertas.", "Registra insulina e hidratos."], "hills": ["Las colinas son tus", "últimas tres horas.", "El sol, este momento."],
           "tilt": ["Se inclina hacia donde", "va tu glucosa."]},
}
DAWN = [(255, NIGHT_SKY), (300, colour("5500AA")), (340, colour("AA55AA")), (380, colour("FFAAAA")), (415, colour("FFFFAA")), (455, colour("AAFFFF"))]


def place(watch, words):
    """PLACE; without words in the middle, so that the picture is whole by itself"""
    x, y, body, left = PLACE[watch]
    aside = 0 if words else (W - WATCHES[watch].w) // 2 - x
    return x + aside, y, body, left + aside


def tone(watch, light=False):
    return "silver" if watch == "chalk" or light else "graphite"


def shot(folder, app, watch, name, words):
    return screen(folder, app, watch, ("es-" if words == "es" else "") + name)


def stars(d, sky, until, words, size, moon, z):
    """none behind a letter, nor behind the moon"""
    x, y = moon
    taken = [(x - 24, y - 24, x + 24, y + 24)] + ([(26, 18, 34 + 252 * size / 68, 80), (26, 76, 34 + 142 * size / 68, 136)] if words else [])
    rng, night, n = np.random.default_rng(11), tuple(sky[0, 0]), 0
    while n < (40 if words else 26):
        x, y = int(rng.integers(6, until)), int(rng.integers(6, 136))
        if tuple(sky[y * z, x * z]) == night and not any(x0 < x < x1 and y0 < y < y1 for x0, y0, x1, y1 in taken):
            side = 1 if n % 4 else 3
            d.rectangle((x * z, y * z, (x + side) * z - 1, (y + side) * z - 1), fill=WHITE)
            n += 1


def hills(folder, watch, words="en", z=1):
    """The night and the dawn before this morning's hills."""
    minute, g = 615, WATCHES[watch]
    xw, yw, body, left = place(watch, words)
    size, moon = {"gabbro": (62, (222, 98)), "basalt": (72, (344, 44)), "emery": (68, (318, 44)), "chalk": (68, (324, 44))}.get(watch, (68, (312, 44)))
    moon = moon if words else (int(max(left * .32, 60)), 58)
    at = lambda m: left + 195 - (minute - m) * 166 / 180  # noqa: E731 a moment of the dawn: as far from every watch
    if g.two:
        night, until = ~dissolved(W * z, H * z, (left - 170) * z, (left - 13) * z, 2 * z), left - 178
        sky = np.where(night[..., None], np.array(BLACK, np.uint8), np.array(WHITE, np.uint8))
    else:
        night, until = ~dissolved(W * z, H * z, at(330) * z, at(420) * z, 2 * z), at(290)
        sky = dithered(W * z, H * z, [(at(m) * z, c) for m, c in DAWN], 2 * z)
    im = Image.fromarray(land(xw, yw, minute, sky, night, g, z))
    stars(ImageDraw.Draw(im), sky, until, words, size, moon, z)
    crescent = Image.new("1", (40 * z, 40 * z))
    d = ImageDraw.Draw(crescent)
    d.ellipse((4 * z, 4 * z, 34 * z, 34 * z), fill=1)
    d.ellipse((-5 * z, -z, 21 * z, 25 * z), fill=0)
    im.paste(Image.new("RGB", crescent.size, WHITE if g.two else colour("FFFFAA")), ((moon[0] - 19) * z, (moon[1] - 19) * z), crescent)
    put(im, xw, yw, shot(folder, "hills", watch, "day-%04d" % minute, words), body, tone(watch), z)
    if words:
        lines(im, ["Sukrara", "Hills"], "fredoka", size, 34, 73, 57, WHITE, 600, z)
        lines(im, WORDS[words]["hills"], "fredoka", 26, 36, 222, 33, WHITE, 500, z)
    return im


def tilt(folder, watch, words="en", z=1):
    """The seam goes on at the watch's own lean."""
    minute, g = 1290, WATCHES[watch]
    xw, yw, body, _ = place(watch, words)
    here, level = shot(folder, "tilt", watch, "day-%04d" % minute, words), level_of(glucose(minute))
    middle, lean = seam(here, level, g)
    im = Image.new("RGB", (W * z, H * z), WHITE)
    d = ImageDraw.Draw(im)
    for x in range(W * z):
        sx = x / z - xw
        line = middle + lean * (g.w / 2 - sx) / (g.w / 2)
        y = round(line) - edge(level, x - xw, g) if z == 1 else line - edge(level, sx, g, True)
        d.line((x, round((yw + y) * z), x, H * z), fill=BLACK if g.two else FIELD[level])
    put(im, xw, yw, here, body, tone(watch, g.two), z)
    if words:
        lines(im, ["Sukrara", "Tilt"], "barlow", 104, 32, 100, 84, BLACK, z=z)
        if g.round:  # a flatter seam: they stand under it
            lines(im, [" ".join(WORDS[words]["tilt"])], "barlow6", 27, 140 if watch == "chalk" else 110 if words == "en" else 96, 304, 0, BLACK, z=z)
        else:
            lines(im, WORDS[words]["tilt"], "barlow6", 31, 36, 238, 33, BLACK, z=z)
    return im


def app(folder, watch, words="en", z=1):
    """The hours before those on the watch, under the same coloured field."""
    minute, g = 1319, WATCHES[watch]
    xw, yw, body, _ = place(watch, words)
    level, ink = level_of(glucose(minute)), WHITE if g.two else BLACK
    size, title, under = {"emery": (104, 118, 272), "gabbro": (94, 110, 271), "chalk": (104, 120, 256)}.get(watch, (118, 124, 262))
    im = Image.new("RGB", (W * z, H * z), WHITE)
    d = ImageDraw.Draw(im)
    for x in range(W * z):
        y = (yw + g.value_end(level)) * z - round(edge(level, x / z - xw, g, z > 1) * z)
        d.line((x, 0, x, y - 1), fill=BLACK if g.two else FIELD[level])
        for k in range(1, abs(level)):
            d.line((x, y - (k * g.row + 1) * z, x, y - k * g.row * z + z - 1), fill=ink)
    graph(im, xw, yw, level, minute, g, z)
    put(im, xw, yw, shot(folder, "app", watch, "log-now", words), body, tone(watch, g.two), z)
    if words:
        lines(im, ["Sukrara"], "atkinson", size, 32, title, 0, ink, 750, z)
        lines(im, WORDS[words]["one page" if watch == "aplite" else "app"], "atkinson", 26, 36, under, 32, BLACK, 600, z)
    return im


APPS = {"app": app, "hills": hills, "tilt": tilt}


def plugin(folder):
    """The plugin has no screen of its own: the pieces it hands to other makers' faces, cut from our real screens, two and three times as large."""
    now, graphed = (screen(folder, "app", "emery", "breakfast-" + n).convert("RGB") for n in ("now", "graph"))
    im = Image.new("RGB", (W, H), BLACK)
    d = ImageDraw.Draw(im)
    lines(im, ["Sukrara"], "atkinson", 70, 32, 118, 0, WHITE, 750)
    lines(im, ["Your glucose, on", "other makers'", "watch faces."], "atkinson", 27, 36, 172, 34, WHITE, 600)

    def tile(x, y, w, h, of, box, times):
        """what is drawn in this part of the screen, on its own ground"""
        cut = np.array(of.crop(box))
        ys, xs = np.nonzero((cut != cut[0, 0]).any(2))
        d.rounded_rectangle((x, y, x + w - 1, y + h - 1), 16, fill=tuple(map(int, cut[0, 0])))
        piece = Image.fromarray(cut[ys.min():ys.max() + 1, xs.min():xs.max() + 1])
        piece = piece.resize((piece.width * times, piece.height * times), Image.NEAREST)
        im.paste(piece, (x + (w - piece.width) // 2, y + (h - piece.height) // 2))
    tile(330, 28, 224, 126, graphed, (4, 4, 70, 34), 3)  # the value
    tile(566, 28, 126, 126, now, (145, 34, 199, 84), 2)  # its arrow
    tile(330, 166, 126, 126, now, (70, 90, 130, 112), 2)  # its range
    corners = Image.new("L", (224, 126))
    ImageDraw.Draw(corners).rounded_rectangle((0, 0, 223, 125), 16, fill=255)
    im.paste(graphed.crop((44, 76, 156, 139)).resize((224, 126), Image.NEAREST), (468, 166), corners)
    return im
