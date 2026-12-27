#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# build-signed.sh <worktree> <commit>: as install-live.sh --no-install, of a commit that is not on `ios` yet: the real iPhone app, Release, signed, on the owner's iPhone 17.
# With the pens (SUKRARA_PENS=YES): only for the owner's own iPhone, never TestFlight or the store.
# Uses the profiles Xcode has already; never changes the Apple account. Prints what was checked.
set -u
UDID=THE_IPHONES_ID; N=~/sukrara-backups/ios-foundation/ios-app; W=$1; WANT=$2
D=/private/tmp/claude-501/-Users-blue-Projects-sukrara/d2377c21-7b04-4885-a078-51fb190d3d30/scratchpad/ios-device; mkdir -p $D
cd $W && [ "$(git rev-parse HEAD)" = "$(git rev-parse "$WANT^{commit}")" ] || { echo "$W is not at $WANT"; exit 2; }
[ -z "$(git status --porcelain)" ] || { echo "ios isn't clean"; exit 2; }
C=$(git log --format='%h %s' -1); echo "commit $C"; cd apps/ios; date '+start %H:%M:%S'
$N/mac-build.sh xcodebuild -project Sukrara.xcodeproj -scheme iPhone -configuration Release -destination 'generic/platform=iOS' \
  -derivedDataPath $D/dd SUKRARA_PENS=YES CURRENT_PROJECT_VERSION=$(date '+%m%d%H%M') build > $D/build.log 2>&1; R=$?
echo "build exit $R"; grep -E "error:|\*\* BUILD" $D/build.log | sort -u | head -12; [ $R = 0 ] || exit $R
A=$D/dd/Build/Products/Release-iphoneos/Sukrara.app
plutil -p "$A/Info.plist" | grep -iE "sukrara|healthkit|libreview|pens" | head
codesign --verify --deep --strict "$A" && echo "signature ok"; codesign -d --entitlements - --xml "$A" 2>/dev/null | plutil -p - | grep -E "nfc|TAG|time-sens|group\."
plutil -p "$A/Info.plist" | grep -A5 -E "UIBackgroundModes|NFCReader|NSBluetooth|NSAlarmKit|CFBundleVersion"
# a release build holds nothing made up: no debug scene, no made-up server
for w in ScriptedLogic DebugScene fakeServers "Example data"; do strings -a "$A/Sukrara" | grep -q "$w" && echo "FOUND IN RELEASE: $w"; done
du -sm "$A" | cut -f1 | sed 's/$/ MB/'
