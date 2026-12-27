#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""WATCH-LOG-red.py <commit>: a commit of its own (in no branch) with the rules of WatchDesk / WatchOutbox taken out, for land/run.sh. Every test in RED must be red on it."""
import os, subprocess, sys, tempfile
R = "~/Projects/sukrara/.claude/worktrees/ios-watch-log"
def git(*a, i=None, env=None): return subprocess.run(["git", "-C", R, *a], input=i, capture_output=True, text=True, check=True, env=env).stdout
c = git("rev-parse", sys.argv[1] + "^{commit}").strip()
D, O, P, F = "apps/ios/App/WatchLink/WatchDesk.swift", "apps/ios/WatchShared/WatchOutbox.swift", "apps/ios/WatchShared/WatchPost.swift", "apps/ios/WatchShared/WatchForm.swift"
OUT = [
 (D, "if let there = app.log().first(where: { $0.id == act.id }) {", "if let there = app.log().first(where: { $0.id == act.id + \"x\" }) {"),            # deletedOnTheIPhone
 (D, "done[id] = Done(id: id, at: clock.now, outcome: .gone)", "done[id + \"x\"] = Done(id: id, at: clock.now, outcome: .gone)"),                       # undoneOnItsWay
 (D, "if atOnce, abs(parcel.sent - said.now) > Self.sameClock {", "if atOnce, abs(parcel.sent - said.now) > 1e9 {"),                                     # aWatchWhoseClock
 (D, "isTheirs(act) ? app.lock(entry).map(Self.said) : .otherLog", "nil"),                                                                             # anotherPersonsLog, whoOnlyFollows
 (D, "guard near.isEmpty else", "guard near.isEmpty || true else"),                                                                                     # aPensDose
 (D, "guard [.rapid, .long, .carbs].contains(entry.k), entry.a.isFinite else { return false }\n        return", "guard entry.a > 1e9 else { return true }\n        return"),  # whatTheForm
 (D, "guard WatchAct.Entry(there) == was else", "guard WatchAct.Entry(there) == was || true else"),                                                    # correctedAndDeleted
 (D, "after.del || WatchAct.Entry(there) == WatchAct.Entry(after) else", "after.del || true else"),                                                     # undoLeaves
 (D, "case .offline, .notStored: .later", "case .offline, .notStored: .refused(.failed)"),                                                              # aSiteThatIsAway
 (O, "return $0.isTried && ids.contains($0.id)", "return false"),                                                                                       # theIPhonesOwnMessage
 (O, "if let old, !old.isTried { return }", ""),                                                                                                       # undoneBeforeItWentOut
 (O, "settled.append(Settled(act: act, at: at))", "_ = act"),                                                                                            # aSavedDoseStays
 (O, "where act.whose == whose {", "{"),                                                                                                                  # whatWaitsIsOnNobody
 (O, "settled.removeAll { $0.act.id == id }", ""),                                                                                                        # undoneWhileItIsAnswered? (settled is left)
 (D, "if case .saved = over.outcome, app.log()", "if case .gone = over.outcome, app.log()"),                                                              # afterThePress
 (P, "if box.isWaitingDose(id) { return replace(id, with: to).map", "if false { return replace(id, with: to).map"),                                      # aDoseThatWaitsIsChanged
 (F, "amount = last.flatMap { Self.possible($0, kind) } ?? 0", "amount = last ?? 2"),                                                                     # beginsAtTheLast
 (F, "amount = min(max(0, new), kind == .carbs ? TreatmentForm.maxGrams : TreatmentForm.maxUnits)", "amount = new"),                                     # theCrownStops
 (F, "TimeInterval($0.t) <= now - 86_400 ? $0 : nil", "$0"),                                                                                             # theLastOneIs
 (F, "abs($0.t - at) <= 15 * 60", "abs($0.t - at) <= 14 * 60"),                                                                                          # theSameKindWithin
 (F, "let new = min(max(0, (from", "let new = min(max(-600, (from"),                                                                                     # theTimeGoesBack
 (F, "marks.contains(where: { $0.id == last.id })", "true"),                                                                                              # undoStands
 (P, "guard isReadable, file.keep(new) else { return false }", "_ = file.keep(new)"),                                                                   # whatTheDisk
]
RED = "deletedOnTheIPhone undoneOnItsWay aWatchWhoseClock anotherPersonsLog whoOnlyFollows aPensDose whatTheForm correctedAndDeleted undoLeaves aSiteThatIsAway theIPhonesOwnMessage undoneBeforeItWentOut whatTheDisk aSavedDoseStays whatWaitsIsOnNobody afterThePress aDoseThatWaitsIsChanged beginsAtTheLast theCrownStops theLastOneIs theSameKindWithin theTimeGoesBack undoStands"
text = {p: git("show", f"{c}:{p}") for p in (D, O, P, F)}
for p, a, b in OUT:
    assert text[p].count(a) == 1, (text[p].count(a), a); text[p] = text[p].replace(a, b)
env = dict(os.environ, GIT_INDEX_FILE=tempfile.mktemp())
git("read-tree", c, env=env)
for p, t in text.items(): git("update-index", "--cacheinfo", "100644," + git("hash-object", "-w", "--stdin", i=t).strip() + "," + p, env=env)
print(git("commit-tree", git("write-tree", env=env).strip(), "-p", c, "-m", "red: not for any branch").strip())
print("must be red:", RED, file=sys.stderr)
