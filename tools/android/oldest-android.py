#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What the app's plain Kotlin modules call of Java exists on the oldest Android Sukrara installs on (#371).

Android Lint finds a call that is too new for `Sdk.MIN`, but it doesn't look into a module without Android (:core:model,
:core:alerts, :core:protocol), and their tests run on the JDK's own Java, which has everything. `LocalDate.ofInstant`, Android 14's,
would have ended the app on 13 only there. So this reads the calls out of the compiled classes and compares them with the SDK's list.
Such a module can't ask for the phone's version, so every hit is an error.

    tools/android/oldest-android.py            after a build (`./gradlew check`; CI's android job)
    tools/android/oldest-android.py DIR…       these class folders instead
"""
import glob
import os
import re
import struct
import sys
import xml.etree.ElementTree as ET

ANDROID = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "apps", "android")
MODULES = ("model", "alerts", "protocol")


def number(since):
    return float(since.split(",")[0].split(":")[-1])


def platform():
    """{class: (its first Android, {member: its first Android}, [what it inherits from])}, of the newest SDK here."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or os.path.expanduser("~/Library/Android/sdk")
    files = glob.glob(os.path.join(sdk, "platforms", "android-*", "data", "api-versions.xml"))
    # a preview has a name instead of a number (android-CANARY): not one to compare with
    numbered = {f: float(m.group(1)) for f in files if (m := re.search(r"android-(\d+(?:\.\d+)?)[^/]*/data/", f))}
    if not numbered:
        sys.exit("oldest-android: no Android SDK platform in %s" % sdk)
    newest = max(numbered, key=numbered.get)
    out = {}
    for c in ET.parse(newest).getroot().iter("class"):
        first = c.get("since") or "1"
        members = {m.get("name"): number(m.get("since") or first) for m in c if m.tag in ("method", "field")}
        out[c.get("name")] = (number(first), members, [m.get("name") for m in c if m.tag in ("extends", "implements")])
    return out


def since(known, cls, member):
    """The first Android where [member] can be called on [cls], its own or inherited; None = the list doesn't have it."""
    first, members, parents = known.get(cls, (0, {}, []))
    found = [max(members[member], first)] if member in members else []
    found += [max(s, first) for s in (since(known, p, member) for p in parents) if s is not None]
    return min(found) if found else None


def calls(data):
    """The (class, member) pairs a class file names: its constant pool's field and method references."""
    pool, at, i = {}, 10, 1
    count = struct.unpack_from(">H", data, 8)[0]
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while i < count:
        tag = data[at]
        if tag == 1:
            size = struct.unpack_from(">H", data, at + 1)[0]
            pool[i] = data[at + 3:at + 3 + size].decode("utf-8", "replace")
            at += 3 + size
        else:
            if tag in (7, 9, 10, 11, 12):
                pool[i] = (tag,) + struct.unpack_from(">H" if tag == 7 else ">HH", data, at + 1)
            at += 1 + sizes[tag]
        i += 2 if tag in (5, 6) else 1
    for v in pool.values():
        if isinstance(v, tuple) and v[0] in (9, 10, 11):
            name, kind = (pool[k] for k in pool[v[2]][1:])
            yield pool[pool[v[1]][1]], name if v[0] == 9 else name + kind


def main(argv):
    with open(os.path.join(ANDROID, "build-logic/convention/src/main/kotlin/app/mauri/sukrara/buildlogic/Shared.kt")) as f:
        oldest = int(re.search(r"const val MIN = (\d+)", f.read()).group(1))
    known = platform()
    folders = argv or [os.path.join(ANDROID, "core", m, "build/classes/kotlin/main") for m in MODULES]
    bad, read = set(), 0
    for folder in folders:
        classes = glob.glob(os.path.join(folder, "**", "*.class"), recursive=True)
        if not classes:
            sys.exit("oldest-android: no classes in %s: build the module first" % os.path.normpath(folder))
        for path in classes:
            read += 1
            with open(path, "rb") as f:
                data = f.read()
            for cls, member in calls(data):
                # java/lang/invoke and runtime: how a class file writes lambdas, string templates and `when`; D8 rewrites them for Android
                if not cls.startswith(("java/", "javax/")) or cls.startswith(("java/lang/invoke/", "java/lang/runtime/")):
                    continue
                first = since(known, cls, member)
                # a member the list doesn't have on a class it has is inherited from one Android doesn't publish (StringBuilder.setLength)
                if (first is None and cls not in known) or (first or 0) > oldest:
                    when = "not in Android" if first is None else "from Android API %g" % first
                    bad.add("%s calls %s.%s: %s" % (os.path.relpath(path, folder)[:-6], cls, member, when))
    for line in sorted(bad):
        print("FAIL " + line)
    if bad:
        print("The oldest Android Sukrara installs on is API %d: write it with what that one has." % oldest)
        return 1
    print("ok: what %d classes call of Java is on Android API %d" % (read, oldest))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
