// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import Testing

/// Invariants beyond the timelines: safety rules, effect order, the follower's local no-data, time jumps, purity.
@Suite struct EngineTests {
    let t0 = Date(timeIntervalSince1970: 1_760_650_020)
    func at(_ m: Int) -> Date { t0.addingTimeInterval(TimeInterval(m * 60)) }

    func kinds(_ effects: [AlertEffect]) -> [String] {
        effects.compactMap {
            switch $0 {
            case .fire(let f): "fire \(f.kind.rawValue)"
            case .clear(let f): "clear \(f.kind.rawValue)"
            case .resume(let f): "resume \(f.kind.rawValue)"
            case .show(let f): "show \(f.kind.rawValue)"
            case .back(let s): "back \(s.rawValue)"
            case .schedule: nil
            }
        }
    }

    @Test func insulinQuietsExtremelyHighNothingQuietsNoData() {
        let s = AlertSettings()
        #expect(s.quietedBy(.extremelyHigh) == .rapidInsulin)
        #expect(s.quietedBy(.noData) == nil)
        var e = AlertEngine(context: AlertContext(treatments: [AlertTreatment(kind: .rapidInsulin, at: at(0))]))
        #expect(
            !kinds(e.handle(.reading(GlucoseSample(at: at(1), mgdl: 320, rate: 0)), at: at(1))).contains(
                "fire extremely_high"))
    }

    @Test func scheduleIsAlwaysTheLastEffect() {
        var e = AlertEngine(context: AlertContext())
        let inputs: [AlertInput] = [
            .reading(GlucoseSample(at: at(0), mgdl: 60, rate: -3)), .tick, .mute(.low, minutes: 5), .unmute(.low),
            .unmuteAll,
            .muteAll(until: at(30)), .settings(AlertSettings()),
        ]
        for input in inputs {
            let fx = e.handle(input, at: at(0))
            guard case .schedule = fx.last else {
                Issue.record("\(input): last effect is \(String(describing: fx.last))")
                continue
            }
            #expect(fx.dropLast().allSatisfy { if case .schedule = $0 { false } else { true } })
        }
    }

    @Test func everyKindHasAHeadline() {
        let expected = [
            "Very low", "Low", "High", "Very high", "Extremely high",
            "Falling fast",
            "Rising fast", "No data",
        ]
        #expect(AlertKind.allCases.map { $0.headline() } == expected)
        #expect(AlertKind.high.headline(treated: 1) == "High · still after insulin")
        #expect(AlertKind.low.headline(treated: 2) == "Low · eat more again")
        #expect(AlertKind.risingFast.headline(treated: 2) == "Rising fast")
    }

    /// A follower mirroring the wearer runs only no data here; it carries the threshold and the last reading.
    @Test func noDataOnlyScope() {
        var e = AlertEngine(context: AlertContext(scope: .noDataOnly))
        #expect(kinds(e.handle(.reading(GlucoseSample(at: at(0), mgdl: 300, rate: 3)), at: at(0))).isEmpty)
        let fx = e.handle(.tick, at: at(25))
        #expect(kinds(fx) == ["fire no_data"])
        guard case .fire(let f) = fx.first else { return }
        #expect(f.threshold == 20 && f.reading?.mgdl == 300 && f.id.count == 16)
    }

    /// The Mac slept 8 h without a timer: the first tick after wake judges the present (here: no data, once).
    @Test func longSleepThenTick() {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 120, rate: 0)), at: at(0))
        #expect(kinds(e.handle(.tick, at: at(8 * 60))) == ["fire no_data"])
        #expect(kinds(e.handle(.tick, at: at(8 * 60 + 1))).isEmpty)
    }

    /// SPEC §1 "A source that must be asked", 2 minutes: the ring that fell due in a sleep, one due a moment after it, and the
    /// repeat of one that is up.
    @Test func aSleepWaitsForTheSource() {
        func heard() -> AlertEngine {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 120, rate: 0)), at: at(0))
            return e
        }
        func wake(_ e: inout AlertEngine, asleep from: Int, _ to: Int) -> [String] {
            e.slept(TimeInterval((to - from) * 60), until: at(to))
            return kinds(e.handle(.tick, at: at(to)))
        }
        for woke in [480, 20, 19] {
            var e = heard()
            #expect(wake(&e, asleep: 5, woke).isEmpty)
            #expect(kinds(e.handle(.tick, at: at(woke + 1))).isEmpty)
            #expect(kinds(e.handle(.tick, at: at(woke + 2))) == ["fire no_data"], "woke at \(woke)")
            // up: its repeat falls due in the next sleep, and it stays up meanwhile
            #expect(wake(&e, asleep: woke + 3, woke + 300).isEmpty)
            #expect(e.showing(.noData) != nil)
            #expect(kinds(e.handle(.tick, at: at(woke + 302))).contains("fire no_data"))
        }
        // not due yet: a short sleep changes nothing
        var e = heard()
        #expect(wake(&e, asleep: 5, 10).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(20))) == ["fire no_data"])
        // the minutes awake add up, also over a restart in between
        e = heard()
        #expect(wake(&e, asleep: 1, 60).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(61))).isEmpty)
        #expect(e.snapshot.asking != nil)
        let saved = AlertEngine.Snapshot.decode(e.snapshot.encoded())
        #expect(saved?.asking == e.snapshot.asking)
        (e, _) = AlertEngine.restore(saved, context: AlertContext(), at: at(120))
        e.slept(59 * 60, until: at(120))
        #expect(kinds(e.handle(.source(since: at(0)), at: at(120))).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(121))) == ["fire no_data"])
        // an answer, and the next sleep starts anew
        e = heard()
        #expect(wake(&e, asleep: 1, 60).isEmpty)
        #expect(kinds(e.handle(.reading(GlucoseSample(at: at(61), mgdl: 118, rate: 0)), at: at(61))).isEmpty)
        #expect(e.snapshot.asking == nil)
        #expect(wake(&e, asleep: 62, 600).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(601))).isEmpty)
        #expect(kinds(e.handle(.tick, at: at(602))) == ["fire no_data"])
    }

    /// A Mac asleep wakes by itself for some seconds, many times a night: too short to ask, so they never add up to a ring,
    /// not at the real waking either. What was counted before leaves the source its half minute at every waking.
    @Test func theShortWakesOfTheNightDoNotCount() {
        func sec(_ s: Int) -> Date { at(0).addingTimeInterval(TimeInterval(s)) }
        for counted in [0, 110] {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 120, rate: 0)), at: at(0))
            var t = 3600
            func wakes(_ slept: Int, for awake: Int) -> [Int] {
                t += slept
                e.slept(TimeInterval(slept), until: sec(t))
                let rang = (0...awake).filter { kinds(e.handle(.tick, at: sec(t + $0))).contains("fire no_data") }
                t += awake
                return rang
            }
            #expect(wakes(600, for: counted).isEmpty)
            for _ in 0..<40 { #expect(wakes(900, for: 7).isEmpty) }
            #expect(wakes(900, for: 200) == [counted == 0 ? 120 : 30])
        }
    }

    /// SPEC §1, a sensor's end that is the source's to say: each answer counts as a reading, its silence never as "no
    /// sensor"; the phone's own sensor needs nobody's word.
    @Test func aSensorsEndMustBeSaid() {
        func rings(_ word: (Int) -> SensorWindow.Word) -> [Int] {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 120, rate: 0)), at: at(0))
            return (1...60).filter { m in
                let w = SensorWindow(start: at(-15 * 1440), end: at(10), warmupEnd: at(-14 * 1440), word: word(m))
                return kinds(e.handle(.sensor(w), at: at(m))).contains("fire no_data")
            }
        }
        #expect(rings { _ in .holds }.isEmpty)
        #expect(rings { m in .asked(at(m)) }.isEmpty)
        #expect(rings { _ in .asked(nil) } == [20])
        #expect(rings { _ in .asked(at(9)) } == [20])
        #expect(rings { m in .asked(at(min(m, 25))) } == [45])
    }

    /// The end the source knows is an older sensor's (one Sensor Start typed into the site, the later ones not): once a
    /// reading came a day after it, the source's answers keep nothing quiet, over a restart and a sleep too.
    @Test(arguments: [SensorWindow.Word.holds, .asked(nil)]) func anEndThatReadingsHaveOutlivedQuietsNothing(
        _ word: SensorWindow.Word
    ) {
        for (past, expected) in [(23 * 60, []), (25 * 60, [20])] as [(Int, [Int])] {
            var e = AlertEngine(context: AlertContext())
            let end = at(-past)
            func said(_ m: Int) -> AlertInput {
                .sensor(
                    SensorWindow(
                        start: end.addingTimeInterval(-15 * 86_400), end: end,
                        warmupEnd: end.addingTimeInterval(-14 * 86_400), word: word == .holds ? .holds : .asked(at(m))))
            }
            _ = e.handle(said(0), at: at(0))
            _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 120, rate: 0)), at: at(0))
            #expect((1...50).filter { kinds(e.handle(said($0), at: at($0))).contains("fire no_data") } == expected)
        }
    }

    // MARK: insulin and carbs keep their age (#359; the timelines: contracts/alerts/scenarios/other.txt)

    private func dose(_ k: TreatmentKind, _ m: Int) -> AlertTreatment { AlertTreatment(kind: k, at: at(m)) }

    private func glucose(_ mgdl: Double, _ m: Int) -> AlertInput { .reading(GlucoseSample(at: at(m), mgdl: mgdl)) }

    /// Sukrara was closed and the clock set back meanwhile; the log comes after the launch. The carbs from before quiet no low,
    /// not when the clock gets to their time or is put right either. The insulin counts as if no time had passed, so nobody is told
    /// to take more on top of it, and by the log again once the clock is right.
    @Test func carbsFromBeforeALaunchNeverQuietALow() throws {
        let log = [dose(.carbs, -40), dose(.carbs, -2), dose(.rapidInsulin, -20)]
        func opened() throws -> AlertEngine {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments(log), at: at(0), monotonic: 100)
            let saved = try #require(AlertEngine.Snapshot.decode(e.snapshot.encoded()))
            var (again, _) = AlertEngine.restore(saved, context: AlertContext(), at: at(-30))
            _ = again.handle(.treatments(log), at: at(-29), monotonic: 10)
            return again
        }
        for m in [-28, -1] {
            var e = try opened()
            let mono = TimeInterval(10 + (m + 29) * 60)
            #expect(kinds(e.handle(glucose(65, m), at: at(m), monotonic: mono)) == ["fire low"], "at \(m)")
        }
        var e = try opened()
        #expect(e.doses == [dose(.rapidInsulin, -50)])
        _ = e.handle(.tick, at: at(-20), monotonic: 10)  // only nearer to right
        #expect(e.doses == [dose(.rapidInsulin, -41)])
        _ = e.handle(.tick, at: at(5), monotonic: 70)
        #expect(e.doses == [dose(.rapidInsulin, -20)])
        #expect(kinds(e.handle(glucose(65, 5), at: at(5), monotonic: 70)) == ["fire low"])
    }

    /// Doses that come with a time more than 5 min after this Mac's: nobody knows how old they are. The insulin counts from when
    /// it came, and not once more when the clock gets to its time; put right it counts by the log. The carbs quiet nothing.
    @Test func dosesDatedAheadCountAsTheSaferAge() {
        func told() -> AlertEngine {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments([dose(.carbs, 60), dose(.rapidInsulin, 60)]), at: at(0), monotonic: 100)
            return e
        }
        for (mgdl, kind) in [(65.0, "fire low"), (200.0, "fire high")] {
            var e = told()
            #expect(kinds(e.handle(glucose(mgdl, 61), at: at(61), monotonic: 100 + 61 * 60)) == [kind])
        }
        var e = told()
        #expect(e.doses == [dose(.rapidInsulin, 0)])
        _ = e.handle(.tick, at: at(62), monotonic: 100 + 2 * 60)
        #expect(e.doses == [dose(.rapidInsulin, 60)])
        #expect(kinds(e.handle(glucose(200, 62), at: at(62), monotonic: 100 + 2 * 60)).isEmpty)
        // some minutes ahead, as two devices' clocks are: they count from then on
        e = AlertEngine(context: AlertContext())
        _ = e.handle(.treatments([dose(.carbs, 4)]), at: at(0), monotonic: 100)
        #expect(kinds(e.handle(glucose(65, 5), at: at(5), monotonic: 100 + 5 * 60)).isEmpty)
    }

    /// A Mac that starts to follow gets the log of before. Its clock was an hour ahead and is put right: the insulin counts by the
    /// log. Its right clock is set back: no low is quiet for carbs from 70 minutes ago.
    @Test func theMacsClockAndTheWearersDoses() {
        func engine(_ now: Int, _ log: [AlertTreatment]) -> AlertEngine {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments(log), at: at(now), monotonic: 100)
            return e
        }
        var ahead = engine(60, [dose(.rapidInsulin, -10)])
        #expect(kinds(ahead.handle(glucose(200, 0), at: at(0), monotonic: 100)).isEmpty)
        let log = [dose(.carbs, -70), dose(.rapidInsulin, -10)]
        var set = engine(0, log)
        #expect(kinds(set.handle(glucose(65, 0), at: at(-60), monotonic: 100)) == ["fire low"])
        _ = set.handle(.tick, at: at(1), monotonic: 160)
        #expect(set.doses == log)
    }

    /// Whose log it is changes nothing: a dose that comes as it is logged keeps its age, back and ahead, also with the date a
    /// month off.
    @Test func aDoseKeepsItsAgeWhateverTheClockDoes() {
        var e = AlertEngine(context: AlertContext())
        let log = [dose(.carbs, 0), dose(.rapidInsulin, 0)]
        _ = e.handle(.treatments(log), at: at(0), monotonic: 100)
        for (i, off) in [-60, 0, 60, 0, 43200, -43200, 0].enumerated() {
            let m = i + 1
            _ = e.handle(.treatments(log), at: at(m + off), monotonic: TimeInterval(100 + m * 60))
            #expect(e.doses == [dose(.carbs, off), dose(.rapidInsulin, off)], "the clock \(off) min off")
        }
    }

    /// The date set back by a day, minutes after the time of yesterday's dinner: neither its carbs nor its insulin pass for just
    /// taken, also when the log changed since they are a day old. Nor do carbs of the days before, in a log that is new here.
    @Test func theDateSetBackMakesNoOldDoseNew() {
        let day = 1440
        let log = [dose(.carbs, 0), dose(.rapidInsulin, 0)]
        for changed in [false, true] {
            for (mgdl, kind) in [(65.0, "fire low"), (200.0, "fire high")] {
                var e = AlertEngine(context: AlertContext())
                _ = e.handle(.treatments(log), at: at(0), monotonic: 100)
                let mono = TimeInterval(100 + (day + 5) * 60)
                _ = e.handle(changed ? .treatments(log) : .tick, at: at(day + 5), monotonic: mono)
                let rang = kinds(e.handle(glucose(mgdl, 6), at: at(6), monotonic: mono + 60))
                #expect(rang == [kind], "changed: \(changed)")
            }
        }
        for days in 1...3 {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments([dose(.carbs, -10 * day)] + log), at: at(days * day + 5), monotonic: 100)
            #expect(kinds(e.handle(glucose(65, 6), at: at(6), monotonic: 160)) == ["fire low"], "\(days) days")
            // and what is old by both clocks isn't kept
            #expect(e.snapshot.doses?.count == log.count)
        }
    }

    /// Doses that come some minutes after their time (a pump's, by CareLink; one typed in later) may be from another clock: when
    /// it changes, insulin counts as the younger of the two answers and carbs as the older.
    @Test func aDoseThatComesLateCountsAsTheSaferAge() {
        let log = [dose(.carbs, -10), dose(.rapidInsulin, -10)]
        func told(_ now: Int) -> AlertEngine {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments(log), at: at(now), monotonic: 100)
            return e
        }
        // the clock was an hour ahead and is put right: the insulin is 10 minutes old and not 70
        var e = told(60)
        _ = e.handle(.tick, at: at(1), monotonic: 160)
        #expect(e.doses == [dose(.carbs, -70), dose(.rapidInsulin, -10)])
        // and never from the future: its hour doesn't come again
        _ = e.handle(.tick, at: at(-58), monotonic: 220)
        #expect(e.doses.allSatisfy { $0.at <= at(-58) })
        // the clock was right and jumps an hour ahead
        e = told(0)
        _ = e.handle(.tick, at: at(61), monotonic: 160)
        #expect(e.doses == [dose(.carbs, -10), dose(.rapidInsulin, 50)])
        // carbs dated 4 minutes from now, before or after, may be from another clock too; within 2 minutes they came as logged
        for (apart, moved) in [(-4, 0), (4, 0), (-2, 60)] {
            e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments([dose(.carbs, apart)]), at: at(0), monotonic: 100)
            _ = e.handle(.tick, at: at(61), monotonic: 160)
            #expect(e.doses == [dose(.carbs, apart + moved)], "\(apart) min")
        }
        // it came 10 minutes late, so an hour's change an hour later didn't put right the clock it came by
        e = told(0)
        _ = e.handle(.tick, at: at(60), monotonic: 100 + 60 * 60)
        _ = e.handle(.tick, at: at(1), monotonic: 100 + 61 * 60)
        #expect(e.doses == [dose(.carbs, -70), dose(.rapidInsulin, -70)])
    }

    /// The clock changes while Sukrara is closed. Ahead, that looks like time passing; but once it is right again the insulin is as
    /// old as it is, and not older by the change.
    @Test func theClockChangedWhileSukraraWasClosed() {
        let log = [dose(.rapidInsulin, 0)]
        func told() -> AlertEngine {
            var e = AlertEngine(context: AlertContext())
            _ = e.handle(.treatments(log), at: at(0), monotonic: 100)
            return e
        }
        func reopened(_ e: AlertEngine, _ now: Int) -> AlertEngine {
            var (again, _) = AlertEngine.restore(e.snapshot, context: AlertContext(), at: at(now))
            _ = again.handle(.treatments(log), at: at(now), monotonic: 10)
            return again
        }
        var ahead = reopened(told(), 61)
        _ = ahead.handle(.tick, at: at(2), monotonic: 70)
        #expect(ahead.doses == log)

        var behind = told()
        _ = behind.handle(.tick, at: at(-59), monotonic: 160)
        #expect(reopened(behind, 3).doses == log)

        var twice = told()
        _ = twice.handle(.tick, at: at(61), monotonic: 160)
        var again = reopened(twice, 5)
        let was = again.doses
        _ = again.handle(.tick, at: at(66), monotonic: 70)
        #expect(again.doses == was.map { AlertTreatment(kind: $0.kind, at: $0.at.addingTimeInterval(3600)) })

        // an hour behind all along, closed for 10 minutes: too short for the clock to have been put right
        var still = told()
        _ = still.handle(.tick, at: at(10), monotonic: 100 + 70 * 60)
        #expect(reopened(still, 20).doses == [dose(.rapidInsulin, -60)])

        // an hour ahead since it was open, and still so after 10 minutes: the insulin doesn't turn an hour older
        var on = told()
        _ = on.handle(.tick, at: at(61), monotonic: 160)
        #expect(reopened(on, 71).doses == [dose(.rapidInsulin, 60)])

        // open again within a minute, as after an update: carbs are still known to have come as they were eaten
        let carbs = [dose(.carbs, 0)]
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.treatments(carbs), at: at(0), monotonic: 100)
        var (short, _) = AlertEngine.restore(e.snapshot, context: AlertContext(treatments: carbs), at: at(1))
        _ = short.handle(.tick, at: at(1), monotonic: 10)
        _ = short.handle(.tick, at: at(62), monotonic: 70)
        #expect(short.doses == [dose(.carbs, 60)])
    }

    /// Corrections of up to a minute move no dose, however many come.
    @Test func smallCorrectionsMoveNoDose() {
        var e = AlertEngine(context: AlertContext())
        let log = [dose(.carbs, 0), dose(.rapidInsulin, 0)]
        _ = e.handle(.treatments(log), at: at(0), monotonic: 100)
        for i in 1...20 {
            let now = at(0).addingTimeInterval(TimeInterval(i * 90))
            _ = e.handle(.tick, at: now, monotonic: TimeInterval(100 + i * 60))
        }
        #expect(e.doses == log)
    }

    /// What is shown names the treatment by its time in the log; its end is the rules'.
    @Test func theQuietNamesTheDoseByItsLoggedTime() {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.treatments([dose(.rapidInsulin, -10)]), at: at(0), monotonic: 100)
        _ = e.handle(glucose(200, -59), at: at(-59), monotonic: 160)
        #expect(
            e.uiState(at: at(-59)).active[.level]?.quiet == .treatment(.rapidInsulin, at: at(-10), until: at(-10)))
    }

    /// The clock was set back after an alert: repeats keep coming instead of stalling until the clock catches up.
    @Test func clockSetBackDoesNotStallRepeats() {
        var e = AlertEngine(context: AlertContext())
        #expect(kinds(e.handle(.reading(GlucoseSample(at: at(60), mgdl: 60, rate: 0)), at: at(60))) == ["fire low"])
        // this Mac's clock jumps 60 min back; the wearer's readings (their own timestamps) keep coming every minute
        var fires: [Int] = []
        for m in 1...12 {
            let fx = e.handle(.reading(GlucoseSample(at: at(60 + m), mgdl: 60, rate: 0)), at: at(m))
            if kinds(fx).contains("fire low") { fires.append(m) }
        }
        #expect(fires == [6, 11])
    }

    /// Firing ids come from the injected generator: a replay is deterministic.
    @Test func idsComeFromTheInjectedGenerator() {
        struct Fixed: RandomNumberGenerator {
            var state: UInt64
            mutating func next() -> UInt64 {
                state &+= 0x9E37_79B9_7F4A_7C15
                return state
            }
        }
        func firstID() -> String? {
            var e = AlertEngine(context: AlertContext())
            var rng = Fixed(state: 1)
            let fx = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 60)), at: at(0), using: &rng)
            if case .fire(let f) = fx.first { return f.id }
            return nil
        }
        #expect(firstID() != nil && firstID() == firstID())
    }

    /// The UI state lists every quiet side with its way out (SPEC §2 "States and exits").
    @Test func uiStateListsQuietSides() {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 60, rate: 0)), at: at(0))
        #expect(AlertUIState.idle.isAlerting == false)
        #expect(e.uiState(at: at(0)).isAlerting)
        _ = e.handle(.mute(.low, minutes: 30), at: at(1))
        _ = e.handle(.remindLess(.high), at: at(1))
        let ui = e.uiState(at: at(2))
        #expect(!ui.isAlerting)
        #expect(ui.active[.level]?.kind == .low)
        #expect(ui.active[.level]?.quiet == .sideMuted(until: at(31)))
        #expect(ui.quiets.map(\.side) == [.low, .high])
        #expect(ui.quiets.first?.quiet == .sideMuted(until: at(31)))
        #expect(ui.quiets.last.map { !$0.isOn && $0.relaxMin == 30 && !$0.canRelax } == true)
        _ = e.handle(.muteAll(until: muteAllForever), at: at(2))
        #expect(e.uiState(at: at(3)).muteAllUntil == muteAllForever)
        _ = e.handle(.unmuteAll, at: at(3))
        #expect(e.uiState(at: at(3)).muteAllUntil == nil)
    }

    /// #181: a Mute and carbs together name the one whose end the line counts down to ("muted after carbs · 25 min
    /// left" when the 25 min came from the Mute was the wrong reason).
    @Test func muteAndCarbsTogetherNameTheLongerOne() {
        var e = AlertEngine(context: AlertContext())
        _ = e.handle(.reading(GlucoseSample(at: at(0), mgdl: 60, rate: 0)), at: at(0))
        _ = e.handle(.treatments([AlertTreatment(kind: .carbs, at: at(1))]), at: at(1))
        // carbs quiet until 16 min; a 30 min Mute from 2 min ends later
        _ = e.handle(.mute(.low, minutes: 30), at: at(2))
        #expect(e.uiState(at: at(3)).quiets.first?.quiet == .sideMuted(until: at(32)))
        // a 5 min Mute ends before the carbs' window: the carbs are what's quieting it
        _ = e.handle(.mute(.low, minutes: 5), at: at(4))
        #expect(e.uiState(at: at(5)).quiets.first?.quiet == .treatment(.carbs, at: at(1), until: at(16)))
    }
}
