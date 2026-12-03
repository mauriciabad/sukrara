# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The Garmin tests' reference pictures, drawn on every run instead of committed (#254): headless Chrome shots of the
references (tools/watchface/app-render.html, render.html) and the fingerprint a test keeps of each in its expect.json.

shoot(url, path, w, h) draws one picture (CHROME = the browser's binary; else Google Chrome's usual places).
fingerprint(path) is a picture's fingerprint; changed(want, got) counts the cells that differ between two. The
fingerprint is the picture's mean colour per 8 x 8 px cell, 16 steps a channel (zlib, base64: 0.1-2.1 KB, 0.65 on
average); a cell differs when a channel moved by 2 steps or more, so a mean that moved under 16 of 255 never counts and
one over 32 always does. Measured on the 1,086 references it replaced (2026-12-03, Chrome 158 against the committed
PNGs, #254): 56 % of the watch app's and 30 % of the data field's were no longer byte-identical (antialiased edges, up to
101 pixels over 15 % on a line's edge), so an exact hash would have flagged them all; this flags none. On 1,221 small
changes made to them (an element 1 or 2 px off, a 10 px icon gone, a 12 x 16 px glyph swapped, a 16 px part in another
colour: 1-400 pixels over 15 %, all under the 400 the old committed-picture check needed) it flags 88 %, a 64-bit
perceptual hash 40 % (dHash 25 %). It only flags "the design changed": the tests' pixel budgets compare the simulator
with the picture drawn now, pixel by pixel, as before.
"""
import base64
import os
import shutil
import subprocess
import sys
import zlib

CELL = 8  # px
STEP = 16  # of 255: a channel's mean in 16 steps
MOVED = 2  # steps a cell's channel must move to count as changed


def chrome():
    if os.environ.get("CHROME"):
        return os.environ["CHROME"]
    mac = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
    if os.path.exists(mac):
        return mac
    for name in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser"):
        if shutil.which(name):
            return shutil.which(name)
    return None


def shoot(url, path, w, h, transparent=False, budget=4000):
    """One picture of url at w x h px. Headless Chrome sometimes exits with an error after writing the file, or writes
    none: a picture on disk counts, else three tries. Returns path, or raises SystemExit."""
    exe = chrome()
    if not exe:
        raise SystemExit("refs: no Google Chrome (set CHROME to its binary)")
    a = [exe, "--headless=new", "--hide-scrollbars", "--force-device-scale-factor=1", "--allow-file-access-from-files",
         "--window-size=%d,%d" % (w, h), "--virtual-time-budget=%d" % budget, "--screenshot=" + path]
    if transparent:
        a.append("--default-background-color=00000000")
    if sys.platform.startswith("linux") and hasattr(os, "geteuid") and os.geteuid() == 0:
        a.append("--no-sandbox")  # CI's container runs as root
    for _ in range(3):
        if os.path.exists(path):
            os.remove(path)
        try:
            subprocess.run(a + [url], timeout=90, capture_output=True)
        except subprocess.TimeoutExpired:
            pass
        if os.path.exists(path):
            return path
    raise SystemExit("refs: headless Chrome drew no picture for %s" % path)


def _cells(path):
    from PIL import Image
    im = Image.open(path)
    if im.mode in ("RGBA", "LA", "P"):
        im = im.convert("RGBA")
        flat = Image.new("RGB", im.size, (0, 0, 0))
        flat.paste(im, mask=im.getchannel("A"))
        im = flat
    im = im.convert("RGB")
    w, h = im.size
    box = getattr(Image, "Resampling", Image).BOX  # Pillow 9 (Ubuntu 22.04) has no Image.Resampling
    return w, h, im.resize(((w + CELL - 1) // CELL, (h + CELL - 1) // CELL), box).tobytes()


def fingerprint(path):
    """'<w>x<h>:<base64 of zlib of the cells' 4-bit channels>'"""
    w, h, px = _cells(path)
    q = bytes(min(15, (v + STEP // 2) // STEP) for v in px)
    packed = bytes((q[i] << 4) | (q[i + 1] if i + 1 < len(q) else 0) for i in range(0, len(q), 2))
    return "%dx%d:%s" % (w, h, base64.b64encode(zlib.compress(packed, 9)).decode("ascii"))


def _unpack(fp):
    size, data = fp.split(":", 1)
    packed = zlib.decompress(base64.b64decode(data))
    return size, [n for b in packed for n in (b >> 4, b & 15)]


def changed(want, got):
    """The cells (of 8 x 8 px) whose colour moved between two fingerprints; every cell when the size differs or one is
    missing. 0: the same picture, as far as the design goes."""
    if not want or not got:
        return -1
    sw, a = _unpack(want)
    sg, b = _unpack(got)
    if sw != sg or len(a) != len(b):
        return len(a) // 3 or 1
    return sum(1 for i in range(0, len(a) - 2, 3) if max(abs(a[i + k] - b[i + k]) for k in range(3)) >= MOVED)
