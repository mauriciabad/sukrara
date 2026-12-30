#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow"]
# ///
"""The website's Pebble pictures, from the pictures that the watches' own software drew in the emulator. Nothing is drawn again: a
picture that is wrong is wrong on the watch.

    apps/pebble/test/screens/screens.py app|hills|tilt <watch>[,<watch>…] <folder>       <folder>/<app>/<watch>/<scene>.png
    uv run apps/pebble/tools/pictures.py <folder>                                        website/src/assets/pebble/<watch>/<name>.webp

website/src/components/pebble/screens.json says which: a face's are <face>-<scene>, the app's have the scene's own name, and <name>-es
beside a name is the same screen in Spanish, for the Spanish pages. One pixel a pixel, in the colours our software draws: a display is
softer, each watch's in its own way, and a page that imitates one shows ours tired beside the page's own colours. A picture that
nothing lists any more is removed. One that is missing, or of another size than its watch's screen, stops it all.

The store's pictures: assets/brand/sukrara/pebble/render.py, from the same folder.
"""
import json
import os
import sys

from PIL import Image, ImageDraw

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
SCREENS = "website/src/components/pebble/screens.json"
WEBSITE = "website/src/assets/pebble"


def cut_round(image):
    """Nothing outside the circle: an emulator's picture has the corners that the watch hasn't."""
    mask = Image.new("L", (image.width * 4, image.height * 4))
    ImageDraw.Draw(mask).ellipse((0, 0, mask.width - 1, mask.height - 1), fill=255)
    mask = mask.resize(image.size, Image.LANCZOS).point(lambda v: 255 if v > 100 else 0)
    out = Image.new("RGBA", image.size)
    out.paste(image, mask=mask)
    return out


def shot(folder, spec, watch, name):
    """The screen of this name, or None when the folder hasn't it."""
    app, scene = name.split("-", 1) if name.split("-")[0] in spec["faces"] else ("app", name)
    path = os.path.join(folder, app, watch, scene + ".png")
    if not os.path.exists(path):
        return None
    of = spec["watches"][watch]
    with Image.open(path) as image:
        if image.size != tuple(of["size"]):
            sys.exit("%s is %d x %d, the watch's screen is %d x %d" % ((path,) + image.size + tuple(of["size"])))
        image = image.convert("RGBA")
    return cut_round(image) if of.get("round") else image


def save(image, path):
    """Only what changed is written, so git shows only that."""
    at = os.path.join(ROOT, path)
    if os.path.exists(at):
        with Image.open(at) as old:
            if old.size == image.size and old.convert("RGBA").tobytes() == image.tobytes():
                return
    os.makedirs(os.path.dirname(at), exist_ok=True)
    image.save(at, lossless=True, quality=100, method=6)
    print("  " + path)


def main():
    if len(sys.argv) != 2 or not os.path.isdir(sys.argv[1]):
        sys.exit(__doc__)
    with open(os.path.join(ROOT, SCREENS), encoding="utf-8") as f:
        spec = json.load(f)
    kept, missing = set(), []
    for watch in spec["watches"]:
        names = ["%s-%s" % (f, m) for f in spec["faces"] for m in spec["moments"]]
        for name in names + list(spec["first"] if watch == "aplite" else spec["screens"]):
            for n in (name, name + "-es"):
                image = shot(sys.argv[1], spec, watch, n)
                if image:
                    kept.add("%s/%s/%s.webp" % (WEBSITE, watch, n))
                    save(image, "%s/%s/%s.webp" % (WEBSITE, watch, n))
                elif n == name:
                    missing.append("%s/%s" % (watch, name))
    if missing:
        sys.exit("missing in %s: %s" % (sys.argv[1], ", ".join(missing)))
    for at, _, files in os.walk(os.path.join(ROOT, WEBSITE)):
        for f in files:
            path = os.path.relpath(os.path.join(at, f), ROOT)
            if f.endswith(".webp") and path not in kept:
                os.remove(os.path.join(ROOT, path))
                print("  removed " + path)
    print("%d pictures" % len(kept))


if __name__ == "__main__":
    main()
