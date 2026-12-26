#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What a built Pebble app must be before anyone gets it (apps/pebble/build.sh runs it): the id of the registry
(contracts/watchface/payload/pebble.json), every watch inside, no JavaScript in the app and the faces, only the permissions
expected, no test code, and on every watch its own icon and the memory budget.json asks for. Prints the file's SHA-256.

  verify_pbw.py <app|hills|tilt|plugin> <file.pbw> [--test]
  verify_pbw.py --use-test-id <app> <package.json> [<number>]   puts the test UUID in, and the test build's number as the last
                                                                of its version, so that the watch's owner sees which one it is"""
import hashlib
import json
import os
import struct
import sys
import uuid
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
REGISTRY = os.path.join(HERE, "../../../contracts/watchface/payload/pebble.json")
WATCHES = ["aplite", "basalt", "chalk", "diorite", "emery", "flint", "gabbro"]
PERMISSIONS = {"app": [], "hills": [], "tilt": [], "plugin": ["LocalNetwork"]}
# PebbleProcessInfo (the SDK's pebble_process_info.h): the magic, three versions, the load size, the entry, a checksum, the
# name, the company, the icon, the symbols, the flags, the relocations, the UUID, the resources' checksum and time, the size
INFO = struct.Struct("<8s6sHII32s32sIIII16sIIH")
TEST_WORDS = [b"sk_flat", b"SK_CASES", b"check.c doesn't know"]


def entry(app):
    with open(REGISTRY, encoding="utf-8") as f:
        return next(a for a in json.load(f)["apps"] if a["app"] == app)


def problems(app, path, test):
    out = []
    want = entry(app)["test" if test else "id"]
    with open(os.path.join(HERE, "../budget.json"), encoding="utf-8") as f:
        budget = json.load(f)
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        info = json.loads(z.read("appinfo.json"))
        if info["uuid"].lower() != want:
            out.append("its id is %s, pebble.json says %s" % (info["uuid"], want))
        asked = [p["name"] if isinstance(p, dict) else p for p in info.get("usesPermissions", [])]
        if asked != PERMISSIONS[app]:
            out.append("it asks for %s, expected %s" % (asked, PERMISSIONS[app]))
        scripts = [n for n in names if n.endswith((".js", ".js.map"))]
        if app != "plugin" and scripts:
            out.append("JavaScript inside: %s (nothing of ours in the Pebble app may go online or reach its log)" % scripts)
        if app == "plugin":
            return out if scripts else out + ["no script inside"]
        for w in WATCHES:
            # aplite's files may stand at the top, as before there were others
            at = next((n for n in ("%s/pebble-app.bin" % w, "pebble-app.bin" if w == "aplite" else "") if n in names), None)
            if at is None:
                out.append("nothing for %s" % w)
                continue
            b = z.read(at)
            f = INFO.unpack_from(b)
            if not f[0].startswith(b"PBLAPP") or str(uuid.UUID(bytes=f[11])) != want:
                out.append("%s: not a Pebble app with this id" % w)
                continue
            if not f[7]:
                out.append("%s: no icon of its own in the watch's list (package.json, menuIcon)" % w)
            left = budget["ram"][w] - f[14]
            print("  %-8s %6d bytes, %6d left (at least %d)" % (w, f[14], left, budget["heap"][app][w]))
            if left < budget["heap"][app][w]:
                out.append("%s: %d bytes left for the heap, budget.json asks for %d" % (w, left, budget["heap"][app][w]))
            out += ["%s: test code inside (%s)" % (w, t.decode()) for t in TEST_WORDS if t in b]
    return out


def main(args):
    if args[:1] == ["--use-test-id"]:
        with open(args[2], encoding="utf-8") as f:
            package = json.load(f)
        package["pebble"]["uuid"] = entry(args[1])["test"]
        package["pebble"]["displayName"] += " (test)"
        if args[3:]:
            package["version"] = "%s.%d" % (package["version"].rsplit(".", 1)[0], int(args[3]))
        with open(args[2], "w", encoding="utf-8") as f:
            json.dump(package, f, indent=2, ensure_ascii=False)
        return
    found = problems(args[0], args[1], "--test" in args)
    if found:
        sys.exit("\n".join(["%s: not to be handed out" % args[1]] + ["  " + p for p in found]))
    with open(args[1], "rb") as f:
        print("%s\n  SHA-256 %s" % (args[1], hashlib.sha256(f.read()).hexdigest()))


if __name__ == "__main__":
    main(sys.argv[1:])
