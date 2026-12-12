#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Checks the MiniMed fake against the MiniMed spike's parser on an emulator (README.md "Self-check").

  python3 -I tools/minimed-fake/check.py emulator-5554 [--keep]

1. Installs the fake and the spike (investigations/216-minimed/notif-reader), lets the spike's listener read the fake.
2. The spike's self-test over the fake's resources (its layout and strings filled the way MiniMed fills them).
3. Live posts through the fake's broadcast: en / es / de x mg/dL / mmol/L x every arrow, high / low in their three
   forms, no value, updating, reconnecting, messages, warm-up, no shield, the double post, the renamed layout and
   cancel; each read back from the spike's log (files/log.jsonl) and compared.
4. The fake "updated" (the renamed build): the self-test must now fail on the missing sg_value.
5. Undoes its setup and uninstalls both apps (--keep leaves them installed and set up).

Builds nothing: build the three APKs first (README.md). Only ever an emulator: the serial must be emulator-NNNN.
"""
import json
import os
import re
import shlex
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FAKE = "app.mauri.sukrara.fake.minimed"
SPIKE = "dev.spike.minimed"
FAKE_APK = ROOT / "tools/minimed-fake/app/build/outputs/apk/debug/app-debug.apk"
RENAMED_APK = ROOT / "tools/minimed-fake/app/build/outputs/apk/renamed/app-renamed.apk"
SPIKE_APK = ROOT / "investigations/216-minimed/notif-reader/app/build/outputs/apk/debug/app-debug.apk"
RES = ROOT / "tools/minimed-fake/app/src/main/res"
LISTENER = SPIKE + "/" + SPIKE + ".MiniMedListener"
ADB = str(Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk")) / "platform-tools/adb")
PARSED = re.compile(r"Parsed\(state=(.*?), mgdl=(.*?), unit=(.*?), trend=(.*?), iob=(.*?), smartGuard=(.*?), "
                    r"message=(.*?), via=(.*?), problem=(.*?)\)$", re.S)
FIELDS = ("state", "mgdl", "unit", "trend", "iob", "smartGuard", "message", "via", "problem")


def adb(serial, *args, check=True):
    r = subprocess.run([ADB, "-s", serial] + list(args), capture_output=True, text=True)
    if check and r.returncode != 0:
        raise SystemExit("adb %s failed: %s%s" % (" ".join(args), r.stdout, r.stderr))
    return r.stdout


def shell(serial, *words):
    return adb(serial, "shell", " ".join(shlex.quote(str(w)) for w in words))


def strings(lang):
    """The fake's strings in one language (values/, values-es/, values-de/), Android escapes undone."""
    folder = RES / ("values" if lang == "en" else "values-" + lang)
    out = {}
    for e in ET.parse(folder / "strings.xml").getroot().iter("string"):
        out[e.get("name")] = (e.text or "").replace("\\n", "\n").replace("\\'", "'")
    return out


def run_as(serial, command):
    """A shell command in the spike's data folder (adb joins its arguments into one device command line)."""
    return adb(serial, "exec-out", "run-as %s sh -c %s" % (SPIKE, shlex.quote(command)))


def spike_lines(serial, start):
    """The spike's log lines from line [start] (1-based) on."""
    text = run_as(serial, "test -f files/log.jsonl && tail -n +%d files/log.jsonl || true" % start)
    return [line for line in text.splitlines() if line.strip()]


class Log:
    def __init__(self, serial):
        self.serial = serial
        self.next = 1

    def wait(self, count, event="posted", timeout=12.0):
        """The next [count] records of [event] for the fake's notification 7777 (other records are skipped)."""
        got = []
        end = time.time() + timeout
        while time.time() < end and len(got) < count:
            lines = spike_lines(self.serial, self.next)
            self.next += len(lines)
            for line in lines:
                try:
                    rec = json.loads(line)
                except ValueError:
                    continue
                if rec.get("pkg") == FAKE and rec.get("id") == 7777 and rec.get("event") == event:
                    got.append(rec)
            if len(got) < count:
                time.sleep(0.25)
        return got


def parsed(rec):
    m = PARSED.match(rec.get("parsed", ""))
    return dict(zip(FIELDS, m.groups())) if m else {"state": "UNPARSED " + rec.get("parsed", "")}


