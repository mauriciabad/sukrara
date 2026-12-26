#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
#
# intents.sh <folder of the build's products> <the app's Contents/Resources>: writes Metadata.appintents, by which macOS
# knows Sukrara's actions in Spotlight and Shortcuts (Sources/SukraraIntents). bundle.sh runs it after `swift build`.
# Fails when an action of the source isn't in it: macOS wouldn't say so.
set -eu
BIN=$1; RES=$2
PKG=$(cd "$(dirname "$0")/.." && pwd)
die() { echo "intents.sh: $*" >&2; exit 1; }
WORK=$(mktemp -d "${TMPDIR:-/tmp}/sukrara-intents.XXXXXX")
trap 'rm -rf "$WORK"' EXIT

# the compiler's constants of this module; where they are is SwiftPM's business
find -L "$PKG/.build" -path "*/$(basename "$BIN")/*SukraraIntents*" -name '*.swiftconstvalues' 2>/dev/null > "$WORK/consts"
[ -s "$WORK/consts" ] || die "the build wrote no .swiftconstvalues for SukraraIntents"
find "$PKG/Sources/SukraraIntents" -name '*.swift' > "$WORK/sources"
xcrun appintentsmetadataprocessor --output "$RES" --module-name SukraraIntents \
  --toolchain-dir "$(xcode-select -p)/Toolchains/XcodeDefault.xctoolchain" --sdk-root "$(xcrun --show-sdk-path)" \
  --xcode-version "$(xcodebuild -version | awk '/Build version/ {print $3}')" --platform-family macOS \
  --deployment-target 15.0 --target-triple arm64-apple-macos15.0 --source-file-list "$WORK/sources" \
  --swift-const-vals-list "$WORK/consts" --force > "$WORK/log" 2>&1 || { cat "$WORK/log" >&2; die "no metadata"; }
OUT=$RES/Metadata.appintents/extract.actionsdata
[ -s "$OUT" ] || { cat "$WORK/log" >&2; die "no $OUT"; }
for I in $(sed -n 's/^public struct \([A-Za-z]*\): AppIntent .*/\1/p' $(cat "$WORK/sources")); do
  grep -q "\"$I\"" "$OUT" || die "$I isn't in the metadata"
done
