#!/usr/bin/env bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# android.sh WORK COUNT FIRST: what each variant of Android's engine (lay.sh) says, one Gradle run each, in WORK/out/android-*.txt.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; W="$1"
A="$W/tree/apps/android/core/alerts/src"; M="$W/tree/apps/android/core/model/src"; T="$A/test/kotlin/app/mauri/sukrara/alerts"
rm -rf "$A/test"; mkdir -p "$T"; cp "$here/android/SideBySideDump.kt" "$T/"
export TZ=UTC SBS_FROM="$3"
for x in old new bug1 bug2; do
  rm -rf "$A/main" "$A/testFixtures" "$M/main"
  cp -R "$W/android/$x/alerts/main" "$W/android/$x/alerts/testFixtures" "$A/"; cp -R "$W/android/$x/model/main" "$M/"
  cp "$here/android/$([ $x = old ] && echo SideOld || echo SideNew).kt" "$T/Side.kt"
  # the faults only have to be found
  case $x in bug*) SBS_SEEDS=$(($2 < 2000 ? $2 : 2000)) ;; *) SBS_SEEDS=$2 ;; esac
  SBS_OUT="$W/out/$x"; mkdir -p "$SBS_OUT"; export SBS_OUT SBS_SEEDS
  start=$(date +%s)
  (cd "$W/tree/apps/android" && ./gradlew :core:alerts:test --rerun --tests '*SideBySideDump*')
  mv "$SBS_OUT/sbs-out.txt" "$W/out/android-$x.txt"
  echo "== $x: $SBS_SEEDS random timelines from $3 on in $(($(date +%s) - start)) s, build included"
done
