// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// The infusion sets' words and drawings, and what *My infusion sets* does to the one she wears (#315).
struct SetPicturesTests {
    @Test func everySetHasItsDrawing() {
        for s in SetCatalog.sets { #expect(SetTypeLook.picture(s.id) != nil, "\(s.id)") }
        for look in SetCatalog.customLooks { #expect(SetTypeLook.picture(look: look) != nil, "\(look)") }
        #expect(SetTypeLook.picture("set3") == nil)
    }

    @Test func aSetThisMacCantNameKeepsItsDays() {
        let hers = [MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "grip")]
        func entry(_ id: String?, _ days: Int?) -> Treatment {
            Treatment(k: .site, a: 0, t: 0, u: 0, o: .mac, st: id, sd: days)
        }
        #expect(SetTypeLook.entry(entry("minimed-extended", 7)) == "Set changed · Extended, 7 days")
        #expect(SetTypeLook.entry(entry(hers[0].id, 4), mine: hers) == "Set changed · The blue one, 4 days")
        #expect(SetTypeLook.entry(entry(hers[0].id, 4)) == "Set changed · 4 days")
        #expect(SetTypeLook.entry(entry("extended", 7)) == "Set changed · 7 days")
        #expect(SetTypeLook.entry(entry(nil, nil)) == "Set changed")
        #expect(SetTypeLook.name(hers[0].id) == "Infusion set")
    }
}
