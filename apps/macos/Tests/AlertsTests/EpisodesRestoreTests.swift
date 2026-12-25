// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import Testing

/// A relaunch resumes open episodes without ringing again (an update or relaunch must not take an ongoing alert for a
/// new one), and an untrustworthy snapshot fails safe (alerts active, nothing muted).
@Suite struct EpisodesRestoreTests {
    let t0 = Date(timeIntervalSince1970: 1_760_000_040)
    func minute(_ m: Int) -> Date { t0.addingTimeInterval(TimeInterval(m * 60)) }

    /// One 200 mg/dL reading per minute from `start` for `count` minutes; "minute headline" per firing.
    func highs(_ e: inout AlertEngine, _ count: Int, start: Int = 0) -> [String] {
        var out: [String] = []
        for m in start..<(start + count) {
            for effect in e.handle(.reading(GlucoseSample(at: minute(m), mgdl: 200, rate: 0)), at: minute(m)) {
                if case .fire(let f) = effect { out.append("\(m) \(f.headline)") }
                if case .clear(let f) = effect { out.append("\(m) clear \(f.kind.rawValue)") }
            }
        }
        return out
    }

    func fired(_ effects: [AlertEffect]) -> [AlertFiring] {
        effects.compactMap { if case .fire(let f) = $0 { f } else { nil } }
    }

    @Test func restartResumesWithoutRingingAgain() throws {
        var before = AlertEngine(context: AlertContext())
        var firstID: String?
        for m in 0..<4 {
            let fx = before.handle(.reading(GlucoseSample(at: minute(m), mgdl: 200, rate: 0)), at: minute(m))
            if let f = fired(fx).first { firstID = f.id }
        }
        let snapshot = try #require(AlertEngine.Snapshot.decode(before.snapshot.encoded()))
        var (after, effects) = AlertEngine.restore(snapshot, context: before.context, at: minute(4))
        let resumed = effects.compactMap { if case .resume(let f) = $0 { f } else { nil } }
        #expect(resumed.map(\.kind) == [.high])
        #expect(resumed.first?.id == firstID && resumed.first?.n == 1)
        guard case .schedule = effects.last else {
            Issue.record("restore must end with a schedule")
            return
        }
        #expect(highs(&after, 16, start: 4) == ["15 High"])
        var fresh = AlertEngine(context: AlertContext())
        #expect(highs(&fresh, 1, start: 4) == ["4 High"])
    }

    /// Sukrara ends with a low up (a reading at minute 0) and opens `closed` minutes later, with no reading of this run yet.
    func lowReopened(after closed: Int) -> (AlertEngine, [AlertEffect]) {
        var before = AlertEngine(context: AlertContext())
        let fx = before.handle(.reading(GlucoseSample(at: minute(0), mgdl: 62, rate: 0)), at: minute(0))
        #expect(fired(fx).map(\.kind) == [.low])
        return AlertEngine.restore(before.snapshot, context: AlertContext(), at: minute(closed))
    }

    /// What isn't the timer: firings, shows and clears.
    func seen(_ effects: [AlertEffect]) -> [AlertEffect] {
        effects.filter { if case .schedule = $0 { false } else { true } }
    }

    /// A low up when Sukrara closed stays up, without a sound, whatever the app tells the rules as it opens and however due
    /// its repeat is; the first reading decides: still low rings when due, back in range takes it away.
    @Test(arguments: [1, 7], [64.0, 110])
    func aLowThatWasUpStaysUntilAReadingDecides(_ closed: Int, _ next: Double) {
        var (e, effects) = lowReopened(after: closed)
        #expect(effects.contains { if case .resume(let f) = $0 { f.kind == .low } else { false } })
        let kept = GlucoseSample(at: minute(0), mgdl: 62, rate: 0)
        for input in [
            AlertInput.sensor(nil), .treatments([]), .settings(AlertSettings()), .source(since: minute(0), last: kept),
            .kept(kept), .tick,
        ] {
            #expect(seen(e.handle(input, at: minute(closed))).isEmpty, "\(input)")
        }
        #expect(seen(e.handle(.tick, at: minute(12))).isEmpty)
        #expect(e.showing(.level)?.kind == .low && e.uiState(at: minute(12)).isAlerting)
        let fx = seen(e.handle(.reading(GlucoseSample(at: minute(12), mgdl: next, rate: 0)), at: minute(12)))
        if next < 70 {
            #expect(fired(fx).map(\.n) == [2])
        } else {
            guard case .clear(let f)? = fx.first, fx.count == 1 else {
                Issue.record("\(fx)")
                return
            }
            #expect(f.kind == .low)
        }
    }

    /// It goes as it would with Sukrara running: the reading too old, muted, turned off. Never a ring.
    @Test func aLowThatWasUpStillGoesWithoutAReading() {
        func clears(_ effects: [AlertEffect]) -> Bool {
            let s = seen(effects)
            guard case .clear(let f)? = s.first else { return false }
            return s.count == 1 && f.kind == .low
        }
        var (old, _) = lowReopened(after: 2)
        var effects = old.handle(.tick, at: minute(2))
        guard case .schedule(let at)? = effects.last else {
            Issue.record("no timer")
            return
        }
        #expect(at == minute(15).addingTimeInterval(1))
        effects = old.handle(.tick, at: minute(16))
        #expect(clears(effects))
        var (muted, _) = lowReopened(after: 2)
        #expect(clears(muted.handle(.mute(.low, minutes: 30), at: minute(3))))
        var (off, _) = lowReopened(after: 2)
        var settings = AlertSettings()
        settings.on = false
        #expect(clears(off.handle(.settings(settings), at: minute(3))))
        // too old as Sukrara opens: its notification goes then, as nothing after it would take it away (#406)
        var (late, over) = lowReopened(after: 20)
        #expect(clears(over) && seen(late.handle(.tick, at: minute(20))).isEmpty)
    }

