#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Probe (never lands): one push opened and judged by Swift, by the Swift packages and by the Kotlin framework, measured.
#   job.sh <stage>: kotlin swift settings trouble sim size debug
# Each stage writes out/<stage>.log and ends with an error when a build, a run or an answer was wrong.
set -uo pipefail
H=$(cd "$(dirname "$0")" && pwd) || exit 1
A=$(cd "$H/../../.." && pwd) || exit 1
O=$H/out
mkdir -p "$O"
cd "$H" || exit 1
export PROBE_FIXTURE=$A/../../contracts/protocol/sync/join-readings.json
MAC=$O/programs
bad=0

fail() {
    echo "FAILED: $*"
    bad=1
}

# <seconds> <command…>: its status, or 137 when the time is over
limited() {
    local s=$1 p w r
    shift
    "$@" &
    p=$!
    (sleep "$s" && kill -9 "$p") > /dev/null 2>&1 &
    w=$!
    wait "$p"
    r=$?
    kill "$w" 2> /dev/null
    wait "$w" 2> /dev/null
    return "$r"
}

# <name> <Release|Debug> <target> [gradle options]: links the framework into out/<name>/SukraraKt.xcframework, once
framework() {
    local n=$1 kind=$2 target=$3 dir r since=$SECONDS
    shift 3
    [ -d "$O/$n/SukraraKt.xcframework" ] && return 0
    dir=$(echo "${target:0:1}" | tr 'A-Z' 'a-z')${target:1}/$(echo "$kind" | tr 'A-Z' 'a-z')Framework
    echo "-- framework $n: $kind $target $*"
    (cd "$A" && ./gradlew ":core:apple:link${kind}Framework$target" "$@") > "$O/$n.gradle.log" 2>&1
    r=$?
    grep -E '^e: |BUILD|rror:|inary option|XcodeVersion' "$O/$n.gradle.log" | sort -u | cut -c1-300 | head -20
    if [ "$r" != 0 ]; then
        grep -A25 'went wrong' "$O/$n.gradle.log" | head -40
        fail "framework $n"
        return 1
    fi
    mkdir -p "$O/$n"
    xcodebuild -create-xcframework -framework "$A/core/apple/build/bin/$dir/SukraraKt.framework" \
        -output "$O/$n/SukraraKt.xcframework" 2>&1 | tail -1
    [ -d "$O/$n/SukraraKt.xcframework" ] || { fail "xcframework $n"; return 1; }
    echo "   $((SECONDS - since)) s"
}

use() { ln -sfn "out/$1/SukraraKt.xcframework" SukraraKt.xcframework; }

# <scratch> <parts> <product> [swift build options]
build() {
    local s=$1 p=$3 r since=$SECONDS
    export PROBE_PARTS=$2
    shift 3
    swift build --scratch-path "$O/$s" "$@" --product "$p" > "$O/$s-$p.build.log" 2>&1
    r=$?
    if [ "$r" != 0 ]; then
        grep -E 'error' "$O/$s-$p.build.log" | sort -u | cut -c1-300 | head -20
        fail "build $p"
        return 1
    fi
    echo "-- built $p in $((SECONDS - since)) s"
    # a copy: the next build in the same place may be of other parts
    if [ "$s" = mac ]; then mkdir -p "$MAC" && cp "$O/mac/release/$p" "$MAC/$p" || fail "copy $p"; fi
}

# <label> <"VAR=value …"> <command…>
measure() {
    local l=$1 vars=$2 r kv
    shift 2
    echo "== $l"
    (
        for kv in $vars; do export "${kv?}"; done
        limited 120 "$@"
    ) 2>&1
    r=$?
    [ "$r" = 0 ] || fail "$l ended with $r"
}

kotlin_runs() { # <framework's name> <heaps>
    local h fw="$O/$1/SukraraKt.xcframework/macos-arm64"
    [ -d "$fw/SukraraKt.framework" ] || { fail "no framework in $fw"; return 1; }
    for h in $2; do
        measure "Kotlin ($1), macOS, heap ${h/#0/as it comes}" "PROBE_HEAP=$h DYLD_FRAMEWORK_PATH=$fw" "$MAC/KotlinJudge"
    done
}

SDK_SIM() { xcrun --sdk iphonesimulator --show-sdk-path; }
SDK_IOS() { xcrun --sdk iphoneos --show-sdk-path; }

