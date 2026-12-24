#!/usr/bin/env bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# lay.sh WORK: lays both commits' engines and scenario drivers out in WORK (no build), and the new one twice more with a planted
# fault each, which the comparison must find. Each side has its own core module too.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; W="$1"; repo="$(git rev-parse --show-toplevel)"
# shellcheck source=/dev/null
. "$here/commits.sh"
for h in "$OLD" "$NEW"; do git -C "$repo" cat-file -e "$h^{commit}" 2>/dev/null || git -C "$repo" fetch -q --depth 1 origin "$h"; done
mkdir -p "$W/tree" "$W/src/old" "$W/src/new" "$W/out"
git -C "$repo" archive "$NEW" apps/android contracts | tar -x -C "$W/tree"
A=apps/android/core/alerts/src; M=apps/android/core/model/src
for x in old new; do
  h=$([ $x = old ] && echo "$OLD" || echo "$NEW")
  git -C "$repo" archive "$h" $A $M/main apps/macos/Sources/SukraraAlerts apps/macos/Sources/SukraraCore apps/macos/Tests/AlertsTests/ScenarioDriver.swift |
    tar -x -C "$W/src/$x"
done
put() { # NAME SIDE
  mkdir -p "$W/android/$1/alerts" "$W/android/$1/model" "$W/mac/$1"
  cp -R "$W/src/$2/$A/main" "$W/src/$2/$A/testFixtures" "$W/android/$1/alerts/"
  cp -R "$W/src/$2/$M/main" "$W/android/$1/model/"
  cp -R "$W/src/$2/apps/macos/Sources" "$W/src/$2/apps/macos/Tests" "$W/mac/$1/"
}
put old old; put new new; put bug1 new; put bug2 new
K=alerts/main/kotlin/app/mauri/sukrara/alerts/AlertEngine.kt; S=Sources/SukraraAlerts/AlertEngine.swift
# 1: every source gets the minute more. 2: no data isn't looked at again once it rang.
perl -0pi -e 's/val grace = if \(repeats && episodes/val grace = if (episodes/ or die "fault 1, Android"' "$W/android/bug1/$K"
perl -0pi -e 's/(since != null && nd\.on && )episodes\[AlertGroup\.NO_DATA\]\?\.on != true/$1episodes[AlertGroup.NO_DATA]?.firedAt == null/ or die "fault 2, Android"' "$W/android/bug2/$K"
perl -0pi -e 's/let grace = same && episodes/let grace = episodes/ or die "fault 1, Mac"' "$W/mac/bug1/$S"
perl -0pi -e 's/(silentSince\(at: now\), nd\.on, )episodes\[\.noData\]\?\.isOn != true/$1episodes[.noData]?.firedAt == nil/ or die "fault 2, Mac"' "$W/mac/bug2/$S"
for b in bug1 bug2; do
  diff -r "$W/android/new" "$W/android/$b" | grep '^[<>]' || true
  diff -r "$W/mac/new" "$W/mac/$b" | grep '^[<>]' || true
done
# the scenarios are the new commit's: the old driver must read every one but dexcomapp.txt
find "$W/tree/contracts/alerts/scenarios" -name '*.txt' ! -name dexcomapp.txt -exec cat {} + | grep -c '^scenario ' > "$W/out/scenarios"
echo "old $OLD, new $NEW, $(cat "$W/out/scenarios") shared timelines without dexcomapp.txt"
