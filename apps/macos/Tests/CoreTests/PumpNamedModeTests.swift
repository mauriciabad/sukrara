// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The pumps' modes a person can name (contracts/pump/words.json), as Android's `PumpWordsTest` binds them.
@Suite struct PumpNamedModeTests {
    static var file: [String: Any] {
        guard let data = try? Data(contentsOf: Contracts.url("pump/words.json")),
            let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else { return [:] }
        return o
    }
    static func list(_ key: String) -> [[String: Any]] { file[key] as? [[String: Any]] ?? [] }

    @Test func theModesAreTheContracts() {
        let modes = Self.list("modes")
        #expect(modes.map { $0["id"] as? String } == PumpNamedMode.allCases.map(\.rawValue))
        #expect(modes.map { $0["kind"] as? String } == PumpNamedMode.allCases.map(\.kind.rawValue))
        #expect(modes.map { $0["on"] as? [String] } == PumpNamedMode.allCases.map(\.on))
        for source in Self.list("sources") {
            guard let id = source["id"] as? String else { continue }
            let parts = (source["parts"] as? [String]).map { Set($0.compactMap(PartKind.init)) }
            #expect(PumpNamedMode.parts(id) == parts ?? Set(PartKind.allCases), "\(id)")
        }
    }

    @Test func aPumpHasItsOwnModesOnly() {
        func source(_ id: String, system: String? = nil) -> PumpSourceInfo {
            PumpSourceInfo(
                id: id, model: nil, algorithm: .unknown,
                caps: PumpCaps(
                    liveRate: false, separatesAutoBoluses: false, sendsIob: true, sendsMinus: false, sendsMax: false,
                    liveBolus: false), rank: .online, everyS: 300, delayS: 60, system: system)
        }
        #expect(PumpNamedMode.of(source("minimed"), model: "minimed_780g") == [.tempTarget])
        #expect(PumpNamedMode.of(source("nightscout:1"), model: "tandem_tslim_x2") == [.exercise, .sleep])
        // AAPS's modes are AAPS's, whatever pump it drives
        #expect(PumpNamedMode.of(source("aaps"), model: "omnipod_dash") == [.activity, .hypo, .eatingSoon])
        #expect(PumpNamedMode.of(source("nightscout:1", system: "aaps"), model: "dana_i").count == 3)
        // not known: whatever names arrive
        #expect(PumpNamedMode.of(source("nightscout:1"), model: nil).isEmpty)
    }
}
