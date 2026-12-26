#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow>=12", "numpy", "resvg-py"]
# ///
"""The Pebble pages' films and banners, from the made-up day that the watches' own software drew in the emulator
(assets/brand/sukrara/pebble/frames.py; docs/20-publishing.md › The listings). No screen is drawn again, no colour changed.

    uv run website/scripts/pebble-art.py <folder> [films|banners]            <folder>/<app>/<watch>/<name>.png

films       website/src/assets/pebble-moving/<watch>/<name>.webp: real screens, one pixel a pixel, lossless. Which, in what order and for how
            long: "moving" in website/src/components/pebble/screens.json. A day takes 12 ms a minute, so its time is the clock's. A story whose
            screens are there in Spanish ("es-" before their names) gets <name>-es.webp too. The first frame is the picture that stands still.
banners     website/src/assets/pebble-banners/<en|es>/<app>.webp: the store's banners (assets/brand/sukrara/pebble/banners.py) at twice their
            size, the watch in the page's language and none of the words, which are the page's own text; preview.webp: Hills' with its words,
            for the page's link preview."""
import glob
import json
import os
import sys

from PIL import Image, ImageDraw

SITE = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
FILMS = os.path.join(SITE, "src/assets/pebble-moving")
BANNERS = os.path.join(SITE, "src/assets/pebble-banners")
MS_A_MINUTE = 12
# the watch each banner is on: square and round
ON = {"hills": "emery", "tilt": "gabbro", "app": "emery"}


def cut_round(image):
    """Nothing outside the circle, as apps/pebble/tools/pictures.py: an emulator's picture has the corners that the watch hasn't."""
    mask = Image.new("L", (image.width * 4, image.height * 4))
    ImageDraw.Draw(mask).ellipse((0, 0, mask.width - 1, mask.height - 1), fill=255)
    mask = mask.resize(image.size, Image.LANCZOS).point(lambda v: 255 if v > 100 else 0)
    out = Image.new("RGBA", image.size)
    out.paste(image, mask=mask)
    return out


def day(at, start):
    """[(file, ms)]: the day round, from the minute it starts with"""
    minutes = sorted(int(os.path.basename(p)[4:8]) for p in glob.glob(at + "/day-*.png"))
    if len(minutes) < 200 or start not in minutes:
        return None
    turned = minutes[minutes.index(start):] + minutes[: minutes.index(start)]
    return [("%s/day-%04d.png" % (at, m), (n - m) % 1440 * MS_A_MINUTE) for m, n in zip(turned, turned[1:] + turned[:1])]


def story(at, frames, before=""):
    out = []
    for name, ms in frames:
        found = sorted(glob.glob("%s/%s%s.png" % (at, before, name)))
        if name.endswith("-*"):  # the end of a hold belongs to what comes after it
            found = [p for p in found if not p.endswith("-100.png")]
        if not found:
            return None
        out += [(p, ms) for p in found]
    return out


def save_film(frames, size, is_round, path):
    pictures = []
    for file, _ in frames:
        with Image.open(file) as image:
            if image.size != tuple(size):
                sys.exit("%s is %d x %d, the watch's screen is %d x %d" % ((file,) + image.size + tuple(size)))
            image = image.convert("RGBA")
        pictures.append(cut_round(image) if is_round else image.convert("RGB"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    pictures[0].save(path, save_all=True, append_images=pictures[1:], duration=[ms for _, ms in frames], loop=0, lossless=True, quality=90, method=4,
                     minimize_size=True)  # method 6: two minutes for 2% less
    print("%s: %d frames, %.1f s, %d KB" % (os.path.relpath(path, SITE), len(frames), sum(ms for _, ms in frames) / 1000, os.path.getsize(path) // 1024))


def films(folder):
    with open(os.path.join(SITE, "src/components/pebble/screens.json"), encoding="utf-8") as f:
        spec = json.load(f)
    missing = []
    for watch, about in spec["watches"].items():
        if watch == "aplite":  # its faces are the 2 Duo's, pixel for pixel, and its app is one page
            continue
        made = {face + "-day": day(os.path.join(folder, face, watch), spec["moving"]["day"]["from"]) for face in spec["faces"]}
        for name, moving in spec["moving"].items():
            if "frames" in moving:
                at = os.path.join(folder, "app", watch)
                made[name] = story(at, moving["frames"])
                spanish = story(at, moving["frames"], "es-")
                if spanish:
                    made[name + "-es"] = spanish
        for name, frames in made.items():
            if frames:
                save_film(frames, about["size"], about.get("round"), os.path.join(FILMS, watch, name + ".webp"))
            else:
                missing.append(watch + "/" + name)
    if missing:
        sys.exit("not all their frames are in %s: %s" % (folder, ", ".join(missing)))


def banners(folder):
    sys.path.insert(0, os.path.normpath(os.path.join(SITE, "../assets/brand/sukrara/pebble")))
    import banners as store
    letters = store.lines
    for words in ("en", "es"):
        os.makedirs(os.path.join(BANNERS, words), exist_ok=True)
        for name, app, watch, lettering in [(a, a, w, lambda *_, **__: None) for a, w in ON.items()] + [("preview", "hills", "emery", letters)]:
            store.lines = lettering
            path = os.path.join(BANNERS, words, name + ".webp")
            store.APPS[app](folder, watch, words, 2).save(path, lossless=True, quality=100, method=6)
            print("%s: %d KB" % (os.path.relpath(path, SITE), os.path.getsize(path) // 1024))


def main():
    what = {"films": films, "banners": banners}
    if len(sys.argv) not in (2, 3) or not os.path.isdir(sys.argv[1]) or not set(sys.argv[2:]) <= set(what):
        sys.exit(__doc__)
    for name in sys.argv[2:] or what:
        what[name](sys.argv[1])


if __name__ == "__main__":
    main()
