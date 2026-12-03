#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Docs pictures as WebP (Python 3.9 stdlib + cwebp: `brew install webp`).

  python3 -I tools/img/webp.py FILE...         each PNG / JPEG → FILE.webp next to it, the original removed, and every
                                               reference in the repo's text files (markdown, the website's imports…)
                                               pointed at the .webp
  python3 -I tools/img/webp.py --keep FILE...  the same, the original kept and no reference touched (a generator's
                                               output, a folder outside the repo)

The encoding (tools/check/check.py checks the result: format, budget):
  - lossless (`-lossless -z 9`) for screenshots, renders and diagrams: text and thin lines stay pixel-exact;
  - when lossless is still over the budget (IMG_BUDGET in check.py), near-lossless (`-near_lossless 60`): each
    pixel within a few levels, no blocks or ringing around text; a JPEG source (a photo) goes straight to lossy q85.
A reference the tool can't resolve (a URL, a path built in code) is printed, to fix by hand.
"""
import os
import re
import shutil
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "tools", "check"))
from check import IMG_BUDGET  # noqa: E402  the one budget, shared with the check

SOURCES = re.compile(r"\.(png|jpe?g)$", re.I)
TEXT = re.compile(r"\.(md|mdx|astro|ts|mjs|js|json|html|py|sh|yml|yaml|kt|kts|swift|txt|css)$")
MOUNTS = {"@repo/": "", "/img/": "docs/img/"}  # website/astro.config.ts, tsconfig's @repo


def encode(src, out):
    """The smallest encoding the rules above allow; returns its name."""
    tries = [("lossless", ["-lossless", "-z", "9"]), ("near-lossless", ["-near_lossless", "60", "-z", "9"])]
    if re.search(r"\.jpe?g$", src, re.I):
        tries = [("lossy q85", ["-q", "85", "-m", "6", "-sharp_yuv"])]
    for name, opts in tries:
        subprocess.run(["cwebp", "-quiet", "-metadata", "none", *opts, src, "-o", out], check=True)
        if os.path.getsize(out) <= IMG_BUDGET:
            break
    return name


def resolve(token, where):
    """The repo path a reference in file `where` points at, or None."""
    token = token.split("#")[0].split("?")[0]
    for prefix, base in MOUNTS.items():
        if token.startswith(prefix):
            return os.path.normpath(base + token[len(prefix):])
    if token.startswith("/") or "://" in token:
        return None
    for base in (os.path.dirname(where), ""):
        p = os.path.normpath(os.path.join(base, token))
        if os.path.exists(os.path.join(ROOT, p)) or p in resolve.converted:
            return p
    return None


resolve.converted = set()


def rewrite(converted):
    """Points every reference to a converted picture at its .webp; returns the references it couldn't resolve."""
    names = {os.path.basename(p) for p in converted}
    rx = re.compile(r"(?<![\w./@~%-])(?:[\w./@~%-]*/)?(?:" + "|".join(re.escape(n) for n in sorted(names, key=len, reverse=True))
                    + r")(?![\w-]|\.\w)")
    files = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    unresolved = []
    for f in files.split("\0"):
        if not TEXT.search(f) or f.startswith("poc/") or not os.path.isfile(os.path.join(ROOT, f)):
            continue
        with open(os.path.join(ROOT, f), encoding="utf-8", errors="surrogateescape") as h:
            text = h.read()
        if not any(n in text for n in names):
            continue

        def sub(m):
            tok = m.group(0)
            if resolve(tok, f) in converted:
                return SOURCES.sub(".webp", tok)
            unresolved.append("%s: %s" % (f, tok))
            return tok

        new = rx.sub(sub, text)
        if new != text:
            with open(os.path.join(ROOT, f), "w", encoding="utf-8", errors="surrogateescape") as h:
                h.write(new)
    return unresolved


def main(argv):
    keep = "--keep" in argv
    files = [a for a in argv if a != "--keep"]
    if not files or any(not SOURCES.search(f) for f in files):
        sys.exit(__doc__)
    if not shutil.which("cwebp"):
        sys.exit("cwebp not found: brew install webp")
    converted = set()
    with ThreadPoolExecutor(os.cpu_count() or 4) as pool:
        hows = list(pool.map(lambda f: encode(f, SOURCES.sub(".webp", f)), files))
    for f, how in zip(files, hows):
        out = SOURCES.sub(".webp", f)
        print("%s → %s: %d → %d KB (%s)" % (f, os.path.basename(out), os.path.getsize(f) // 1024,
                                            os.path.getsize(out) // 1024, how))
        if not keep:
            rel = os.path.relpath(os.path.abspath(f), ROOT)
            converted.add(rel)
            resolve.converted.add(rel)
            os.remove(f)
    if converted:
        for u in rewrite(converted):
            print("not rewritten (check by hand):", u)


if __name__ == "__main__":
    main(sys.argv[1:])
