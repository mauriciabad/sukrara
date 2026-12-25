// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// What the iPhone gives iOS to ring with Sukrara asleep or dead (`RingsAhead`), and how the rules go on once it is back.
@Suite struct RingsAheadTests {
    let clock = FakeClock(steady: true)
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()
    let wake = RecordingWake()

    func controller(_ settings: AlertSettings = AlertSettings(), source: Bool = true) -> AlertController {
        let c = AlertController(settings: settings, clock: clock, store: store, notifier: notifier, wake: wake)
        c.plansAhead = true
        if source { c.sourceStarted("sensor") }
        return c
    }

    func read(_ c: AlertController, _ mgdl: Int, rate: Double? = 0) {
        c.reading(Reading(t: clock.now, mgdl: mgdl, sensorRate: rate))
    }

    /// The plan now: each ring's kind and its minutes from now.
    var plan: [String] {
        (notifier.plans.last ?? []).map { ring in
            let minutes = Int((ring.at.timeIntervalSince(clock.now) / 60).rounded())
            return switch ring.what {
            case .alert(let f, _): "\(f.kind.rawValue) \(minutes)"
            case .sensorEnded: "ended \(minutes)"
            }
        }
    }

    var ids: [String] {
        (notifier.plans.last ?? []).compactMap { if case .alert(let f, _) = $0.what { f.id } else { nil } }
    }

    /// The posts that ring.
    var rung: [String] {
        notifier.calls.compactMap { if case .post(let k, _, true, _) = $0 { k.rawValue } else { nil } }
    }

    @Test func noDataWaitsInIOSForTheWholeNightAndMovesWithEachReading() {
        let c = controller()
        read(c, 110)
        #expect(plan.first == "no_data 20")
        #expect(plan.count == 12)  // every hour from then on, for 12 h
        let first = notifier.plans.last?.first?.at
        clock.advance(by: 300)
        read(c, 112)
        #expect(plan.first == "no_data 20")
        #expect(notifier.plans.last?.first?.at == first?.addingTimeInterval(300))
    }

    @Test func theSameRingPlannedAgainIsTheSameRing() {
        let c = controller()
        read(c, 110)
        let before = ids
        clock.advance(by: 60)
        c.tick()
        #expect(ids == before)
        #expect(Set(ids).count == ids.count)
    }

    /// iOS rang it at its minute; the reading that wakes Sukrara later makes no second ring.
    @Test func whatIOSRangCountsAsRung() {
        let c = controller()
        read(c, 50)
        #expect(rung == ["very_low"])
        #expect(plan.first == "very_low 5")
        let planned = ids.first
        clock.advance(by: 320)
        read(c, 49)
        // posted with the planned ring's own id: the center knows that one sounded
        let posts = notifier.calls.compactMap { if case .post(_, let id, true, _) = $0 { id } else { nil } }
        #expect(posts.count == 2 && posts.last == planned)
        // the next one is 5 min after the one iOS rang, not after the reading
        #expect(notifier.plans.last?.first?.at == clock.now.addingTimeInterval(280))
    }

    @Test func theAlertOverBeforeItsRepeatLeavesNothing() {
        let c = controller()
        read(c, 50)
        clock.advance(by: 240)
        read(c, 100)
        clock.advance(by: 600)
        read(c, 110)
        #expect(!plan.contains { !$0.hasPrefix("no_data") })
    }

    @Test func aMuteTakesItsRingsAwayAndTheyComeBackAtItsEnd() {
        let c = controller()
        read(c, 50)
        c.perform(.mute(.low, minutes: 10))
        #expect(plan.first == "very_low 10")
        c.perform(.muteAll(until: clock.now.addingTimeInterval(3600)))
        #expect(plan.first == "no_data 60")
        c.perform(.muteAll(until: muteAllForever))
        #expect(plan.isEmpty)
        c.perform(.unmuteAll)
        #expect(plan.first != nil)
    }