def expect(state, **kw):
    e = {"state": state}
    e.update({k: str(v).lower() if isinstance(v, bool) else str(v) for k, v in kw.items()})
    return e


def cases():
    """(name, extras, [expected parse of each post])."""
    out = []
    for lang in ("en", "es", "de"):
        s = strings(lang)
        for unit, word in (("mgdl", "mg/dL"), ("mmol", "mmol/L")):
            base = {"lang": lang, "unit": unit}
            for a in range(-3, 4):
                out.append(("%s %s arrows %+d" % (lang, word, a), dict(base, mgdl=137, arrows=a),
                            [expect("VALUE", mgdl=137, unit=word, trend=a, iob=1.25, smartGuard=True, via="layout")]))
            for form in ("plain", "nu", "nolinebreak"):
                out.append(("%s %s high %s" % (lang, word, form), dict(base, state="high", form=form),
                            [expect("HIGH", mgdl=400, via="layout")]))
                out.append(("%s %s low 40 %s" % (lang, word, form), dict(base, state="low", form=form),
                            [expect("LOW", mgdl=40, via="layout")]))
            out.append(("%s %s low 50" % (lang, word), dict(base, state="low", mgdl=50), [expect("LOW", mgdl=50)]))
            out.append(("%s %s no value" % (lang, word), dict(base, state="novalue"), [expect("NO_VALUE")]))
            out.append(("%s %s updating" % (lang, word), dict(base, state="updating"), [expect("UPDATING")]))
            out.append(("%s %s reconnecting" % (lang, word), dict(base, state="reconnecting"),
                        [expect("RECONNECTING", iob="null")]))
            out.append(("%s %s message" % (lang, word), dict(base, state="message"),
                        [expect("MESSAGE", message=s["BC_STATUS_NO_SENSOR_SIGNAL"])]))
            out.append(("%s %s warm-up" % (lang, word), dict(base, state="warmup"),
                        [expect("MESSAGE", message=s["BC_STATUS_WARM_UP"])]))
        out.append(("%s own message" % lang, {"lang": lang, "state": "message", "message": "Calibrate soon, please"},
                    [expect("MESSAGE", message="Calibrate soon, please")]))
    out.append(("no shield", {"shield": False}, [expect("VALUE", mgdl=137, smartGuard=False)]))
    out.append(("iob 12.375", {"iob": "12.375", "lang": "de"}, [expect("VALUE", iob=12.375)]))
    out.append(("before the double post", {"mgdl": 137, "iob": "1.250"}, [expect("VALUE", mgdl=137, iob=1.25)]))
    out.append(("double post", {"mgdl": 150, "arrows": 1, "iob": "2.000", "double": True},
                [expect("VALUE", mgdl=137, trend=0, iob=2.0), expect("VALUE", mgdl=150, trend=1, iob=2.0)]))
    out.append(("renamed layout", {"arrows": 2, "layout": "renamed"},
                [expect("VALUE", mgdl=137, unit="mg/dL", trend=2, iob=1.25, smartGuard="null", via="text")]))
    out.append(("renamed layout high", {"state": "high", "layout": "renamed", "lang": "es"},
                [expect("HIGH", mgdl=400, via="text")]))
    return out


def extras(args):
    words = []
    for k, v in args.items():
        flag = "--ez" if isinstance(v, bool) else "--ei" if isinstance(v, int) else "--es"
        words += [flag, k, str(v).lower() if isinstance(v, bool) else v]
    return words


def send(serial, args):
    out = shell(serial, "am", "broadcast", "-n", FAKE + "/.FakeReceiver", *extras(args))
    if "Broadcast completed" not in out:
        raise SystemExit("broadcast failed: " + out)


def selftest(serial):
    """The spike's self-test over the fake's resources: (summary lines, passed, total)."""
    run_as(serial, "rm -f files/selftest.txt")
    shell(serial, "am", "start", "-W", "-n", SPIKE + "/.SelfTestActivity", "--es", "package", FAKE)
    end = time.time() + 60
    while time.time() < end:
        text = run_as(serial, "cat files/selftest.txt 2>/dev/null || true")
        m = re.search(r"(\d+) / (\d+) passed", text)
        if m:
            return text.strip().splitlines(), int(m.group(1)), int(m.group(2))
        if text.startswith("CRASH"):
            return text.strip().splitlines(), 0, -1
        time.sleep(0.5)
    return ["no result in 60 s"], 0, -1


