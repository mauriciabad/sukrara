// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import Testing

/// "The same number" and "A number of unknown age" (SPEC §1) where the timelines (`dexcomapp.txt`) can't look: a Mac that
/// relaunches gets its stored readings again, readings can come after the number they are older than, and a Mac sleeps.
@Suite struct SameNumberTests {
    let t0 = Date(timeIntervalSince1970: 1_760_650_020)
    func at(_ m: Double) -> Date { t0.addingTimeInterval(m * 60) }

    func kinds(_ effects: [AlertEffect]) -> [String] {
        effects.compactMap {
            switch $0 {
            case .fire(let f): "fire \(f.kind.rawValue)" + (f.doubt.map { " \($0.rawValue)" } ?? "")
            case .show(let f): "show \(f.kind.rawValue)" + (f.doubt.map { " \($0.rawValue)" } ?? "")
            case .clear(let f): "clear \(f.kind.rawValue)"
            case .resume(let f): "resume \(f.kind.rawValue)" + (f.doubt.map { " \($0.rawValue)" } ?? "")
            case .back(let s): "back \(s.rawValue)"
            case .schedule: nil
            }
        }
    }

    /// A steady 112 at minute 0, the same number believed until minute `until`.
    func waiting(until: Double, scope: AlertScope = .all) -> AlertEngine {
        var e = AlertEngine(context: AlertContext(scope: scope))
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 112, rate: 0)), at: at(0))
        _ = e.handle(.sameNumber(until: at(until)), at: at(6))
        return e
    }

    /// The engine relaunched at `m` as the app does it: no reading in the context, the stored one given again after.
    func relaunched(_ e: AlertEngine, at m: Double) throws -> (AlertEngine, [AlertEffect]) {
        var context = e.context
        context.latest = nil
        let snapshot = try #require(AlertEngine.Snapshot.decode(e.snapshot.encoded()))
        return AlertEngine.restore(snapshot, context: context, at: at(m))
    }

    /// A Mac that mirrors the wearer's alerts runs no data alone: the notice and the ring are there too.
    @Test func aMirroringMacWaitsToo() {
        var e = waiting(until: 90, scope: .noDataOnly)
        #expect(kinds(e.handle(.tick, at: at(20))).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(21))) == ["show no_data sameNumber"])
        #expect(!e.uiState(at: at(21)).isAlerting)
        // a notice without sound: no surface lists it as an alert that is up
        #expect(e.uiState(at: at(21)).active[.noData] == nil)
        #expect(kinds(e.handle(.tick, at: at(46))) == ["fire no_data"])
    }

    /// The timers: 20 (the person's time), 21 (the minute more), then the end of the wait or of what is believed.
    @Test func theChecksAreAskedFor() {
        var e = waiting(until: 30)
        #expect(e.nextCheck(after: at(16)) == at(20))
        #expect(e.nextCheck(after: at(20)) == at(21))
        _ = e.handle(.tick, at: at(21))
        #expect(e.nextCheck(after: at(21)) == at(30))
        #expect(kinds(e.handle(.tick, at: at(30))) == ["fire no_data"])
    }

    /// A relaunch while it waits: the stored reading given again ends nothing; another one does.
    @Test func aRelaunchGivesTheStoredReadingAgain() throws {
        var e = waiting(until: 60)
        _ = e.handle(.tick, at: at(21))
        let (restored, resumed) = try relaunched(e, at: 25)
        var after = restored
        #expect(kinds(resumed) == ["resume no_data sameNumber"])
        let given = after.handle(.reading(GlucoseSample(at: at(0), mgdl: 112, rate: 0)), at: at(25))
        #expect(!kinds(given).contains { $0.hasPrefix("fire") })
        #expect(after.sameNumber?.until == at(60))
        #expect(kinds(after.handle(.tick, at: at(46))) == ["fire no_data"])

        var other = try relaunched(e, at: 25).0
        _ = other.handle(.reading(GlucoseSample(at: at(24), mgdl: 112, rate: 0)), at: at(25))
        #expect(other.sameNumber == nil)
    }

    /// The Mac slept: what was believed is over by the clock, so it rings at the wake; a short sleep goes on waiting.
    @Test func aSleepingMac() {
        var long = waiting(until: 18)
        #expect(kinds(long.handle(.tick, at: at(8 * 60))) == ["fire no_data"])
        var short = waiting(until: 40)
        _ = short.handle(.tick, at: at(21))
        #expect(kinds(short.handle(.tick, at: at(35))).isEmpty)
        #expect(kinds(short.handle(.tick, at: at(41))) == ["fire no_data"])
    }

    /// The Mac slept through the end of the wait (SPEC §1 "A source that must be asked"): the notice stays up while the phone is
    /// asked, and rings 2 minutes later if nothing came.
    @Test func aWakeAsksBeforeTheNoticeRings() {
        var e = waiting(until: 60)
        #expect(kinds(e.handle(.tick, at: at(21))) == ["show no_data sameNumber"])
        e.slept(28 * 60, until: at(50))
        #expect(kinds(e.handle(.tick, at: at(50))).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(51.9))).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(52))) == ["fire no_data"])
        // not up yet when the Mac slept: the notice waits for the answer too
        var first = waiting(until: 60)
        first.slept(20 * 60, until: at(30))
        #expect(kinds(first.handle(.tick, at: at(30))).isEmpty)
        #expect(kinds(first.handle(.tick, at: at(32))) == ["show no_data sameNumber"])
        #expect(kinds(first.handle(.tick, at: at(46))) == ["fire no_data"])
    }

    /// Relaunched as the app does it since #353: the source is taken out and set up again, and the stored reading is only the
    /// one no data counts from. What the phone last said stays, and its next word is about that reading.
    @Test func aRelaunchThatSetsTheSourceUpAgain() throws {
        func again(_ e: AlertEngine, at m: Double) throws -> AlertEngine {
            var after = try relaunched(e, at: m).0
            let before = after.takeSource()
            let since = after.sourceStart(after: before, at: at(m))
            _ = after.handle(.source(since: since, last: before?.last, closed: 60), at: at(m))
            return after
        }
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.source(since: at(-1)), at: at(-1))
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 112, rate: 0)), at: at(0))
        _ = e.handle(.sameNumber(until: at(33)), at: at(21))
        var after = try again(e, at: 25)
        #expect(after.sameNumber?.until == at(33))
        #expect(kinds(after.handle(.kept(GlucoseSample(at: at(0), mgdl: 112)), at: at(25))).isEmpty)
        #expect(kinds(after.handle(.sameNumber(until: at(60)), at: at(26))).isEmpty)
        #expect(kinds(after.handle(.tick, at: at(46))) == ["fire no_data"])

        var low = AlertEngine(context: AlertContext())
        _ = low.handle(.source(since: at(-1)), at: at(-1))
        _ = low.handle(.reading(GlucoseSample(at: at(0), mgdl: 39)), at: at(0))
        _ = low.handle(.sameNumber(until: at(50), shown: .old), at: at(7))
        #expect(kinds(low.handle(.tick, at: at(42))) == ["fire very_low stillShown", "fire no_data"])
        var goes = try again(low, at: 44)
        _ = goes.handle(.kept(GlucoseSample(at: at(0), mgdl: 39)), at: at(44))
        #expect(kinds(goes.handle(.sameNumber(until: at(56), shown: .old), at: at(45))).isEmpty)
        #expect(kinds(goes.handle(.tick, at: at(47))) == ["fire very_low stillShown"])
        // another source, or another person: nothing of it is theirs
        _ = goes.handle(.source(since: at(48)), at: at(48))
        #expect(goes.sameNumber == nil && goes.held.isEmpty)
    }

    /// The word that a number is of unknown age comes at once, the readings before it at the *Upload interval*: one from
    /// before the number doesn't take the low back, one from after it does.
    @Test func aLateOlderReadingTakesNoHeldLowBack() {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 90, rate: 0)), at: at(0))
        let said = e.handle(.held(GlucoseSample(at: at(10), mgdl: 52)), at: at(10))
        #expect(kinds(said) == ["fire very_low ageUnknown"])
        #expect(e.uiState(at: at(10)).active[.level]?.ageUnknown == true)
        #expect(kinds(e.handle(.reading(GlucoseSample(at: at(5), mgdl: 84, rate: 0)), at: at(12))).isEmpty)
        let after = e.handle(.reading(GlucoseSample(at: at(13), mgdl: 88, rate: 0)), at: at(13))
        #expect(kinds(after) == ["clear very_low"])
        #expect(e.held.isEmpty)
    }

    /// A Mac that slept through a lasting low rings for it at the wake, and one that relaunches goes on with it silently.
    @Test func aLastingLowOverAWakeAndARelaunch() throws {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 39)), at: at(0))
        _ = e.handle(.sameNumber(until: at(60), shown: .old), at: at(7))
        #expect(kinds(e.handle(.tick, at: at(42))) == ["fire very_low stillShown", "fire no_data"])
        let (again, resumed) = try relaunched(e, at: 44)
        var after = again
        #expect(kinds(resumed) == ["resume very_low stillShown", "resume no_data"])
        // the stored reading given again ends nothing
        #expect(kinds(after.handle(.reading(GlucoseSample(at: at(0), mgdl: 39)), at: at(44))).isEmpty)
        #expect(after.doubtedLow(at: at(44))?.doubt == .stillShown)
        #expect(after.uiState(at: at(44)).active[.level]?.ageUnknown == true)
        #expect(kinds(after.handle(.tick, at: at(47))) == ["fire very_low stillShown"])
        #expect(kinds(after.handle(.sameNumber(until: nil), at: at(48))) == ["clear very_low"])
    }

    /// The same number said again (every repeat of the wearer's alert brings it) is one number.
    @Test func aRepeatedHeldNumberCountsOnce() {
        var e = AlertEngine(context: AlertContext())
        for m in [0.0, 5, 10] { _ = e.handle(.held(GlucoseSample(at: at(0), mgdl: 52, rate: -3)), at: at(m)) }
        #expect(e.held == [GlucoseSample(at: at(0), mgdl: 52)])
        #expect(kinds(e.handle(.tick, at: at(15.5))) == ["clear very_low"])
    }

    /// It judges no data only where the wearer's alerts are mirrored: a held number is the wearer's alert there.
    @Test func aMirroringMacsOwnRulesIgnoreAHeldNumber() {
        var e = AlertEngine(context: AlertContext(scope: .noDataOnly))
        #expect(kinds(e.handle(.held(GlucoseSample(at: at(0), mgdl: 52)), at: at(0))).isEmpty)
    }

    /// Another source writes nothing new to the disk: what a snapshot from before holds is what it holds now.
    @Test func otherSourcesSaveWhatTheyAlwaysDid() throws {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 60, rate: 0)), at: at(0))
        let json = try #require(String(data: e.snapshot.encoded(), encoding: .utf8))
        for key in ["sameNumber", "held\":[", "doubt"] { #expect(!json.contains(key), "\(key)") }
    }
}
