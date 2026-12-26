// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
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
        let numbers = try #require(root["numbers"] as? [String: [String: Any]])
        return rows.compactMap { row in
            guard let at = row["iphone"] as? [String: Any], at["store"] as? String == store else { return nil }
            return Place(
                id: row["id"] as? String ?? "?", key: at["key"] as? String ?? "", path: at["path"] as? String,
                // a list is kept as the text that every file has of it
                preset: (row["default"] as? [Any]).map { $0.map { "\($0)" }.joined(separator: ",") } ?? row["default"]
                    ?? (row["number"] as? String).flatMap { numbers[$0]?["default"] })
        }
    }

    private func object(_ data: Data) throws -> [String: Any] {
        try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    /// `sending` is written by Android's uploader: `LibreViewWholeWayTests` has its keys.
    @Test func everyStoreIsKnown() throws {
        let data = try Data(contentsOf: Contracts.url("settings/settings.json"))
        let rows = try object(data)["settings"] as? [[String: Any]] ?? []
        let stores = Set(rows.compactMap { ($0["iphone"] as? [String: Any])?["store"] as? String })
        // iOS keeps a widget's own choices with it (`WidgetChoices`)
        #expect(
            stores.isSuperset(of: [
                "alerts", "look", "activity", "sensorEnd", "sensorCalendar", "settings", "source", "running", "pump",
                "pumpCare",
                "keychain", "sharing",
                "health", "pens", "sending", "sendingNightscout", "sendingTidepool", "widget",
            ]))
    }

    @Test func alerts() throws {
        var settings = AlertSettings()
        // an alert keeps a sound only once it has one of its own
        for kind in AlertKind.allCases { settings.sounds.kinds[kind.rawValue] = "soft" }
        let stored = try object(try settings.encoded())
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

    /// The unit, what the card's pages change (`GraphConfig` and its `Bands`), each starting as the schema says, and what the Live
    /// Activity has of its own.
    @Test func look() throws {
        var own = LookFacts()
        #expect(own.activity == nil)
        own.place = PlaceOverrides(
            hours: 3, slots: 1, sensor: false, set: false, reservoir: true, battery: false)
        let place = try #require(try object(try JSONEncoder().encode(own))["activity"] as? [String: Any])
        #expect(Set(try places("activity").map(\.key)) == Set(place.keys))
        let stored = try object(try JSONEncoder().encode(LookFacts()))
        let config = try #require(stored["config"] as? [String: Any])
        let bands = try #require(config["bands"] as? [String: Any])
        let rows = try places("look")
        #expect(rows.count == 52)
        for row in rows {
            // said once somebody chooses it, and then by whose glucose it is
            if row.id == "source.sensorLook" { continue }
            // nothing until somebody chooses: the watch keeps what it has then
            if row.id == "watch.opensOn" {
                #expect(stored[row.key] == nil && row.preset as? String == WatchOpensOn.overview.rawValue)
                var chosen = LookFacts()
                chosen.watchOpensOn = .number
                #expect(try object(try JSONEncoder().encode(chosen))[row.key] as? String == "number")
                continue
            }
            // kept in the card's own way: what every file says of it starts as the schema says
            if let text = LookText.all.first(where: { $0.id == row.id }) {
                #expect(row.preset == nil || text.read(GraphConfig()) == "\(row.preset ?? "")", "\(row.id)")
                #expect(row.key == "slots" || config[row.key] != nil, "\(row.id)")
                continue
            }
            if let one = LookPump.values(GraphConfig()).first(where: { $0.id == row.id }) {
                #expect(one.value as? NSNumber == row.preset as? NSNumber && row.preset != nil, "\(row.id)")
                #expect(config[row.key] != nil, "\(row.id)")
                continue
            }
            if let hours = LookHours.all.first(where: { $0.id == row.id }) {
                #expect(hours.read(GraphConfig()) == (row.preset as? NSNumber)?.doubleValue, "\(row.id)")
                continue
            }
            let folder =
                row.id.hasPrefix("graph.band.")
                ? bands : row.id.hasPrefix("graph.") || row.id == "sensor.countdownHours" ? config : stored
            let kept = try #require(folder[row.key], "\(row.id)")
            let preset = try #require(row.preset, "\(row.id)")
            #expect("\(kept)" == "\(preset)", "\(row.id)")
        }
    }

    /// Whatever a page can choose comes back from its text, and what isn't one of the values changes nothing.
    @Test func texts() {
        var config = GraphConfig()
        config.resetMetrics()
        (config.arrows, config.trend, config.trendSame) = (.stacked, .quick, .on)
        (config.mainLeft, config.temporaryBefore, config.metricsSmaller) = (true, true, true)
        config.slots = GraphConfig.defaultSlots.reversed()
        config.pump.statuses = [.paused]
        (config.pump.line, config.pump.bands) = ([.stopped, .paused, .holding], [.stopped, .sleep])
        (config.pump.shape, config.pump.reservoir, config.pump.battery) = (.cookie, .time, .units)
        config.pump.modeNames = [.less: "Gym"]
        config.ringOrder.reverse()
        (config.lines, config.marks) = (
            [80, 140], config.marks.setting("carbs", "amount", true).setting("note", "point", false)
        )
        var read = GraphConfig()
        for text in LookText.all {
            #expect(text.take(&read, text.read(config)), "\(text.id)")
            let before = read
            if text.id != "pump.statusMetrics" { #expect(!text.take(&read, "?"), "\(text.id)") }
            #expect(read == before)
        }
        #expect(read == config)
    }

    @Test func sensorEnd() throws {
        let stored = try object(try JSONEncoder().encode(SensorEndSettings()))
        #expect(
            Set(try places("sensorEnd").flatMap { $0.key.split(separator: ",").map(String.init) }) == Set(stored.keys))
    }

    @Test func health() throws {
        let stored = try object(try JSONEncoder().encode(KeptHealth()))
        for row in try places("health") { #expect(stored[row.key] as? Bool == false, "\(row.id)") }
    }

    /// *Automatic Detection* of an insulin pen's doses, each starting as the schema says.
    @Test func pens() throws {
        let stored = try object(try JSONEncoder().encode(PenSettings()))
        let rows = try places("pens")
        #expect(Set(rows.map(\.key)) == Set(stored.keys))
        for row in rows { #expect("\(stored[row.key] ?? "")" == "\(row.preset ?? "?")", "\(row.id)") }
    }

    /// What Settings keeps for itself.
    @Test func settings() throws {
        let kept = KeptSettings(levelsConfirmed: .now, searches: ["low"])
        let stored = try object(try JSONEncoder().encode(kept))
        for row in try places("settings") { #expect(stored[row.key] != nil, "\(row.id)") }
    }

    @Test func sensorCalendar() throws {
        let stored = try object(try JSONEncoder().encode(SensorCalendar.Kept()))
        for row in try places("sensorCalendar") { #expect(stored[row.key] as? Bool == false, "\(row.id)") }
    }

    @Test func running() throws {
        let stored = try object(try JSONEncoder().encode(RunningSettings()))
        let rows = try places("running")
        #expect(Set(rows.map(\.key)) == Set(stored.keys))
        for row in rows { #expect(stored[row.key] as? String == row.preset as? String, "\(row.id)") }
        #expect(SayUnlooked.allCases.map(\.rawValue) == ["off", "h1", "h2", "h4", "h8"])
    }

    @Test func sharing() throws {
        let kept = KeptSharing(isOn: true, every: 5, nearby: true)
        let stored = try object(try JSONEncoder().encode(kept))
        let rows = try places("sharing")
        #expect(rows.count == 3)
        for row in rows { #expect(stored[row.key] != nil, "\(row.id)") }
    }

    @Test func source() throws {
        var choice = SourceChoice()
        choice.current = .init(person: .yours, kind: .nightscout)
        choice.site = "https://example.com"
        choice.careLinkCountry = "ES"
        choice.jugglucoAddress = ""
        choice.nightscoutTreatments = false
        choice.picks = [
            PhoneModel.SourceKind.libreLinkUp.rawValue: "a", PhoneModel.SourceKind.dexcomShare.rawValue: "b",
        ]
        let stored = try object(try JSONEncoder().encode(choice))
        let read = try #require(stored["current"] as? [String: Any])
        for row in try places("source") { #expect((stored[row.key] ?? read[row.key]) != nil, "\(row.id)") }
    }

    @Test func pump() throws {
        let stored = try object(try JSONEncoder().encode(PumpChoice()))
        #expect(Set(try places("pump").map(\.key)) == Set(stored.keys))
    }

    @Test func pumpCare() throws {
        let stored = try object(try JSONEncoder().encode(KeptPumpCare()))
        #expect(Set(try places("pumpCare").map(\.key)) == Set(stored.keys))
        for row in try places("pumpCare") where row.preset != nil && row.id != "pump.sets" {
            #expect("\(try #require(stored[row.key]))" == "\(try #require(row.preset))", "\(row.id)")
        }
    }

    @Test func secrets() throws {
        let names = Set(try places("keychain").map(\.key))
        #expect(
            names == [
                MacSettings.nightscoutSecretAccount, MacSettings.libreLinkUpSecretAccount,
                MacSettings.dexcomShareSecretAccount, MacSettings.careLinkSecretAccount,
                MacSettings.easyViewSecretAccount, MacSettings.jugglucoSecretAccount,
            ])
    }
}
