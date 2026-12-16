// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// Pictures of the MiniMed source's pump card for a person to look at (docs/54 I2; not a test of pixels): with
/// `CARELINK_PUMP_IN=<dir>` holding display/message answers saved from the fake CareLink (`tools/carelink-probe/fake.py`,
/// synthetic data: `<name>.json`) and `PUMP_CHART_OUT=<dir>`, each answer goes the app's way (`CareLink.display` →
/// `CareLinkPumpMap` → the pump hub → `PumpCard`) and is drawn on the menu bar card, light and dark.
@Suite struct CareLinkPumpRenders {
    static let input = ProcessInfo.processInfo.environment["CARELINK_PUMP_IN"]

    @Test(.enabled(if: input != nil && PumpChartRenders.out != nil)) func pictures() throws {
        let dir = URL(fileURLWithPath: Self.input!)
        let files = try FileManager.default.contentsOfDirectory(atPath: dir.path).filter { $0.hasSuffix(".json") }
            .sorted()
        for name in files {
            let data = try Data(contentsOf: dir.appending(path: name))
            let body = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
            let d = try #require(CareLink.display(body))
            let (u, _) = CareLinkPumpMap.update(d, memory: CareLinkPumpMemory())
            let now = Int64(d.lastUpload) + 60
            var hub = PumpHub()
            hub.attach(CareLinkPumpMap.info)
            if let u { hub.apply(u, from: CareLinkPumpMap.info.id, now: now) }
            let state = hub.state(now, glucose: PumpGlucose(source: .miniMed))
            let boluses = d.treatments.filter { $0.kind == .rapid }.map { (t: Int64($0.t), units: $0.amount) }
            let card = PumpCard.of(state, now: now, boluses: boluses)
            let readings = d.readings.map {
                GraphReading(t: $0.t.timeIntervalSince1970, v: Double($0.mgdl), rate: $0.sensorRate)
            }
            let marks = d.treatments.map {
                GraphMark(t: TimeInterval($0.t), k: $0.kind == .rapid ? "rapid" : "carbs", a: $0.amount, id: $0.id)
            }
            for dark in [false, true] {
                var cfg = GraphConfig()
                cfg.hours = 6
                let size = CGSize(width: 340, height: 196)
                let cd = CardData(readings: readings, marks: marks, now: TimeInterval(now), pump: card)
                guard
                    let img = GlucoseCard.image(
                        surface: .menubarCard, size: size, config: cfg, data: cd, unit: .mgdl, dark: dark, scale: 3,
                        words: .en)
                else { continue }
                PumpChartRenders.paste(
                    [(img, size, "")], vertical: false, dark: dark,
                    name: "mac-carelink-\(name.dropLast(5))-\(dark ? "dark" : "light")")
            }
        }
    }
}
