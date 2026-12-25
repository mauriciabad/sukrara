// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

extension AlertMirror {
    /// The wearer fired `kind` at `at`, with a glucose of then.
    fileprivate mutating func fire(
        _ kind: AlertKind, id: String, at: Date, mgdl: Double = 60, threshold: Double = 70, last: GlucoseSample? = nil,
        on: Bool = true, escalated: Bool = false
    ) -> Bool {
        fire(
            AlertFiring(
                id: id, kind: kind, at: at, reading: GlucoseSample(at: at, mgdl: mgdl), threshold: threshold, n: 1,
                treated: 0),
            at: at, last: last, on: on, escalated: escalated)
    }
    /// What rings now, by its id.
    fileprivate mutating func rings(
        _ last: GlucoseSample? = nil, _ s: AlertSettings = AlertSettings(), at: Date
    ) -> [String] {
        look(last, s, at: at).rings.map { "\($0.id) \($0.kind.rawValue)" }
    }
}

/// The mirroring follower's actions act on one side only (SPEC §2): a high's Mute never hides or quiets a low.
@Suite struct MirrorTests {
    let t0 = Date(timeIntervalSince1970: 1_760_650_020)
    func at(_ m: Int) -> Date { t0.addingTimeInterval(TimeInterval(m * 60)) }

    @Test func muteOfTheOtherSideKeepsTheShownAlert() {
        var m = AlertMirror()
        let shownLow = m.fire(.low, id: "a", at: at(0))
        let hidByHighMute = m.mute(.high, until: at(30))
        #expect(shownLow && !hidByHighMute && m.isShowing(.level))
        let hidByLowMute = m.mute(.low, until: at(30))
        #expect(hidByLowMute && !m.isShowing(.level))
    }

    @Test func unmuteNeverShowsTheOtherSide() {
        var m = AlertMirror()
        _ = m.mute(.high, until: at(60))
        _ = m.mute(.low, until: at(60))
        let shownHigh = m.fire(.high, id: "h", at: at(1), mgdl: 200, threshold: 180)
        m.unmute(.low, at: at(2))  // must not show the still-muted high
        let afterLowUnmute = m.rings(at: at(2))
        #expect(!shownHigh && afterLowUnmute.isEmpty && !m.isShowing(.level))
        m.unmute(.high, at: at(3))
        let afterHighUnmute = m.rings(at: at(3))
        #expect(afterHighUnmute == ["h high"])
    }

    @Test func remindAsUsualShowsOnlyItsSide() {
        var m = AlertMirror()
        m.remindLess(.low, relaxMin: 30)
        let first = m.fire(.low, id: "l1", at: at(0))
        let repeatShown = m.fire(.low, id: "l2", at: at(5))  // relaxed: the repeat is skipped
        m.remindAsUsual(.high)
        let otherSide = m.rings(at: at(6))
        m.remindAsUsual(.low)
        let sameSide = m.rings(at: at(6))
        #expect(first && !repeatShown && otherSide.isEmpty && sameSide == ["l2 low"])
    }

    /// #385: Remind less counts between the moments the wearer's alerts arrive, and the first took 4 s where the next takes 1: the
    /// repeat 30 min later shows, the ones before it don't.
    @Test func remindLessAllowsForTheWayHere() {
        var m = AlertMirror()
        let first = m.fire(.low, id: "l0", at: at(0).addingTimeInterval(4))
        m.remindLess(.low, relaxMin: 30)
        let early = stride(from: 5, through: 25, by: 5).filter {
            m.fire(.low, id: "l\($0)", at: at($0).addingTimeInterval(1))
        }
        let due = m.fire(.low, id: "l30", at: at(30).addingTimeInterval(1))
        #expect(first && early.isEmpty && due)
    }

    /// #385: own rules from now on: the end of a Mute all shows nothing of what the wearer had up, and the Mute all holds.
    @Test func withoutMirroringNothingOfTheWearersShowsAgain() {
        var m = AlertMirror()
        _ = m.fire(.veryLow, id: "v", at: at(0), escalated: true)
        _ = m.muteAll(until: at(10))
        m.forgetWearer()
        let held = m.muteAllEnd(at: at(5))
        let again = m.rings(at: at(10))
        #expect(held == at(10) && again.isEmpty && !m.isShowing(.level) && !m.isEscalated(.level))
    }

