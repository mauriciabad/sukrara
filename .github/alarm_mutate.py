# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Only for the branch `alarm-choices`: takes one part of the change (#377, #234) out at a time; a test must notice each.
import pathlib, re, subprocess, sys

A = "apps/android/"
M = A + "monitor/src/main/kotlin/app/mauri/sukrara/monitor/alerts/"
P, N, R, T = M + "RingProof.kt", M + "AndroidRingPhone.kt", M + "AlertRuntime.kt", M + "AlertNotifier.kt"
G = A + "integrations/src/main/kotlin/app/mauri/sukrara/integrations/garmin/GarminLink.kt"
C = A + "app/src/main/kotlin/app/mauri/sukrara/AlarmActivity.kt"
H = A + "feature/home/src/main/kotlin/app/mauri/sukrara/feature/home/alarm/AlarmScreen.kt"
K = A + "pen/src/main/kotlin/app/mauri/sukrara/pen/"
KA, KM, KS = K + "Components.kt", K + "PenMoment.kt", K + "PenMomentScreen.kt"
CUTS = {
    # Close
    "Close counts as an answer": (P, "CLOSED = Rang(Rang.By.STOPPED", "CLOSED = Rang(Rang.By.QUIET"),
    "the other's answer counts": (P, "NOT_THEIRS = Rang(Rang.By.STOPPED", "NOT_THEIRS = Rang(Rang.By.QUIET"),
    "Close leaves the ring under way": (P, "CLOSED.takeIf { closedAt.later() }", "null"),
    "an answer beside Close is lost": (P, "if (answeredAt.later()) ANSWERED else CLOSED.takeIf { closedAt.later() }", "if (closedAt.later()) CLOSED else ANSWERED.takeIf { answeredAt.later() }"),
    "what was stopped with it has its outcome": (P, "stopped(r.due.slot, r.since) ?: NOT_THEIRS", "how"),
    "what was stopped with it isn't looked at": (P, "how == ANSWERED || how.by == Rang.By.STOPPED ->", "how == ANSWERED ->"),
    "another one's stop is its own": (P, "if (mine.ring.slot == ring.due.slot) by else NOT_THEIRS", "by"),
    "Android's sound comes after Close": (P, "stopped(post.slot, post.at) != null && clock()", "answeredAt[post.slot] != null && clock()"),
    "Sukrara's own player passes for Android's": (P, "                end() ?: when {\n", "                if (watched && signOf(seen)) Rang(Rang.By.ANDROID, \"rang late\") else end() ?: when {\n"),
    "Close doesn't stop the player": (R, "        for (group in AlertGroup.entries) presenter.closed(group.wire)\n", ""),
    "Close doesn't stop Sensor ended's player": (R, "        presenter.closed(DueRing.SENSOR_ENDED)\n", ""),
    "Close leaves Android's sound": (R, "                    android(Step.Notify, group) { presenter.late(group) }\n                    post(m, group, f, silent = true", "                    post(m, group, f, silent = true"),
    "Close takes the alert away": (R, "                    post(m, group, f, silent = true, relaxedMin(m, group, now()))\n                }\n                if (ended", "                }\n                if (ended"),
    "Close stops the ring that comes after it": (R, "if (rang[group] != f.id) continue", "if (rang.size < 0) continue"),
    "Close leaves Android's sound of Sensor ended": (R, "                    android(Step.Notify) { presenter.clearSensorEnded() }\n                    applySensorEnded", "                    applySensorEnded"),
    "Close takes Sensor ended away": (R, "                    applySensorEnded(SensorEndedEffect.SHOW)\n", ""),
    "a stopped ring isn't due": (R, "            if (rang.again) {\n                unposted[group] = false", "            if (rang.by == Rang.By.NOBODY) {\n                unposted[group] = false"),
    "a stopped pump alarm isn't due": (R, "                if (rang.again) {\n                    unheard[key]", "                if (rang.by == Rang.By.NOBODY) {\n                    unheard[key]"),
    "a stopped ring is a fault of the phone": (R, "how.any { it.by == Rang.By.NOBODY }", "how.any { it.again }"),
    "the page's Close only goes": (C, "        ports.close()\n", ""),
    "the page's button only goes": (C, "close = ::close,", "close = ::finish,"),
    "TalkBack doesn't hear what Close does": (H, "R.string.alarm_close_does.takeUnless { page.done }", "null"),
    "TalkBack hears it where nothing sounds": (H, "R.string.alarm_close_does.takeUnless { page.done }", "R.string.alarm_close_does"),
    # the late clear
    "a clear stops the sound by itself, late": (T, "    override fun clear(group: AlertGroup) = clearSlot(group)\n", "    override fun clear(group: AlertGroup) {\n        rings?.stop(group.wire)\n        clearSlot(group)\n    }\n"),
    "an alert that is over sounds on": (R, "        presenter.answered(group.wire)\n        android(Step.Notify, group) { presenter.clear(group) }", "        android(Step.Notify, group) { presenter.clear(group) }"),
    "Sensor ended that is over sounds on": (R, "                presenter.answered(DueRing.SENSOR_ENDED)\n                android", "                android"),
    "a pump alarm that is over sounds on": (R, "                    presenter.answered(e.kind.wire)\n", ""),
    # a call, and a player that is late
    "a phone that rings is at the ear": (N, "audio.mode != AudioManager.MODE_RINGTONE && inCall()", "inCall()"),
    "nobody sees that somebody picked up": (N, "            pickedUp(p)\n", ""),
    "picked up, it is as long as ever": (N, "            onCall = true\n", ""),
    "picked up, it is as loud as ever": (N, "            runCatching { p.setVolume(volume, volume) }\n            log(\"somebody", "            log(\"somebody"),
    "a player isn't looked at once more": (N, " && standsStill(p)", ""),
    "nobody hears that it begins": (N, "                    say(OwnRing.COMING)\n", ""),
    "that it begins changes nothing": (P, "                if (now == OwnRing.COMING) mine.since = clock()\n", ""),
    # the watch
    "tries aren't counted": (R, "            if (unposted[group] == false) rungAgain.merge(group, 1, Int::plus)\n", ""),
    "every ring counts as a try": (R, "if (unposted[group] == false) rungAgain", "rungAgain"),
    "what isn't on the phone is on the wrist": (R, " && it in onScreen }", " }"),
    "a stand-in isn't on the wrist": (R, "        if (standIn) onScreen += group\n", ""),
    "an alert that is over counts as shown": (R, "                        onScreen.remove(group)\n", ""),
    "a try is no news for the watch": (G, "l.anew(payload[\"ring\"], again)", "emptySet<String>()"),
    "a try isn't even sent": (G, " && a.again == b.again", ""),
    "a watch that has both keeps the wrong one": (G, "(\"sent\" to sent - 1)", "(\"sent\" to sent)"),
    "all alerts go for a moment": (G, "filterNot { (it as Map<*, *>)[\"k\"] in anew }", "filter { false }"),
    "the rest goes though the first was lost": (G, "                                if (result != IqSend.Delivered) break\n", ""),
    "a watch from before isn't asked again": (G, "(has == null || it in has)", "it in has.orEmpty()"),
    "what the watch doesn't have goes first": (G, "(has == null || it in has) && ", ""),
    "a try waits behind the face": (G, " || link?.anew(ring, p.again).orEmpty().isNotEmpty()", ""),
    "the same try goes with each reading": (G, "                                                again = p.again,\n", ""),
    # pens
    "after Undo leaving saves": (KM, "(bySave || !undone)", "true"),
    "Save doesn't save after Undo": (KM, "(bySave || !undone)", "!undone"),
    "the window doesn't know of the Undo": (KA, "undone = st?.undone == true", "undone = false"),
    "the window doesn't know of Save": (KA, "saveTyped(module.pens.read.value, bySave = bySave)", "saveTyped(module.pens.read.value)"),
    "what was let go comes back with the next pen": (KA, "        also.clear()\n", "        if (saves) also.clear()\n"),
    "the keyboard saves after Undo": (KS, "onDone.takeIf { dose }", "onDone"),
}
TESTS = {
    M: [":monitor:testDebugUnitTest"] + [x for t in ("RingProofTest", "SlowRingTest", "AndroidRingPhoneTest", "RingJoinedTest", "RingWiringTest", "AlertProvenRingTest", "AlertRuntimeTest", "AlertShowFallbackTest", "AlertsUpTest") for x in ("--tests", f"*{t}")],
    G: [":integrations:testDebugUnitTest", "--tests", "*GarminLinkTest"],
    C: [":app:testFullDebugUnitTest", "--tests", "*AlarmCloseTest"],
    H: [":feature:home:testDebugUnitTest", "--tests", "*AlarmGoldenTest"],
    K: [":pen:testDebugUnitTest", "--tests", "*PenAlsoTookTest", "--tests", "*PenMomentTest", "--tests", "*PenSaveButtonTest"],
}
if sys.argv[1:] == ["dry"]:
    off = [(n, pathlib.Path(f).read_text().count(old)) for n, (f, old, _) in CUTS.items() if pathlib.Path(f).read_text().count(old) != 1]
    sys.exit(f"{len(CUTS)} cuts, don't match once: {off}" if off else print(len(CUTS), "cuts, each matches once"))
