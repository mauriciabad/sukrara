#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""sheet.py <commit> <look> <from> [wide] [per row] [rows]: pictures from number <from> on (as they were taken) side by side, while shoot.py still runs."""
import glob, os, sys
from PIL import Image, ImageDraw, ImageFont
c, look, at = sys.argv[1], sys.argv[2], int(sys.argv[3]); wide, per, rows = (list(map(int, sys.argv[4:])) + [390, 5, 2][len(sys.argv) - 4:])[:3]
d = os.path.expanduser("~/sukrara-backups/ios-foundation/pictures/%s/%s" % (c, look))
all_ = sorted((f for f in glob.glob(d + "/*.png")), key=os.path.getmtime); some = all_[at:at + per * rows]
f = ImageFont.load_default(15); tall = round(wide * 2532 / 1170); g = 8
s = Image.new("RGB", (g + per * (wide + g), g + -(-len(some) // per) * (tall + 24 + g)), (110, 110, 118)); w = ImageDraw.Draw(s)
for k, x in enumerate(some):
    X, Y = g + k % per * (wide + g), g + k // per * (tall + 24 + g)
    w.text((X, Y), os.path.basename(x)[:-4][: wide // 8], fill="white", font=f); s.paste(Image.open(x).convert("RGB").resize((wide, tall), Image.LANCZOS), (X, Y + 20))
w.text((s.width - 90, 0), c, fill="yellow", font=f)
p = d + "/SHEET-%s-%03d.webp" % (look, at + 1); s.save(p, quality=88); s.save("/private/tmp/claude-501/-Users-blue-Projects-sukrara/d2377c21-7b04-4885-a078-51fb190d3d30/scratchpad/pages/sheet.png"); print(p, len(some), "of", len(all_), s.size)
