#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow"]
# ///
"""The website's and the store's Pebble pictures, from one folder of pictures of the watches' own software. Nothing is drawn
again for either: a picture that is wrong is wrong on the watch.

    uv run apps/pebble/tools/pictures.py <folder>            <folder>/<watch>/<name>.png (the watch by Pebble's platform name)

- The website's (website/src/components/pebble/screens.json says which) go to website/src/assets/pebble/<watch>/<name>.webp, one
  pixel a pixel; <name>-es.png beside a name is the same screen in Spanish, for the Spanish pages.
- The store's ("screenshots" of apps/pebble/*/store/listing.json) go to the listing's "images" folder, with its banner ("banner").
- A picture that nothing lists any more is removed. One that is missing, or of another size than its watch's screen, stops it all.

The colours: a shot has Pebble's 64 pure ones; both places get them as the watch's screen shows them, as `pebble screenshot` and
`pebble publish` do. A shot that is so already stays as it is.
"""
import json
import os
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
SCREENS = "website/src/components/pebble/screens.json"
WEBSITE = "website/src/assets/pebble"
FONT = "apps/android/core/graph/src/main/assets/fonts/GoogleSansFlexRounded-%d.ttf"
# The Pebble 2 (diorite) has the 2 Duo's screen and gets its pictures where the folder has none of its own.
SAME = {"diorite": "flint"}
# The first Pebble's app is one page: what stands for a screen there. It has none of the others.
ONE = {"now": "one", "graph-12": "one-12", "now-low": "one-low"}
# Pebble's 64 colours as its screen shows them, by r * 16 + g * 4 + b (each 0 to 3): the table of the pebble tool's screenshot.py.
SHOWN = """000000 001e41 004387 0068ca 2b4a2c 27514f 16638d 007dce 5e9860 5c9b72 57a5a2 4cb4db 8ee391 8ee69e 8aebc0 84f5f1
4a161b 482748 40488a 2f6bcc 564e36 545454 4f6790 4180d0 759a64 759d76 71a6a4 69b5dd 9ee594 9de7a0 9becc2 95f6f2
99353f 983e5a 955694 8f74d2 9d5b4d 9d6064 9a7099 9587d5 afa072 aea382 ababab a7bae2 c9e89d c9eaa7 c7f0c8 c3f9f7
e35462 e25874 e16aa3 de83dc e66e6b e6727c e37fa7 e194df f1aa86 f1ad93 efb5b8 ecc3eb ffeeab fff1b5 fff6d3 ffffff""".split()
SHOWN = [tuple(bytes.fromhex(c)) for c in SHOWN]