    /// #385: a Mute of no data kept here by an older version, the engine's alone since: it isn't said twice.
    @Test func sanitizeDropsNoDatasMute() {
        var m = AlertMirror()
        _ = m.mute(.noData, until: at(30))
        _ = m.mute(.low, until: at(30))
        m.sanitize(at: at(1))
        #expect(m.quiets(AlertSettings(), at: at(1)).map(\.side) == [.low])
    }

    @Test func muteSurvivesARelaunch() throws {
        var m = AlertMirror()
        _ = m.fire(.low, id: "l1", at: at(0))
        _ = m.mute(.low, until: at(30))
        _ = m.muteAll(until: at(45))
        let data = try JSONEncoder().encode(m)
        var back = try JSONDecoder().decode(AlertMirror.self, from: data)
        back.sanitize(at: at(10))
        #expect(back == m)
        #expect(back.muteAllEnd(at: at(10)) == at(45))
        // still muted after the relaunch: the wearer's repeat doesn't show
        let repeatShown = back.fire(.low, id: "l2", at: at(11))
        #expect(!repeatShown)
    }

    // MARK: how long theirs lasts here (SPEC §4, #395)

    /// Her low, held back by a Mute all until minute 60. What the last glucose here lets its end ring.
    @Test func whatTheEndOfAMuteAllRingsIsSaidByTheGlucose() {
        func end(_ last: GlucoseSample?, threshold: Double = 70, _ s: AlertSettings = AlertSettings()) -> [String] {
            var m = AlertMirror()
            _ = m.fire(.low, id: "a", at: at(0), threshold: threshold)
            _ = m.muteAll(until: at(60))
            _ = m.look(nil, s, at: at(0))
            return m.rings(last, s, at: at(60))
        }
        func glucose(_ mgdl: Double, _ minute: Int) -> GlucoseSample { GlucoseSample(at: at(minute), mgdl: mgdl) }
        #expect(end(glucose(118, 59)).isEmpty && end(glucose(70, 59)).isEmpty)
        #expect(end(glucose(69, 59)) == ["a low"] && end(glucose(39, 59)) == ["a very_low"])
        #expect(end(glucose(54, 45)) == ["a very_low"])
        // nobody knows: the last glucose is over 15 minutes old
        #expect(end(glucose(69, 44)).isEmpty && end(nil).isEmpty)
        // her threshold was changed, and this device hasn't heard of it yet
        #expect(end(glucose(75, 59), threshold: 80) == ["a low"])
        var off = AlertSettings()
        off.on = false
        #expect(end(glucose(69, 59), off).isEmpty)
    }

    /// Her clock was set back: a glucose from before is newer by its time than the alert that came after it, and doesn't end it.
    @Test func aGlucoseFromBeforeTheAlertNeverEndsIt() {
        var m = AlertMirror()
        let before = GlucoseSample(at: at(10), mgdl: 110)
        let low = AlertFiring(
            id: "a", kind: .low, at: at(6), reading: GlucoseSample(at: at(6), mgdl: 62), threshold: 70, n: 1, treated: 0
        )
        let rang = m.fire(low, at: at(11), last: before)
        let then = m.look(before, AlertSettings(), at: at(11))
        #expect(rang && then.gone.isEmpty && m.isShowing(.level))
        let next = m.look(GlucoseSample(at: at(12), mgdl: 110), AlertSettings(), at: at(12))
        #expect(next.gone == [.level])
    }

    /// This device's clock is set back an hour with her low up: the glucose that comes after ends it all the same.
    @Test func theGlucoseCountsAfterThisDevicesClockWentBack() {
        var m = AlertMirror()
        _ = m.fire(.low, id: "a", at: at(60))
        m.shiftBack(3600)
        let after = m.look(GlucoseSample(at: at(2), mgdl: 110), AlertSettings(), at: at(2))
        #expect(after.gone == [.level])
    }

