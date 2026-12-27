#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# restarts-parts.sh: the timelines with a restart after every moment, from what land/build has now, a process per core (as CI does): minutes instead of a quarter of an hour
L=~/sukrara-backups/ios-foundation/land; W=$HOME/Projects/sukrara/.claude/worktrees/land-run
if [ -z "$INLINE" ]; then exec env INLINE=1 bash ~/sukrara-backups/ios-foundation/ios-app/mac-build.sh bash "$0" "$@"; fi
c=$(git -C $W log -1 --format=%h); s=$(date +%s)
bash $W/tools/ci/iphone-restarts.sh $L/build > $L/restarts-$c.txt 2>&1; r=$?
echo "$c, land/build, restarts: exit $r after $(( $(date +%s) - s )) s" | tee -a $L/out/$c/ends.txt; grep -E '^✘|recorded an issue|Test run with|Fatal|part .* failed' $L/restarts-$c.txt | cut -c1-300 | head -60; exit $r