def main():
    argv = [a for a in sys.argv[1:] if not a.startswith("--")]
    keep = "--keep" in sys.argv
    if len(argv) != 1 or not re.fullmatch(r"emulator-\d+", argv[0]):
        raise SystemExit(__doc__)
    serial = argv[0]
    if adb(serial, "shell", "getprop ro.kernel.qemu").strip() != "1" and \
            adb(serial, "shell", "getprop ro.boot.qemu").strip() != "1":
        raise SystemExit("%s doesn't say it's an emulator (ro.kernel.qemu / ro.boot.qemu): refusing." % serial)
    for apk in (FAKE_APK, RENAMED_APK, SPIKE_APK):
        if not apk.exists():
            raise SystemExit("missing %s: build it first (tools/minimed-fake/README.md)" % apk.relative_to(ROOT))

    failures = []
    print("install and set up on %s" % serial)
    adb(serial, "install", "-r", "-d", "-g", str(FAKE_APK))
    adb(serial, "install", "-r", "-g", str(SPIKE_APK))
    shell(serial, "cmd", "notification", "allow_listener", LISTENER)
    shell(serial, "am", "broadcast", "-n", SPIKE + "/.AlsoAccept", "--es", "package", FAKE)
    shell(serial, "dumpsys", "deviceidle", "whitelist", "+" + FAKE)
    run_as(serial, "rm -f files/log.jsonl")
    time.sleep(1)

    lines, ok, total = selftest(serial)
    print("spike self-test on the fake's resources: %d / %d" % (ok, total))
    print("  " + lines[0])
    if ok != total:
        failures += ["self-test: " + line for line in lines if line.startswith("FAIL") or "CRASH" in line] or \
                    ["self-test: %d / %d" % (ok, total)]

    log = Log(serial)
    log.next += len(spike_lines(serial, 1))  # past whatever is in the log already
    all_cases = cases()
    passed = 0
    for name, args, wanted in all_cases:
        send(serial, args)
        got = log.wait(len(wanted))
        bad = []
        if len(got) < len(wanted):
            bad.append("%d of %d posts arrived" % (len(got), len(wanted)))
        for want, rec in zip(wanted, got):
            p = parsed(rec)
            diff = {k: (v, p.get(k)) for k, v in want.items() if p.get(k) != v}
            if diff:
                bad.append(", ".join("%s: wanted %s, got %s" % (k, w, g) for k, (w, g) in diff.items()) +
                           "  [title %r]" % rec.get("extras", {}).get("android.title"))
        if bad:
            failures.append("%s: %s" % (name, "; ".join(bad)))
        else:
            passed += 1
    send(serial, {"cancel": True})
    removed = log.wait(1, event="removed")
    if removed:
        passed += 1
    else:
        failures.append("cancel: no 'removed' record")
    print("live posts read by the spike's listener: %d / %d" % (passed, len(all_cases) + 1))

    print("the fake updated to the renamed build")
    adb(serial, "install", "-r", "-g", str(RENAMED_APK))
    lines, ok, total = selftest(serial)
    print("  spike self-test now: %d / %d (must fail)" % (ok, total))
    print("  " + lines[0])
    if ok == total or "sg_value" not in lines[0]:
        failures.append("renamed build: the self-test should miss sg_value and fail")

    if keep:
        adb(serial, "install", "-r", "-d", "-g", str(FAKE_APK))
        print("kept: both apps installed, the listener allowed, the spike reading the fake")
    else:
        shell(serial, "cmd", "notification", "disallow_listener", LISTENER)
        shell(serial, "dumpsys", "deviceidle", "whitelist", "-" + FAKE)
        adb(serial, "uninstall", FAKE, check=False)
        adb(serial, "uninstall", SPIKE, check=False)
        print("cleaned up: both apps uninstalled")

    for f in failures:
        print("FAIL " + f)
    print("PASS" if not failures else "%d failures" % len(failures))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
