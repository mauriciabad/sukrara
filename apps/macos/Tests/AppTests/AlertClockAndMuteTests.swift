// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing
import UserNotifications

@testable import SukraraApp

/// #385, what no timeline can say: an alert names the glucose it rings for whatever a clock did, this Mac's or the wearer's,
/// and what is said of a Mute of the wearer's alerts is what holds them back, also over a relaunch and a *Settings from*
/// change.
@Suite struct AlertClockAndMuteTests {
    let clock = FakeClock(steady: true)
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()
    let wake = RecordingWake()

    func controller(mirroring: Bool = true, _ settings: AlertSettings = AlertSettings()) -> AlertController {
        let c = AlertController(settings: settings, clock: clock, store: store, notifier: notifier, wake: wake)
        c.setMirroring(mirroring)
        return c
    }

    /// The wearer's phone's clock is `behind` this Mac's by so much.
    func alert(_ id: String, _ sgv: Int, state: String = "fire", behind: TimeInterval = 0) throws -> AlertPayload {
        let at = Int(clock.now.timeIntervalSince1970 - behind)
        return try AlertPayload.decode(
            #"{"v":5,"type":"alert","k":"low","state":"\#(state)","id":"\#(id)","at":\#(at),"t":\#(at),"sgv":\#(sgv),"th":70,"n":1}"#
        )
    }

    func reading(_ mgdl: Int, behind: TimeInterval = 0) -> Reading {
        Reading(t: clock.now.addingTimeInterval(-behind), mgdl: mgdl)
    }

    /// The end the panel says for this Mac's Mute of the lows.
    func said(_ c: AlertController) -> Date? {
        guard case .sideMuted(let until)? = c.ui.quiets.first(where: { $0.side == .low })?.quiet else { return nil }
        return until
    }

    /// How often an alert about the glucose rang (this Mac's own *No data* comes too when a test gives no readings for long).
    var rings: Int {
        notifier.posts.filter { if case .post(let kind, _, true, _) = $0 { kind != .noData } else { false } }.count
    }

    // MARK: the glucose an alert names

    /// The wearer's clock is put back 5 minutes: their low is dated before the last reading this Mac has.
    @Test func theWearersAlertNamesItsOwnGlucoseAfterTheirClockWentBack() throws {
        let c = controller()
        c.reading(reading(110))
        let last = reading(110)
        clock.advance(by: 60)
        c.wearerAlert(try alert("a", 62, behind: 300))
        #expect(notifier.values == [62])
        // the follow hands on its newest by time, the one from before, with every change
        clock.advance(by: 30)
        c.reading(last)
        c.tick()
        #expect(notifier.values.allSatisfy { $0 == 62 })
        clock.advance(by: 300)
        c.reading(reading(58))
        #expect(notifier.values.last == 58)
    }

    /// The Mac's clock is put back while a low is up, the wearer's or its own: it goes on naming the newest glucose.
    @Test(arguments: [true, false])
    func anAlertUpFollowsTheReadingsAfterThisMacsClockWentBack(mirroring: Bool) throws {
        let c = controller(mirroring: mirroring)
        c.reading(reading(65))
        if mirroring { c.wearerAlert(try alert("a", 65)) }
        #expect(notifier.values == [65])
        clock.advance(by: 60)
        clock.set(forward: -240)
        c.tick()
        // the wearer's readings keep the time their phone gave them, this Mac's own have its clock's
        c.reading(reading(61, behind: mirroring ? -240 : 0))
        #expect(notifier.values == [65, 61])
    }

    /// Sukrara opens again with the wearer's low still up: shown again without sound, with the last glucose, and it turns old when
    /// nothing comes. One from longer ago goes.
    @Test func theWearersAlertGoesOnOverARelaunch() throws {
        let c = controller()
        c.reading(reading(62))
        c.wearerAlert(try alert("a", 62))
        clock.advance(by: 60)
        c.reading(reading(59))
        c.stop()
        clock.advance(by: 30)
        notifier.calls = []
        notifier.values = []
        let again = controller()
        #expect(notifier.values == [59] && rings == 0)
        #expect(try #require(wake.at) <= clock.now.addingTimeInterval(90))
        clock.advance(by: 90)
        again.tick()
        #expect(notifier.values == [59, 59])
        again.reading(reading(57))
        #expect(notifier.values.last == 57 && rings == 0)
        again.stop()
        clock.advance(by: 3600)
        notifier.calls = []
        _ = controller()
        #expect(notifier.posts.isEmpty && notifier.calls.contains(.clear(.level)))
    }

