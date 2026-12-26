#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# pictures.sh <folder> build : the Debug app for the simulator.
# pictures.sh <folder> shoot : it, silent, and pictures of the pages in $PAGES. A page is [scene:]page[:looks][?argument=value&…]; looks are
# light, dark, es and ax (the largest text), all four when none is named. Into <folder>: result.txt (short lines), one sheet per page, each
# picture whole in full/, the log. $KOTLIN: with Android's engine (minutes more). worker.py runs it, in the checkout it looks at.
set -uo pipefail
out=$1; here=$(cd "$(dirname "$0")" && pwd); mkdir -p "$out"; log="$out/log.txt"; app="$RUNNER_TEMP/app-to-shoot/Sukrara.app"
say() { echo "$*" | tee -a "$out/result.txt"; }
mins() { printf '%d:%02d' $(($1 / 60)) $(($1 % 60)); }
if [ "$2" = build ]; then
  # without a JDK the app's Kotlin phase goes on without sharing: minutes less, and scenes make it up anyway
  [ -n "${KOTLIN:-}" ] && export JAVA_HOME=$JAVA_HOME_21_arm64 || unset JAVA_HOME JAVA_HOME_21_arm64
  xcodebuild -project apps/ios/Sukrara.xcodeproj -scheme iPhone -configuration Debug -destination 'generic/platform=iOS Simulator' \
    -derivedDataPath "$HOME/quick-app" -skipMacroValidation ARCHS=arm64 CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM= \
    COMPILER_INDEX_STORE_ENABLE=NO SWIFT_EMIT_LOC_STRINGS=NO -showBuildTimingSummary build > "$log" 2>&1; built=$?
  if [ "$built" != 0 ]; then
    say "FAIL the app doesn't build ($(mins $SECONDS))"
    python3 "$here/short.py" build "$log" | tee -a "$out/result.txt"; exit 1
  fi
  say "the app builds ($(mins $SECONDS))"
  [ "$PAGES" = build ] && { sed -i '' '1s/^/PASS /' "$out/result.txt"; exit 0; }
  rm -rf "${app%/*}"; mkdir -p "${app%/*}"; cp -cR "$HOME/quick-app/Build/Products/Debug-iphonesimulator/Sukrara.app" "$app"; exit
fi
mkdir -p "$out/full"
id=$(cat "$RUNNER_TEMP/ready" 2> /dev/null) || {
  id=$(python3 "$here/shots.py" simulator); xcrun simctl boot "$id" >> "$log" 2>&1
  xcrun simctl bootstatus "$id" -b >> "$log" 2>&1; echo "$id" > "$RUNNER_TEMP/ready"
}
w=$SECONDS
"$here/quiet-app.sh" "$app" "$id" >> "$log" 2>&1 || { say "FAIL the app wasn't silenced and installed"; tail -5 "$log" | tee -a "$out/result.txt"; exit 1; }
i=$SECONDS
"$RUNNER_TEMP/venv/bin/python" "$here/shots.py" take "$id" "$out" "$PAGES" > "$out/shots.txt" 2>&1; took=$?
sed -i '' "1s/^/$([ "$took" = 0 ] && echo PASS || echo FAIL) /" "$out/result.txt"
say "simulator started in $(mins $w), silenced and installed $(mins $((i - w))), pictures $(mins $((SECONDS - i)))"
tee -a "$out/result.txt" < "$out/shots.txt"; rm "$out/shots.txt"; exit "$took"
