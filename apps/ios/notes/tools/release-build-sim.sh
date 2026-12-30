#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# release-build-sim.sh <worktree> <commit>: the RELEASE app for the simulator, as build-signed.sh makes it for the iPhone (pens on, HealthKit off, optimised, no debug code), signed
# for the simulator so that it has its entitlements (App Group, keychain; with CODE_SIGNING_ALLOWED=NO it has none, and is another app than the iPhone's). For release-run.sh.
# Leaves only builds/sim/Sukrara-<commit>-release.app (some 90 MB). Exit: 0 made · 2 asked wrongly · 6 too little disk · else xcodebuild's.
set -u; N=~/sukrara-backups/ios-foundation/ios-app; W=$1; C=$(git -C "$W" rev-parse --short=9 "$2^{commit}") || exit 2
[ "$(git -C "$W" rev-parse --short=9 HEAD)" = "$C" ] && [ -z "$(git -C "$W" status --porcelain)" ] || { echo "$W is not clean at $C"; exit 2; }
F=$(df -g /System/Volumes/Data | awk 'NR==2{print $4}'); [ "$F" -ge 6 ] || { echo "only $F GB free"; exit 6; }
D=$(mktemp -d "${TMPDIR:-/tmp}/release-sim.XXXXXX"); trap 'rm -rf "$D"' EXIT; TO=$N/builds/sim/Sukrara-$C-release.app; mkdir -p "$N/builds/sim"
cd "$W/apps/ios" && $N/mac-build.sh xcodebuild -project Sukrara.xcodeproj -scheme iPhone -configuration Release -destination 'generic/platform=iOS Simulator' -derivedDataPath "$D" \
  ARCHS=arm64 CODE_SIGN_IDENTITY=- COMPILER_INDEX_STORE_ENABLE=NO SUKRARA_PENS=YES SUKRARA_HEALTHKIT=NO ${WATCH:+SUKRARA_WATCH=YES} build > "$N/builds/sim/$C.log" 2>&1; R=$?
grep -E "error:|\*\* BUILD" "$N/builds/sim/$C.log" | sort -u | head -12; [ $R = 0 ] || exit $R
A=$D/Build/Products/Release-iphonesimulator/Sukrara.app
for w in ScriptedLogic DebugScene fakeServers "Example data"; do strings -a "$A/Sukrara" | grep -q "$w" && { echo "FOUND IN RELEASE: $w"; exit 3; }; done
otool -l "$A/Sukrara" | grep -q "sectname __entitlements" || { echo "no entitlements in it: another app than the iPhone's"; exit 3; }
rm -rf "$TO"; cp -cR "$A" "$TO" && rm -f "$N/builds/sim/$C.log" && echo "$TO"
