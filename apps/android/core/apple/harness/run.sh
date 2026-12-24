#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Probe (never lands): the same work done by the Swift packages and by the Kotlin framework, measured.
#   run.sh framework <name> <targets> [gradle options]   links it, puts it in out/<name>/SukraraKt.xcframework
#   run.sh mac <name>            builds the harness with it for macOS and runs it (memory)
#   run.sh sim <name>            the same on the booted simulator
#   run.sh size <name>           what it adds to an iPhone binary
# PROBE_SWIFT=0 leaves the Swift packages out (an SDK they don't build with).
set -uo pipefail
H=$(cd "$(dirname "$0")" && pwd); A=$(cd "$H/../../.." && pwd); O=$H/out; mkdir -p "$O"
export PROBE_FIXTURE=$A/../../contracts/protocol/sync/join-readings.json
export SIMCTL_CHILD_PROBE_FIXTURE=$PROBE_FIXTURE
cd "$H"
use() { ln -sfn "out/$1/SukraraKt.xcframework" SukraraKt.xcframework; }
bins() { if [ "${PROBE_SWIFT:-1}" = 0 ]; then echo "Base KotlinJudge"; else echo "Base SwiftJudge KotlinJudge"; fi; }
build() { # <scratch> [swift build options]
    local s=$1 b; shift
    for b in $(bins); do
        swift build -c release --scratch-path "$O/$s" "$@" --product "$b" 2>&1 | grep -E 'error|warning: .*(Sendable|isolat)|Compiling|Build' | tail -15
    done
}
runs() { # <command before the binary> <folder>
    local b heap
    for b in $(bins); do
        for heap in 0 $([ "$b" = KotlinJudge ] && echo "2000000 5000000 10000000"); do
            echo "== $b heap $heap (0 = as it comes)"
            export PROBE_HEAP=$heap SIMCTL_CHILD_PROBE_HEAP=$heap
            $1 "$2/$b" 2>&1 | tail -20
        done
    done
}
case $1 in
framework)
    n=$2; targets=$3; shift 3
    t=(); f=()
    for x in $targets; do
        t+=(":core:apple:linkReleaseFramework$x"); d=$(echo "${x:0:1}" | tr A-Z a-z)${x:1}
        f+=(-framework "$A/core/apple/build/bin/$d/releaseFramework/SukraraKt.framework")
    done
    (cd "$A" && ./gradlew "${t[@]}" "$@" 2>&1 | tee "$O/$n.gradle.log" | grep -E '^e: |^w: .*(ld|linker)|went wrong|BUILD|rror:|XcodeVersion' | head -30)
    grep -q 'BUILD SUCCESSFUL' "$O/$n.gradle.log" || exit 1
    [ -e "$O/$n" ] && { echo "out/$n exists: take another name"; exit 1; }
    mkdir "$O/$n"
    xcodebuild -create-xcframework "${f[@]}" -output "$O/$n/SukraraKt.xcframework" | tail -1
    du -sh "$O/$n"/SukraraKt.xcframework/*/SukraraKt.framework
    ;;
mac)
    use "$2"; build "mac-$2"; runs "" "$O/mac-$2/release"
    ;;
sim)
    use "$2"
    build "sim-$2" --triple arm64-apple-ios18.0-simulator --sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)"
    runs "xcrun simctl spawn booted" "$O/sim-$2/release"
    ;;
size)
    use "$2"
    build "device-$2" --triple arm64-apple-ios18.0 --sdk "$(xcrun --sdk iphoneos --show-sdk-path)" -Xlinker -dead_strip
    for b in $(bins); do
        cp "$O/device-$2/release/$b" "$O/$b.stripped" && strip -x "$O/$b.stripped" 2>/dev/null
        echo "$2 $b $(stat -f %z "$O/$b.stripped") bytes stripped, $(gzip -c "$O/$b.stripped" | wc -c | tr -d ' ') gzipped"
    done
    k=SukraraKt.xcframework/ios-arm64/SukraraKt.framework/SukraraKt
    if file "$k" | grep -q 'dynamically linked'; then
        cp "$k" "$O/kt.stripped" && strip -x "$O/kt.stripped"
        echo "$2 SukraraKt.framework $(stat -f %z "$O/kt.stripped") bytes stripped, $(gzip -c "$O/kt.stripped" | wc -c | tr -d ' ') gzipped"
    fi
    ;;
esac