    /// The wearer's low was up when *Settings from* went back to this Mac's own: neither the end of a *Mute all* nor a relaunch
    /// brings it back, and this Mac's own low stays on screen.
    @Test func aRelaunchLeavesThisMacsOwnAlertUp() throws {
        let c = controller()
        c.wearerAlert(try alert("a", 62))
        c.setMirroring(false)
        c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
        clock.advance(by: 601)
        c.tick()
        #expect(store.state?.mirror.isShowing(.level) == false)
        c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
        c.perform(.unmuteAll)
        #expect(store.state?.mirror.isShowing(.level) == false)
        c.reading(reading(60))
        #expect(rings == 2)
        c.stop()
        // as an older version could keep it: said to be up, and nobody knows what it was
        let unknown = AlertFiring(
            id: "b", kind: .low, at: clock.now, reading: nil, threshold: 70, n: 1, treated: 0)
        _ = store.state?.mirror.show(unknown, at: clock.now)
        #expect(store.state?.mirror.isShowing(.level) == true)
        clock.advance(by: 30)
        notifier.calls = []
        let again = controller(mirroring: false)
        #expect(notifier.posts.count == 1 && !notifier.calls.contains(.clear(.level)))
        clock.advance(by: 30)
        again.reading(reading(59))
        #expect(notifier.values.last == 59 && rings == 0)
    }

    /// A *Mute all* that ends when Sukrara has just opened and the follow isn't back yet: the wearer's low rings once it is.
    @Test func aMuteAllThatEndsBeforeTheFollowIsBackLetsTheWearersAlertRing() throws {
        let c = controller()
        c.wearerAlert(try alert("a", 62))
        c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
        c.stop()
        clock.advance(by: 590)
        let again = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
        notifier.calls = []
        clock.advance(by: 20)
        again.tick()
        #expect(rings == 0)
        again.setMirroring(true)
        #expect(rings == 1)
    }

    /// The night of #395: their low ends while the Mac sleeps, and *Mute all* too. Nothing rings as it wakes, nor with a glucose in
    /// range; one that is still low rings with that glucose, as what it is now.
    @Test(arguments: [118, 62, 50])
    func aMuteAllThatEndedAsleepRingsOnlyALowThatLasts(now mgdl: Int) throws {
        let c = controller()
        c.reading(reading(65))
        c.wearerAlert(try alert("a", 65))
        c.perform(.muteAll(until: clock.now.addingTimeInterval(8 * 3600)))
        clock.advance(by: 8 * 3600 + 600)
        c.tick()
        #expect(rings == 1, "only the one from before")
        notifier.values = []
        c.reading(reading(mgdl))
        #expect(rings == (mgdl < 70 ? 2 : 1))
        #expect(notifier.values == (mgdl < 70 ? [Double(mgdl)] : []))
        let veryLow = notifier.posts.contains { if case .post(.veryLow, "a", true, _) = $0 { true } else { false } }
        #expect(veryLow == (mgdl == 50))
        c.stop()
        notifier.calls = []
        _ = controller()
        let up = notifier.posts.contains { if case .post(_, "a", _, _) = $0 { true } else { false } }
        #expect(up == (mgdl < 70))
    }

    /// Alerts turned off here: the wearer's alert goes too. Left up it was given every new value, and no end.
    @Test func turningAlertsOffTakesTheWearersAlertAway() throws {
        let c = controller()
        c.wearerAlert(try alert("a", 62))
        var off = AlertSettings()
        off.on = false
        c.settings(off)
        #expect(notifier.calls.last == .clear(.level))
        notifier.calls = []
        clock.advance(by: 60)
        c.reading(reading(110))
        #expect(notifier.posts.isEmpty)
    }

    // MARK: this Mac's Mute of the wearer's alerts

    /// By this Mac's clock, set back or a few minutes ahead of the wearer's.
    @Test func aMuteHoldsAsLongAsItSays() throws {
        let c = controller()
        c.reading(reading(65))
        c.wearerAlert(try alert("a", 65))
        c.perform(.mute(.low, minutes: 30))
        clock.advance(by: 60)
        clock.set(forward: -3600)
        c.tick()
        #expect(said(c) == clock.now.addingTimeInterval(29 * 60))
        c.wearerAlert(try alert("b", 63, behind: -3600))
        #expect(rings == 1)
        clock.advance(by: 29 * 60)
        c.tick()
        #expect(said(c) == nil)
        c.wearerAlert(try alert("c", 62, behind: -3600))
        #expect(rings == 2)
        // the wearer's clock 5 minutes behind: the Mute that is over holds nothing more
        c.perform(.mute(.low, minutes: 5))
        clock.advance(by: 301)
        c.wearerAlert(try alert("d", 61, behind: 300))
        #expect(rings == 3)
        c.tick()
        #expect(said(c) == nil)
    }

