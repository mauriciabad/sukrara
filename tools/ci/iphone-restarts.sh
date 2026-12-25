#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# iphone-restarts.sh [folder]: the iPhone's alert timelines with the app ended after every moment, from tests that are
# built already (`swift build --build-tests` or `swift test` in apps/ios; [folder] = its --scratch-path). They play one
# after another on the main thread of a process, so each core gets a process and a part of them. A part's log is shown
# only when it fails. CI runs it (.github/workflows/checks.yml, job `iphone`).
set -euo pipefail
cd "$(dirname "$0")/../../apps/ios"
scratch=$(cd "${1:-.build}" && pwd)
parts=$(sysctl -n hw.ncpu)
logs=$(mktemp -d)
trap 'rm -rf "$logs"' EXIT
pids=()
for n in $(seq "$parts"); do
  # --ignore-lock: SwiftPM lets one run at a time into a folder, for a build; nothing is built here
  TIMELINE_PART=$n/$parts swift test --skip-build --ignore-lock --scratch-path "$scratch" \
    --filter timelineWithARestartAfterEveryMoment >"$logs/$n" 2>&1 &
  pids+=($!)
done
failed=0
for n in $(seq "$parts"); do
  wait "${pids[n - 1]}" && ok=1 || ok=0
  # a part without a test in it has shown nothing
  if [ "$ok" = 1 ] && grep -E 'Test run with [1-9][0-9]* tests? .*passed' "$logs/$n"; then continue; fi
  failed=1
  echo "part $n of $parts failed:"
  cat "$logs/$n"
done
exit "$failed"