def shown(image):
    """The picture in the screen's colours; what is outside a round screen stays clear."""
    image = image.convert("RGBA")
    colours = [c for _, c in image.getcolors(1 << 16) if c[3]]
    if any(v % 85 for c in colours for v in c[:3]):
        return image  # not pure ones: they were turned already
    turned = {c: SHOWN[c[0] // 85 * 16 + c[1] // 85 * 4 + c[2] // 85] + (255,) for c in colours}
    raw = image.tobytes()
    pixels = zip(raw[0::4], raw[1::4], raw[2::4], raw[3::4])
    return Image.frombytes("RGBA", image.size, b"".join(bytes(turned.get(p, (0, 0, 0, 0))) for p in pixels))


def cut_round(image):
    """Nothing outside the circle: an emulator's picture has the corners that the watch hasn't."""
    mask = Image.new("L", (image.width * 4, image.height * 4))
    ImageDraw.Draw(mask).ellipse((0, 0, mask.width - 1, mask.height - 1), fill=255)
    mask = mask.resize(image.size, Image.LANCZOS).point(lambda v: 255 if v > 100 else 0)
    out = Image.new("RGBA", image.size)
    out.paste(image, mask=mask)
    return out


class Shots:
    def __init__(self, folder, watches):
        self.folder, self.watches, self.missing = folder, watches, []

    def path(self, watch, name):
        own = os.path.join(self.folder, watch)
        return os.path.join(own if os.path.isdir(own) else os.path.join(self.folder, SAME.get(watch, watch)), name + ".png")

    def get(self, watch, name, needed=True):
        path = self.path(watch, name)
        if not os.path.exists(path):
            if needed:
                self.missing.append("%s/%s" % (watch, name))
            return None
        image = Image.open(path)
        size = tuple(self.watches[SAME.get(watch, watch)]["size"])
        if image.size != size:
            sys.exit("%s is %d x %d, the watch's screen is %d x %d" % ((path,) + image.size + size))
        image = shown(image)
        return cut_round(image) if self.watches[SAME.get(watch, watch)].get("round") else image


def save(image, path, kept, **how):
    """Only what changed is written, so git shows only that."""
    kept.add(path)
    at = os.path.join(ROOT, path)
    if os.path.exists(at):
        with Image.open(at) as old:
            old = old.convert("RGBA")
            if old.size == image.size and old.tobytes() == image.convert("RGBA").tobytes():
                return
    os.makedirs(os.path.dirname(at), exist_ok=True)
    image.save(at, **how)
    print("  " + path)


def png(image, path, kept):
    save(image, path, kept, optimize=True)


def website(shots, spec):
    kept = set()
    for watch in spec["watches"]:
        names = ["%s-%s" % (f, m) for f in spec["faces"] for m in spec["moments"]]
        names += list(spec["first"] if watch == "aplite" else spec["screens"])
        for name in names:
            for n in (name, name + "-es"):
                image = shots.get(watch, n, needed=n == name)
                if image:
                    save(image, "%s/%s/%s.webp" % (WEBSITE, watch, n), kept, lossless=True, quality=100, method=6)
    return kept


def banner(shots, about):
    """720 x 320: the listing's name, its line, and its screens in plain dark rings."""
    k = 3  # drawn larger, for smooth edges
    out = Image.new("RGB", (720 * k, 320 * k))
    d = ImageDraw.Draw(out)
    top, foot = (17, 110, 140), (11, 46, 94)
    for y in range(out.height):
        t = y / out.height
        d.line((0, y, out.width, y), fill=tuple(round(a + (b - a) * t) for a, b in zip(top, foot)))
    x = 720 - 24
    for watch, name in reversed(about["screens"]):
        image = shots.get(watch, name)
        if image is None:
            return None
        round_ = shots.watches[watch].get("round")
        h = 188 if round_ else 182
        w = round(h * image.width / image.height)
        x -= w + 8
        box = [(x - 8) * k, (160 - h // 2 - 8) * k, (x + w + 8) * k, (160 + h // 2 + 8) * k]
        d.ellipse(box, fill=(20, 21, 24)) if round_ else d.rounded_rectangle(box, 24 * k, fill=(20, 21, 24))
        image = image.resize((w * k, h * k), Image.NEAREST if h * k % image.height == 0 else Image.LANCZOS)
        out.paste(image, (x * k, (160 - h // 2) * k), image)
        x -= 8 + 16
    font = lambda weight, size: ImageFont.truetype(os.path.join(ROOT, FONT % weight), size * k)  # noqa: E731
    lines = about["line"].split("\n")
    y = 160 - (46 + 25 * len(lines)) // 2
    d.text((32 * k, y * k), about["title"], font=font(800, 38), fill="white", anchor="lt")
    for i, line in enumerate(lines):
        d.text((32 * k, (y + 52 + 25 * i) * k), line, font=font(600, 18), fill=(214, 238, 244), anchor="lt")
    widest = max(d.textlength(about["title"], font=font(800, 38)), *[d.textlength(s, font=font(600, 18)) for s in lines])
    if 32 * k + widest > (x + 8) * k:
        sys.exit("the banner's words run into its watches: %r" % about["line"])
    return out.resize((720, 320), Image.LANCZOS)


def store(shots, listing):
    kept = set()
    platforms = list(shots.watches) + list(SAME)
    for watch in platforms:
        for name in listing["screenshots"]:
            shot = name
            if watch == "aplite" and "category" in listing:  # the app, not a face
                shot = ONE.get(name)
            image = shot and shots.get(watch, shot)
            if image:
                png(image, "%s/%s_%s.png" % (listing["images"], watch, name), kept)
    if "banner" in listing:
        image = banner(shots, listing["banner"])
        if image:
            png(image, listing["images"] + "/banner.png", kept)
    return kept


def sweep(folder, kept, mine):
    for at, _, files in os.walk(os.path.join(ROOT, folder)):
        for f in files:
            path = os.path.relpath(os.path.join(at, f), ROOT)
            if mine(f) and path not in kept:
                os.remove(os.path.join(ROOT, path))
                print("  removed " + path)


def main():
    if len(sys.argv) != 2 or not os.path.isdir(sys.argv[1]):
        sys.exit(__doc__)
    with open(os.path.join(ROOT, SCREENS), encoding="utf-8") as f:
        spec = json.load(f)
    shots = Shots(sys.argv[1], spec["watches"])
    kept = website(shots, spec)
    listings = {}
    for app in sorted(os.listdir(os.path.join(ROOT, "apps/pebble"))):
        path = os.path.join(ROOT, "apps/pebble", app, "store/listing.json")
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                listing = json.load(f)
            if listing.get("screenshots"):
                listings[listing["images"]] = store(shots, listing)
    if shots.missing:
        sys.exit("missing in %s: %s" % (sys.argv[1], ", ".join(sorted(set(shots.missing)))))
    sweep(WEBSITE, kept, lambda f: f.endswith(".webp"))
    for folder, of in listings.items():
        sweep(folder, of, lambda f: f.split("_")[0] in list(shots.watches) + list(SAME) or f == "banner.png")
    print("%d pictures for the website, %d for the store" % (len(kept), sum(map(len, listings.values()))))


if __name__ == "__main__":
    main()
