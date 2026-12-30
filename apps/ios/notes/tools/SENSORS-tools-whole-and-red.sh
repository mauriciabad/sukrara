#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# the joined commit, all of it; then swift2's red
S=$(cd "$(dirname "$0")"; pwd); W=$HOME/Projects/sukrara/.claude/worktrees/sensors-next
INLINE=1 bash $S/run.sh whole
python3 $S/mutate.py swift2 $W/apps && INLINE=1 bash $S/run.sh red2 "OtherSensorSourceTests" "OwnSensorTests"; cd $W; git checkout -q -- apps/ios/App; git status --short
