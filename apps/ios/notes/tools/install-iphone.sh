#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# install-iphone.sh <commit> <commit before> "<words>": the ONLY way a build gets onto the test iPhone (26 Dec 2026, after the ten openings).
# A person holds that phone: it waits for the unlock and a good glucose, installs ONCE, opens ONCE, and watches ten minutes.
# Refuses unless release-run.sh passed for this commit (containers/<commit>.tgz: condition 12). The version before goes back ONCE, and only with a
# crash report of Sukrara. Gone without one = somebody closed it: left alone. No answer from the phone says nothing.
# Exit: 0 runs · 2 refused · 3 never unlocked in time · 4 closed by hand · 5 crashed, the version before runs · 6 crashed, and neither runs: tell the owner at once.
U=THE_IPHONES_ID; ID=app.mauri.sukrara; N=$HOME/sukrara-backups/ios-foundation/ios-app
C=$1; NEW=$N/builds/Sukrara-$1.app; OLD=$N/builds/Sukrara-$2.app; WORDS=$3
say() { echo "$(date '+%I:%M:%S %p') $*"; }
[ -n "$C" ] && [ -d "$NEW" ] && [ -d "$OLD" ] || { echo "REFUSED: no build $NEW or $OLD"; exit 2; }
[ -f "$N/containers/$C.tgz" ] || { echo "REFUSED: no passed release-run.sh for $C (containers/$C.tgz)"; exit 2; }
unlocked() { xcrun devicectl device info lockState --device $U 2>/dev/null | grep -q "passcodeRequired: false"; }
# This Mac's Sukrara follows the same person: newest value under 5 min old, nothing under 75 in 35 min.
fine() { tail -80 ~/Library/Application\ Support/app.mauri.sukrara/readings.csv | python3 -c '
import sys,time
r=[l.strip().split(",") for l in sys.stdin if l.count(",")>=1 and l[:1].isdigit()]; r=[(int(a[0])/1000,int(a[1])) for a in r if a[1].isdigit()]; now=time.time()
last=[v for t,v in r if now-t<35*60]; sys.exit(0 if last and now-r[-1][0]<300 and min(last)>=75 else 1)'; }
# 0 runs, 1 a whole list without it, 2 no answer. The folder on the phone has the build's name (Sukrara-<commit>.app).
state() { local p; p=$(xcrun devicectl device info processes --device $U 2>/dev/null) || return 2; [ "$(wc -l <<< "$p")" -gt 50 ] || return 2
  grep -qE "Sukrara[^/]*\.app/Sukrara([[:space:]]|$)" <<< "$p"; }
crashes() { xcrun devicectl device info files --device $U --domain-type systemCrashLogs 2>/dev/null | awk '{print $1}' | grep -iE "^(Retired/)?sukrara" | sort; }
install() { xcrun devicectl device install app --device $U "$1" 2>&1 | grep -E "App installed|rror" | head -1 | cut -c1-110; }
open_once() { xcrun devicectl device process launch --device $U $ID 2>&1 | grep -E "Launched|Locked|rror" | head -1 | cut -c1-110; }
follow() { local t0=$SECONDS gone=0 seen=0; while [ $((SECONDS - t0)) -lt "$1" ]; do sleep 20; state; case $? in 0) gone=0; seen=$((seen+1));; 1) gone=$((gone+1));; esac
  [ $gone -ge 2 ] && return 1; done; say "seen running $seen times"; [ $seen -ge 3 ]; }
end=$(( $(date +%s) + 36000 )); until unlocked && fine; do [ "$(date +%s)" -ge $end ] && { say "never unlocked with a good glucose"; exit 3; }; sleep 20; done
before=$(crashes); say "unlocked: $(install "$NEW")"; sleep 3; say "opened once: $(open_once)"
if follow 600; then say "RUNS"; echo "$(date '+%-H:%M') · installed on the iPhone: $C $WORDS" >> $N/INSTALLED.md; exit 0; fi
new=$(comm -13 <(echo "$before") <(crashes)); [ -z "$new" ] && { say "not running, no crash report: closed by hand or not answering. Nothing more is done."; exit 4; }
say "CRASHED: $new"; until unlocked; do sleep 20; done; say "the version before: $(install "$OLD")"; sleep 3; say "$(open_once)"
follow 300 && { say "THE VERSION BEFORE RUNS"; exit 5; }; say "NEITHER RUNS"; exit 6
