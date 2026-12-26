#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# watch.sh <folder>: the Apple Watch app for the simulator and pictures of $PAGES on two watches. A page is
# [scene:]page[:looks][?argument=value&…]; looks are en, es and ax (the largest text), all three when none is named. Words among them do more: "build": only built;
# "graph": the Mac's tests of the card on the watch; "embedded": the iPhone's app with the watch's in it; "alone": that the iPhone's app without it builds and carries nothing of the watch.
# The workflow ios-quick.yml runs it, in the checkout it looks at.
set -uo pipefail
out=$1; here=$(cd "$(dirname "$0")" && pwd); mkdir -p "$out/full"; log="$out/log.txt"; : > "$log"
say() { echo "$*" | tee -a "$out/result.txt"; }
unset JAVA_HOME JAVA_HOME_21_arm64
build() { # scheme, platform, more settings
  xcodebuild -project apps/ios/Sukrara.xcodeproj -scheme "$1" -configuration Debug -destination "generic/platform=$2 Simulator" \
    -derivedDataPath "$HOME/quick-watch" -skipMacroValidation ARCHS=arm64 CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM= \
    COMPILER_INDEX_STORE_ENABLE=NO SWIFT_EMIT_LOC_STRINGS=NO "${@:3}" build >> "$log" 2>&1
}
fail() { say "FAIL $1"; python3 "$here/short.py" build "$log" | tee -a "$out/result.txt"; }
products="$HOME/quick-watch/Build/Products"
phone() { # whether the iPhone's app takes the watch's with it
  rm -rf "$products"; build iPhone iOS SUKRARA_WATCH=$1 || { fail "the iPhone's app doesn't build with SUKRARA_WATCH=$1"; return 1; }
  found=$(cd "$products" && find . -name "SukraraWatch*.app" -o -name "SukraraWatch*.appex" | sort | tr '\n' ' ')
  say "PASS SUKRARA_WATCH=$1 builds after $((SECONDS / 60)) min; of the watch there: ${found:-nothing}"
  plutil -p "$products"/Debug-iphonesimulator/Sukrara.app/Watch/SukraraWatch.app/Info.plist 2>/dev/null | grep -E "WK|Identifier|MinimumOS|Version" | tee -a "$out/result.txt"
  { [ "$1" = YES ] && [ -n "$found" ]; } || { [ "$1" = NO ] && [ -z "$found" ]; } || { say "FAIL that isn't what SUKRARA_WATCH=$1 means"; return 1; }
}
graph() (
  cd apps/macos && swift build --build-tests --disable-index-store >> "$log" 2>&1 || { fail "the Mac's package doesn't compile"; exit 1; }
  swift test --skip-build --filter '(WatchCardTests|PumpFloorFixtureTests|LayoutTests|TimelineTests|TintedWidgetTests|PublicAPITests|MomentTests)' > "$out/tests.txt" 2>&1; ran=$?
  [ "$ran" = 0 ] && say "PASS graph (after $((SECONDS / 60)) min)" || say "FAIL graph (exit $ran)"
  python3 "$here/short.py" tests "$out/tests.txt" | tee -a "$out/result.txt"; exit "$ran"
)
shots() {
  python3 -m venv "$RUNNER_TEMP/venv" && "$RUNNER_TEMP/venv/bin/pip" install -q pillow >> "$log" 2>&1
  "$RUNNER_TEMP/venv/bin/python" "$here/watch-shots.py" "$products/Debug-watchsimulator/SukraraWatch.app" "$out" "$1" > "$out/shots.txt" 2>&1; took=$?
  [ "$took" = 0 ] && say "PASS pictures (after $((SECONDS / 60)) min)" || say "FAIL pictures"
  tee -a "$out/result.txt" < "$out/shots.txt"; rm "$out/shots.txt"; return "$took"
}
bad=0 pages="" more=""
for p in $PAGES; do case $p in embedded | alone | graph) more="$more $p" ;; build) ;; *) pages="$pages $p" ;; esac; done
if [ -n "$pages" ] || [ -z "$more" ] || [[ " $PAGES " == *" build "* ]]; then
  if build Watch watchOS; then say "PASS the watch app builds ($((SECONDS / 60)) min)"; [ -z "$pages" ] || shots "$pages" || bad=1
  else fail "the watch app doesn't build ($((SECONDS / 60)) min)"; bad=1; fi
fi
for p in $more; do case $p in alone) phone NO ;; embedded) phone YES ;; graph) graph ;; esac || bad=1; done
exit $bad
