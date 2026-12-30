#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Which app has which feature: THE registry contracts/features/features.json (docs/64-feature-parity.md). Python 3.9
stdlib only. tools/check/check.py calls check_tree and check_change (check `parity-features`); by hand:

    python3 tools/features/features.py                 what is missing, counted per platform
    python3 tools/features/features.py matrix [text]   every feature × platform (only the ids or names with this text)
    python3 tools/features/features.py gaps <platform> what it lacks: to build, to finish, to decide, and on purpose
    python3 tools/features/features.py settings <platform>  the settings a person can't set there, under their feature's word
    python3 tools/features/features.py issues          the values whose GitHub issue is closed (asks gh)
"""
import collections
import fnmatch
import json
import os
import re
import subprocess
import sys

REGISTRY = "contracts/features/features.json"
CATALOG = "docs/FEATURES.md"
TILES = "website/src/content/docs/features.mdx"
SETTINGS = "contracts/settings/settings.json"
SURFACES = "contracts/graph/surfaces/surfaces.json"
SOURCES = "contracts/sources/sources.json"
APPS = "contracts/apps/apps.json"
STRICT = "tools/check/features-strict"
CHECK = "parity-features"

HAS = ("yes", "as", "part")
STATES = HAS + ("todo", "no", "ask")
NEEDS_TEXT = ("as", "part", "no", "ask")
VALUE = re.compile(r"(yes|as|part|todo|no|ask)(?::\s*(.*?))?\s*((?:#\d+\s*)*)$")
FIELDS = ("id", "name", "who", "wrist", "docs", "tiles", "settings", "surfaces", "sources", "pumps")
CLAIMS = ("docs", "tiles", "settings", "surfaces", "sources", "pumps")
WHO = ("wearer", "follower", "both")
HELP = "docs/64-feature-parity.md"


def value(text):
    """(state, what it says, its issues) of a platform's value; ValueError when it is none."""
    m = VALUE.match(text or "")
    if not m:
        raise ValueError("%r isn't yes / as: / part: / todo: / no: / ask:" % text)
    return m.group(1), (m.group(2) or "").strip(), m.group(3).split()


def state(feature, platform):
    """A platform's state for a feature; None: it says nothing (a platform still being built lacks it)."""
    return value(feature[platform])[0] if platform in feature else None


def family(platform_or_feature, platforms):
    """'app' or 'wrist'. A feature is of the family of the platforms it names, and an app feature says its 'wrist'."""
    if "family" in platform_or_feature:
        return platform_or_feature["family"]
    if "wrist" in platform_or_feature:
        return "app"
    named = [p["family"] for p in platforms if p["id"] in platform_or_feature]
    return named[0] if named else "app"


def problems(reg):
    """What is wrong inside the registry itself."""
    out = []
    platforms, seen = reg.get("platforms", []), set()
    ids = {p["id"] for p in platforms}
    rows = {f.get("id"): f for f in reg.get("features", [])}
    for f in reg.get("features", []):
        fid = f.get("id", "?")
        if fid in seen or not re.fullmatch(r"[a-z]+(\.[a-z0-9_]+)+", fid):
            out.append("feature '%s': its id is taken, or isn't like 'log.pens'." % fid)
        seen.add(fid)
        if f.get("who") not in WHO or not f.get("name"):
            out.append("feature %s: needs a 'name' and 'who' (%s)." % (fid, ", ".join(WHO)))
        fam = family(f, platforms)
        for key in f:
            if key not in FIELDS and key not in ids:
                out.append("feature %s: '%s' is neither a platform nor a field (%s)." % (fid, key, ", ".join(FIELDS)))
        if fam == "app" and "wrist" not in f:
            out.append("feature %s: say its 'wrist': the wrist feature that keeps the same rule or numbers, or \"no\"." % fid)
        if f.get("wrist", "no") != "no" and family(rows.get(f["wrist"], {"family": "?"}), platforms) != "wrist":
            out.append("feature %s: 'wrist' names '%s', which isn't a wrist feature." % (fid, f["wrist"]))
        for p in platforms:
            pid = p["id"]
            if pid not in f:
                if p["family"] == fam and p["stage"] == "out":
                    out.append("feature %s says nothing about %s. Add one of:\n"
                               "  \"%s\": \"yes\"  ·  \"as: <its form there>\"  ·  \"todo: <note> #<issue>\"  ·  \"no: <why not, on purpose>\"\n"
                               "  ·  \"ask: <what the owner has to decide>\"" % (fid, p["name"], pid))
                continue
            if p["family"] != fam:
                out.append("feature %s: %s is a %s platform, this is a feature of the other family." % (fid, pid, p["family"]))
                continue
            try:
                st, text, issues = value(f[pid])
            except ValueError as e:
                out.append("feature %s, %s: %s." % (fid, pid, e))
                continue
            if st in NEEDS_TEXT and len(text) < 8:
                out.append("feature %s, %s: '%s:' needs its words." % (fid, pid, st))
            if p["stage"] == "out" and st in ("todo", "part") and not issues:
                out.append("feature %s: %s is out, so what it lacks names its issue (\"%s: … #123\"), or it is forgotten." % (fid, p["name"], st))
    return out


