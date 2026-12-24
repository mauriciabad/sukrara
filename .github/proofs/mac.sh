#!/usr/bin/env bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# mac.sh WORK COUNT FIRST: what each variant of the Mac's engine (lay.sh) says, built with swiftc, in WORK/out/mac-*.txt.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; W="$1/mac"; out="$1/out"; repo="$(git rev-parse --show-toplevel)"
target=arm64-apple-macos15.0
lib() { # NAME DIR FLAGS… : a static library of the Swift files in its Sources/NAME
  local n="$1" d="$2"; shift 2
  find "$d/Sources/$n" -name '*.swift' -print0 | sort -z | xargs -0 xcrun swiftc -O -wmo -swift-version 6 -target $target -suppress-warnings \
    -parse-as-library -emit-module -emit-module-path "$d/$n.swiftmodule" -module-name "$n" -emit-library -static -o "$d/lib$n.a" -I "$d" "$@"
}
for x in old new bug1 bug2; do
  d="$W/$x"; [ ! -e "$d/run" ] || continue # built by an earlier call
  start=$(date +%s); mkdir -p "$d/dump"
  lib SukraraCore "$d"; lib SukraraAlerts "$d"
  sed -e '/^import SukraraTesting$/d' -e '/^import Testing$/d' -e 's/CustomTestStringConvertible, //' \
    "$d/Tests/AlertsTests/ScenarioDriver.swift" > "$d/dump/ScenarioDriver.swift"
  cp "$here"/mac/*.swift "$repo/apps/macos/Tests/SukraraTesting/Contracts.swift" "$d/dump/"
  side=(-D NEW); [ $x = old ] && side=(-D OLD)
  xcrun swiftc -O -wmo -swift-version 5 -target $target -suppress-warnings "${side[@]}" -module-name Dump -I "$d" -L "$d" \
    -lSukraraCore -lSukraraAlerts -o "$d/run" "$d"/dump/*.swift
  echo "== $x built in $(($(date +%s) - start)) s"
done
export SUKRARA_CONTRACTS="$1/tree/contracts" SWIFT_DETERMINISTIC_HASHING=1
for x in old new bug1 bug2; do
  case $x in bug*) n=$(($2 < 2000 ? $2 : 2000)) ;; *) n=$2 ;; esac
  start=$(date +%s)
  "$W/$x/run" "$n" "$3" > "$out/mac-$x.txt"
  echo "== $x: $n random timelines from $3 on in $(($(date +%s) - start)) s"
done
# the first random timeline that differs, written out
seed=$(diff "$out/mac-old.txt" "$out/mac-new.txt" | sed -n 's/^< .* seed \([0-9]*\)$/\1/p' | head -1)
if [ -n "$seed" ]; then
  for x in old new; do "$W/$x/run" seed "$seed" > "$out/mac-$x-seed-$seed.txt"; done
  diff "$out/mac-old-seed-$seed.txt" "$out/mac-new-seed-$seed.txt" | head -20 || true
fi
