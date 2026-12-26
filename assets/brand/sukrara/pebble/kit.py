# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What the store's pictures are made of: Pebble's colours, the real screens, GIFs in exactly their colours, words, and the faces' land, the
app's graph and Tilt's seam carried on past the watch, with the arithmetic of the sources (apps/pebble/hills/src/c/hills.c, tilt/src/c/tilt.c,
app/src/c/pages.c and view.c, shared/pb_kit.h).

A picture has [z] x [z] pixels for one of the watch's: 1 in the store. With more, what is drawn beside the screen is as fine as the picture."""
import io
import math
import os
import re

import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageSequence

import watches
from day import glucose

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "../../../.."))
FONTS = {"fredoka": "assets/brand/sukrara/pebble/fonts/Fredoka.ttf", "barlow": "assets/brand/sukrara/pebble/fonts/BarlowCondensed-Bold.ttf",
         "barlow6": "assets/brand/sukrara/pebble/fonts/BarlowCondensed-SemiBold.ttf", "atkinson": "apps/garmin/fonts/AtkinsonHyperlegibleNext-wght.ttf"}


def colour(h):
    return tuple(bytes.fromhex(h))


BLACK, WHITE, MINT, LAND, RIM, HAZE = map(colour, ("000000", "FFFFFF", "AAFFAA", "00AA55", "005500", "55FFAA"))
NIGHT_SKY, NIGHT_LAND, NIGHT_RIM, NIGHT_HAZE = map(colour, ("000055", "005555", "55AAAA", "0000AA"))
WATER, NIGHT_WATER, ABOVE, BELOW = map(colour, ("00AAFF", "0055FF", "FFAA00", "FF0000"))
FIELD = {level: colour(h) for level, h in ((-2, "AA0000"), (-1, "FF5555"), (0, "AAFFAA"), (1, "FFFF00"), (2, "FFAA00"), (3, "FF55FF"))}  # by range, from very low up
CLEAR = 1 << 24  # no colour: outside a round screen


class Layout:
    """A watch's measures as the sources have them: shared/pb_kit.h, layout() of hills.c, screen_now() of pages.c, graph() of view.c"""

    def __init__(self, w, h, round_=False, two=False):
        self.w, self.h, self.round, self.two, self.big = w, h, round_, two, w >= 200
        big = self.big
        self.edge, self.row, self.peak, self.wave, self.swing = (8, 7, 20, 28, 4) if big else (6, 5, 14, 20, 3)
        # Hills: the land's top and height, where the newest reading stands, the ground in front
        if round_:
            self.top, self.high, self.now = (106, 40, w - 44) if big else (74, 25, w - 30)
        else:
            self.top, self.high, self.now = (88, 38, w - 34) if big else (64, 29, w - 25)
        self.ground = self.top + self.high + (7 if big else 5)
        # the app: where Now's graph has its newest reading, where it ends, and the gap over it
        self.app_now = w - (24 + 10 if big else 19 + 9)
        self.graph_end = (208 if big else 143) if round_ else h - (27 if big else 21)
        self.gap = 8 if big else 5

    def value_end(self, level):
        """where Now's coloured field ends, with the range's word under the value"""
        top = (42 if self.big else 30) if self.round else 32 if self.big else 23
        digits = 33 if not self.big else 41 if self.round else 49
        word = (35 if self.big else 25) if level else (13 if self.big else 9)
        return top + digits + word + (self.edge + self.row * (abs(level) - 1) - 1 if level else 0)


WATCHES = {"aplite": Layout(144, 168, two=True), "basalt": Layout(144, 168), "chalk": Layout(180, 180, round_=True), "diorite": Layout(144, 168, two=True),
           "emery": Layout(200, 228), "flint": Layout(144, 168, two=True), "gabbro": Layout(260, 260, round_=True)}


# ---- the real screens ----

