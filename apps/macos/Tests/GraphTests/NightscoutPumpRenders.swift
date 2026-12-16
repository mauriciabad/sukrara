// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// Pictures of a Nightscout site's pump card for a person to look at (docs/54 I1; not a test of pixels): with
/// `NS_PUMP_IN=<dir>` holding one folder per site saved from a fake Nightscout (synthetic data, never a person's site:
/// `devicestatus.json`, `treatments.json`, `newest.json`, `profile.json`, `entries.json` as the source asks for them) and
/// `PUMP_CHART_OUT=<dir>`, each site goes the app's way (`NightscoutPump.read` → the pump hub → `PumpCard`) and is drawn
/// on the menu bar card, light and dark.
@Suite struct NightscoutPumpRenders {
    static let input = ProcessInfo.processInfo.environment["NS_PUMP_IN"]

    func list(_ url: URL) -> [[String: Any]] {
        (try? Data(contentsOf: url)).flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [[String: Any]] } ?? []
    }

    @Test(.enabled(if: input != nil && PumpChartRenders.out != nil)) func pictures() throws {
        let root = URL(fileURLWithPath: Self.input!)
        for site in try FileManager.default.contentsOfDirectory(atPath: root.path).sorted() {
            let dir = root.appending(path: site)
            let statuses = list(dir.appending(path: "devicestatus.json"))
            let treatments = list(dir.appending(path: "treatments.json")) + list(dir.appending(path: "newest.json"))
            let profile = (try? Data(contentsOf: dir.appending(path: "profile.json"))).flatMap {
                (try? JSONSerialization.jsonObject(with: $0)) as? [String: Any]
            }
            let entries = list(dir.appending(path: "entries.json"))
            guard let newestMs = entries.compactMap({ ($0["date"] as? NSNumber)?.doubleValue }).max() else { continue }
            let now = Int64(newestMs / 1000) + 60
            guard
                let read = NightscoutPump.read(statuses: statuses, treatments: treatments, profile: profile, now: now)
            else { continue }
            var hub = PumpHub()
            hub.attach(read.info)
            hub.apply(read.update, from: read.info.id, now: now)
            let state = hub.state(now, glucose: PumpGlucose(source: .nightscout, site: read.info.id))
            let card = PumpCard.of(state, now: now, boluses: [])
            let readings = entries.compactMap { e -> GraphReading? in
                guard let ms = (e["date"] as? NSNumber)?.doubleValue, let v = (e["sgv"] as? NSNumber)?.doubleValue
                else { return nil }
                return GraphReading(t: ms / 1000, v: v, rate: nil)
            }.sorted { $0.t < $1.t }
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
                    name: "mac-nightscout-\(site)-\(dark ? "dark" : "light")")
            }
        }
    }
}
