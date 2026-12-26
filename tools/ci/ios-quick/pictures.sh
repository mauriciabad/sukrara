#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# pictures.sh <folder>: the Debug app for the simulator, silent, and pictures of the pages in $PAGES ("build": only built). A page is
# [scene:]page[:looks][?argument=value&…]; looks are light, dark, es and ax (the largest text), all four when none is named. Into <folder>:
# result.txt (short lines), one sheet per page, each picture whole in full/, the log. $KOTLIN: with Android's engine (minutes more).
# The workflow ios-quick.yml runs it, in the checkout it looks at.
set -uo pipefail
out=$1; here=$(cd "$(dirname "$0")" && pwd); mkdir -p "$out/full"; log="$out/log.txt"; : > "$log"
say() { echo "$*" | tee -a "$out/result.txt"; }
mins() { printf '%d:%02d' $(($1 / 60)) $(($1 % 60)); }
id=$(python3 "$here/shots.py" simulator)
[ "$PAGES" = build ] || { xcrun simctl boot "$id" > /dev/null 2>&1 & }
# without a JDK the app's Kotlin phase goes on without sharing: minutes less, and scenes make it up anyway
[ -n "${KOTLIN:-}" ] && export JAVA_HOME=$JAVA_HOME_21_arm64 || unset JAVA_HOME JAVA_HOME_21_arm64
xcodebuild -project apps/ios/Sukrara.xcodeproj -scheme iPhone -configuration Debug -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath "$HOME/quick-app" -skipMacroValidation ARCHS=arm64 CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM= \
  COMPILER_INDEX_STORE_ENABLE=NO SWIFT_EMIT_LOC_STRINGS=NO -showBuildTimingSummary build >> "$log" 2>&1; built=$?
b=$SECONDS
grep -c -E "SwiftCompile normal|Compiling|^SwiftEmitModule" "$log" | sed 's/$/ lines of compiling/'; du -sh "$HOME/quick-app" 2>/dev/null
if [ "$built" != 0 ]; then
  say "FAIL the app doesn't build ($(mins "$b"))"
  python3 "$here/short.py" build "$log" | tee -a "$out/result.txt"; exit 1
fi
[ "$PAGES" = build ] && { say "PASS the app builds ($(mins "$b")); no page asked"; exit 0; }
app="$HOME/quick-app/Build/Products/Debug-iphonesimulator/Sukrara.app"
python3 -m venv "$RUNNER_TEMP/venv" && "$RUNNER_TEMP/venv/bin/pip" install -q pillow >> "$log" 2>&1
xcrun simctl bootstatus "$id" -b >> "$log" 2>&1
"$here/quiet-app.sh" "$app" "$id" >> "$log" 2>&1 || { say "FAIL the app wasn't silenced and installed"; tail -5 "$log" | tee -a "$out/result.txt"; exit 1; }
i=$SECONDS
"$RUNNER_TEMP/venv/bin/python" "$here/shots.py" take "$id" "$out" "$PAGES" > "$out/shots.txt" 2>&1; took=$?
if [ "$took" = 0 ]; then say "PASS (app built in $(mins "$b"), simulator ready $(mins $((i - b))), pictures $(mins $((SECONDS - i))))"
else say "FAIL (app built in $(mins "$b"), pictures $(mins $((SECONDS - i))))"; fi
tee -a "$out/result.txt" < "$out/shots.txt"; rm "$out/shots.txt"; exit "$took"
