// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// Every `iphone` place of the settings schema (contracts/settings/settings.json) is where the app keeps it, and what the app
/// keeps for a person to set has its row.
struct SettingsSchemaTests {
    private struct Place { let id: String, key: String, path: String?, preset: Any? }

    private func places(_ store: String) throws -> [Place] {
        let data = try Data(contentsOf: Contracts.url("settings/settings.json"))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let rows = try #require(root["settings"] as? [[String: Any]])
        return rows.compactMap { row in
            guard let at = row["iphone"] as? [String: Any], at["store"] as? String == store else { return nil }
            return Place(
                id: row["id"] as? String ?? "?", key: at["key"] as? String ?? "", path: at["path"] as? String,
                preset: row["default"])
        }
    }

    private func object(_ data: Data) throws -> [String: Any] {
        try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    @Test func everyStoreIsKnown() throws {
        let data = try Data(contentsOf: Contracts.url("settings/settings.json"))
        let rows = try object(data)["settings"] as? [[String: Any]] ?? []
        let stores = Set(rows.compactMap { ($0["iphone"] as? [String: Any])?["store"] as? String })
        #expect(stores == ["alerts", "look", "sensorEnd", "source", "keychain"])
    }

    @Test func alerts() throws {
        let stored = try object(try AlertSettings().encoded())
        let rows = try places("alerts")
        #expect(!rows.isEmpty)
        for row in rows {
            for kind in row.path?.contains("{kind}") == true ? AlertKind.allCases.map(\.rawValue) : [""] {
                let steps = (row.path ?? "").replacingOccurrences(of: "{kind}", with: kind).split(separator: ".")
                let found = steps.reduce(stored as Any?) { ($0 as? [String: Any])?[String($1)] }
                #expect(found != nil, "\(row.id) \(kind)")
            }
        }
    }

    @Test func look() throws {
        let stored = try object(try JSONEncoder().encode(LookFacts()))
        let rows = try places("look")
        #expect(rows.map(\.id) == ["general.unit"])
        for row in rows { #expect(stored[row.key] as? String == row.preset as? String, "\(row.id)") }
    }

    @Test func sensorEnd() throws {
        let stored = try object(try JSONEncoder().encode(SensorEndSettings()))
        #expect(
            Set(try places("sensorEnd").flatMap { $0.key.split(separator: ",").map(String.init) }) == Set(stored.keys))
    }

    @Test func source() throws {
        var choice = SourceChoice()
        choice.current = .init(person: .yours, kind: .nightscout)
        choice.site = "https://example.com"
        choice.picks = [
            PhoneModel.SourceKind.libreLinkUp.rawValue: "a", PhoneModel.SourceKind.dexcomShare.rawValue: "b",
        ]
        let stored = try object(try JSONEncoder().encode(choice))
        let read = try #require(stored["current"] as? [String: Any])
        for row in try places("source") { #expect((stored[row.key] ?? read[row.key]) != nil, "\(row.id)") }
    }

    @Test func secrets() throws {
        let names = Set(try places("keychain").map(\.key))
        #expect(
            names == [
                MacSettings.nightscoutSecretAccount, MacSettings.libreLinkUpSecretAccount,
                MacSettings.dexcomShareSecretAccount,
            ])
    }
}
