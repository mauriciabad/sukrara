# Each part of the cure taken out, one at a time: at least one test has to fail. cuts.py android|mac
import subprocess, sys
who = sys.argv[1]
if who == 'android':
    D='apps/android/core/alerts/src/main/kotlin/app/mauri/sukrara/alerts/'; M=D+'WearerMirror.kt'; R=D+'Rules.kt'; A=D+'AlertMachine.kt'
    CUTS=[
     ('the glucose never ends it',M,'lasts(it, last, s, now) == false }','false }'),
     ('rings while nobody knows',M,'lasts(f, last, s, now) == true && !Rules','lasts(f, last, s, now) != false && !Rules'),
     ('alerts off hold nothing back',M,'if (!s.on || muteAllUntil > now) {','if (muteAllUntil > now) {'),
     ('alerts off: a new one rings',M,'if (!on || muted || relaxed) return false','if (muted || relaxed) return false'),
     ('alerts off: an escalation comes through',M,'val breaks = on && f.escalated','val breaks = f.escalated'),
     ('alerts off: not heard',A,'if (now - e.at > AlertEvent.MAX_AGE_S','if (!settings.on || now - e.at > AlertEvent.MAX_AGE_S'),
     ('a glucose from before ends it',M,'maxOf(glucoseTime(f, now), minOf(last?.t ?: 0, now))','glucoseTime(f, now)'),
     ('dated by the wearer alone',M,'minOf(f.reading?.t ?: f.at, now)','(f.reading?.t ?: f.at)'),
     ('rings as the kind it was',M,'?.takeIf { f.kind.isLevel && it.side','?.takeIf { f.id.isEmpty() && f.kind.isLevel && it.side'),
     ('not by its own threshold',R,'val th = f.threshold.takeIf { it > 0 }','val th = null as Double?'),
     ('a missing threshold counts',R,'val th = f.threshold.takeIf { it > 0 }','val th = f.threshold as Double?'),
     ('a fall without a trend is over',R,'Side.FALLING_FAST -> r.held?.let {','Side.FALLING_FAST -> (r.held ?: 0.0).let {'),
     ('what is owed is not saved',M,'            owed.toSet(),\n','            emptySet(),\n'),
     ('Unmute owes nothing',M,'if (newest[g]?.kind?.side == side) owed += g','if (newest[g] == null) owed += g'),
     ("a side's own Mute is passed over",M,'|| shown[g]?.id == f.id || muted(f.kind.side, now)) {','|| shown[g]?.id == f.id) {'),
     ('not moved with the clock',M,'since.replaceAll { _, t -> t.shiftedBack(delta) }','since.replaceAll { _, t -> t }'),
     ('a start takes it away for good',M,'?.also { hidden[f.kind.group] = it }',''),
     ('it is back without a glucose',M,'} else if (comesBack(n, last, s, d, now)) {','} else {'),
     ('a Mute does not keep it away',M,'n.kind.side != f.kind.side || muted(f.kind.side, now)) {','n.kind.side != f.kind.side) {'),
     ('her high leaves the low up',M,'return over + replaced.onEach { shown.remove(it.kind.group) }','return over'),
     ('a dose holds nothing back',M,'== true && !Rules.treated(asNow(f, last, s, now).kind, s, d, from(f, now), now)','== true'),
     ('the minute after a dose',R,'s.quietSeconds(by) + WearerMirror.ON_ITS_WAY_S','s.quietSeconds(by)'),
     ('alerts off: nobody answered is lost',M,'if (!on && f.escalated && group !in newestCleared) note(f, now, last)','Unit'),
     ("a reading that can't tell counts for nothing",M,'return Rules.lasts(f, r, s)','return Rules.lasts(f, r, s) ?: true.takeIf { now - from(f, now) <= Rules.FRESH_S }'),
    ]
    CMD="cd apps/android && ./gradlew --no-daemon -q :core:alerts:test --tests '*AlertScenarioTest*' --tests '*TheirAlert*' --tests '*ClockAndSideTest*'"
else:
    M='apps/macos/Sources/SukraraAlerts/AlertMirror.swift'; R='apps/macos/Sources/SukraraAlerts/Mute.swift'
    CUTS=[
     ('the glucose never ends it',M,'lasts(n, last, s, at: t) == false else','lasts(n, last, s, at: t) == false && t < .distantPast else'),
     ('rings while nobody knows',M,'guard lasts(n, last, s, at: t) == true, !treated(now,','guard lasts(n, last, s, at: t) != false, !treated(now,'),
     ('alerts off hold nothing back',M,'guard s.on, muteAllEnd(at: t) == nil else {','guard muteAllEnd(at: t) == nil else {'),
     ('alerts off: a new one rings',M,'if !on || muted || relaxed { return false }','if muted || relaxed { return false }'),
     ('a glucose from before ends it',M,'min(last?.at ?? .distantPast, t))','.distantPast)'),
     ('rings as the kind it was',M,'            now.side == n.kind.side\n        else { return n.kind }','            now.side == n.kind.side, t < .distantPast\n        else { return n.kind }'),
     ('not by its own threshold',R,'return byRules || kind.reaches(reading.mgdl, threshold)','return byRules'),
     ('what is owed is not kept',M,'owed = newest.isEmpty ? nil : Set(newest.keys)','owed = nil'),
     ('Unmute owes nothing',M,'if newest[g]?.kind.side == side { owed','if newest[g] == nil { owed'),
     ("a side's own Mute is passed over",M,'shown[g]?.id != n.id,\n                snoozes[n.kind.side]?.isMuted(at: t) != true\n','shown[g]?.id != n.id\n'),
     ('not moved with the clock',M,'newest[g]?.since?.addTimeInterval(-d)','newest[g]?.since?.addTimeInterval(0)'),
     ('it is back never',M,'out.shows.append(g)','_ = g'),
     ('her high leaves the low up',M,'n.kind.side != up.kind.side {','n.kind.side != up.kind.side, t < .distantPast {'),
     ('a dose holds nothing back',M,'guard let by = theirs.quietedBy(kind) else { return false }','guard let by = theirs.quietedBy(kind), t < .distantPast else { return false }'),
     ('alerts off: nobody answered is lost',M,'if !on && esc && !newestCleared.contains(g) { newest[g]?.escalated = true }',''),
     ('a fall without a trend is over',R,'case .fallingFast: return reading.held.map {','case .fallingFast: return Optional(reading.held ?? 0).map {'),
    ]
    CMD="cd apps/macos && swift test --filter AlertsTests"
unseen=[]
for name,path,a,b in CUTS:
    s=open(path).read()
    if s.count(a)!=1: print('BAD',name,s.count(a),flush=True); unseen.append(name); continue
    open(path,'w').write(s.replace(a,b))
    r=subprocess.run(CMD,shell=True,capture_output=True,text=True); out=r.stdout+r.stderr
    open(path,'w').write(s)
    broken='e: file' in out or 'error: fatalError' in out or ('.swift:' in out and ' error: ' in out and 'Test run' not in out)
    ok=r.returncode!=0 and not broken
    print(('noticed ' if ok else 'DOES NOT COMPILE ' if broken else 'NOT NOTICED ')+name,flush=True)
    if broken: print('\n'.join([l for l in out.splitlines() if 'error' in l or 'e: ' in l][:4]),flush=True)
    if not ok: unseen.append(name)
print(len(CUTS)-len(unseen),'of',len(CUTS)); sys.exit(1 if unseen else 0)