    /// A fast change without a held trend can't be told: its alert stays, and the end of a Mute waits.
    @Test func aFastChangeEndsWithATrendThatSaysSo() {
        var m = AlertMirror()
        _ = m.fire(.fallingFast, id: "f", at: at(0), mgdl: 150, threshold: 2)
        _ = m.muteAll(until: at(30))
        _ = m.look(nil, AlertSettings(), at: at(0))
        let untold = m.rings(GlucoseSample(at: at(30), mgdl: 120), at: at(30))
        let over = m.rings(GlucoseSample(at: at(35), mgdl: 120, held: -0.2), at: at(35))
        let after = m.rings(GlucoseSample(at: at(36), mgdl: 117, held: -3), at: at(36))
        #expect(untold.isEmpty && over.isEmpty && after.isEmpty)
    }

    /// Her low is up and its end was missed; her high comes, with the highs muted here: the low goes all the same, before a reading.
    @Test func herHighEndsTheLowThatIsUp() {
        var m = AlertMirror()
        _ = m.fire(.low, id: "a", at: at(0))
        _ = m.mute(.high, until: at(120))
        let rang = m.fire(.high, id: "h", at: at(40), mgdl: 200, threshold: 180)
        let did = m.look(nil, AlertSettings(), at: at(40))
        #expect(!rang && did.gone == [.level] && did.rings.isEmpty && !m.isShowing(.level))
    }

    /// What a start took away is there again without sound with a glucose that says that it lasts, unless its side was muted since.
    @Test func whatAStartTookAwayComesBack() {
        func started() -> AlertMirror {
            var m = AlertMirror()
            _ = m.fire(.low, id: "a", at: at(0))
            let gone = m.dropOld(nil, at: at(20))
            #expect(gone == [.level])
            return m
        }
        let low = GlucoseSample(at: at(30), mgdl: 58)
        var back = started()
        let did = back.look(low, AlertSettings(), at: at(30))
        #expect(did.shows == [.level] && did.rings.isEmpty && back.isShowing(.level))
        var muted = started()
        _ = muted.mute(.low, until: at(90))
        let nothing = muted.look(low, AlertSettings(), at: at(30))
        #expect(nothing.shows.isEmpty && nothing.rings.isEmpty && nothing.gone.isEmpty)
    }

    /// Insulin that she logged after the high keeps it from ringing here, until a minute after its hour: her phone rings then.
    @Test func aDoseHoldsTheRingBack() {
        var m = AlertMirror()
        _ = m.fire(.high, id: "h", at: at(0), mgdl: 240, threshold: 180)
        _ = m.muteAll(until: at(30))
        _ = m.look(nil, AlertSettings(), at: at(0))
        let doses = [AlertTreatment(kind: .rapidInsulin, at: at(10))]
        func rings(_ minute: Int, _ m: inout AlertMirror) -> [String] {
            m.look(GlucoseSample(at: at(minute), mgdl: 240), AlertSettings(), doses: doses, at: at(minute)).rings.map(
                \.id)
        }
        let during = rings(30, &m) + rings(70, &m)
        let after = rings(71, &m)
        #expect(during.isEmpty && after == ["h"])
    }

    /// What was held back is known after a relaunch, whenever the Mute all ended.
    @Test func whatIsOwedSurvivesARelaunch() throws {
        var m = AlertMirror()
        _ = m.fire(.low, id: "a", at: at(0))
        _ = m.muteAll(until: at(20))
        _ = m.look(nil, AlertSettings(), at: at(0))
        var back = try JSONDecoder().decode(AlertMirror.self, from: JSONEncoder().encode(m))
        back.sanitize(at: at(30))
        let untold = back.rings(at: at(30))
        let known = back.rings(GlucoseSample(at: at(31), mgdl: 64), at: at(31))
        #expect(untold.isEmpty && known == ["a low"])
    }

    @Test func sanitizeDropsAnEndedMuteAll() {
        var m = AlertMirror()
        _ = m.muteAll(until: at(5))
        m.sanitize(at: at(10))
        #expect(m.muteAllUntil == nil)
    }
}