def screen(folder, app, watch, name):
    """what screens.py or frames.py drew"""
    path = os.path.join(folder, app, watch, name + ".png")
    if not os.path.exists(path):
        raise SystemExit("no %s: docs/20-publishing.md › The listings says how the screens are drawn" % path)
    with Image.open(path) as im:
        return im.convert("RGBA")


def colours_of(im):
    """each pixel's colour as a number, CLEAR where there is none"""
    a = np.asarray(im.convert("RGBA")).astype(np.uint32)
    return np.where(a[..., 3] > 0, a[..., 0] << 16 | a[..., 1] << 8 | a[..., 2], CLEAR)


def gif(frames):
    """the bytes of a GIF that repeats: [(picture, ms)], in exactly the pictures' colours; what is outside a round screen stays clear. Equal
    neighbours become one, longer; of each picture only what has changed is kept (optimize), which makes a day a quarter smaller. It is
    read again: what comes out is what went in"""
    pictures, ms = [], []
    for im, t in frames:
        c = colours_of(im)
        if pictures and np.array_equal(pictures[-1], c):
            ms[-1] += t
        else:
            pictures.append(c)
            ms.append(t)
    colours = np.unique(np.concatenate([np.unique(p) for p in pictures]))  # the clear one, if there is one, is the last
    if len(colours) > 64 + 1:
        raise SystemExit("%d colours: a Pebble has 64" % len(colours))
    palette = b"".join((int(c) & 0xFFFFFF).to_bytes(3, "big") for c in colours)
    first, *rest = [Image.fromarray(np.searchsorted(colours, p).astype(np.uint8)) for p in pictures]
    for im in (first, *rest):
        im.putpalette(palette)
    clear = {"transparency": len(colours) - 1} if colours[-1] == CLEAR else {}
    out = io.BytesIO()
    first.save(out, "GIF", save_all=True, append_images=rest, duration=ms, loop=0, optimize=True, disposal=1, **clear)
    with Image.open(out) as again:
        same = [np.array_equal(colours_of(im), p) and im.info["duration"] == t for im, p, t in zip(ImageSequence.Iterator(again), pictures, ms, strict=True)]
    if not all(same):
        raise SystemExit("this Pillow's GIF isn't what went into it")
    return out.getvalue()


def put(im, x, y, shot, kind, tone, z=1):
    """a watch whose screen's corner is at x, y"""
    dx, dy = watches.KINDS[kind][1]
    body = watches.body(kind, tone, z)
    im.paste(body, ((x - dx) * z, (y - dy) * z), body)
    shot = shot.resize((shot.width * z, shot.height * z), Image.NEAREST)
    im.paste(shot, (x * z, y * z), shot)


def lines(im, texts, name, size, x, y, pitch, fill, weight=None, z=1):
    f = ImageFont.truetype(os.path.join(ROOT, FONTS[name]), size * z)
    if weight:
        f.set_variation_by_axes([weight, 100] if name == "fredoka" else [weight])
    d = ImageDraw.Draw(im)
    for i, t in enumerate(texts):
        d.text((x * z, (y + i * pitch) * z), t, font=f, fill=fill, anchor="ls")


# ---- one colour into the next by dots, as a screen of 64 colours does it ----

DOTS = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16 + 1 / 32


def dots(w, h, cell):
    y, x = np.mgrid[0:h, 0:w]
    return x // cell * cell, DOTS[(y // cell) % 4, (x // cell) % 4]


def dithered(w, h, stops, cell):
    """bands of colours, going right. stops: (x, colour)"""
    x, over = dots(w, h, cell)
    out = np.zeros((h, w, 3), np.uint8)
    out[:] = stops[0][1]
    for (x0, _), (x1, c) in zip(stops, stops[1:]):
        out = np.where(((x >= x0) & (np.clip((x - x0) / (x1 - x0), 0, 1) > over))[..., None], np.array(c, np.uint8), out)
    return out


def dissolved(w, h, x0, x1, cell):
    """a mask: where the left has gone and the right has come, from x0 to x1"""
    x, over = dots(w, h, cell)
    return np.clip((x - x0) / (x1 - x0), 0, 1) > over


