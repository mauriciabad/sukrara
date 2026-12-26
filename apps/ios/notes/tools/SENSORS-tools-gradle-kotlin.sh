#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# the engine for the simulator (types) and the Mac (tests), from sensors-next
cd $HOME/Projects/sukrara/.claude/worktrees/sensors-next/apps/ios || exit 1
s=$(date +%s)
Kotlin/build.sh -q "$@" || exit 1
echo "gradle done after $(( $(date +%s)-s )) s"
if [ -d Kotlin/sharing/build/bin/macosArm64/debugFramework ]; then
  rm -rf Kotlin/build/SukraraKotlin.xcframework; mkdir -p Kotlin/build
  xcodebuild -create-xcframework -output Kotlin/build/SukraraKotlin.xcframework -framework Kotlin/sharing/build/bin/macosArm64/debugFramework/SukraraKotlin.framework
fi
