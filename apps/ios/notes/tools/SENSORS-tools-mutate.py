# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# mutate.py kotlin|swift <apps folder>: takes the rules out, one per test
import sys
what,root=sys.argv[1:3]
def edit(p,pairs):
    s=open(root+'/'+p).read()
    for a,b in pairs:
        assert s.count(a)==1,(p,a,s.count(a)); s=s.replace(a,b)
    open(root+'/'+p,'w').write(s)
D='android/sensor/src/main/kotlin/app/mauri/sukrara/sensor/dexcom/'
if what=='kotlin':
    edit(D+'G7Driver.kt',[
     ('return advert.bonded && PREFIXES','return PREFIXES'),
     ('if (first && pairing.pairedAt > 0 && found <','if (first && pairing.pairedAt > 9_000_000_000_000L && found <'),
     ('if (egv.sequence == lastSequence) return','if (egv.sequence == -5) return'),
     ('reading(s + egv.readingSeconds,','reading(s + egv.secondsSinceStart,'),
     ('if (G7Messages.isBackfillFinished(value)) flushBackfill()','')])
    edit(D+'G7Messages.kt',[('if (b.size < 19 ||','if (b.size < 16 ||')])
    edit(D+'Dexcom.kt',[('2 -> State.WarmingUp','2 -> State.Ok')])
    edit('ios/Kotlin/core/src/commonMain/kotlin/BrandSensor.kt',[
     ('next { pairings.markEnded(pairing) }','next { }'),
     ('if (isWaitingForApp) say(BrandState.WaitingForApp)',''),
     ('            bluetooth = state\n            if (isWanted) begin()','            bluetooth = state\n            if (isWanted && run == null) begin()'),
     ('if (address.isEmpty()) search() else connect(0)','address = ""; search()'),
     ('            end()\n            pairings.forget()\n','            end()\n'),
     ('if (isLocked && isWanted) return@next begin()','')])
elif what=='kotlin2':
    edit(D+'G7Driver.kt',[
     ('asked = glucoseAtOnce && (knownStart != null || missed)','asked = glucoseAtOnce'),
     ('before the Dexcom app\'s session")\n        asked = false','before the Dexcom app\'s session")'),
     ('if (asked && value.isNotEmpty()) startStreaming()',''),
     ('old -> wrongDevice(','old -> ended('),('first -> wrongDevice(','first -> ended(')])
    edit('ios/Kotlin/core/src/commonMain/kotlin/BrandSensor.kt',[
     ('else pairings.skipDevice(run.pairing, run.address)','else Unit'),
     ('if (radio.connect(address, services(), after)) return','radio.connect(address, services(), after).let { if (it || !it) return }'),
     ('else say(BrandState.NotFound)','else Unit'),
     ('not kept: ${e.message}")\n                    false','not kept: ${e.message}")\n                    true')])
elif what=='swift2':
    # what `swift` hides behind the family that isn't restored
    edit('ios/App/Sources/OtherSensorSource.swift',[
     ('return said > clock.now ? untilNow() ?? clock.now : said','return said'),
     ('newest > clock.now { self.newest = clock.now }','newest > clock.now {}'),
     ('case .searching, .notfound, .waiting, .waitingforapp: return sayQuiet()','case .searching, .notfound, .waiting, .waitingforapp: return')])
    edit('ios/App/Sources/OwnSensor.swift',[('            _ = keep(nil)\n        } else if other != nil {','        } else if other != nil {')])
else:
    edit('ios/App/Sources/OtherSensorSource.swift',[
     ('tell(.stored { release() })','release()'),
     ('return said > clock.now ? untilNow() ?? clock.now : said','return said'),
     ('newest > clock.now { self.newest = clock.now }','newest > clock.now {}'),
     ('case .searching, .notfound, .waiting, .waitingforapp: return sayQuiet()','case .searching, .notfound, .waiting, .waitingforapp: return')])
    edit('ios/App/Sources/OwnSensor.swift',[
     ('        let before = self.family\n','        let before = self.family\n        if before == nil { await libre.stop(); await libre.forget() }\n'),
     ('            _ = keep(nil)\n        } else if other != nil {\n            family = Self.kept(in: folder)','        } else if other != nil {\n            _ = Self.kept(in: folder)'),
     ('        var isUsed = false\n','        var isUsed = true\n'),
     ('func look() { used.look() }','func look() { libre.look(); other?.look() }'),
     ('try FileManager.default.removeItem(at: file)','_ = file')])
    edit('ios/App/Model/OtherSensor.swift',[
     ('self == .dexcomG7Long ? OtherSensorFamily.dexcomG7.rawValue : rawValue','rawValue')])

    edit('ios/App/Sources/SourceDesk.swift',[
     ('for running in [current, next] { await running?.beginning?.value }',''),
     ("                // a Libre 3 took the other one's place\n                tellSource()\n",'')])
    edit('ios/App/Live/PumpCare.swift',[('now.glucose == .sensor && now.otherSensor == nil','now.glucose == .sensor')])
