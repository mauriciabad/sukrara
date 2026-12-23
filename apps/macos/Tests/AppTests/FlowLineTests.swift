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
        #expect((FlowRuns.of(works, since: nil).map(\.end).max() ?? 0) / 1000 < FlowRuns.longest)
    }
}
