#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Probe (never lands): stop in an alert rule, called from Swift, with the debugger Xcode uses.
set -uo pipefail
H=$(cd "$(dirname "$0")" && pwd); A=$(cd "$H/../../.." && pwd); cd "$A"
./gradlew :core:apple:linkDebugFrameworkMacosArm64 2>&1 | grep -E '^e: |BUILD|went wrong'
mkdir -p "$H/out/debug"
xcodebuild -create-xcframework -framework core/apple/build/bin/macosArm64/debugFramework/SukraraKt.framework -output "$H/out/debug/SukraraKt.xcframework" | tail -1
cd "$H"; ln -sfn out/debug/SukraraKt.xcframework SukraraKt.xcframework
swift build --scratch-path out/debug-build --product KotlinJudge 2>&1 | tail -2
export PROBE_FIXTURE=$A/../../contracts/protocol/sync/join-readings.json
LINE=$(grep -n 'fun levelOf' "$A/core/alerts/src/main/kotlin/app/mauri/sukrara/alerts/Rules.kt" | cut -d: -f1)
K=$(ls ~/.konan/kotlin-native-prebuilt-*/tools/konan_lldb.py | head -1)
for plugin in "" "command script import $K"; do
    echo "=== ${plugin:-as Xcode comes}"
    lldb -b ${plugin:+-o "$plugin"} -o "b Rules.kt:$((LINE + 1))" -o run -o "bt 8" -o "frame variable" -o "next" -o "frame variable" -o quit out/debug-build/debug/KotlinJudge 2>&1 | tail -70
done