    @Test func nothingIsLeftWithNoDataOffOrTheSourceStopped() {
        var s = AlertSettings()
        s[.noData].on = false
        let c = controller()
        read(c, 110)
        c.settings(s)
        #expect(plan.isEmpty)
        c.settings(AlertSettings())
        #expect(!plan.isEmpty)
        c.resetMonitoring()
        #expect(plan.isEmpty)
    }

    /// Dead for 21 min: iOS rang. The new run shows it silently, and rings nothing until the hour of its repeat.
    @Test func aRelaunchAfterTheRingGoesOnFromIt() {
        read(controller(), 110)
        clock.advance(by: 21 * 60)
        notifier.calls = []
        notifier.plans = []
        let c = controller(source: false)
        #expect(notifier.plans.isEmpty)  // nobody said yet what is set up: iOS keeps what it has
        #expect(rung.isEmpty && !notifier.posts.isEmpty)
        c.sourceStarted("sensor")
        clock.advance(by: 180)
        c.tick()
        #expect(rung.isEmpty)
        #expect(plan.first == "no_data 56")
    }

    /// Hours later, and with a second relaunch before the app knew its source.
    @Test func aRelaunchHoursLaterDoesNotRingAgainAtOnce() {
        read(controller(), 110)
        clock.advance(by: 3 * 3600)
        notifier.calls = []
        _ = controller(source: false)
        clock.advance(by: 3600)
        let c = controller()
        clock.advance(by: 180)
        c.tick()
        #expect(rung.isEmpty)
        read(c, 120)
        #expect(plan.first == "no_data 20")
    }

    /// Dead as a Mute all ended (#406): iOS rang the low it held back, so the new run only shows it.
    @Test func aMuteAllThatEndedMeanwhileRingsOnce() {
        var s = AlertSettings()
        s[.low].repeatMin = 30
        s[.noData].on = false
        var c = controller(s)
        read(c, 65)
        c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
        #expect(plan.first == "low 10")
        notifier.calls = []
        for _ in 0..<3 {
            clock.advance(by: 240)
            c = controller(s)
            clock.advance(by: 5)
            read(c, 64)
        }
        // 4 min: muted still; 8 min: too; 12 min: iOS has rung it, at 10
        #expect(rung.isEmpty)
        // its repeat counts from there: 38:55 not yet, 40:05 it has come
        clock.advance(by: 1600)
        read(c, 64)
        #expect(rung.isEmpty)
        clock.advance(by: 70)
        read(c, 64)
        #expect(rung == ["low"])
    }

    /// The same, but its glucose was over 15 min old as the Mute all ended, and iOS rang nothing: a low that lasts rings with the
    /// first glucose that says so, once.
    @Test(arguments: [64, 110]) func aMuteAllThatEndedWithAnOldGlucoseWaitsForTheNext(_ next: Int) {
        var s = AlertSettings()
        s[.low].repeatMin = 60
        s[.noData].on = false
        let c = controller(s)
        read(c, 65)
        c.perform(.muteAll(until: clock.now.addingTimeInterval(1200)))
        #expect(plan.isEmpty)
        clock.advance(by: 1500)
        notifier.calls = []
        for _ in 0..<2 {
            let back = controller(s)
            back.tick()
            #expect(rung.isEmpty)
        }
        for _ in 0..<2 { read(controller(s), next) }
        #expect(rung == (next < 70 ? ["low"] : []))
    }

    @Test func aRelaunchBeforeTheRingKeepsItsMinute() {
        read(controller(), 110)
        clock.advance(by: 600)
        _ = controller()
        #expect(plan.first == "no_data 10")
    }

    /// Put forward an hour (a flight, by hand): no time passed, iOS rang nothing, so Sukrara does.
    @Test func aClockPutForwardIsNotTakenForRingsThatWereHeard() {
        let c = controller()
        read(c, 110)
        let planned = ids
        clock.set(forward: 3600)
        c.tick()
        let posts = notifier.calls.compactMap { if case .post(_, let id, true, _) = $0 { id } else { nil } }
        #expect(posts.count == 1 && !planned.contains(posts[0]))
    }

