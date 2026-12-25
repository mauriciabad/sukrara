// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraCore
@testable import SukraraGraph

/// The settings another Sukrara mirrors (PROTOCOL-v2 "Settings"), each of their numbers once far out of all sense: the rules
/// and the card take each at what it can be, and the app goes on.
@Suite(.serialized) struct OddSettingsTests {
    /// Every mirrored row at its default, a list or a text with a number in it where it has one; a row per kind as *low*'s.
    static func full() throws -> [String: Any] {
        let rows = try #require(OddNumbersTests.json("settings/settings.json")["settings"] as? [[String: Any]])
        var root: [String: Any] = [:]
        func put(_ value: Any, _ path: ArraySlice<String>, _ into: inout [String: Any]) {
            guard let key = path.first else { return }
            if path.count == 1 { return into[key] = value }
            var inner = into[key] as? [String: Any] ?? [:]
            put(value, path.dropFirst(), &inner)
            into[key] = inner
        }
        let texts = [
            "graph.slots": "TIR:604800:0,TIR:2592000:1,GMI:1209600:1", "graph.lines": "100,140",
            "graph.metricsCount": "3",
        ]
        for info in SettingsSpec.settings {
            guard info.mirror, let wire = info.wire, let row = rows.first(where: { $0["id"] as? String == info.id }),
                let value = texts[info.id] ?? row["default"]
                    ?? info.number.flatMap({ SettingsSpec.numbers[$0]?.default })
            else { continue }
            put(value, wire.replacing("{kind}", with: "low").split(separator: ".").map(String.init)[...], &root)
        }
        return root
    }

    @Test func anAbsurdNumberInThemNeverEndsTheApp() throws {
        let good = try Self.full()
        let store = InMemorySettingsStore()
        store.set("wearer", for: MacSettings.settingsFrom)
        func take(_ settings: Any) throws -> (AlertSettings, GraphConfig) {
            let json = String(decoding: try JSONSerialization.data(withJSONObject: settings), as: UTF8.self)
            let wearer = try #require(WearerSettings(json: json, wearer: "Ana"))
            return (AlertSettings().inUse(from: .wearer, wearer: wearer), .load(from: store, wearer: wearer))
        }
        let base = try take(good)
        #expect(base.0.night.from == 1320)
        #expect(base.1.lines == [100, 140])
        // a night of four hours, most of it before now: both of its hours count
        let now = 1_792_000_000.0
        let readings = (0..<36).map { i in
            Reading(t: Date(timeIntervalSince1970: now - Double(36 - i) * 300), mgdl: 60 + i * 6)
        }
        var n = 0
        for v in OddNumbers.variants(good) {
            if OddNumbersTests.skips("settings", v.what) { continue }
            OddNumbers.running("settings: \(v.what)")
            let (alerts, graph) = try take(v.message)
            #expect((0..<1440).contains(alerts.night.from) && (0..<1440).contains(alerts.night.to), "\(v.what)")
            let rig = OddNumbersTests.Rig(now)
            rig.alerts.settings(alerts)
            rig.model.graph = graph
            rig.hear(OddNumbersTests.Heard(readings: readings))
            _ = MetricWords.shownRow(graph)
            rig.clock.advance(by: 12 * 3600)
            rig.alerts.tick()
            n += 1
        }
        print("settings: \(n) numbers")
        #expect(n > 100)
    }
}