# --- the other registries --------------------------------------------------------------------------------------------


def inventory(read):
    """{kind: {entry: the platforms it is on, or None when that registry doesn't say}}, from the files themselves."""
    inv = {}
    inv["docs"] = {h.strip(): None for h in re.findall(r"(?m)^## (.+)$", read(CATALOG) or "")}
    inv["tiles"] = {t: None for t in re.findall(r'<FeatureTile\b[^>]*?\stitle="([^"]+)"', read(TILES) or "")}
    known = [p["id"] for p in json.loads(read(REGISTRY))["platforms"]]
    settings = json.loads(read(SETTINGS) or "{}").get("settings", [])
    inv["settings"] = {s["id"]: {p for p in known if s.get(p) and "none" not in s[p]} for s in settings}
    # why a platform has none of it ("iphoneNo")
    inv["no"] = {s["id"]: {p: s[p + "No"] for p in known if s.get(p + "No")} for s in settings}
    surfaces = collections.defaultdict(set)
    for platform, part in json.loads(read(SURFACES) or "{}").items():
        for s in part.get("surfaces", []) if isinstance(part, dict) else []:
            surfaces[s["id"]].add(platform)
    inv["surfaces"] = dict(surfaces)
    sources = json.loads(read(SOURCES) or "{}")
    inv["sources"] = {s["id"]: set(s["platforms"]) for s in sources.get("sources", [])}
    inv["pumps"] = {p["id"]: set(p["platforms"]) if "platforms" in p else None for p in sources.get("pumps", [])}
    return inv


def claimants(reg, kind, entry):
    """The features an entry belongs to: those with the most exact claim on it (a heading: every claim, by its start)."""
    best, found = -1, []
    for f in reg["features"]:
        for claim in f.get(kind, []):
            if kind == "docs":
                if entry.startswith(claim):
                    found.append(f)
                continue
            if fnmatch.fnmatchcase(entry, claim):
                exact = 1000 if claim == entry else len(claim)
                if exact > best:
                    best, found = exact, []
                if exact == best:
                    found.append(f)
    return found


WHAT = {"docs": "%s '## %%s'" % CATALOG, "tiles": "the Features page's tile '%s'", "settings": "the setting %s",
        "surfaces": "the surface %s", "sources": "the source %s", "pumps": "the pump source %s"}


