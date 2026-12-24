// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// The map of how the glucose arrives (`FlowLine`): its words are the contract's in both languages, and every map a Mac
/// can draw has a name for every stop and a sentence for VoiceOver (Android's FlowLineTest).
@MainActor @Suite struct FlowLineTests {
    private var catalog: [String: [String: String]] {
        get throws { try LocalizationTests().catalogValues() }
    }

    /// Everything a Mac can be told, so no state meets a word the catalog lacks.
    private static let maps: [FlowPicture] = {
        var out = FlowList.allCases.filter { $0 != .sensor }.map { FlowMap.list($0) }
        let links = FlowLink.allCases.flatMap { l in [[l: FlowNow.broken], [l: .waiting]] }
        for source in [nil] + FlowSource.allCases where source != .sensor && source != .phoneApp && source != .dexcomApp
        {
            for pump in [nil] + FlowPump.allCases where pump != .omnipod5 && pump != .aaps {
                for links in [[:]] + links {
                    for (held, name, looper) in [(false, nil, nil), (true, "Ana", "Loop"), (false, "Ana", nil)] {
                        var s = FlowState(source: source, pump: pump)
                        s.pumpHeld = held
                        s.pumpSaid = name != nil
                        s.name = name
                        s.looper = looper
                        s.links = links
                        out.append(FlowMap.of(s))
                    }
                }
            }
        }
        return out
    }()

    @Test func theWordsAreTheContracts() throws {
        let catalog = try catalog
        func check(_ id: String, _ key: String?, _ texts: [String: [String: String]]) throws {
            let want = try #require(texts[id])
            let key = try #require(key, "\(id)")
            for lang in ["en", "es"] {
                let text = want[lang]?.replacing(/%(\d)\$s/) { "%\($0.output.1)$@" }
                #expect(catalog[key]?[lang] == text, "\(lang) \(id)")
            }
        }
        let names = Self.maps.flatMap { m in m.stops.map(\.name) + m.says.flatMap(\.args) }
        for word in Set(names.map(\.word)) where word.brand == nil && word != .given {
            try check(word.rawValue, FlowTexts.english(word), FlowCases.file.words)
        }
        for say in Set(Self.maps.flatMap(\.says).map(\.say)) {
            try check(say.rawValue, FlowTexts.english(say), FlowCases.file.sentences)
        }
    }

    @Test func everyMapOfAMacIsSaid() {
        #expect(Self.maps.count > 500)
        for m in Self.maps {
            #expect(m.stops.allSatisfy { !FlowTexts.name($0.name).isEmpty })
            let says = FlowTexts.says(m)
            #expect(!says.isEmpty && !says.contains("%"), "\(says)")
        }
    }

    @Test func onlyWhatIsNewHasADropAfterAChange() {
        let ink = FlowLine.Ink(size: 11)
        func plan(_ name: String) -> FlowPlan {
            FlowLayout.of(FlowCases.picture(name), width: 400, ink: ink, words: { FlowCases.word($0, "en") })
        }
        let works = plan("MiniMed 780G")
        let broken = plan("MiniMed 780G: CareLink signed out")
        #expect(FlowRuns.of(works, since: nil).count == 5)
        #expect(FlowRuns.of(broken, since: works).isEmpty)
        let back = FlowRuns.of(works, since: broken)
        #expect(back.map { works.tracks[$0.track].way.from } == [.careLink] && back.first?.start == 0)
        // nothing new: no drop, then the rest; Sukrara's pop is part of the run
        #expect(FlowRuns.end(of: broken, since: works) == 0)
        #expect(FlowRuns.end(of: works, since: broken) > FlowRuns.pop)
        #expect(FlowRuns.end(of: plan("Nothing connected yet"), since: nil) == 0)
        // the maps that share a page, the sections of the lists, fit the beat, so they leave together
        for c in FlowCases.file.cases where c.name.hasPrefix("Choose ") {
            #expect(FlowRuns.end(of: plan(c.name), since: nil) <= FlowBeat.every - FlowBeat.rest, "\(c.name)")
        }
    }

    @Test func theDropsLeaveAgainAfterARest() async {
        let clock = StepClock(until: 19_500)
        var seen: [String] = []
        await FlowRuns.loop(new: nil, all: { 1500 }, clock: clock) { seen.append("\($0) \(clock.ms)") }
        #expect(seen == ["all 0", "rest 1500", "all 9000", "rest 10500", "all 18000", "rest 19500"])
    }

    @Test func afterAChangeWhatIsNewGoesFirst() async {
        let clock = StepClock(until: 9000)
        var seen: [String] = []
        await FlowRuns.loop(new: 500, all: { 1500 }, clock: clock) { seen.append("\($0) \(clock.ms)") }
        #expect(seen == ["new 0", "rest 500", "all 9000"])
        // a break has nothing new: it rests, then every drop runs
        let later = StepClock(until: 9000)
        seen = []
        await FlowRuns.loop(new: 0, all: { 1500 }, clock: later) { seen.append("\($0) \(later.ms)") }
        #expect(seen == ["all 9000"])
    }

    @Test func aMapWithNothingToMoveNeverStarts() async {
        let clock = StepClock(until: 60_000)
        var seen = 0
        await FlowRuns.loop(new: nil, all: { 0 }, clock: clock) { _ in seen += 1 }
        #expect(seen == 0 && clock.ms == 0)
    }
}

/// Sleeping moves it on at once; the sleep that would go past `until` ends the task, as closing the page does.
nonisolated private final class StepClock: _Concurrency.Clock, @unchecked Sendable {
    typealias Instant = ContinuousClock.Instant
    private let zero = ContinuousClock.now
    private let end: Instant
    private(set) var now: Instant
    let minimumResolution = Duration.zero

    init(until: Int) {
        now = zero
        end = zero + .milliseconds(until)
    }

    var ms: Int { Int((now - zero) / .milliseconds(1)) }

    func sleep(until deadline: Instant, tolerance: Duration?) async throws {
        if deadline > end { throw CancellationError() }
        now = deadline
    }
}
