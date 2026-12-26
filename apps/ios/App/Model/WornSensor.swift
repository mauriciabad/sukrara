// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Which sensor gives the glucose that shows, and whose word that is; never a guess (docs/FEATURES.md "Which sensor").
nonisolated struct WornSensor: Equatable, Sendable {
    var look = SensorLook.other
    /// A brand's name; nil = nobody has said it.
    var name: String?
    /// The source doesn't say it, so the person can: these.
    var choices: [CatalogSensor] = []
    /// The one the person said.
    var chosen: CatalogSensor?

    var isAsked: Bool { !choices.isEmpty }

    /// `wears`: `LookFacts.wears`.
    static func of(
        _ source: SourceFacts, _ link: LinkFacts, history: String?, wears: [String: String]?
    ) -> WornSensor {
        guard let kind = source.kind else { return WornSensor() }
        switch kind {
        case .sensor: return family("libre3")
        // the phone that reads it says it, and no other word counts
        case .sukrara: return family(link.status?.sensor)
        case .libreLinkUp, .dexcomShare, .careLink, .nightscout, .lanJuggluco:
            let chosen = history.flatMap { SensorCatalog.of(wears?[$0]) }
            return WornSensor(
                look: chosen?.look ?? .other, name: chosen?.name,
                choices: SensorCatalog.choices(kind.catalog),
                chosen: chosen)
        }
    }

    /// A sensor that a Sukrara reads itself, by its family.
    private static func family(_ id: String?) -> WornSensor {
        guard let id, let name = StatusWords.sensor(id) else { return WornSensor() }
        return WornSensor(
            look: SensorCatalog.sensors.first { $0.profile == id }?.look ?? .other, name: name)
    }

    /// Its part in the map of how the glucose arrives; nil = not known.
    var flow: FlowSensor? {
        guard name != nil else { return nil }
        return switch look {
        case .libre3: .libre3
        case .libre2: .libre2
        case .dexcomG7: .dexcomG7
        case .dexcomG6: .dexcomG6
        default: .another
        }
    }
}

nonisolated extension SourceKind {
    /// Its id in the contracts (`contracts/sources`, `contracts/sensor`).
    var catalog: String { self == .careLink ? "miniMed" : rawValue }
}

/// The sensors to choose from: by brand, or the ones a search finds, with those no longer made among them.
nonisolated struct SensorShelf: Equatable, Sendable {
    struct Brand: Equatable, Identifiable, Sendable {
        let id: String
        let name: String
        let sensors: [CatalogSensor]
    }

    let brands: [Brand]

    init(_ choices: [CatalogSensor], chosen: CatalogSensor?, search: String = "") {
        let search = search.trimmingCharacters(in: .whitespaces)
        brands = SensorCatalog.brands.compactMap { id, name in
            let found = choices.filter { sensor in
                guard sensor.brand == id else { return false }
                guard search.isEmpty else {
                    return "\(sensor.name) \(name)".localizedStandardContains(search)
                }
                return sensor.sale == .current || sensor == chosen
            }
            return found.isEmpty ? nil : Brand(id: id, name: name, sensors: found)
        }
    }
}
