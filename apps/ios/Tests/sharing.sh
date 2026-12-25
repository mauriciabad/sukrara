#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# sharing.sh: Android's sharing engine for this Mac, then the iPhone's hub with it over a relay of its own (tools/relay), against the
# Mac's follower. `sharing.sh --build` stops before the tests.
cd "$(dirname "$0")/.." || exit 1
Kotlin/build.sh ${CI:+--no-daemon --console=plain} -q :sharing:linkDebugFrameworkMacosArm64 || exit 1
whole=Kotlin/build/SukraraKotlin.xcframework
rm -rf "$whole" && mkdir -p Kotlin/build
xcodebuild -create-xcframework -output "$whole" \
    -framework Kotlin/sharing/build/bin/macosArm64/debugFramework/SukraraKotlin.framework || exit 1
[ "$1" = --build ] && exit 0
SUKRARA_KOTLIN=1 swift test --filter PhoneSharingTests "$@"
