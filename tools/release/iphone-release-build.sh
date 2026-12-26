#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# iphone-release-build.sh <folder>: the iPhone app as a person gets it (Release, widget included), for the simulator and
# unsigned, built in <folder> (about 1 GB, yours to delete); then no debug code may be in it (CLAUDE.md "Debug code").
# CI runs it (.github/workflows/checks.yml, job `iphone`). It installs nothing, starts no simulator and needs no account.
set -euo pipefail
out="${1:?usage: iphone-release-build.sh <folder>}"
cd "$(dirname "$0")/../.."
xcodebuild -quiet -project apps/ios/Sukrara.xcodeproj -scheme iPhone -configuration Release \
  -destination 'generic/platform=iOS Simulator' -derivedDataPath "$out" \
  ARCHS=arm64 CODE_SIGNING_ALLOWED=NO COMPILER_INDEX_STORE_ENABLE=NO build
app="$out/Build/Products/Release-iphonesimulator/Sukrara.app"
[ -d "$app/PlugIns" ] || { echo "no widget in $app" >&2; exit 1; }
found=0
# whether a file has one of these words. Not `grep -q`: it leaves at the first one, `strings` is ended for it, and with pipefail that
# reads as *not there*
has() { strings -a "$1" | grep -E "$2" > /dev/null; }
while IFS= read -r bin; do
  # the made-up people, sensors and servers of App/Debug, SourcePlaces.fake and SimulatedSensor
  if has "$bin" 'ExampleDesk|ScriptedLogic|ScriptedAccounts|SimulatedSensor|DebugScene|fakeServers|Loopback(Relay|LibreLinkUp|DexcomShare|LanHTTP)'; then
    echo "debug code in $(basename "$bin")" >&2
    found=1
  fi
done < <(find "$app" -type f -perm -u+x)
# Android's sharing engine is in it (apps/ios/Kotlin), else nobody could follow this iPhone
has "$app/Sukrara" 'WearerSharing' || {
  echo "no Kotlin in $app: sharing is missing" >&2
  found=1
}
[ "$found" = 0 ] && echo "iPhone Release build: $(du -sh "$app" | cut -f1), no debug code in it"
exit "$found"
