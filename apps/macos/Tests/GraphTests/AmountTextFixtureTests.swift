// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraGraph

/// A treatment's amount as every surface writes it (`TreatmentMarks.amount` over `AmountText`) against
/// contracts/treatments/amounts.json (#216: a pump's 1.95u is never 2u), in English and Spanish; Android's
/// AmountTextFixtureTest runs the same file.
@Suite struct AmountTextFixtureTests {
    @Test func everyAmountIsWrittenAsTheContractSays() throws {
        let data = try #require(FileManager.default.contents(atPath: Contracts.url("treatments/amounts.json").path))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let cases = try #require(root["cases"] as? [[String: Any]])
        #expect(cases.count >= 10)
        for c in cases {
            let k = c["k"] as! String, a = (c["a"] as! NSNumber).doubleValue, name = c["name"] as! String
            for lang in ["en", "es"] {
                #expect(
                    TreatmentMarks.amount(k: k, a: a, locale: Locale(identifier: lang)) == c[lang] as? String,
                    "\(name) (\(lang))")
            }
        }
    }
}
