// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// *Sensor ended* past an end somebody typed in, while the wearer's Dexcom app still shows the last number (contracts/alerts/SPEC.md
/// §10): when it rings at the latest, however the word of that number stops. Minutes from the end, where the last reading is too;
/// Android's are in `SensorEndedWaitTest`.
@Suite struct SensorEndedWaitTests {
    typealias Night = SensorEndedStopsTests.Night

    /// To minute `last`: `reads` = a new number then, `says` = the phone's status says that the last one still shows.
    private func walk(_ n: Night, to last: Int, reads: (Int) -> Bool, says: (Int) -> Bool) {
        let from = Int((n.clock.now.timeIntervalSince1970 - TimeInterval(n.end)) / 60) + 1
        guard from <= last else { return }
        for m in from...last {
            n.walk(to: m) { reads($0) }
            if says(m) { n.c.sameNumber(until: n.clock.now.addingTimeInterval(720), shown: .steady) }
        }
    }

    private func night(_ settings: AlertSettings? = nil) -> Night {
        let n = Night(from: -30)
        if let settings { n.c.settings(settings) }
        n.walk(to: 0) { _ in true }
        return n
    }

    private let every5: (Int) -> Bool = { $0 >= 6 && $0 % 5 == 1 }

    @Test func aNewNumberEvery20MinutesNeverRings() {
        let n = night()
        walk(n, to: 300, reads: { $0 % 20 == 0 }, says: { $0 % 20 >= 6 && $0 % 5 == 1 })
        #expect(n.sounds.isEmpty, "\(n.sounds)")
    }

    @Test func aFrozenNumberRingsOnce46MinutesAfterTheLastReading() {
        let n = night()
        walk(n, to: 45, reads: { _ in false }, says: every5)
        #expect(n.c.ui.shownUntil == Date(timeIntervalSince1970: TimeInterval(n.end + 46 * 60)))
        walk(n, to: 300, reads: { _ in false }, says: every5)
        #expect(n.sounds == ["46 ended"])
    }

    @Test func theWordsStop() {
        let n = night()
        walk(n, to: 120, reads: { _ in false }, says: { every5($0) && $0 <= 21 })
        #expect(n.sounds == ["33 ended"])
    }

    /// Quit at 22 and opened at 25: the word is kept. (What the source's start adds is the model's: `SensorEndedRestartTests`.)
    @Test func aRelaunchKeepsTheWord() {
        let n = night()
        walk(n, to: 22, reads: { _ in false }, says: every5)
        n.closed(until: 25)
        #expect(n.c.ui.shownUntil == Date(timeIntervalSince1970: TimeInterval(n.end + 33 * 60)))
        walk(n, to: 120, reads: { _ in false }, says: { _ in false })
        #expect(n.sounds == ["33 ended"])
    }

    @Test func theAppShowsNoNumberAnyMore() {
        let n = night()
        walk(n, to: 30, reads: { _ in false }, says: { every5($0) && $0 < 30 })
        #expect(n.notifier.endedCalls.isEmpty)
        n.c.sameNumber(until: nil, shown: .steady)
        #expect(n.notifier.endedCalls == [true])
    }

    @Test func withTheWaitOffOnlyTheMinuteForTheNextNumber() {
        var off = AlertSettings()
        off.waitForSameNumber = false
        let n = night(off)
        walk(n, to: 120, reads: { _ in false }, says: every5)
        #expect(n.sounds == ["16 ended"])
    }

    /// The review's time line: `---` at 20 and told, 112 again from 24 on: said all along, and no other ring for this reading.
    @Test func onceToldTheNumberThatShowsAgainCountsNoMore() {
        let n = night()
        walk(n, to: 20, reads: { _ in false }, says: { every5($0) && $0 < 20 })
        n.c.sameNumber(until: nil, shown: .steady)
        #expect(n.notifier.endedCalls == [true])
        walk(n, to: 60, reads: { _ in false }, says: { $0 >= 24 && $0 % 5 == 1 })
        #expect(n.notifier.endedCalls == [true] && n.c.ui.shownUntil == nil)
        // a new number takes it down, and its own stop comes 46 min after it (without a sound: it was back for a moment, §10)
        walk(n, to: 120, reads: { $0 == 65 }, says: { $0 > 70 && $0 % 5 == 1 })
        #expect(n.sounds.isEmpty && n.notifier.endedCalls == [true, nil, false], "\(n.notifier.endedCalls)")
    }

