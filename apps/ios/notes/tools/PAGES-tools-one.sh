#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# one.sh <file of the app>…: the types of these alone, from the worktree as it is
S=$HOME/sukrara-backups/ios-foundation/types
W=$HOME/Projects/sukrara/.claude/worktrees/PAGES-wave/apps; D=~/sukrara-backups/ios-foundation/desk
SDK=$(xcrun --sdk iphonesimulator --show-sdk-path)
FFI=$D/tests/artifacts/nostr-sdk-swift/nostr_sdkFFI/nostr_sdkFFI.xcframework/ios-arm64_x86_64-simulator/Headers
P=$(xcode-select -p)/Toolchains/XcodeDefault.xctoolchain/usr
all=$(find $W/ios/App $W/ios/App/Mac/ $W/ios/Shared -name '*.swift' | sort -u); prim=
for f in "$@"; do prim="$prim -primary-file $(echo "$all" | grep "/$f$")"; all=$(echo "$all" | grep -v "/$f$"); done
nice xcrun swift-frontend -typecheck $prim $all -sdk $SDK -target arm64-apple-ios26.1-simulator -I $S/m -I $FFI -D DEBUG -enable-testing -module-name Sukrara -swift-version 6 -default-isolation MainActor -enable-upcoming-feature NonisolatedNonsendingByDefault -enable-upcoming-feature InferIsolatedConformances -plugin-path $P/lib/swift/host/plugins -plugin-path $(dirname $(dirname $SDK))/usr/lib/swift/host/plugins -external-plugin-path $(xcode-select -p)/Platforms/iPhoneOS.platform/Developer/usr/lib/swift/host/plugins#$(xcode-select -p)/Platforms/iPhoneOS.platform/Developer/usr/bin/swift-plugin-server 2>&1 | grep -E 'error:' | grep '^/' | sed 's|^.*/apps/||' | sort -u
