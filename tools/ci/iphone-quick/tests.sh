#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# tests.sh <folder>: the iPhone's tests' package compiled, then the tests that $FILTER names ("none": only compiled; "all": all but the
# restarts; "mac:ShareTests": the Mac's package). What there is to know goes into <folder>/result.txt in short lines, the whole log beside it. $KOTLIN: with Android's engine.
# worker.py runs it, in the checkout it looks at.
set -uo pipefail
out=$1; here=$(cd "$(dirname "$0")" && pwd); mkdir -p "$out"; log="$out/log.txt"; : > "$log"
say() { echo "$*" | tee -a "$out/result.txt"; }
mins() { printf '%d:%02d' $(($1 / 60)) $(($1 % 60)); }
if [ -n "${KOTLIN:-}" ]; then
  export JAVA_HOME=$JAVA_HOME_21_arm64 SUKRARA_KOTLIN=1
  apps/ios/Tests/sharing.sh --build >> "$log" 2>&1 || { say "FAIL Android's Kotlin didn't build"; tail -40 "$log" | cut -c1-300 | tee -a "$out/result.txt"; exit 1; }
  k=$SECONDS; echo "Kotlin $(mins "$k")"
fi
package=apps/ios
case "$FILTER" in mac:*) package=apps/macos; FILTER=${FILTER#mac:} ;; esac
cd "$package"
# with the engine every file of the app's logic is compiled with another flag: a folder of its own, or both would start anew each time
how=(--disable-index-store --scratch-path ".build/${KOTLIN:+with-engine}")
swift build --build-tests "${how[@]}" >> "$log" 2>&1; built=$?
b=$SECONDS
if [ "$built" != 0 ]; then
  say "FAIL doesn't compile ($(mins "$b"))"
  python3 "$here/short.py" build "$log" | tee -a "$out/result.txt"; exit 1
fi
[ "$FILTER" = none ] && { say "PASS compiles ($(mins "$b")); no test run"; exit 0; }
only=(); [ "$FILTER" = all ] || only=(--filter "$FILTER")
swift test --skip-build "${how[@]}" ${only[@]+"${only[@]}"} --skip timelineWithARestartAfterEveryMoment > "$out/tests.txt" 2>&1; ran=$?
python3 "$here/short.py" tests "$out/tests.txt" > "$out/short.txt"; none=$?
if [ "$ran" = 0 ] && [ "$none" = 0 ]; then say "PASS (compiled in $(mins "$b"), tests $(mins $((SECONDS - b))))"; else say "FAIL (compiled in $(mins "$b"), tests $(mins $((SECONDS - b))), exit $ran)"; fi
tee -a "$out/result.txt" < "$out/short.txt"; rm "$out/short.txt"
[ "$ran" = 0 ] && [ "$none" = 0 ]