    /// Set back an hour: no data is as far away as before.
    @Test func aClockSetBackMovesThePlanWithIt() {
        let c = controller()
        read(c, 110)
        clock.advance(by: 300)
        clock.set(forward: -3600)
        c.tick()
        #expect(plan.first == "no_data 15")
    }

    @Test func sensorEndedIsPlannedInThePlaceOfNoData() {
        let c = controller()
        let now = Int64(clock.now.timeIntervalSince1970)
        let start = clock.now.addingTimeInterval(-15 * 86400)
        c.sensor(SensorWindow(start: start, end: clock.now.addingTimeInterval(3600), warmupEnd: start))
        c.sensorEnd(SensorEndNow(end: now + 3600, start: now - 15 * 86400, id: "a"))
        clock.advance(by: 3500)
        read(c, 120)
        #expect(plan.contains { $0.hasPrefix("ended") })
        let ended = notifier.plans.last?.first { if case .sensorEnded = $0.what { true } else { false } }
        clock.advance(by: (ended?.at.timeIntervalSince(clock.now) ?? 0) + 30)
        notifier.endedCalls = []
        c.tick()
        #expect(notifier.endedCalls == [true])
        c.tick()
        #expect(notifier.endedCalls == [true])
        #expect(!plan.contains { $0.hasPrefix("ended") })
    }

    @Test func atMostWhatIOSKeepsTheFirstOnesDense() {
        var s = AlertSettings()
        s[.noData].repeatMin = 5
        let c = controller(s)
        read(c, 110)
        let rings = notifier.plans.last ?? []
        #expect(rings.count <= RingsAhead.most && rings.count > RingsAhead.dense)
        #expect(rings[1].at.timeIntervalSince(rings[0].at) == 300)
        #expect((rings.last?.at.timeIntervalSince(clock.now) ?? 0) > 11 * 3600)
    }

    /// A source that must be asked: asleep the iPhone can't, so iOS never gets a no data ring. A low's repeats it does.
    @Test func noDataIsNeverPlannedForASourceThatMustBeAsked() {
        let c = controller()
        read(c, 110)
        #expect(plan.first == "no_data 20")
        c.asksSource = true
        #expect(plan.isEmpty)
        clock.advance(by: 60)
        read(c, 50)
        #expect(plan.first == "very_low 5")
        #expect(!plan.contains { $0.hasPrefix("no_data") })
        c.asksSource = false
        #expect(plan.contains { $0.hasPrefix("no_data") })
    }

    /// Three hours asleep, with a low's repeats rung by iOS meanwhile: the source has two minutes to answer.
    @Test func afterASleepTheSourceIsAskedFirst() {
        let c = controller()
        c.asksSource = true
        read(c, 50)
        clock.sleep(for: 3 * 3600)
        notifier.calls = []
        c.tick()
        #expect(!rung.contains("no_data"))
        clock.advance(by: 60)
        c.tick()
        #expect(!rung.contains("no_data"))
        clock.advance(by: 61)
        c.tick()
        #expect(rung.contains("no_data"))
        // up now, and still never given to iOS ahead: its repeat waits for the next opening
        #expect(!plan.contains { $0.hasPrefix("no_data") })
        clock.sleep(for: 3 * 3600)
        notifier.calls = []
        c.tick()
        #expect(rung.isEmpty)
        read(c, 110)
        clock.advance(by: 180)
        c.tick()
        #expect(rung.isEmpty)
    }

    /// The Mac plans nothing.
    @Test func onlyWhereItIsAskedFor() {
        let c = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
        c.sourceStarted("sensor")
        read(c, 110)
        #expect(notifier.plans.isEmpty && store.state?.ahead == nil)
    }
}
