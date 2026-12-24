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

/// A Mac that follows a wearer whose phone reads the Dexcom app's notification (contracts/alerts/SPEC.md §1): from a
/// follower snapshot to the notification, the card, the menu bar and the panel, with the wearer's alerts and with its own.
@Suite struct DexcomSameNumberTests {
    let clock = FakeClock()
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()

    func controller() -> AlertController {
        AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: RecordingWake())
    }

    func model(_ alerts: AlertController) -> AppModel {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        model.sourceKind = .sukrara
        return model
    }

    /// `minutes` ago a 112, the wearer's phone saying `st` `said` seconds ago.
    func snapshot(_ minutes: Double, _ st: String?, said: Int = 0) -> FollowerSnapshot {
        var s = FollowerSnapshot.empty
        s.link = .following(wearer: "Ana", canWrite: false)
        s.readings = [Reading(t: clock.now.addingTimeInterval(-minutes * 60), mgdl: 112, sensorRate: 0)]
        s.wearerStatus = st.map {
            WearerStatus(src: "dexcomApp", st: $0, at: Int(clock.now.timeIntervalSince1970) - said)
        }
        return s
    }

    /// The no-data posts so far, `true` with sound.
    var noData: [Bool] {
        notifier.calls.compactMap { if case .post(.noData, _, let sound, _) = $0 { sound } else { nil } }
    }

    func held(_ mgdl: Int, _ kind: String = "very_low", id: String = "h1", state: String = "fire") throws
        -> AlertPayload
    {
        let at = Int(clock.now.timeIntervalSince1970)
        return try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"\#(id)","k":"\#(kind)","state":"\#(state)","at":\#(at),"t":\#(at),"sgv":\#(mgdl),"th":55,"n":1,"held":true}"#
        )
    }

    /// Heartbeats every 5 min: a silent notice at 21, the alarm at 46; the card says *Same number since* meanwhile.
    @Test func theNoticeThenTheAlarm() throws {
        let alerts = controller()
        let m = model(alerts)
        let first = snapshot(6, "dexcomSame")
        m.apply(first)
        var s = first
        for minute in 7...47 {
            clock.advance(by: 60)
            if minute % 5 == 1 {
                s.wearerStatus?.at = Int(clock.now.timeIntervalSince1970)
                m.apply(s)
            }
            m.systemTimeChanged()
            switch minute {
            case ..<21: #expect(noData.isEmpty, "\(minute)")
            case 21..<46: #expect(noData == [false], "\(minute)")
            default: #expect(noData == [false, true], "\(minute)")
            }
        }
        #expect(m.cardData.sameNumber && m.menubarTitle.tooltip.hasPrefix("Sukrara · same number since "))
        #expect(m.menubarTitle.accessibilityLabel.contains("the same number since"))
        guard case .wearer(let quiet)? = m.noDataReason else {
            Issue.record("no reason: \(String(describing: m.noDataReason))")
            return
        }
        #expect(StatusWords(.en).reason(quiet, time: { _ in "" }, until: { _ in "" }).body.contains("the same number"))
        // the phone dies: 12 min after what it said last the card, the reason and the alert blame the phone
        clock.advance(by: 721)
        m.systemTimeChanged()
        #expect(!m.cardData.sameNumber && m.alertWhy == .wearer(from: "phone"))
        #expect(m.menubarTitle.tooltip.hasPrefix("Sukrara · no reading since "))
    }

    /// Settings › Source: a number that repeats is no fault, so nothing is drawn broken until the phone goes quiet.
    @Test func theSourceIsNotBroken() {
        let m = model(controller())
        for st in ["dexcomSame", "dexcomOld", "dexcomUnsure"] {
            m.apply(snapshot(25, st))
            #expect(m.sourceNow.glucose == .works && !m.sourceNow.otherStopped, "\(st)")
        }
        m.apply(snapshot(25, "dexcomQuiet"))
        #expect(m.sourceNow.glucose == .broken && m.sourceNow.otherStopped)
    }

    /// The switch off: no data rings at its own time (and the minute more).
    @Test func theSwitchOff() {
        let alerts = controller()
        var off = AlertSettings()
        off.waitForSameNumber = false
        alerts.settings(off)
        let m = model(alerts)
        m.apply(snapshot(10, "dexcomSame"))
        clock.advance(by: 11 * 60)
        alerts.tick()
        #expect(noData == [true])
    }

    /// A relaunch while it waits: the notice is shown again without sound and nothing rings, before and after the phone's
    /// status is read again.
    @Test func aRelaunchGoesOnWaiting() {
        let before = model(controller())
        let s = snapshot(19, "dexcomSame")
        before.apply(s)
        clock.advance(by: 150)
        before.systemTimeChanged()
        #expect(noData == [false])
        let after = model(controller())
        #expect(noData == [false, false])
        var unread = s
        unread.wearerStatus = nil
        after.apply(unread)
        after.apply(s)
        after.systemTimeChanged()
        #expect(!noData.contains(true))
    }

    /// Back from another source (or a new follow) while the number has repeated for 25 min: the rules start with a reading
    /// that old and hear with it that it repeats, so what comes is the notice, not the alarm.
    @Test func rulesThatStartHearItWithTheReading() {
        let m = model(controller())
        m.apply(snapshot(24, "dexcomSame"))
        #expect(noData == [false])
        m.sourceKind = .lanJuggluco
        notifier.calls = []
        clock.advance(by: 60)
        m.sourceKind = .sukrara
        m.apply(snapshot(25, "dexcomSame"))
        #expect(noData == [false])
        // any other status: a first reading that old rings at once, as from every source
        notifier.calls = []
        let late = model(
            AlertController(
                settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier,
                wake: RecordingWake()))
        late.apply(snapshot(25, "late"))
        #expect(noData == [true])
    }

    /// A dismissed notice doesn't hide the next one: that one is about another reading.
    @Test func aDismissedNoticeDoesNotHideTheNext() {
        let c = controller()
        let first = clock.now
        c.reading(Reading(t: first, mgdl: 112, sensorRate: 0))
        clock.advance(by: 21 * 60)
        c.sameNumber(until: clock.now.addingTimeInterval(720))
        #expect(noData == [false])
        c.dismissed(.noData)
        c.reading(Reading(t: clock.now, mgdl: 110, sensorRate: 0))
        c.sameNumber(until: nil)
        clock.advance(by: 21 * 60)
        c.sameNumber(until: clock.now.addingTimeInterval(720))
        #expect(noData == [false, false])
    }

    /// With the wearer's alerts a held low is one of them; the last reading isn't what it says, nor what ends its Mute.
    @Test func theWearersHeldLowMirrored() throws {
        let c = controller()
        c.setMirroring(true)
        let last = Reading(t: clock.now.addingTimeInterval(-60), mgdl: 84, sensorRate: 0)
        c.reading(last)
        c.wearerAlert(try held(52))
        #expect(notifier.posts.count == 1 && notifier.values == [52])
        #expect(c.heldLow?.reading?.mgdl == 52)
        // the same 84 in the next snapshot: nothing new to show
        clock.advance(by: 60)
        c.reading(last)
        #expect(notifier.values == [52])
        c.perform(.mute(.low, minutes: 60))
        for _ in 0..<12 {
            clock.advance(by: 60)
            c.reading(last)
        }
        #expect(c.mirroredSideMutes(at: clock.now)[.low] != nil)
        // the wearer's phone takes it away
        c.wearerAlert(try held(52, state: "clear"))
        #expect(c.heldLow == nil)
    }

    /// With its own rules the Mac takes only a number of unknown age from the wearer's alerts, and judges it itself.
    @Test func theWearersHeldLowWithOwnRules() throws {
        let c = controller()
        c.reading(Reading(t: clock.now.addingTimeInterval(-240), mgdl: 84, sensorRate: 0))
        notifier.calls = []
        let plain = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"p1","k":"low","state":"fire","at":\#(Int(clock.now.timeIntervalSince1970)),"sgv":60}"#
        )
        c.wearerAlert(plain)
        #expect(notifier.posts.isEmpty)
        // a low there, no low by this Mac's levels
        c.wearerAlert(try held(75, "low", id: "h0"))
        #expect(notifier.posts.isEmpty && c.heldLow == nil)
        // one the wearer's rules made no alert of (state `held`) is judged all the same
        c.wearerAlert(try held(52, "low", state: "held"))
        #expect(notifier.posts.count == 1 && c.heldLow?.kind == .veryLow)
        #expect(AlertText(language: .en).body(try #require(c.heldLow), now: clock.now).contains("check with a meter"))
        // a new reading: its value on the alert, then gone
        clock.advance(by: 60)
        c.reading(Reading(t: clock.now, mgdl: 88, sensorRate: 0))
        #expect(c.heldLow == nil)
        #expect(notifier.calls.last == .clear(.level))
    }

    /// The review: LOW for 40 min. This Mac's own rules go on by the phone's status, the panel says since when, and it ends
    /// 12 min after the phone's last word.
    @Test func aLowThatLastsWithOwnRules() throws {
        let alerts = controller()
        let m = model(alerts)
        var own = AlertSettings()
        own.source = .own
        alerts.settings(own)
        var s = snapshot(0, "live")
        s.readings = [Reading(t: clock.now, mgdl: 39, sensorRate: 0)]
        let since = clock.now
        m.apply(s)
        for minute in 1...40 {
            clock.advance(by: 60)
            if minute % 5 == 1, minute > 5 {
                s.wearerStatus = WearerStatus(
                    src: "dexcomApp", st: "dexcomOld", at: Int(clock.now.timeIntervalSince1970))
                m.apply(s)
            }
            m.systemTimeChanged()
        }
        let rings = notifier.calls.filter { if case .post(.veryLow, _, true, _) = $0 { true } else { false } }
        #expect(rings.count == 9)
        #expect(alerts.heldLow?.doubt == .stillShown && alerts.heldLow?.reading?.at == since)
        let body = AlertText(language: .en).body(try #require(alerts.heldLow), now: clock.now)
        #expect(body.hasPrefix("LO · below 40 mg/dL · check with a meter · their Dexcom app, since "))
        #expect(!m.cardData.sameNumber && m.cardAlerts.status == .none)
        #expect(noData == [true])
        // its last word was at minute 36
        clock.advance(by: 8 * 60)
        m.systemTimeChanged()
        #expect(alerts.heldLow == nil)
        #expect(notifier.calls.contains(.clear(.level)))
    }

    /// Mirrored: the wearer's phone says that it is an old number; one its rules made no alert of is nothing here.
    @Test func theWearersLastingLowMirrored() throws {
        let c = controller()
        c.setMirroring(true)
        let at = Int(clock.now.timeIntervalSince1970)
        c.reading(Reading(t: clock.now.addingTimeInterval(-1200), mgdl: 39, sensorRate: 0))
        // 20 min without a reading: this Mac's own no data rings beside the low (SPEC §1)
        #expect(noData == [true])
        notifier.calls = []
        let old =
            #"{"v":5,"type":"alert","id":"o1","k":"very_low","state":"fire","at":\#(at),"t":\#(at - 1200),"sgv":39,"th":55,"n":5,"still":true}"#
        c.wearerAlert(try AlertPayload.decode(old))
        #expect(notifier.posts.count == 1 && c.heldLow?.doubt == .stillShown)
        c.wearerAlert(try held(45, "low", id: "a1", state: "held"))
        #expect(notifier.posts.count == 1 && c.heldLow?.reading?.mgdl == 39)
    }

    /// The card shows the last reading, so its pill goes by it: no *Eat carbs* beside an 84.
    @Test func theCardsPillGoesByTheLastReading() throws {
        let alerts = controller()
        let m = model(alerts)
        var own = AlertSettings()
        own.source = .own
        alerts.settings(own)
        var s = snapshot(4, "live")
        s.readings = [Reading(t: clock.now.addingTimeInterval(-240), mgdl: 84, sensorRate: 0)]
        m.apply(s)
        alerts.wearerAlert(try held(52))
        #expect(alerts.heldLow != nil && m.cardAlerts.status == .none)
    }

    /// Every other source: the word the phone says every few minutes never reaches the rules.
    @Test func otherSourcesTellTheRulesNothing() {
        let c = controller()
        c.reading(Reading(t: clock.now, mgdl: 112, sensorRate: 0))
        let saved = store.state
        c.sameNumber(until: nil)
        c.sameNumber(until: nil)
        #expect(store.state == saved)
        #expect(saved?.engine.sameNumber == nil && saved?.engine.held == nil)
    }
}