# ---- the ranges ----

def level_of(v):
    return -2 if v < 55 else -1 if v < 70 else 0 if v <= 180 else 1 if v <= 250 else 2 if v <= 300 else 3


def edge(level, x, g, fine=False):
    """how far a field's edge stands out at x: peaks for a high, waves for a low"""
    whole = float if fine else int
    if level > 0:
        m = x % g.peak
        return whole(g.edge * min(m, g.peak - m) / (g.peak // 2))
    return g.swing + 1 + whole(math.sin(2 * math.pi * (x % g.wave) / g.wave) * g.swing) if level else 0


# ---- Hills ----

def height(v, g, fine=False):
    """where the land stands for a glucose"""
    v = max(40, min(300, v))
    base, times, over, by = (0, 24, 40, 30) if v <= 70 else (24, 50, 70, 110) if v <= 180 else (74, 26, 180, 120)
    if fine:
        return g.top + g.high - 1 - (base + (v - over) * times / by) * (g.high - 1) / 100
    return g.top + g.high - 1 - (base + (v - over) * times // by) * (g.high - 1) // 100


def land(xw, yw, minute, sky, night, g, z=1):
    """[sky] (pixels: height x width x 3) with the land over it, around a screen at xw, yw whose newest reading is at this minute; what comes after
    it isn't known yet, and leans as the arrow does. night: where it is night"""
    out, fine = sky.copy(), z > 1
    h, w = night.shape
    whole = float if fine else int
    checks = (np.add.outer(np.arange(h) // z, np.arange(w) // z) % 2)[..., None] * np.uint8(255)
    if g.two:
        lands, rims, grounds, fronts = (BLACK, BLACK), (WHITE, BLACK), (BLACK, WHITE), (WHITE, BLACK)
    else:
        lands, rims, grounds, fronts = (NIGHT_LAND, LAND), (NIGHT_RIM, RIM), (BLACK, MINT), (LAND, RIM)
    to = lambda y: int(round((y + yw) * z))  # noqa: E731 a height on the watch, in the picture
    of = lambda x: x / z - xw if fine else x - xw  # noqa: E731 the picture's x, on the watch
    high, low = to(height(180, g, fine)), to(height(70, g, fine))
    newest, lean = height(whole(glucose(minute)), g, fine), math.tan(math.radians(max(-60, min(60, 30 * (glucose(minute) - glucose(minute - 12)) / 12))))
    ys = []
    for x in range(w):
        sx, n = of(x), night[:, x][:, None]
        if sx > g.now:
            y = to(max(g.top, min(g.top + g.high, whole(newest - lean * (sx - g.now) / 2))))
            out[y:, x] = (checks[:, x] if g.two else np.where(n, NIGHT_HAZE, HAZE))[y:]
            continue
        v = glucose(minute - (g.now - sx) * 180 / g.now)
        y = to(height(whole(v), g, fine))
        ys.append(y)
        out[y:, x] = np.where(n, *lands)[y:]
        if v > 180:  # snow
            ragged = int(min(high - y + sx // 3 % 3 * (3 if g.big else 2) * z - 2 * z, high - y + 3 * z))
            out[y:y + max(z, ragged), x] = WHITE
        for yy in range(low, y) if v < 70 else ():  # water
            down = (yy - low) // z
            wave = down < 2 and (sx + 2) // 4 % 2
            if g.two:
                out[yy, x] = WHITE if night[yy, x] == (down % 4 < 2 and not wave) else BLACK
            else:
                out[yy, x] = WHITE if wave else NIGHT_WATER if night[yy, x] else WATER
    for x in range(1, len(ys)):
        a, b = min(ys[x - 1:x + 1]) - z, max(ys[x - 1:x + 1]) + z
        out[a:b, x] = np.where(night[a:b, x][:, None], *rims)
    for x in range(w):  # the ground in front
        y = to(g.ground - 2 + whole(math.sin(2 * math.pi * (of(x) + g.w / 5) / (g.w * 1.3)) * (4 if g.big else 3)))
        n = night[y:, x][:, None]
        out[y:, x] = np.where(n, *grounds)
        out[y:y + 2 * z, x] = np.where(n[:2 * z], *fronts)
    return out


# ---- the app's graph ----

def contract(name):
    with open(os.path.join(ROOT, "apps/pebble/gen/sk_contract.h"), encoding="utf-8") as f:
        return [int(n) for n in re.search(r"#define %s \{?([\d, ]+)\}?" % name, f.read())[1].split(",")]


HEIGHTS, (LEAST,), (MOST,), (STEP,) = map(contract, ("SK_HEIGHTS", "SK_HEIGHT_LEAST", "SK_HEIGHT_MOST", "SK_HEIGHT_STEP"))


def up(v, h, fine):
    """shared/sk_reading.c, sk_up()"""
    v = max(LEAST, min(MOST, v if fine else int(v)))
    i = int((v - LEAST) // STEP)
    if i >= len(HEIGHTS) - 1:
        return h
    y = (HEIGHTS[i] + (HEIGHTS[i + 1] - HEIGHTS[i]) * (v - LEAST - i * STEP) / STEP) * h / 1000
    return y if fine else round(y)


def graph(im, xw, yw, level, minute, g, z=1):
    """Now's graph of the last three hours, and of those before, around a screen at xw, yw: the range's band and the line"""
    d, fine = ImageDraw.Draw(im), z > 1
    end = g.value_end(level)
    top, h = yw + end + g.gap, g.graph_end - end - g.gap
    to = lambda v: int(round((top + h - 1 - up(v, h - 1, fine)) * z))  # noqa: E731
    high, low, last = to(180), to(70), xw + g.app_now
    if not g.two:
        d.rectangle((0, high, (last + 10) * z - 1, low - 1), fill=MINT)
    for x in range(last + 10):
        if (x - xw) % 4 < 2:
            for y in (high, low):
                d.rectangle((x * z, y, x * z + z - 1, y + z - 1), fill=BLACK if g.two else colour("555555"))
    points = [(x, to(glucose(minute - (g.app_now - (x / z - xw)) * 180 / g.app_now))) for x in range(last * z)]
    for x, y in points:
        if y < high:
            d.line((x, y, x, high - 1), fill=BLACK if g.two else ABOVE)
        if y > low:
            d.line((x, low, x, y - 1), fill=BLACK if g.two else BELOW)
    r = 3 * z // 2
    for x, y in points:
        if fine:
            d.ellipse((x - r, y - r, x + r - 1, y + r - 1), fill=BLACK)
        else:
            d.rectangle((x - 1, y - 1, x + 1, y + 1), fill=BLACK)


# ---- Tilt ----

def seam(shot, level, g):
    """(y in the screen's middle, lean): the ones with which tilt.c's own line runs through every column of this screen, out of range"""
    a = np.array(shot)
    seen, on = a[..., 3] > 0, (a[..., :3] == np.array(BLACK if g.two else FIELD[level])).all(2)
    xs = np.array([x for x in range(g.w) if seen[:, x].sum() > g.h // 2])
    edges = np.array([edge(level, int(x), g) for x in xs])
    half, best = g.w // 2, (-1, 0, 0)
    for middle in range(g.h // 3, g.h * 2 // 3):
        for lean in range(-half, half + 1):
            y = middle + np.trunc(lean * (half - xs) / half).astype(int) - edges
            inside, y = (y > 1) & (y < g.h - 1), np.clip(y, 1, g.h - 1)
            hits = (inside & on[y, xs] & ~on[y - 1, xs]).sum()
            if hits > best[0]:
                best = (int(hits), middle, lean)
    if best[0] < .97 * len(xs):
        raise SystemExit("Tilt's seam isn't found in its screen: %d of %d columns" % (best[0], len(xs)))
    return best[1:]
