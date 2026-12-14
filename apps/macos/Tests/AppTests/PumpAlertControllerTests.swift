// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// The wearer's pump alarms on this Mac (contracts/alerts/SPEC.md §8): only while following, through the controller's
/// notifier, kept across a relaunch; the rules themselves are the scenarios' (`pump-followers.txt`).
@Suite struct PumpAlertControllerTests {
    let clock = FakeClock()
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()

    func controller(_ settings: AlertSettings = AlertSettings()) -> AlertController {
        AlertController(settings: settings, clock: clock, store: store, notifier: notifier, wake: RecordingWake())
    }

    var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    func event(_ open: [PumpAlarm], ageS: Int64 = 0) -> PumpAlarmsNow {
        PumpAlarmsNow(t: now - ageS, staleS: 300, open: open)
    }

    @Test func ringsWhileFollowingAndClearsWhenThePumpClearsIt() {
        let c = controller()
        let occlusion = PumpAlarm(kind: .occlusion, t: now - 60)
        c.pumpAlarms(event([occlusion]))
        #expect(notifier.pumpCalls.isEmpty)  // not following: nothing runs
        c.setPumpFollowing(true)
        c.pumpAlarms(event([occlusion]))
        c.pumpAlarms(event([occlusion]))
        clock.advance(by: 120)
        c.pumpAlarms(event([]))
        #expect(notifier.pumpCalls == [.ring(.blocked, .occlusion), .clear(.blocked)])
    }

    @Test func oldPumpDataNeverRings() {
        let c = controller()
        c.setPumpFollowing(true)
        c.pumpAlarms(event([PumpAlarm(kind: .deliveryStopped, t: now - 900)], ageS: 600))
        #expect(notifier.pumpCalls.isEmpty)
    }

    @Test func aRelaunchShowsItAgainSilentlyUnlessDismissed() {
        let c = controller()
        c.setPumpFollowing(true)
        c.pumpAlarms(event([PumpAlarm(kind: .insulinEmpty, t: now)]))
        _ = controller()
        #expect(notifier.pumpCalls == [.ring(.empty, .insulinEmpty), .show(.empty, .insulinEmpty)])
        c.pumpSeen(.empty)
        notifier.pumpCalls = []
        _ = controller()
        #expect(notifier.pumpCalls.isEmpty)
    }

    @Test func stopFollowingTakesThemAwayAndTheKindsAreThisMacs() {
        var s = AlertSettings()
        s.pump = [.batteryLow]
        let c = controller(s)
        c.setPumpFollowing(true)
        c.pumpAlarms(event([PumpAlarm(kind: .occlusion, t: now), PumpAlarm(kind: .batteryLow, t: now)]))
        #expect(notifier.pumpCalls == [.ring(.batteryLow, .batteryLow)])
        c.setPumpFollowing(false)
        #expect(notifier.pumpCalls.last == .clear(.batteryLow))
    }

    @Test func muteAllHoldsTheRingUntilItEnds() {
        let c = controller()
        c.setPumpFollowing(true)
        c.perform(.muteAll(until: clock.now.addingTimeInterval(120)))
        c.pumpAlarms(event([PumpAlarm(kind: .occlusion, t: now)]))
        #expect(notifier.pumpCalls.isEmpty)
        // the Mac wakes at its end; the pump data is still fresh
        clock.advance(by: 121)
        c.tick()
        #expect(notifier.pumpCalls == [.ring(.blocked, .occlusion)])
        // Unmute all rings what it held at once
        c.perform(.muteAll(until: muteAllForever))
        c.pumpAlarms(event([PumpAlarm(kind: .occlusion, t: now - 121), PumpAlarm(kind: .deliveryStopped, t: now)]))
        c.perform(.unmuteAll)
        #expect(notifier.pumpCalls == [.ring(.blocked, .occlusion), .ring(.stopped, .deliveryStopped)])
    }

    @Test func theFeedReadsTheEventsOpenAlarmsAndTheStatusOne() {
        let info = PumpSourceInfo(
            id: "sukrara", model: nil, algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: false, sendsIob: false, sendsMinus: false, sendsMax: false,
                liveBolus: false), rank: .sukrara, everyS: 300, delayS: 0)
        let st = PumpStatus(t: 1000, alarm: PumpAlarm(kind: .bgRequired, t: 900))
        let u = PumpUpdate(
            status: st,
            alarms: [PumpAlarm(kind: .occlusion, t: 800), PumpAlarm(kind: .batteryLow, t: 100, cleared: 200)])
        let n = PumpAlarmsNow.of(u, info: info)
        #expect(n?.t == 1000 && n?.staleS == 360)
        #expect(Set(n?.open.map(\.kind) ?? []) == [.occlusion, .bgRequired])
        #expect(PumpAlarmsNow.of(PumpUpdate(alarms: []), info: info) == nil)
    }
}