def coverage(reg, inv):
    """Entries of the other registries that no feature has, claims on nothing, and values the other registries deny."""
    out = []
    for kind in CLAIMS:
        for entry, on in inv[kind].items():
            owners = claimants(reg, kind, entry)
            if not owners and not (kind == "docs" and entry in reg.get("not_features", [])):
                out.append("%s belongs to no feature. Is it part of one there is? Add it to that line's '%s'. Something new a\n"
                           "person would ask about? Add a line with who has it, on every platform (%s)." % (WHAT[kind] % entry, kind, HELP))
            for p in on or ():
                if owners and all(state(f, p) in ("no", "todo", "ask") for f in owners if family(f, reg["platforms"]) == platform_family(reg, p)):
                    f = owners[0]
                    out.append("%s is on %s, but %s says \"%s\" there. One of them is wrong." % (WHAT[kind] % entry, p, f["id"], f.get(p, "nothing")))
        for f in reg["features"]:
            for claim in f.get(kind, []):
                if not any(e.startswith(claim) if kind == "docs" else fnmatch.fnmatchcase(e, claim) for e in inv[kind]):
                    out.append("feature %s: '%s' of its '%s' isn't there any more (renamed? gone?)." % (f["id"], claim, kind))
    return out


def platform_family(reg, pid):
    return next((p["family"] for p in reg["platforms"] if p["id"] == pid), None)


def check_tree(read, rep, strict):
    """The whole registry at one revision (read: path -> text). Notes while tools/check/features-strict is absent."""
    text = read(REGISTRY)
    if not text:
        return
    level = "FAIL" if strict else "NOTE"
    try:
        reg = json.loads(text)
    except ValueError as e:
        return rep.add("FAIL", CHECK, "%s is not valid JSON: %s" % (REGISTRY, e))
    found = problems(reg)
    found += coverage(reg, inventory(read)) if not found else []
    for p in found:
        rep.add(level, CHECK, "%s: %s" % (REGISTRY, p))


# --- one change ------------------------------------------------------------------------------------------------------


def questions(reg, changes):
    """What a change leaves unanswered. changes: [(file, parsed change file)] of the change files it adds. Yields
    (kind, file, platform, features): 'features' the file names none · 'unknown' ids that aren't there · 'untrue' the
    file names a platform whose registry value says it hasn't got them · 'other' a platform that has the feature too and
    isn't in the change."""
    rows = {f["id"]: f for f in reg["features"]}
    for name, c in changes:
        if c.get("features") is None:
            yield "features", name, None, []
            continue
        unknown = [i for i in c["features"] if i not in rows]
        if unknown:
            yield "unknown", name, None, unknown
            continue
        mine = [rows[i] for i in c["features"]]
        for p in reg["platforms"]:
            pid = p["id"]
            here = [f for f in mine if family(f, reg["platforms"]) == p["family"]]
            if set(p["apps"]) & set(c["apps"]):
                if here and not any(state(f, pid) in HAS for f in here):
                    yield "untrue", name, pid, [f["id"] for f in here]
                continue
            # A form of its own ('as'), there or here, is asked about only for something new: a fix to a chip is no fix
            # to a menu bar. A watch is asked when it keeps the same rule ('wrist').
            here += [rows[f["wrist"]] for f in mine if f.get("wrist", "no") != "no" and p["family"] == "wrist"]
            forms = {f["id"] for f in mine if any(state(f, q["id"]) == "as" for q in reg["platforms"] if set(q["apps"]) & set(c["apps"]))}
            asked = [f for f in here if state(f, pid) in HAS
                     and (c["kind"] == "feature" or state(f, pid) != "as" and f["id"] not in forms)]
            # its twin: a change file of its own for that platform (one that names this file's apps too is another change)
            twins = {i for _, o in changes if set(p["apps"]) & set(o["apps"]) and not set(c["apps"]) & set(o["apps"])
                     for i in o.get("features") or []}
            asked = [f["id"] for f in asked if f["id"] not in twins]
            if asked and pid not in c.get("not", {}):
                yield "other", name, pid, sorted(set(asked))


def gained(old, new):
    """(feature, platform) values that say a platform has a feature now and didn't before."""
    was = {f["id"]: f for f in old["features"]}
    for f in new["features"]:
        for p in new["platforms"]:
            if p["id"] in f and state(f, p["id"]) in HAS and f["id"] in was and state(was[f["id"]], p["id"]) not in HAS:
                yield f, p