stage() {
    case $1 in
    kotlin)
        sysctl -n machdep.cpu.brand_string hw.memsize
        xcodebuild -version | head -1
        framework plain Release MacosArm64 || return
        use plain
        build mac kotlin ThinJudge -c release &&
            measure "Swift, only decrypts, macOS" "" "$MAC/ThinJudge"
        build mac kotlin KotlinJudge -c release && kotlin_runs plain "0 2000000 5000000 10000000"
        ;;
    swift)
        build mac swift SwiftJudge -c release && measure "Swift packages, macOS" "" "$MAC/SwiftJudge"
        ;;
    settings)
        [ -x "$MAC/KotlinJudge" ] || { fail "no KotlinJudge"; return; }
        framework lean Release MacosArm64 -Pprobe.export=false -Pprobe.bin.fixedBlockPageSize=32 \
            -Pprobe.bin.latin1Strings=true -Pprobe.bin.smallBinary=true && kotlin_runs lean "0 5000000"
        framework noPages Release MacosArm64 -Pprobe.export=false -Pprobe.bin.pagedAllocator=false &&
            kotlin_runs noPages "0 5000000"
        ;;
    trouble)
        [ -x "$MAC/KotlinJudge" ] || { fail "no KotlinJudge"; return; }
        local c r
        for c in entry caught declared backgroundCaught background undeclared tooDeep; do
            (
                export PROBE_CASE=$c DYLD_FRAMEWORK_PATH="$O/plain/SukraraKt.xcframework/macos-arm64"
                limited 40 "$MAC/KotlinJudge"
            ) 2>&1 | grep -v '^    at ' | head -12
            r=${PIPESTATUS[0]}
            echo "   ended with $r"
            case $c:$r in entry:0 | caught:0 | declared:0 | backgroundCaught:0) ;; entry:* | caught:* | declared:* | backgroundCaught:*) fail "$c wasn't held" ;; esac
        done
        ;;
    sim)
        framework simulator Release IosSimulatorArm64 || return
        use simulator
        local d p t=(--triple arm64-apple-ios18.0-simulator --sdk "$(SDK_SIM)")
        d=$(xcrun simctl list devices available -j | python3 -c "import json,sys; print([d['udid'] for r,l in sorted(json.load(sys.stdin)['devices'].items()) if 'iOS' in r for d in l if 'iPhone' in d['name']][-1])") || { fail "no iPhone simulator"; return; }
        xcrun simctl boot "$d"
        limited 600 xcrun simctl bootstatus "$d" | tail -1
        export SIMCTL_CHILD_PROBE_FIXTURE=$PROBE_FIXTURE
        build sim kotlin ThinJudge -c release "${t[@]}" && measure "Swift, only decrypts, simulator" "" xcrun simctl spawn "$d" "$O/sim/release/ThinJudge"
        if build sim kotlin KotlinJudge -c release "${t[@]}"; then
            for p in 0 5000000; do
                measure "Kotlin (plain), simulator, heap ${p/#0/as it comes}" "SIMCTL_CHILD_PROBE_HEAP=$p" xcrun simctl spawn "$d" "$O/sim/release/KotlinJudge"
            done
        fi
        build sim swift SwiftJudge -c release "${t[@]}" && measure "Swift packages, simulator" "" xcrun simctl spawn "$d" "$O/sim/release/SwiftJudge"
        xcrun simctl shutdown "$d"
        ;;
    size)
        local b
        for b in ThinJudge SwiftJudge; do
            build device swift "$b" -c release --triple arm64-apple-ios18.0 --sdk "$(SDK_IOS)" -Xlinker -dead_strip || continue
            cp "$O/device/release/$b" "$O/$b.stripped" && strip -x "$O/$b.stripped" 2> /dev/null
            echo "iPhone $b: $(stat -f %z "$O/$b.stripped") bytes stripped, $(gzip -c "$O/$b.stripped" | wc -c | tr -d ' ') gzipped"
        done
        ;;
    debug)
        framework debug Debug MacosArm64 || return
        use debug
        build dbg kotlin KotlinJudge -c debug || return
        local line plugin k
        line=$(grep -n 'fun levelOf' "$A/core/alerts/src/main/kotlin/app/mauri/sukrara/alerts/Rules.kt" | cut -d: -f1)
        k=$(ls "$HOME"/.konan/kotlin-native-prebuilt-*/tools/konan_lldb.py | head -1)
        for plugin in "version" "command script import $k"; do
            echo "=== lldb, first: $plugin"
            limited 180 lldb -b -o "$plugin" -o "breakpoint set --file Rules.kt --line $((line + 1))" -o run -o "bt 6" -o "frame variable" \
                -o next -o "frame variable" -o kill -o quit "$O/dbg/debug/KotlinJudge" < /dev/null 2>&1 | tail -60
        done
        ;;
    *) fail "no stage $1" ;;
    esac
}

{
    stage "${1:-}"
    echo "stage ${1:-} took $SECONDS s"
    exit "$bad"
} 2>&1 | tee "$O/${1:-none}.log"
exit "${PIPESTATUS[0]}"