    /// The muted note goes with the Mute (macOS leaves it there), and says the new end when the clock was set back.
    @Test func theMutedNoteGoesWithTheMute() throws {
        for mirroring in [true, false] {
            store.state = nil
            let c = controller(mirroring: mirroring)
            notifier.calls = []
            c.perform(.mute(.low, minutes: 30))
            #expect(notifier.calls.last == .muted(.low))
            clock.advance(by: 60)
            clock.set(forward: -3600)
            c.tick()
            #expect(notifier.calls == [.muted(.low), .muted(.low)])
            #expect(wake.at == clock.now.addingTimeInterval(29 * 60))
            clock.advance(by: 29 * 60)
            c.tick()
            #expect(notifier.calls.last == .unmuted(.low))
        }
    }

    /// It says an hour, which is another one after a journey.
    @Test func theMutedNoteSaysTheHourOfWhereThisMacIs() {
        let place = Place()
        let c = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake,
            zone: { place.zone })
        c.perform(.mute(.low, minutes: 60))
        notifier.calls = []
        // another zone with the same hour
        place.zone = TimeZone(secondsFromGMT: 0)!
        c.tick()
        #expect(notifier.calls.isEmpty)
        place.zone = TimeZone(secondsFromGMT: 7200)!
        c.tick()
        c.tick()
        #expect(notifier.calls == [.muted(.low)])
    }

    /// One that an earlier run left in Notification Center goes when Sukrara opens, unless its Mute still holds.
    @Test func aMutedNoteWithoutItsMuteGoesAtTheLaunch() {
        let c = controller()
        c.perform(.mute(.low, minutes: 30))
        c.stop()
        notifier.calls = []
        _ = controller()
        #expect(notifier.calls.contains(.unmuted(.high)) && !notifier.calls.contains(.unmuted(.low)))
    }

    /// *Mute* on the wearer's low in Notification Center opens Sukrara: the low, shown again before the follow is back, goes, and is
    /// still the wearer's newest after.
    @Test func aMuteThatOpensSukraraTakesTheWearersAlertAway() throws {
        let c = controller()
        c.reading(reading(62))
        c.wearerAlert(try alert("a", 62))
        c.stop()
        clock.advance(by: 30)
        let again = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
        notifier.calls = []
        again.perform(.mute(.low, minutes: 30))
        #expect(notifier.calls.contains(.clear(.level)))
        again.setMirroring(true)
        #expect(said(again) == clock.now.addingTimeInterval(1800) && notifier.posts.isEmpty)
        again.perform(.unmute(.low))
        #expect(rings == 1)
    }

    /// Set back an hour while Sukrara was closed: a Mute of the wearer's alerts has at most its length left, and the panel
    /// says what holds.
    @Test func aMuteKeepsItsLengthOverARelaunchAndTheClockSetBack() throws {
        let c = controller()
        c.perform(.mute(.low, minutes: 30))
        c.stop()
        clock.advance(by: 60)
        clock.set(forward: -3600)
        let again = controller()
        #expect(said(again) == clock.now.addingTimeInterval(30 * 60))
        again.wearerAlert(try alert("a", 62, behind: -3600))
        #expect(rings == 0)
        clock.advance(by: 30 * 60)
        again.tick()
        #expect(said(again) == nil)
        again.wearerAlert(try alert("b", 62, behind: -3600))
        #expect(rings == 1)
    }

    /// Before the app says that this Mac mirrors, and over a *Settings from* change, the Mute is said, holds and can be ended.
    @Test func aMuteGoesOnWithWhoShowsTheAlerts() throws {
        let c = controller()
        c.perform(.mute(.low, minutes: 60))
        c.perform(.remindLess(.high))
        let end = clock.now.addingTimeInterval(3600)
        c.setMirroring(false)
        #expect(said(c) == end && c.ui.quiets.contains { $0.side == .high && $0.relaxMin > 0 })
        c.reading(reading(62))
        #expect(rings == 0)
        c.setMirroring(true)
        #expect(said(c) == end && c.ui.quiets.count == 2)
        c.stop()
        let again = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
        #expect(said(again) == end)
        again.perform(.unmute(.low))
        again.setMirroring(true)
        #expect(said(again) == nil)
        again.wearerAlert(try alert("a", 62))
        #expect(rings == 1)
    }

    // MARK: the night

    /// *Remind Less* is offered where it slows the alert: at night by the night's repeat, on her own Mac and mirroring.
    @Test func anAlertOffersRemindLessByTheRepeatOfItsHour() throws {
        for mirroring in [false, true] {
            notifier.calls = []
            store.state = nil
            // 21:00 in UTC
            let clock = FakeClock(Date(timeIntervalSince1970: 1_800_046_800), steady: true)
            var s = AlertSettings()
            s.night.on = true
            s.night[.high].repeatMin = 60
            let c = AlertController(
                settings: s, clock: clock, store: store, notifier: notifier, wake: wake,
                zone: { TimeZone(secondsFromGMT: 0)! })
            c.setMirroring(mirroring)
            for category in [AlertNotificationIDs.alertCategory, AlertNotificationIDs.alertMuteOnlyCategory] {
                if mirroring {
                    let at = Int(clock.now.timeIntervalSince1970)
                    let json = #"{"v":5,"type":"alert","k":"high","state":"fire","id":"\#(at)","at":\#(at),"sgv":200}"#
                    c.wearerAlert(try AlertPayload.decode(json))
                } else {
                    c.reading(Reading(t: clock.now, mgdl: 200))
                }
                guard case .post(.high, _, true, let given)? = notifier.posts.last else {
                    Issue.record("no high: \(notifier.calls)")
                    return
                }
                #expect(given == category, "mirroring \(mirroring)")
                clock.advance(by: 2 * 3600)
            }
        }
    }

    // MARK: a journey

    final class Place { var zone = TimeZone(identifier: "UTC")! }

    /// Through the app model, as the system's notice comes: the night's rules, when they switch next and what the panel says follow
    /// the zone, east into the night, back out of it, and over its start and its end.
    @Test func theNightIsWhereThisMacIs() {
        let place = Place()
        // 21:00 in UTC
        let clock = FakeClock(Date(timeIntervalSince1970: 1_800_046_800), steady: true)
        var s = AlertSettings()
        s.night.on = true
        s.night[.high].threshold = 250
        s[.noData].on = false
        s.night[.noData].on = false
        let alerts = AlertController(
            settings: s, clock: clock, store: store, notifier: notifier, wake: wake, zone: { place.zone })
        let plan = LaunchPlan(mode: .test, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        func reads() { alerts.reading(Reading(t: clock.now, mgdl: 200)) }
        reads()
        #expect(rings == 1 && alerts.ui.nightUntil == nil)
        // Athens: 23:00
        place.zone = TimeZone(secondsFromGMT: 7200)!
        model.clockStyleChanged()
        #expect(notifier.calls.last == .clear(.level))
        #expect(alerts.ui.nightUntil == clock.now.addingTimeInterval(8 * 3600))
        // home again
        clock.advance(by: 1800)
        place.zone = TimeZone(secondsFromGMT: 0)!
        model.clockStyleChanged()
        reads()
        #expect(rings == 2 && alerts.ui.nightUntil == nil)
        // the Azores: 20:30, its night starts an hour later than here
        place.zone = TimeZone(secondsFromGMT: -3600)!
        model.clockStyleChanged()
        clock.advance(by: 1800)
        reads()
        #expect(alerts.ui.nightUntil == nil)
        clock.advance(by: 3600)
        reads()
        #expect(alerts.ui.nightUntil == clock.now.addingTimeInterval(9 * 3600))
    }

    /// The heads-up before LibreView's maintenance waits for a moment, not for a clock's hour.
    @Test func theMaintenanceHeadsUpComesAtItsMomentAnywhere() throws {
        let center = FakeCenter()
        let n = Notifier(center: center, sounds: nil, text: AlertText(language: .en), clock: clock) { _ in
            AlertSettings()
        }
        let start = Date(timeIntervalSince1970: (Date().timeIntervalSince1970 / 60).rounded() * 60 + 3 * 86400)
        n.scheduleMaintenance(
            MaintenanceWindow(start: start, end: start.addingTimeInterval(3600), live: true), now: Date())
        let trigger = try #require(center.added.last?.trigger as? UNCalendarNotificationTrigger)
        #expect(trigger.dateComponents.timeZone?.secondsFromGMT() == 0)
        #expect(trigger.nextTriggerDate() == start.addingTimeInterval(-LibreViewStatus.notifyBefore))
    }

    /// #382: her own Mac, the clock set back two hours while Sukrara was closed: the checklist doesn't go by the glucose from
    /// before.
    @Test func theChecklistsReadingsMoveWithTheClockOverARelaunch() {
        let c = controller(mirroring: false)
        c.setPumpSet(PumpSetNow(start: clock.now.addingTimeInterval(-3 * 86400)))
        let bolus = AlertTreatment(kind: .rapidInsulin, at: clock.now)
        c.treatments([bolus])
        for _ in 0..<6 {
            clock.advance(by: 300)
            c.reading(reading(280))
        }
        c.stop()
        clock.set(forward: -7200)
        let again = controller(mirroring: false)
        again.setPumpSet(PumpSetNow(start: clock.now.addingTimeInterval(-3 * 86400)))
        again.treatments([bolus])
        for m in stride(from: 35, through: 120, by: 5) {
            clock.advance(by: 300)
            again.reading(reading(m < 75 ? 280 : 150))
        }
        #expect(notifier.highCalls.isEmpty)
    }
}
