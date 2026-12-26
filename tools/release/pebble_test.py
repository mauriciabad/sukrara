#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A test build of the Pebble apps, for somebody who tries them before the store has them (docs/DEVELOPMENT.md › Pebble › A test
build):

    python3 tools/release/pebble_test.py [--dry-run]     this commit as the next one: pushes the tag pebble-test-<n>. GitHub builds
                                                         it and puts it on a pre-release (.github/workflows/pebble-test.yml)
    python3 tools/release/pebble_test.py notes <n> <dir> that pre-release's text, for the .pbw files in the folder

The tag makes the commit public. A number is used once: GitHub keeps a release's tag for good, a deleted one's too.
"""
import hashlib
import json
import os
import subprocess
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
REPO = "https://github.com/mauriciabad/sukrara"
TAG = "pebble-test-"
EVERY = REPO + "/releases?q=%22Pebble+test%22&expanded=true"
WHAT = {"app": "the watch app", "hills": "a watch face", "tilt": "another watch face", "plugin": "the plugin, for other makers' watch faces (not in Gravel)"}


def next_number(ls_remote):
    """The number after the highest of `git ls-remote --tags`."""
    names = [line.rsplit("refs/tags/" + TAG, 1)[-1].replace("^{}", "") for line in ls_remote.splitlines() if TAG in line]
    return max([int(n) for n in names if n.isdigit()] or [0]) + 1


def notes(number, folder):
    files = [(app, "sukrara-%s-test-%d.pbw" % (app, number)) for app in WHAT]
    sums = []
    for app, name in files:
        with open(os.path.join(folder, name), "rb") as f:
            sums.append("- [`%s`](%s/releases/download/%s%d/%s): %s\n  SHA-256 `%s`" % (
                name, REPO, TAG, number, name, WHAT[app], hashlib.sha256(f.read()).hexdigest()))
    return """**For testing, not for everyday use. Not a medical device.** It can be wrong, late or silent: keep the alerts on your phone on.

## Files

%s

## Install it

You need Sukrara for Android in the test version you were given with this: the one everybody can get doesn't talk to a Pebble yet.

1. On the phone that your Pebble is paired to, tap a file above, then open it with **the Pebble app** or **Gravel**. In both you can
   also open it from the app itself: Apps, *Sideload App*.
2. Gravel shows what the file may do and asks: it exchanges data with *app.mauri.sukrara*, which is Sukrara, and nothing else.
3. In Sukrara: Settings, Share with apps, Watches, **Pebble**, and turn it on. Then open *Sukrara (test)* on the watch once.

No account, no cable, no store. Both apps have to be in the same profile of the phone.

## The next one

It doesn't update itself. [Every test build, the newest first](%s): keep that link. Open the new file over the old one, without
removing it first; the number at the end of its version, here **%d**, says which one you have. The version from the store will be an app
of its own beside this one: remove this one then.

## Is it ours?

A Pebble file has no signature. GitHub built these from the code of this tag and signed that it did: with the
[GitHub CLI](https://cli.github.com), `gh attestation verify <file> -R mauriciabad/sukrara`.
""" % ("\n".join(sums), EVERY, number)


def git(*args):
    return subprocess.run(["git", "-C", ROOT] + list(args), capture_output=True, text=True, check=True).stdout.strip()


def main(argv):
    if argv[:1] == ["notes"]:
        print(notes(int(argv[1]), argv[2]))
        return 0
    if argv not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    if git("status", "--porcelain"):
        sys.exit("the tree isn't clean: a test build is a commit's")
    tag = TAG + str(next_number(git("ls-remote", "--tags", "origin", TAG + "*")))
    with open(os.path.join(ROOT, "contracts/watchface/payload/pebble.json"), encoding="utf-8") as f:
        ids = {e["app"]: e["test"] for e in json.load(f)["apps"]}
    print("%s: %s\n  ids %s" % (tag, git("log", "-1", "--format=%h %s"), ", ".join("%s %s" % i for i in ids.items())))
    if argv:
        print("  dry run: no tag made")
        return 0
    git("tag", tag)
    git("push", "origin", "refs/tags/" + tag)
    print("  pushed. In about 5 minutes: %s/releases/tag/%s" % (REPO, tag))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