    /// The readings of minutes 60 to 120 come only as Sukrara is back at 600: by then nothing has come for eight hours again, and
    /// a second failure must ring, also without repeats.
    @Test(arguments: [0, 60]) func aNoDataRingsAgainWhenReadingsHadComeAndStoppedMeanwhile(_ repeatMin: Int) {
        var s = AlertSettings()
        s[.noData].repeatMin = repeatMin
        var before = AlertEngine(context: AlertContext(settings: s))
        _ = before.handle(.reading(GlucoseSample(at: minute(0), mgdl: 110, rate: 0)), at: minute(0))
        #expect(fired(before.handle(.tick, at: minute(20))).map(\.kind) == [.noData])
        var (e, effects) = AlertEngine.restore(before.snapshot, context: AlertContext(settings: s), at: minute(600))
        #expect(effects.contains { if case .clear = $0 { true } else { false } } && e.showing(.noData) == nil)
        effects = []
        for m in stride(from: 60, through: 120, by: 5) {
            effects += e.handle(.reading(GlucoseSample(at: minute(m), mgdl: 111, rate: 0)), at: minute(600))
        }
        #expect(fired(effects).map(\.kind) == [.noData])
        effects = e.handle(.reading(GlucoseSample(at: minute(601), mgdl: 112, rate: 0)), at: minute(601))
        #expect(fired(effects).isEmpty && e.showing(.noData) == nil)
    }

    /// A clock put right by some seconds while Sukrara was closed is no other day: the low goes on, without a second ring.
    @Test func aClockPutRightByAFewSecondsRingsNothingAgain() {
        var before = AlertEngine(context: AlertContext())
        _ = before.handle(.reading(GlucoseSample(at: minute(1), mgdl: 62, rate: 0)), at: minute(1))
        let t = minute(1).addingTimeInterval(-20)
        var (e, effects) = AlertEngine.restore(before.snapshot, context: AlertContext(), at: t)
        #expect(e.showing(.level)?.kind == .low && !effects.contains { if case .clear = $0 { true } else { false } })
        effects = e.handle(.reading(GlucoseSample(at: t, mgdl: 61, rate: 0)), at: t)
        #expect(seen(effects).isEmpty)
    }

    @Test func episodesThatEndedWhileDownAreDropped() {
        var ended = AlertEngine(context: AlertContext())
        _ = highs(&ended, 1)
        let (late, effects) = AlertEngine.restore(ended.snapshot, context: ended.context, at: minute(60))
        #expect(late.uiState(at: minute(60)).active.isEmpty)
        guard case .clear(let f)? = effects.first, effects.count == 2 else {
            Issue.record("\(effects)")
            return
        }
        #expect(f.kind == .high)
    }

    @Test func corruptOrForeignSnapshotStartsFresh() {
        #expect(AlertEngine.Snapshot.decode(Data("garbage".utf8)) == nil)
        #expect(AlertEngine.Snapshot.decode(Data(#"{"v":2,"episodes":[],"snoozes":{"sides":{}}}"#.utf8)) == nil)
        var (e, _) = AlertEngine.restore(nil, context: AlertContext(), at: minute(0))
        #expect(highs(&e, 1) == ["0 High"])
    }

    @Test func untrustworthyMutesAreSanitized() throws {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.mute(.low, minutes: 30), at: minute(0))
        _ = e.handle(.mute(.high, minutes: 720), at: minute(0))
        _ = e.handle(.muteAll(until: minute(10_000)), at: minute(0))
        var snap = e.snapshot
        // a snapshot from a clock far ahead: the high Mute ends years from now
        snap.snoozes.mute(.high, until: minute(10_000_000))
        let (restored, _) = AlertEngine.restore(snap, context: AlertContext(), at: minute(40))
        // over by then: its end is kept, for what it held back, and quiets nothing
        #expect(restored.snoozes[.low]?.until == minute(30) && restored.snoozes.muteEnd(.low, at: minute(40)) == nil)
        #expect(try #require(restored.snoozes[.high]?.until) <= minute(40 + 720))
        #expect(try #require(restored.muteAllUntil) <= minute(40 + 1440))
        let (forever, _) = AlertEngine.restore(
            AlertEngine.Snapshot(episodes: [], snoozes: SideSnoozes(), muteAllUntil: muteAllForever),
            context: AlertContext(),
            at: minute(0))
        #expect(forever.muteAllUntil == muteAllForever)
    }

    @Test func snapshotJSONRoundTrip() throws {
        var e = AlertEngine(context: AlertContext())
        _ = highs(&e, 3)
        _ = e.handle(.remindLess(.high), at: minute(3))
        let snap = e.snapshot
        #expect(AlertEngine.Snapshot.decode(snap.encoded()) == snap)
        let json = try #require(try JSONSerialization.jsonObject(with: snap.encoded()) as? [String: Any])
        #expect(json["v"] as? Int == 1)
    }
}
