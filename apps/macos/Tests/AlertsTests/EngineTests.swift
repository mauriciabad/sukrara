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
