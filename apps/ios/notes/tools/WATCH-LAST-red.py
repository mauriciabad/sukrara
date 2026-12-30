#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""WATCH-LAST-red.py <commit>: prints a local commit without WATCH-LAST's five rules, to see their tests red: every alarm that rang ends (and none nobody heard),
nothing is taken back unasked, a later answer covers an older refused one, Cancel leaves what was chosen anew, the late dose's words."""
import os, subprocess, sys, tempfile
os.chdir("~/Projects/sukrara")
def g(*a, i=None, env=None): return subprocess.run(["git", *a], input=i, capture_output=True, text=True, check=True, env=env).stdout
base = g("rev-parse", sys.argv[1]).strip(); A = "apps/ios/App/WatchLink/"
OUT = {
 A + "WristAnswers.swift": [("        endRung(AlertNotificationIDs.notificationID(side.mainKind.group), of: side)\n", ""), ("alarmAnswered(of: side, onlyIfHeard: true)", "alarmAnswered(of: side)")],
 A + "WatchDesk.swift": [("if isChosenAnew != true, WristAnswer.holds", "_ = isChosenAnew\n        if WristAnswer.holds"), ("content(QuickWords.waits([Self.treatment(entry)])", "content(QuickWords.notSaved(Self.treatment(entry))")],
 "apps/ios/WatchShared/WatchOutbox.swift": [
  ("            if items[i].isTried { items[i].isUnsure = true } else { items[i].trouble = .refused(.tooLate) }\n",
   "            items[i].trouble = .refused(.tooLate)\n            switch items[i].act.what {\n            case .mute, .repeatLess where items[i].isTried:\n                items.append(Item(act: WatchAct(at: now, whose: items[i].act.whose, what: .undo(items[i].id)), isOfAlert: true))\n            default: break\n            }\n"),
  ("items[i...].contains(where: { $0.act.what.replaces(items[i].act.what) && $0.id != word.id })", "false")]}
with tempfile.TemporaryDirectory() as t:
    e = dict(os.environ, GIT_INDEX_FILE=t + "/index"); g("read-tree", base, env=e)
    for p, pairs in OUT.items():
        s = g("show", base + ":" + p)
        for a, b in pairs:
            assert s.count(a) == 1, (p, a[:60], s.count(a)); s = s.replace(a, b)
        g("update-index", "--cacheinfo", "100644,%s,%s" % (g("hash-object", "-w", "--stdin", i=s).strip(), p), env=e)
    print(g("commit-tree", g("write-tree", env=e).strip(), "-p", base, "-m", "red: without WATCH-LAST's rules").strip())
