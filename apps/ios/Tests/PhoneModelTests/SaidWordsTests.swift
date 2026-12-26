// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// What the form says of a sentence that isn't clear is contracts/assistants/sentences/texts.json's, in both languages.
struct SaidWordsTests {
    @Test func theContractsWords() throws {
        let texts = try json(Contracts.url("assistants/sentences/texts.json"))
        let app = URL(filePath: #filePath).appending(path: "../../../App/Texts/Voice.xcstrings")
        let strings = try #require(json(app)["strings"] as? [String: [String: Any]])
        let examples = try #require(texts["examples"] as? [String: [String: String]])
        let kinds = try #require(texts["kinds"] as? [String: [String: String]])
        let filled = [
            "words": "x y", "sentence": examples["sentence"]?["ca"], "carbs": examples["carbs"]?["ca"], "amount": "18u",
            "kind": kinds["rapid"]?["en"], "other": kinds["long"]?["en"],
        ]
        func check(_ said: String, _ text: [String: String]?) throws {
            let text = try #require(text)
            let en = try #require(text["en"]), es = try #require(text["es"])
            #expect(said == filled.reduce(en) { $0.replacing("{\($1.key)}", with: $1.value ?? "?") })
            let entry = try #require(strings[Self.key(en)], "\(en)")
            let table = try #require(entry["localizations"] as? [String: [String: [String: String]]])
            // the same places in the same order in both languages: they need no numbers
            #expect(table["es"]?["stringUnit"]?["value"] == Self.key(es))
        }
        let why = try #require(texts["why"] as? [String: [String: String]])
        #expect(Set(why.keys) == Set(Why.allCases.map(\.rawValue)))
        for reason in Why.allCases {
            try check(SaidWords.why(reason, "x y", in: "ca"), why[reason.rawValue])
        }
        let odd = try #require(texts["odd"] as? [String: [String: String]])
        #expect(Set(odd.keys) == Set(OddAmount.allCases.map(\.rawValue)))
        for reason in OddAmount.allCases { try check(SaidWords.odd(reason, .rapid, "18"), odd[reason.rawValue]) }
    }

    /// Siri and the alerts' fields say the same words: there is one copy.
    @Test func everywhereTheSame() {
        #expect(QuickWords.why(.unknown, "x y") == SaidWords.why(.unknown, "x y", in: "en"))
        #expect(
            QuickWords.odd(Dose(kind: .long, amount: 4, at: 0, odd: OddAmount.otherInsulin.rawValue))
                == "4 units of long-acting? That's what you usually take of rapid")
        #expect(QuickWords.odd(Dose(kind: .long, amount: 4, at: 0)) == nil)
    }

    private static func key(_ text: String) -> String { text.replacing(/\{\w+\}/, with: "%@") }

    private func json(_ url: URL) throws -> [String: Any] {
        try #require(try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }
}
