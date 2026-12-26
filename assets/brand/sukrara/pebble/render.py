#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow>=12", "numpy", "resvg-py"]
# ///
"""The pictures of our listings in Pebble's store (docs/20-publishing.md › The listings), from the screens that the watches' own software drew.

    uv run assets/brand/sukrara/pebble/render.py <folder> [app|hills|tilt|plugin …]
    uv run assets/brand/sukrara/pebble/render.py <folder> --web <out>      the banners twice as large for a page, in English, in Spanish and
                                                                           without words: <app>[-round]-en|es|plain.png

<folder>/<app>/<watch>/<name>.png: the approved screens (apps/pebble/test/screens/screens.py) and the made-up day (frames.py), drawn in
the emulator; docs/20 has the commands. It writes what each listing (apps/pebble/<app>/store/listing.json) names into its "images" folder, and
removes there what no listing names any more:

    <watch>_banner.png        720 × 320 (banners.py): the watch's picture doesn't stop at the watch, what is on it goes on across the
                              banner. The plugin has no screen: banner.png, the pieces it gives to other makers' faces
    <watch>_<name>.gif, .png  the real screens, moving (shots.py), one pixel a pixel

Look at every one before committing: tools/release/pebble_store.py checks sizes and weights, not beauty."""
import io
import json
import os
import sys

import banners
import kit
import shots

APPS = (*banners.APPS, "plugin")


def png(im):
    out = io.BytesIO()
    im.save(out, "PNG", optimize=True)
    return out.getvalue()


def pictures(folder, app, listing):
    """{file name: bytes}"""
    if app == "plugin":
        return {"banner.png": png(banners.plugin(folder))}
    out = {}
    for watch, g in kit.WATCHES.items():
        out[watch + "_banner.png"] = png(banners.APPS[app](folder, watch))
        for name in listing.get("screenshotsOn", {}).get(watch, listing["screenshots"]):
            screens = shots.of(app, watch)[name]
            if isinstance(screens, str):
                still = kit.screen(folder, app, watch, screens)
                out["%s_%s.png" % (watch, name)] = png(still if g.round else still.convert("RGB"))
            else:
                out["%s_%s.gif" % (watch, name)] = kit.gif([(kit.screen(folder, app, watch, n), ms) for n, ms in screens])
    return out


def web(folder, out):
    os.makedirs(out, exist_ok=True)
    for app, draw in banners.APPS.items():
        for watch, shape in (("emery", ""), ("gabbro", "-round")):
            for words in ("en", "es", None):
                with open(os.path.join(out, "%s%s-%s.png" % (app, shape, words or "plain")), "wb") as f:
                    f.write(png(draw(folder, watch, words, 2)))


def main():
    if len(sys.argv) == 4 and sys.argv[2] == "--web":
        return web(sys.argv[1], sys.argv[3])
    apps = sys.argv[2:] or APPS
    if len(sys.argv) < 2 or not os.path.isdir(sys.argv[1]) or not set(apps) <= set(APPS):
        sys.exit(__doc__)
    for app in apps:
        with open(os.path.join(kit.ROOT, "apps/pebble", app, "store/listing.json"), encoding="utf-8") as f:
            listing = json.load(f)
        at = os.path.join(kit.ROOT, listing["images"])
        made = pictures(sys.argv[1], app, listing)
        for name in os.listdir(at):
            if name == "banner.png" or name.split("_")[0] in kit.WATCHES:
                os.remove(os.path.join(at, name))
        for name, data in made.items():
            with open(os.path.join(at, name), "wb") as f:
                f.write(data)
        print("%s: %d pictures, %d KB" % (app, len(made), sum(map(len, made.values())) // 1000))


if __name__ == "__main__":
    main()