part, parts = int(sys.argv[1]), int(sys.argv[2])
bad = []
names = [n for n in sorted(CUTS, key=lambda n: CUTS[n][0]) if re.search(sys.argv[3] if len(sys.argv) > 3 else "", CUTS[n][0] + n)]
for name in names[part * len(names) // parts:(part + 1) * len(names) // parts]:
    file, old, new = CUTS[name]
    path = pathlib.Path(file)
    text = path.read_text()
    assert text.count(old) == 1, (name, text.count(old))
    path.write_text(text.replace(old, new))
    tests = next(t for f, t in TESTS.items() if file.startswith(f))
    try:
        run = subprocess.run(["./gradlew", *tests], cwd="apps/android", text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=1500)
        failed = sorted(set(re.findall(r"^(\S+ > .*) FAILED", run.stdout, re.M)))
        seen = bool(failed) and not re.search(r"compile\w*Kotlin FAILED", run.stdout)
        said = failed or [run.stdout[-1500:]]
    except subprocess.TimeoutExpired:
        seen, said = True, ["never ended"]
        subprocess.run(["./gradlew", "--stop"], cwd="apps/android")
    path.write_text(text)
    print(("SEEN   " if seen else "MISSED ") + name + "\n   " + "\n   ".join(said), flush=True)
    if not seen:
        bad.append(name)
print("missed:", bad)
sys.exit(1 if bad else 0)
