#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The Windows app follows the Mac app file by file: apps/windows/twins.json lists every Mac source file with its Windows
twin (rules: apps/windows/PORTING.md). Python 3.9 stdlib only; tools/check (check `twins`) runs it on every change.

    python3 tools/windows/twins.py            write apps/windows/PARITY.md: what the Mac app has and Windows doesn't yet
    python3 tools/windows/twins.py --check    exit 1 when the list is wrong or PARITY.md is stale

An entry of twins.json, by the Mac file's path under apps/macos/Sources/:
    "Sukrara.Graph/Chart.cs"                          its twin under apps/windows/src/ (or a list of them)
    {"twin": …, "todo": "…", "feature": "…"}          a twin that doesn't do everything yet: what is missing
    {"pending": "<feature>"}                          no twin yet; the feature is a section of docs/FEATURES.md, or
                                                      "Foundation" for what no one sees
    {"none": "<why>"}                                 no twin of its own: only the Mac needs it, or the logic has it, which
                                                      is Android's Kotlin (docs/67; "the logic's: …")
"""
import json
import os
import re
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
MAC = "apps/macos/Sources/"
WIN = "apps/windows/src/"
TWINS = "apps/windows/twins.json"
PARITY = "apps/windows/PARITY.md"
FEATURES = "docs/FEATURES.md"
FOUNDATION = "Foundation"
LOGICS = "the logic's"
MAC_FILE = re.compile(re.escape(MAC) + r".+\.(swift|c)$")


def twins_of(entry):
    """The Windows files of an entry (paths under apps/windows/src/)."""
    t = entry.get("twin") if isinstance(entry, dict) else entry
    return [t] if isinstance(t, str) else list(t or [])


def sections(features):
    """docs/FEATURES.md's sections, without what each says about its platforms ("Alerts", "Nightscout as a source")."""
    return [re.sub(r"\s*\([^)]*\)$", "", s).strip() for s in re.findall(r"(?m)^## (.+)$", features)]


def problems(files, listed, features):
    """What is wrong with the list, for the tracked `files`: one line each."""
    files, known, out = set(files), set(sections(features)) | {FOUNDATION}, []
    mac = {f[len(MAC):] for f in files if MAC_FILE.match(f)}
    for f in sorted(mac - set(listed)):
        out.append("%s%s isn't in %s: write its Windows twin (apps/windows/PORTING.md) and list it, or list it as\n"
                   "{\"pending\": \"<its section of docs/FEATURES.md>\"} or {\"none\": \"<why it needs none>\"}." % (MAC, f, TWINS))
    for f in sorted(set(listed) - mac):
        out.append("%s lists %s, which the Mac app no longer has: remove it, and its twin." % (TWINS, f))
    for f, entry in sorted(listed.items()):
        for t in twins_of(entry):
            if WIN + t not in files:
                out.append("%s: %s's twin %s%s doesn't exist." % (TWINS, f, WIN, t))
        if not isinstance(entry, dict):
            continue
        kinds = [k for k in ("twin", "pending", "none") if k in entry]
        if len(kinds) != 1:
            out.append("%s: %s needs exactly one of twin, pending, none." % (TWINS, f))
        if "none" in entry and len(str(entry["none"])) < 15:
            out.append("%s: %s: say why it needs none." % (TWINS, f))
        if "twin" in entry and not entry.get("todo"):
            out.append("%s: %s: a twin that does everything is written as its path alone." % (TWINS, f))
        feature = entry.get("pending") or (entry.get("feature") if "twin" in entry else None)
        if "none" not in entry and feature not in known:
            out.append("%s: %s: '%s' isn't a section of %s (or %s)." % (TWINS, f, feature, FEATURES, FOUNDATION))
    return out


