// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraGraph

/// Pictures of the Medtrum pump card for a person to look at (docs/54 I5; not a test of pixels): with
/// `EASYVIEW_PUMP=1` and `PUMP_CHART_OUT=<dir>`, the timelines of contracts/sources/medtrum/pump.json go the app's way
/// (`EasyViewPumpMap` → the pump hub → `PumpCard`) and the moment named is drawn on the menu bar card over made-up
/// glucose, light and dark.
@Suite struct EasyViewPumpRenders {
    static let on = ProcessInfo.processInfo.environment["EASYVIEW_PUMP"] == "1"

    /// (picture name, pump.json case index, steps run).
    static let moments: [(String, Int, Int)] = [("live", 0, 1), ("paused", 1, 2), ("occlusion", 2, 3), ("low", 3, 3)]

    @Test(.enabled(if: on && PumpChartRenders.out != nil)) func pictures() throws {
        let data = try Data(contentsOf: Contracts.url("sources/medtrum/pump.json"))
        let doc = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let cases = try #require(doc["cases"] as? [[String: Any]])
        for (name, index, count) in Self.moments {
            let steps = (cases[index]["steps"] as? [[String: Any]] ?? []).prefix(count)
            var hub = PumpHub()
            hub.attach(EasyViewPumpMap.info)
            var memory = EasyViewPumpMemory()
            var now: Int64 = 0
            for step in steps {
                let (u, m) = EasyViewPumpMap.update(step["pump_status"] as? [String: Any] ?? [:], memory: memory)
                memory = m
                guard let u, let t = u.status?.t else { continue }
                now = t + 60
                hub.apply(u, from: EasyViewPumpMap.info.id, now: now)
            }
            let card = PumpCard.of(hub.state(now, glucose: nil, madeUp: [EasyViewPumpMap.info.id]), now: now)
            let readings = stride(from: now - 6 * 3600, through: now - 60, by: 300).map { t in
                GraphReading(t: TimeInterval(t), v: 135 + 35 * sin(Double(t % 21_600) / 21_600 * 2 * .pi))
            }
            for dark in [false, true] {
                var cfg = GraphConfig()
                cfg.hours = 6
                let size = CGSize(width: 340, height: 196)
                let cd = CardData(readings: readings, marks: [], now: TimeInterval(now), pump: card)
                guard
                    let img = GlucoseCard.image(
                        surface: .menubarCard, size: size, config: cfg, data: cd, unit: .mgdl, dark: dark, scale: 3,
                        words: .en)
                else { continue }
                PumpChartRenders.paste(
                    [(img, size, "")], vertical: false, dark: dark,
                    name: "mac-easyview-\(name)-\(dark ? "dark" : "light")")
            }
        }
    }
}
