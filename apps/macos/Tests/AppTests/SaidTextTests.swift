// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraCore

/// What the form says of a sentence that isn't clear: contracts/assistants/sentences/texts.json, in both languages.
@Suite struct SaidTextTests {
    @Test func sameWordsAsEveryApp() throws {
        let data = try Data(contentsOf: Contracts.url("assistants/sentences/texts.json"))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let why = try #require(root["why"] as? [String: [String: String]])
        let odd = try #require(root["odd"] as? [String: [String: String]])
        #expect(Set(why.keys) == Set(Why.allCases.map(\.rawValue)))
        #expect(Set(odd.keys) == Set(OddAmount.allCases.map(\.rawValue)))
        let here = L10n.locale.identifier.hasPrefix("es") ? "es" : "en"
        for reason in Why.allCases {
            let text = why[reason.rawValue]?[here]?.replacingOccurrences(of: "{words}", with: "9")
            #expect(SaidText.why(Unclear(why: reason, words: "9")) == text)
        }
        for reason in OddAmount.allCases { #expect(SaidText.odd(reason) == odd[reason.rawValue]?[here]) }
        // the Spanish of the catalog, whatever this Mac speaks
        let path = try #require(Bundle.module.path(forResource: "es", ofType: "lproj"))
        let spanish = try #require(Bundle(path: path))
        for texts in Array(why.values) + Array(odd.values) {
            let words = texts.mapValues { $0.replacingOccurrences(of: "{words}", with: "%@") }
            let key = try #require(words["en"])
            #expect(spanish.localizedString(forKey: key, value: nil, table: nil) == words["es"])
        }
    }
}
