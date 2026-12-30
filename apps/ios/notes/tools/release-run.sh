#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# release-run.sh <worktree> <commit> <commit of the version before> [seconds]: condition 12, before ANY install on an iPhone: the RELEASE build of <commit> starts and stays
# alive on the iPhone 17e simulator, silent, notifications refused: first with nothing in it, then for five minutes over the made-up container that the version before left
# (containers/<commit>.tgz), whose settings and history it must have read. Every other run of ours is a debug build; this is the only one that starts what an iPhone gets.
# Leaves its own container for the next version. Switches the 17e on and off: ask in packages/wave.md first. Exit: 0 PASS · 1 FAIL · 2 asked wrongly · 4 the 17e is in use.
N=~/sukrara-backups/ios-foundation/ios-app; C=$(git -C "$1" rev-parse --short=9 "$2^{commit}") && B=$(git -C "$1" rev-parse --short=9 "$3^{commit}") || { sed -n '2,6s/^# //p' "$0"; exit 2; }
A=$N/builds/sim/Sukrara-$C-release.app; T=$N/containers/$B.tgz; [ -f "$T" ] || { echo "no container of $B: containers/ (containers/make.sh makes one)"; exit 2; }
[ -d "$A" ] || $N/release-build-sim.sh "$1" "$C" || exit $?
exec python3 -u $N/release-run.py "$A" "$T" "$N/containers/$C.tgz" "${4:-300}"
