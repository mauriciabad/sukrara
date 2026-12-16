// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import SukraraApp

/// The infusion sets' words and drawings, and what *My infusion sets* does to the one she wears (#315).
struct SetPicturesTests {
    @Test func everySetHasItsDrawing() {
        for s in SetCatalog.sets { #expect(SetTypeLook.picture(s.id, mine: []) != nil, "\(s.id)") }
        for look in SetCatalog.customLooks { #expect(SetTypeLook.picture(look: look) != nil, "\(look)") }
        #expect(SetTypeLook.picture("set3", mine: []) == nil)
    }

    @Test func aSetThisMacCantNameKeepsItsDays() {
        let hers = [MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "grip")]
        func entry(_ id: String?, _ days: Int?) -> Treatment {
            Treatment(k: .site, a: 0, t: 0, u: 0, o: .mac, st: id, sd: days)
        }
        #expect(SetTypeLook.entry(entry("minimed-extended", 7), mine: []) == "Set changed · Extended, 7 days")
        #expect(SetTypeLook.entry(entry(hers[0].id, 4), mine: hers) == "Set changed · The blue one, 4 days")
        #expect(SetTypeLook.entry(entry(hers[0].id, 4), mine: []) == "Set changed · 4 days")
        #expect(SetTypeLook.entry(entry("extended", 7), mine: []) == "Set changed · 7 days")
        #expect(SetTypeLook.entry(entry(nil, nil), mine: []) == "Set changed")
        #expect(SetTypeLook.name(hers[0].id, mine: []) == "Infusion set")
    }

    /// One custom set: her own name and drawing for it on the Pump page, the card and the Treatments list, never
    /// *Infusion set* and the plain mark. (The Mac reminds of no set: the phone does.)
    @Test func aCustomSetIsHersEverywhere() {
        let blue = MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "pod")
        let params = PumpParams(zone: TimeZone(identifier: "UTC")!, sets: SetConfig([blue]))
        let now: Int64 = 1_765_900_000
        var pump = PumpState()
        pump.status = PumpStatus(t: now, model: "minimed_780g")
        let start = now - 2 * 86_400
        let sites = [SiteEntry(t: start, type: blue.id, days: 4)]
        // the Pump page
        let worn = PumpCard.site(pump, now: now, params: params, sites: sites)
        #expect(worn?.lifeDays == 4)
        #expect(SetTypeLook.name(worn?.type, mine: params.sets.sets) == "The blue one")
        #expect(SetTypeLook.picture(worn?.type, mine: params.sets.sets) != nil)
        // the card: a pod's badge, as she drew it
        let badge = PumpCard.parts(pump, now: now, params: params, sites: sites).first { $0.kind == .site }
        #expect(badge?.look == .pod)
        // the Treatments list
        let entry = Treatment(k: .site, a: 0, t: start, u: 0, o: .mac, st: blue.id, sd: 4)
        #expect(TreatmentsView.title(entry, mine: [blue]) == "Set changed · The blue one, 4 days")
    }
}
