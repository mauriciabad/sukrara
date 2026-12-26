// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import SukraraVoice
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
        let kinds = try #require(root["kinds"] as? [String: [String: String]])
        let examples = try #require(root["examples"] as? [String: [String: String]])
        let here = L10n.locale.identifier.hasPrefix("es") ? "es" : "en"
        func filled(_ text: String?, _ values: [String: String?]) -> String? {
            values.reduce(text) { text, value in
                text?.replacingOccurrences(of: "{\(value.key)}", with: value.value ?? "?")
            }
        }
        for spoken in SpokenLanguage.languages {
            let values = ["words": "9", "sentence": examples["sentence"]?[spoken], "carbs": examples["carbs"]?[spoken]]
            for reason in Why.allCases {
                #expect(
                    SaidText.why(Unclear(why: reason, words: "9"), language: spoken)
                        == filled(why[reason.rawValue]?[here], values))
            }
        }
        let rapid = kinds["rapid"]?[here], long = kinds["long"]?[here]
        for reason in OddAmount.allCases {
            let text = odd[reason.rawValue]?[here]
            #expect(SaidText.odd(reason, .rapid, 18) == filled(text, ["amount": "18u", "kind": rapid, "other": long]))
            #expect(SaidText.odd(reason, .long, 4) == filled(text, ["amount": "4u", "kind": long, "other": rapid]))
        }
        // the Spanish of the catalog, whatever this Mac speaks
        let path = try #require(Bundle.module.path(forResource: "es", ofType: "lproj"))
        let spanish = try #require(Bundle(path: path))
        for texts in Array(why.values) + Array(odd.values) + Array(kinds.values) {
            let words = texts.mapValues { $0.replacing(/{\w+}/) { _ in "%@" } }
            let key = try #require(words["en"])
            #expect(spanish.localizedString(forKey: key, value: nil, table: nil) == words["es"])
        }
    }
}