def answered(old, new):
    """(feature, platform) values the change edits: that is an answer about that platform too."""
    was = {f["id"]: f for f in old["features"]}
    return {(f["id"], p["id"]) for f in new["features"] for p in new["platforms"]
            if f["id"] in was and f.get(p["id"]) != was[f["id"]].get(p["id"])}


def check_change(read, read_old, changes, touched, fixed, rep, strict):
    """The coupling rules. changes: the change files added (parsed); touched(app id) -> True when the change has files of
    that app; fixed: a 'Registry-fix: <reason>' trailer says the registry was wrong, nothing was built."""
    try:
        new = json.loads(read(REGISTRY) or "")
        old = json.loads(read_old(REGISTRY) or '{"features": []}')
        if problems(new):
            return  # check_tree says what is wrong
    except ValueError:
        return
    level = "FAIL" if strict else "NOTE"
    names = {p["id"]: p for p in new["platforms"]}
    told = answered(old, new)
    for kind, name, pid, ids in questions(new, changes):
        if kind == "features":
            rep.add(level, CHECK, "%s doesn't say which features it changes. Add to its front matter, from %s:\n"
                    "  features: [<id>, …]\nNew, and a person would ask about it? Add its line there first. Not about any feature: features: []" % (name, REGISTRY))
        elif kind == "unknown":
            rep.add(level, CHECK, "%s: no feature %s in %s." % (name, ", ".join(ids), REGISTRY))
        elif kind == "untrue":
            rep.add(level, CHECK, "%s names %s, but %s says it hasn't got %s. Built now? Set its value to \"yes\" (or\n"
                    "\"part: <what is missing> #issue\") in the same change." % (name, names[pid]["name"], REGISTRY, ", ".join(ids)))
        else:
            left = [i for i in ids if (i, pid) not in told]
            if left:
                rep.add(level, CHECK, "%s changes %s, which %s has too, and nothing says what happens there. One of:\n"
                        "  · change it there as well (name its app in 'apps')\n"
                        "  · later: in %s, \"%s\": \"part: <what is missing> #<issue>\"\n"
                        "  · it doesn't concern it: in %s, 'not-%s: <why, checked in its code>'"
                        % (name, ", ".join(left), names[pid]["name"], REGISTRY, pid, name, pid))
    if not fixed and old["features"]:
        for f, p in gained(old, new):
            if not any(touched(a) for a in p["apps"]):
                rep.add(level, CHECK, "%s: %s has %s now (\"%s\"), but the change touches none of its files. Only correcting the\n"
                        "registry? Add the trailer  Registry-fix: <how you know>" % (REGISTRY, p["name"], f["id"], f[p["id"]]))


# --- by hand ---------------------------------------------------------------------------------------------------------

MARK = {"yes": "yes", "as": "as…", "part": "part", "todo": "todo", "no": "no", "ask": "ask", None: "-"}


def groups(reg, pid):
    """{group: [feature]} of a platform. A silent value of a platform being built is 'to build', or 'to decide' when
    the platform it is measured against hasn't got it either."""
    p = next(x for x in reg["platforms"] if x["id"] == pid)
    out = collections.OrderedDict((g, []) for g in ("has", "finish", "build", "decide", "no"))
    for f in reg["features"]:
        if family(f, reg["platforms"]) != p["family"]:
            continue
        st = state(f, pid)
        if st is None:
            st = "todo" if state(f, p.get("like", pid)) in HAS + ("todo",) else "ask"
        out[{"yes": "has", "as": "has", "part": "finish", "todo": "build", "ask": "decide", "no": "no"}[st]].append(f)
    return out


def summary(reg):
    lines = ["%-12s %4s %7s %6s %7s %11s" % ("", "has", "finish", "build", "decide", "on purpose")]
    for p in reg["platforms"]:
        g = groups(reg, p["id"])
        lines.append("%-12s %4d %7d %6d %7d %11d   of %d%s" % (p["name"], *[len(v) for v in g.values()], sum(map(len, g.values())),
                                                              "" if p["stage"] == "out" else ", being built"))
    return "\n".join(lines)


