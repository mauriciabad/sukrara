// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The sensors' catalogue on the Mac: the contract's, and nothing in it against what the Mac knows of a sensor's life
/// (Android's `SensorCatalogTest` holds it to the families Android reads).
@Suite struct SensorCatalogTests {
    @Test func theCodeIsTheContract() throws {
        let data = try Data(contentsOf: Contracts.url("sensor/sensors.json"))
        let json = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        #expect(json["looks"] as? [String] == SensorLook.allCases.map(\.rawValue))
        let sensors = try #require(json["sensors"] as? [[String: Any]])
        #expect(sensors.count == SensorCatalog.sensors.count)
        for (s, c) in zip(sensors, SensorCatalog.sensors) {
            #expect(s["id"] as? String == c.id)
            #expect(s["name"] as? String == c.name)
            #expect(s["days"] as? Int == c.days, "\(c.id)")
            #expect(s["look"] as? String == c.look.rawValue, "\(c.id)")
            #expect(s["status"] as? String == c.sale.rawValue, "\(c.id)")
            #expect(SensorCatalog.brands.contains { $0.id == c.brand }, "\(c.id)")
        }
    }

    /// What is on sale lasts a length the person can set, on every source it can come through, as *Lasts* offers it.
    @Test func everyLengthCanBeSet() throws {
        for kind in SourceKind.allCases {
            guard let format = kind.wear?.format else { continue }
            let choices = SensorCatalog.choices(kind.rawValue)
            #expect(!choices.isEmpty)
            for s in choices {
                let minutes = Double(try #require(s.days, "\(s.id)")) * 1440
                #expect(format.coerce(minutes) == minutes, "\(s.id) through \(kind)")
            }
        }
    }

    @Test func aMakersSourceOffersItsOwnSensors() {
        #expect(
            SensorCatalog.choices("miniMed").map(\.id) == ["instinct", "simplera-sync", "guardian-4", "guardian-3"])
        #expect(Set(SensorCatalog.choices("libreLinkUp").map(\.brand)) == ["Abbott"])
        let any = SensorCatalog.choices("nightscout")
        #expect(any.contains { $0.id == "dexcom-g7" } && !any.contains { $0.sale == .upcoming })
        #expect(SensorCatalog.of("libre-3")?.look == .libre3 && SensorCatalog.of("") == nil)
    }
}
