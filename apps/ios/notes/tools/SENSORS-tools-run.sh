#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# run.sh <name> [filters]: all iPhone tests with Android's engine, worktree sensors-next as it is, build folder SENSORS-tools/build (3 GB: delete it afterwards)
S=$(cd "$(dirname "$0")"; pwd); W=${W:-$HOME/Projects/sukrara/.claude/worktrees/sensors-next}
cd $W/apps/ios || exit 1
[ "$(df -g /System/Volumes/Data | awk 'NR==2{print $4}')" -ge 6 ] || { echo "under 6 GB"; exit 6; }
export SUKRARA_KOTLIN=1; n=$1; shift; b=$SECONDS; how="--disable-index-store --scratch-path $S/build"
swift build --build-tests -j 6 $how > $S/$n-build.txt 2>&1 || { grep -E 'error:' $S/$n-build.txt | sort -u | head -60; echo "doesn't compile"; exit 1; }
echo "built in $((SECONDS-b)) s: $(git rev-parse --short HEAD) $(git status --short | wc -l) changed"
a=(); for f in "$@"; do a+=(--filter "$f"); done
swift test --skip-build $how "${a[@]}" --skip timelineWithARestartAfterEveryMoment > $S/$n.txt 2>&1; echo "$n exit $? after $((SECONDS-b)) s"
grep -E 'Test run with|recorded an issue|✘|signal|unexpected|failures:|^  - ' $S/$n.txt | cut -c1-600 | head -60