def matrix(reg, text=""):
    lines = []
    for fam in ("app", "wrist"):
        ps = [p for p in reg["platforms"] if p["family"] == fam]
        lines.append(("%-24s %s" % ("", " ".join("%-7s" % p["name"] for p in ps))).rstrip())
        for f in reg["features"]:
            if family(f, reg["platforms"]) == fam and text.lower() in (f["id"] + " " + f["name"]).lower():
                lines.append("%-24s %s  %s" % (f["id"], " ".join("%-*s" % (max(7, len(p["name"])), MARK[state(f, p["id"])]) for p in ps), f["name"]))
        lines.append("")
    return "\n".join(lines).rstrip()


TITLES = {"finish": "To finish", "build": "To build", "decide": "To decide", "no": "Not there, on purpose"}


def gaps(reg, pid):
    lines, p = [], next(x for x in reg["platforms"] if x["id"] == pid)
    for g, title in TITLES.items():
        fs = groups(reg, pid)[g]
        lines.append("%s on %s: %d" % (title, p["name"], len(fs)))
        for f in fs:
            says = f.get(pid) or ("%s: %s" % (p["like"], f.get(p["like"], "nothing")) if p.get("like") else "")
            lines.append("  %-22s %s  (%s)%s" % (f["id"], f["name"], f["who"], "\n" + " " * 25 + says if says and says != "todo" else ""))
    return "\n".join(lines)


def missing_settings(reg, pid, inv):
    """The settings of the other apps that aren't on a platform, by feature, with what the registry says of it there; then,
    by its reason, what it can't have or doesn't need."""
    lines, by, no = [], collections.OrderedDict(), collections.OrderedDict()
    fam = platform_family(reg, pid)
    for entry, on in inv["settings"].items():
        if inv["no"][entry].get(pid):
            no.setdefault(inv["no"][entry][pid], []).append(entry)
            continue
        for f in claimants(reg, "settings", entry) if pid not in on else ():
            if family(f, reg["platforms"]) == fam:
                by.setdefault(f["id"], (f, []))[1].append(entry)
    for f, entries in by.values():
        lines.append("%s: %s\n    %s" % (f["id"], f.get(pid, "not there yet"), ", ".join(entries)))
    if no:
        lines.append("\nWhat it can't have or doesn't need:")
        lines += ["%s\n    %s" % (why, ", ".join(entries)) for why, entries in no.items()]
    return "\n".join(lines)


def main(argv):
    root = subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=os.path.dirname(os.path.abspath(__file__)),
                          capture_output=True, text=True, check=True).stdout.strip()

    def read(path):
        try:
            with open(os.path.join(root, path), encoding="utf-8") as f:
                return f.read()
        except OSError:
            return ""
    reg = json.loads(read(REGISTRY))
    wrong = problems(reg)
    if wrong:
        print("\n".join(wrong))
        return 1
    cmd = argv[0] if argv else ""
    if cmd == "":
        print(summary(reg))
    elif cmd == "matrix":
        print(matrix(reg, " ".join(argv[1:])))
    elif cmd == "gaps" and len(argv) == 2 and argv[1] in [p["id"] for p in reg["platforms"]]:
        print(gaps(reg, argv[1]))
    elif cmd == "settings" and len(argv) == 2 and argv[1] in [p["id"] for p in reg["platforms"]]:
        print(missing_settings(reg, argv[1], inventory(read)))
    elif cmd == "issues":
        states = {}
        for f in reg["features"]:
            for p in reg["platforms"]:
                for n in value(f[p["id"]])[2] if p["id"] in f else []:
                    if n not in states:
                        states[n] = subprocess.run(["gh", "issue", "view", n[1:], "--json", "state", "-q", ".state"], cwd=root,
                                                   capture_output=True, text=True).stdout.strip() or "not found"
                    if states[n] != "OPEN":
                        print("%s, %s: \"%s\", but %s is %s" % (f["id"], p["id"], f[p["id"]], n, states[n].lower()))
    else:
        print(__doc__)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
