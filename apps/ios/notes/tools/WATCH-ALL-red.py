#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""WATCH-ALL-red.py <commit> 1|2|2b|3: a commit in no branch with rules of the joined watch app taken out. 1 = logging and the first page, 2 = alerts
(both for land/run.sh), 3 = the renderer's (GraphTests, on GitHub's Mac). Names the tests that must be red on it (stderr)."""
import os, re, subprocess, sys, tempfile
R = "~/Projects/sukrara"; HERE = os.path.dirname(os.path.abspath(__file__))
def git(*a, i=None, env=None): return subprocess.run(["git", "-C", R, *a], input=i, capture_output=True, text=True, check=True, env=env).stdout
c, part = git("rev-parse", sys.argv[1] + "^{commit}").strip(), sys.argv[2]
A = "apps/ios/"; D = A + "App/WatchLink/WatchDesk.swift"; W = A + "App/WatchLink/WristAnswers.swift"; F = A + "App/WatchLink/WatchFeed.swift"
ACT, BOX, POST, WRIST = (A + "WatchShared/%s.swift" % n for n in ("WatchAct", "WatchBox", "WatchPost", "WristAlert"))
FACTS, FILE, OWN = A + "App/Model/Facts.swift", A + "App/Model/SettingsFile.swift", A + "App/Model/OwnLook.swift"
G = "apps/macos/Sources/SukraraGraph/"
if part == "1":
    old = open(HERE + "/WATCH-LOG-red.py").read()
    s = {}; exec(old[old.index("D, O, P, F ="):old.index("RED =")], s)
    OUT = [(p, a, b) if a != "settled.append(Settled(act: act, at: at))" else
           (p, "act.what = .log(entry)\n            settled.append(Settled(act: act, at: at))", "act.what = .log(entry)") for p, a, b in s["OUT"]]
    RED = re.search(r'RED = "(.*?)"', old).group(1)
    OUT += [
     (W, "bell.side(side)?.quiet == before?.side(side)?.quiet", "true"),                                         # anotherMuteSince
     (D, "own = own.suffix(7) + [from...max(from, clock.now)]", ""),                                              # theLaterOneOfTwo
     (F, "            } else if stand != new {", "            } else if stand.map({ var s = $0; s.opensOn = new.opensOn; return s }) != new {"),  # theFirstPageGoesAtOnce
     (BOX, "if let chosen, let choice {", "if let choice { let chosen = chosen ?? .overview"),                    # theFirstPageStaysAsChosen
     (FACTS, "guard watchOpensOn == nil else { return nil }", ""),                                                # anIPhoneWhereNobodyChose
     (FILE, "found.settings.look.watchOpensOn = said", ""),                                                       # theFirstPageIsInTheSettingsFile
    ]
    RED += " takenBackOnItsWay anotherMuteSince theLaterOneOfTwo theFirstPageGoesAtOnce theFirstPageStays anIPhoneWhereNobody theFirstPageIsInTheSettingsFile"
elif part in ("2", "2b"):   # 2b: without the first one, whose test ends the run where it is red (`answers[0]`)
    OUT = [
     (ACT, "case .mute, .unmute, .repeatLess, .repeatAsUsual: Self.answers", "case .mute, .unmute, .repeatLess, .repeatAsUsual: nil"),   # tooLateItMutes
     (D, "done[act.id] = Done(id: act.id, at: clock.now, outcome: .alerts(bell)", "done[act.id + \"x\"] = Done(id: act.id, at: clock.now, outcome: .alerts(bell)"),  # aLostAnswer, iOSEnded
     (D, "since.timeIntervalSince1970 > act.at + Self.sameMoment", "since.timeIntervalSince1970 > 1e12"),          # answeredOnTheIPhone
     (D, "    private func answer(_ act: WatchAct) async -> WatchSaid.Outcome {\n        guard isTheirs(act) else { return .refused(.otherLog) }",
         "    private func answer(_ act: WatchAct) async -> WatchSaid.Outcome {"),                                    # theAlertsOfAnother
     (D, "case .mute(let side, _), .repeatLess(let side): app.heard(side)", "case .mute, .repeatLess: break"),       # aMuteEnds, repeatLessEnds
     (D, "if let problem = await app.answer(answer) { return problem }", "if let problem = await app.answer(answer) { return problem }\n        if case .unmute(let side) = answer { app.heard(side) }"),  # unmutedAtALow
     (D, "if isTheirs(act), let side = AlertSide(rawValue: side.rawValue) { app.heard(side) }", "_ = side"),        # heardItRings
     (W, "let end = min(at, now) + TimeInterval(minutes) * 60", "let end = now + TimeInterval(minutes) * 60"),      # aFewMinutesLate
     (W, "guard (1...Int(AlertLimits.longestMuteMin)).contains(minutes), left > 0 else { return nil }", ""),        # whatCantBe
     (W, "case .mute(let side, _): .unmute(side)", "case .mute: nil"),                                             # takenBackAfterItWasDone
     (W, "isUp: up != nil,", "isUp: false,"),                                                                       # theBellSays
     (POST, "stands.at < bell.at || stands.whose != bell.whose", "false"),                                         # anOlderWord
     (WRIST, "small.card.data.readings = card.data.readings.thinned(from: from, every: 300)", "_ = from"),          # anAlertCarries
     (WRIST, 'static let less = "app.mauri.sukrara.alert.remindLess"', 'static let less = "app.mauri.sukrara.alert.less"'),  # theNames
    ]
    OUT = OUT[1:] if part == "2b" else OUT
    RED = "tooLateItMutes aLostAnswer iOSEnded answeredOnTheIPhone theAlertsOfAnother aMuteEnds repeatLessEnds unmutedAtALow heardItRings aFewMinutesLate whatCantBe takenBackAfterItWasDone theBellSays anOlderWord anAlertCarries theNames"
else:
    OUT = [(G + "CardSurface.swift", "st.rangeSaid = true", ""), (G + "GlucoseCard.swift", "guard let latest = data.latest, valueColor(data, config: config, dark: true) != nil else", "guard let latest = data.latest else")]
    # the renderer's rules of WATCH-1's red.py
    w = open(HERE + "/../watch/red.py").read(); g_ = {"G": G, "P": "", "F": "", "M": "", "B": "", "A": ""}
    exec(w[w.index("ch=["):w.index("calm=None")], g_); OUT += [x for x in g_["ch"] if x[0].startswith(G)]
    RED = "all of WatchCardTests"
text = {}
for p, a, b in OUT:
    text.setdefault(p, git("show", f"{c}:{p}"))
    n = re.compile(r"\s+".join(map(re.escape, a.split())))   # however the lines are broken
    assert len(n.findall(text[p])) == 1, (len(n.findall(text[p])), p, a)
    text[p] = n.sub(lambda _: b.lstrip(), text[p])
env = dict(os.environ, GIT_INDEX_FILE=tempfile.mktemp())
git("read-tree", c, env=env)
for p, t in text.items(): git("update-index", "--cacheinfo", "100644," + git("hash-object", "-w", "--stdin", i=t).strip() + "," + p, env=env)
print(git("commit-tree", git("write-tree", env=env).strip(), "-p", c, "-m", "red: not for any branch [skip ci]").strip())
print("must be red:", RED, file=sys.stderr)
