#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# quiet-app.sh <Sukrara.app built for the simulator> <simulator's id> : installs a copy whose sounds are silence (same names, same lengths), so
# an alert can be tried on this Mac without anybody hearing a false low. The app's code is the same. Prints OK, or stops before installing.
set -euo pipefail
app=$1; sim=$2; [ -d "$app" ] || { echo "no app $app"; exit 2; }
grep -q iPhoneSimulator "$app/Info.plist" || plutil -p "$app/Info.plist" | grep -q iPhoneSimulator || { echo "not built for the simulator"; exit 2; }
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT; cp -cR "$app" "$t/" 2>/dev/null || cp -R "$app" "$t/"; q="$t/$(basename "$app")"
python3 -I - "$q" "$t" <<'P'
import concurrent.futures as cf, os, re, subprocess, sys, wave
app, tmp = sys.argv[1:]
kinds = (".caf", ".wav", ".m4a", ".mp3", ".aiff", ".aif")
def silence(f):
    info = subprocess.run(["afinfo", f], capture_output=True, text=True, check=True).stdout
    sec = float(re.search(r"estimated duration: ([\d.]+)", info).group(1))
    w = os.path.join(tmp, "%d.wav" % abs(hash(f)))
    with wave.open(w, "wb") as o:
        o.setnchannels(1); o.setsampwidth(2); o.setframerate(44100); o.writeframes(b"\0\0" * int(44100 * sec))
    kind = {".caf": "caff", ".wav": "WAVE", ".m4a": "m4af", ".mp3": "caff", ".aiff": "AIFF", ".aif": "AIFF"}[os.path.splitext(f)[1]]
    data = {"caff": "LEI16", "WAVE": "LEI16", "AIFF": "BEI16", "m4af": "aac"}[kind]
    os.remove(f); subprocess.run(["afconvert", "-f", kind, "-d", data, w, f], check=True)
    subprocess.run(["afconvert", "-f", "WAVE", "-d", "LEI16", f, w], check=True)      # and read back: is it silent?
    with wave.open(w) as r: loud = any(r.readframes(r.getnframes()))
    os.remove(w); return f if loud else None
files = [os.path.join(d, n) for d, _, ns in os.walk(app) for n in ns if n.lower().endswith(kinds)]
with cf.ThreadPoolExecutor(4) as pool: bad = [x for x in pool.map(silence, files) if x]
if not files or bad: sys.exit("NOT SILENT: %s" % (bad or "no sounds found"))
print(len(files), "sounds are silence")
P
codesign --force --sign - --preserve-metadata=entitlements,identifier,flags "$q" 2>/dev/null
xcrun simctl terminate "$sim" app.mauri.sukrara 2>/dev/null || true
xcrun simctl install "$sim" "$q"
# what an earlier copy left for iOS to play
data=$(xcrun simctl get_app_container "$sim" app.mauri.sukrara data); rm -rf "$data/Library/Sounds"
echo "OK, installed silent on $sim. iOS's own sound (a sensor's or sharing's notice) isn't in the app: don't start those."
