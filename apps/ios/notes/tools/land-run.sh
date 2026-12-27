#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# land/run.sh <commit> [swift test's own arguments …]: LAND-2's test runs that count. Own worktree (land-run), own build folder (land/build), nobody
# else builds there. Without arguments all: the timelines and the rest side by side. Answer: land/out/<commit>/{build,timelines,rest}.txt and ends.txt.
L=~/sukrara-backups/ios-foundation/land; R=$HOME/Projects/sukrara; W=$R/.claude/worktrees/land-run; c=$(git rev-parse "$1^{commit}") || exit 2; shift
if [ -z "$INLINE" ]; then exec env INLINE=1 bash ~/sukrara-backups/ios-foundation/ios-app/mac-build.sh bash "$0" "$c" "$@"; fi
# one at a time in this worktree: mac-build.sh lets two Swift jobs side by side when the Mac is idle (26 Dec: a run was mixed with another's files)
K=$L/run.lock; until mkdir $K 2>/dev/null; do o=$(cat $K/pid 2>/dev/null); [ -n "$o" ] && ! kill -0 "$o" 2>/dev/null && { rm -f $K/pid; rmdir $K 2>/dev/null; continue; }; sleep 3; done
echo $$ > $K/pid; trap 'rm -f $K/pid; rmdir $K 2>/dev/null' EXIT; trap 'exit 143' INT TERM HUP
[ "$(df -g /System/Volumes/Data | awk 'NR==2{print $4}')" -ge 4 ] || { echo "under 4 GB"; exit 6; }
p=$(cat $L/built 2>/dev/null || git -C $W rev-parse HEAD); git -C $W checkout -q -f --detach "$c" && git -C $W clean -fdq || exit 2
(cd $W && git diff --name-only --diff-filter=d "$p" "$c" 2>/dev/null | tr "\n" "\0" | xargs -0 touch 2>/dev/null); echo "$c" > $L/built
O=$L/out/${c:0:9}; rm -rf $O; mkdir -p $O; cd $W/apps/ios; s=$(date +%s); B="--disable-index-store --scratch-path $L/build"
swift build --build-tests -j 6 $B > $O/build.txt 2>&1 || { grep -E 'error:' $O/build.txt | sort -u | head -40; echo "doesn't compile: $c" | tee $O/ends.txt; exit 1; }
echo "$c built in $L/build after $(( $(date +%s) - s )) s" | tee $O/ends.txt
go() { n=$1; shift; swift test --skip-build $B "$@" --skip timelineWithARestartAfterEveryMoment > $O/$n.txt 2>&1; echo "$n exit $? after $(( $(date +%s) - s )) s" | tee -a $O/ends.txt; }
if [ $# -gt 0 ]; then go some "$@"; else go rest --skip "TimelineTests/"; go timelines --filter "TimelineTests/"; fi
/usr/bin/python3 $L/reds.py $O | tee $O/reds.txt