    /// It rang, and the number still shows: nothing takes it back and nothing rings again.
    @Test func theWordNeverTakesANoticeDown() {
        let n = night()
        walk(n, to: 20, reads: { _ in false }, says: { _ in false })
        #expect(n.sounds == ["16 ended"])
        let calls = n.notifier.endedCalls.count
        walk(n, to: 120, reads: { _ in false }, says: every5)
        #expect(n.sounds == ["16 ended"] && n.notifier.endedCalls.count == calls)
    }
}

/// The same with the app's own model, whose source has a start (contracts/alerts/SPEC.md §10): a Mac that follows a phone with the Dexcom
/// app, minutes from the last reading, past an end typed in on that phone.
@Suite struct SensorEndedRestartTests {
    let clock = FakeClock()
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()

    /// The app opens now.
    private func opens(widget: WidgetFeed? = nil) -> AppModel {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: RecordingWake())
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts, widget: widget)
        model.sourceKind = .sukrara
        return model
    }

    /// The phone's reading at `read` and what it says, `st` some seconds ago; the sensor's end is a minute before `last`, the last reading.
    private func snapshot(_ read: Date, _ st: String, mgdl: Int = 112, last: Date? = nil) -> FollowerSnapshot {
        let end = Int((last ?? read).timeIntervalSince1970) - 60
        var s = FollowerSnapshot.empty
        s.link = .following(wearer: "Ana", canWrite: false)
        s.readings = [Reading(t: read, mgdl: mgdl, sensorRate: 0)]
        s.sensor = WearerSensor(start: end - 10 * 86_400, end: end, warmupEnd: end - 10 * 86_400 + 3600)
        s.wearerStatus = WearerStatus(src: "dexcomApp", st: st, at: Int(clock.now.timeIntervalSince1970) - 5)
        return s
    }

    private var rings: Int { notifier.endedCalls.filter { $0 == true }.count }

    /// Minute after minute to `last`, a status every 5; the minute at which it rang (nil = it didn't), and when the card said it.
    private func walk(
        _ m: AppModel, _ read: Date, from first: Int, to last: Int, _ st: String = "dexcomSame", mgdl: Int = 112
    ) -> (rang: Int?, said: Int?) {
        var rang: Int?
        var said: Int?
        for minute in first...last {
            clock.advance(by: 60)
            let before = rings
            if minute % 5 == 1 { m.apply(snapshot(read, st, mgdl: mgdl)) }
            m.systemTimeChanged()
            if rings > before, rang == nil { rang = minute }
            if m.look.state == .ended, said == nil { said = minute }
        }
        return (rang, said)
    }

    /// Quit at 30 and opened again: the readings get their 15 min from there, as after any start, whatever the phone says of the number.
    @Test(arguments: [40, 45], ["dexcomSame", "late"])
    func aRelaunchGivesTheReadingsTheirTime(at opened: Int, _ st: String) {
        let read = clock.now
        let before = opens()
        before.apply(snapshot(read, "live"))
        #expect(walk(before, read, from: 1, to: 30).rang == nil)
        clock.advance(by: TimeInterval(opened - 30) * 60)
        let after = opens()
        after.apply(snapshot(read, st))
        let (rang, said) = walk(after, read, from: opened + 1, to: 90, st)
        #expect(rang == opened + 16 && said == opened + 16, "\(String(describing: rang)) \(String(describing: said))")
    }

    /// No number at 20 and told, quit at 22 and opened at 24 with 112 up again: that counts no more for this reading, so the screens say
    /// it once the readings had their 15 min, not 46 min after the last one, and nothing rings again.
    @Test func aRelaunchKeepsThatItWasTold() {
        let read = clock.now
        let before = opens()
        before.apply(snapshot(read, "live"))
        #expect(walk(before, read, from: 1, to: 19).rang == nil)
        clock.advance(by: 60)
        before.apply(snapshot(read, "noNewReadings"))
        #expect(rings == 1)
        clock.advance(by: 120)
        before.systemTimeChanged()
        clock.advance(by: 120)
        let after = opens()
        after.apply(snapshot(read, "dexcomSame"))
        let (rang, said) = walk(after, read, from: 25, to: 90)
        #expect(rang == nil && said == 40, "\(String(describing: rang)) \(String(describing: said))")
    }

    /// The Mac sleeps from `from` to `to`. On waking a relay drops, and what was known comes once more: also before macOS says that
    /// the Mac woke (`noticed` false: macOS wakes for some seconds by itself).
    private func sleeps(_ m: AppModel, from: Int, to: Int, _ known: FollowerSnapshot, noticed: Bool) {
        clock.sleep(for: TimeInterval(to - from) * 60)
        m.apply(known)
        #expect(rings == 0)
        if noticed { m.didWake() }
        #expect(rings == 0)
    }

    /// Asleep from 17 to 40 while the number repeats: nothing until the readings had their 15 min from the waking.
    @Test(arguments: [false, true]) func aMacThatWakesPastTheLimitWaitsForTheReadings(noticed: Bool) {
        let read = clock.now
        let m = opens()
        m.apply(snapshot(read, "live"))
        #expect(walk(m, read, from: 1, to: 15).rang == nil)
        clock.advance(by: 60)
        let known = snapshot(read, "dexcomSame")
        m.apply(known)
        clock.advance(by: 60)
        m.systemTimeChanged()
        sleeps(m, from: 17, to: 40, known, noticed: noticed)
        #expect(walk(m, read, from: 41, to: 90).rang == 56)
    }

    /// Asleep from 3 to 20, before the last number had repeated (the one before it had): the waking notes no end that nobody was told, so
    /// the phone's word counts, and it rings 46 min after the last reading.
    @Test(arguments: [false, true]) func aMacThatWakesBeforeTheFirstWordKeepsTheLimit(noticed: Bool) {
        let earlier = clock.now
        let read = earlier.addingTimeInterval(20 * 60)
        let m = opens()
        m.apply(snapshot(earlier, "live", last: read))
        for minute in 1...20 {
            clock.advance(by: 60)
            if minute == 6 || minute == 11 { m.apply(snapshot(earlier, "dexcomSame", last: read)) }
            m.systemTimeChanged()
        }
        let known = snapshot(read, "live")
        m.apply(known)
        for _ in 1...3 {
            clock.advance(by: 60)
            m.systemTimeChanged()
        }
        sleeps(m, from: 3, to: 20, known, noticed: noticed)
        #expect(walk(m, read, from: 21, to: 90).rang == 46)
    }

    /// The widget's timeline is drawn ahead: with each word it is made again, also under a low, which has no *Same number since*.
    @Test func theWidgetHearsEachWordOfALow() throws {
        let file = FileManager.default.temporaryDirectory.appending(
            path: "sukrara-low-\(UUID().uuidString)/glucose.json")
        let read = clock.now
        let m = opens(widget: WidgetFeed(file: file, clock: clock, reload: { _ in }))
        m.apply(snapshot(read, "live", mgdl: 39))
        for minute in stride(from: 6, through: 41, by: 5) {
            clock.advance(by: minute == 6 ? 360 : 300)
            let before = m.widget?.reloadCount
            m.apply(snapshot(read, "dexcomOld", mgdl: 39))
            #expect(m.widget?.reloadCount != before, "\(minute)")
            let drawn = try #require(WidgetSnapshot.decode(try Data(contentsOf: file)))
            #expect((drawn.data.sensor?.shownUntil ?? 0) > clock.now.timeIntervalSince1970, "\(minute)")
        }
    }
}
