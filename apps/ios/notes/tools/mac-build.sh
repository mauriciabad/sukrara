#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# mac-build.sh <command…>: the heavy builds of all agents on this Mac (10 cores, 16 GB): at most one of Gradle / Kotlin and one or two
# of Swift / Xcode and one of the others (Pebble, Garmin) at a time, first come, first served (a ticket each; the worktrees named in the file FIRST go ahead, in its order), polite, waiting by
# themselves. Holds while ~/sukrara-backups/ios-foundation/ios-app/HOLD exists (a release's timed test, an empty battery).
# Gives up under 5 GB of disk. Looked after by the release session since 26 December (release-session/SHARED.md).
D=~/sukrara-backups/ios-foundation/ios-app
case "$*" in *gradle*|*Kotlin/build.sh*|*/kt.sh*|*kotlinc*) K=gradle ;; *pebble*|*monkeyc*|*connectiq*|*garmin*|*/G/sim.sh*) K=other ;; *) K=swift ;; esac
P=5; n=0; for w in $(cat "$D/FIRST" 2>/dev/null); do n=$((n+1)); [ $n -lt 5 ] && case "$PWD $*" in *"$w"*) [ $P = 5 ] && P=$((n-1)) ;; esac; done   # its order counts, at most four names
Q=/tmp/sukrara-build-queue-$K; mkdir -p "$Q"
T="$Q/$P-$(date +%s)-$$"; : > "$T"; trap 'rm -f "$T"' EXIT; trap 'exit 143' INT TERM HUP
while :; do
  before=0
  for t in "$Q"/*; do
    [ -e "$t" ] || continue
    [ "$t" = "$T" ] && break
    if kill -0 "${t##*-}" 2>/dev/null; then before=$((before+1)); else rm -f "$t"; fi
  done
  # two of Swift side by side whenever the Mac has room: over 25 % of the processor idle and over 35 % of the memory free, looked at only by the next in line.
  # (Until 4 PM on 26 December it asked for a load under 12, which hardly ever came: the load counts waiting processes too.)
  N=1; [ $K = swift ] && [ $before = 1 ] && [ "$(memory_pressure 2>/dev/null | awk -F': ' '/free percentage/{print int($2)}')" -gt 35 ] && [ "$(top -l 2 -n 0 -s 2 2>/dev/null | awk '/CPU usage/{v=$7} END{print int(v)}')" -gt 25 ] && N=2
  [ $before -lt $N ] && [ ! -e "$D/HOLD" ] && break
  sleep 3
done
F=$(df -g / | awk 'NR==2{print $4}'); [ "$F" -ge 5 ] || { echo "only $F GB free: not building"; exit 6; }
# its ticket stays in front until it ends
nice -n 10 "$@"