def one_sided(changed, listed):
    """([Mac files changed without their twin], [twins changed without their Mac file]) among the `changed` paths."""
    changed, mac, win = set(changed), [], []
    for f, entry in sorted(listed.items()):
        twins = [WIN + t for t in twins_of(entry)]
        if not twins:
            continue
        touched = [t for t in twins if t in changed]
        if MAC + f in changed and not touched:
            mac.append((MAC + f, twins))
        elif touched and MAC + f not in changed:
            win.append((touched[0], MAC + f))
    return mac, win


def parity(listed, features, lines):
    """PARITY.md. `lines` = {Mac file: how many lines}."""
    order = [FOUNDATION] + sections(features)
    rows, done, total = {}, 0, 0
    for f, entry in listed.items():
        if isinstance(entry, dict) and "none" in entry:
            continue
        total += lines.get(f, 0)
        if not isinstance(entry, dict):
            done += lines.get(f, 0)
            continue
        rows.setdefault(entry.get("pending") or entry["feature"], []).append((f, entry))
    out = ["<!-- Sukrara — https://github.com/mauriciabad/sukrara -->", "<!-- Copyright (C) 2026 Maurici Abad -->",
           "<!-- SPDX-License-Identifier: GPL-3.0-or-later -->",
           "<!-- GENERATED by tools/windows/twins.py from twins.json. Do not edit: change the list and run it. -->", "",
           "# What the Mac app has and Windows doesn't yet", "",
           "The Windows app is to do everything the Mac app does. Of the Mac's code that needs a twin in C#, **%d %%** has its"
           % (100 * done // total if total else 0),
           "Windows twin (by lines). Each row is a section of [FEATURES.md](../../docs/FEATURES.md); how twins work:",
           "[PORTING.md](PORTING.md).", "", "| Feature | Mac code still without a twin | Partly there |", "|---|---|---|"]
    for name in sorted(rows, key=order.index):
        missing = sorted(f for f, e in rows[name] if "pending" in e)
        partly = sorted((f, e["todo"]) for f, e in rows[name] if "twin" in e)
        n = sum(lines.get(f, 0) for f in missing)
        what = "%d lines: %s" % (n, ", ".join(os.path.basename(f).rsplit(".", 1)[0] for f in missing)) if missing else ""
        out.append("| %s | %s | %s |" % (name, what, "; ".join(
            "%s: %s" % (os.path.basename(f).rsplit(".", 1)[0], t) for f, t in partly)))
    only = sorted((f, e["none"]) for f, e in listed.items() if isinstance(e, dict) and "none" in e)
    logic = [f for f, why in only if why.startswith(LOGICS)]
    out += ["", "## Without a twin of their own", "", "The logic does these for the Windows app, with Android's Kotlin (docs/67): "
            + ", ".join("`%s`" % f.rsplit(".", 1)[0] for f in logic) + ".", ""]
    out += ["- `%s`: %s" % (f, why) for f, why in only if f not in logic]
    return "\n".join(out) + "\n"


def main(argv):
    def read(path):
        with open(os.path.join(ROOT, path), encoding="utf-8") as f:
            return f.read()
    listed, features, files, lines = json.loads(read(TWINS))["files"], read(FEATURES), [], {}
    for top in (MAC, WIN):
        for folder, _, names in os.walk(os.path.join(ROOT, top)):
            for name in names:
                path = os.path.relpath(os.path.join(folder, name), ROOT).replace(os.sep, "/")
                files.append(path)
                if MAC_FILE.match(path):
                    lines[path[len(MAC):]] = read(path).count("\n")
    bad = problems(files, listed, features)
    for b in bad:
        print(b)
    text = parity(listed, features, lines) if not bad else ""
    if "--check" in argv:
        stale = not bad and (not os.path.exists(os.path.join(ROOT, PARITY)) or read(PARITY) != text)
        if stale:
            print("%s is stale: run python3 tools/windows/twins.py" % PARITY)
        return 1 if bad or stale else 0
    if bad:
        return 1
    with open(os.path.join(ROOT, PARITY), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("wrote", PARITY)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
