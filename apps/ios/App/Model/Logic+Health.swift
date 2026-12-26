// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

/// Apple Health: what the screens see.
@Observable
final class HealthDoor {
    /// This version can write there; else the row is greyed with the others of a later one.
    var isHere = false
    /// nil = not known yet.
    var facts: HealthFacts?
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any HealthAsks)?

    /// On brings Apple's own sheet, where the person wasn't asked yet; `.notAllowed` = nothing was allowed, and it stays off.
    func set(on: Bool) async -> Answer {
        #if DEBUG
            if hub == nil { facts?.isOn = on }
        #endif
        return await hub?.set(on: on) ?? .success(())
    }

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {
            let now = Date.now
            var facts = HealthFacts(isOn: true, allowed: Set(HealthKind.allCases))
            facts.written = [
                .glucose: now.addingTimeInterval(-60), .insulin: now.addingTimeInterval(-95 * 60),
                .carbs: now.addingTimeInterval(-26 * 3600),
            ]
            switch scene {
            case .muted: facts = HealthFacts()
            case .low: facts.allowed.remove(.insulin)
            case .veryLow: facts.allowed = []
            case .high: facts = HealthFacts(isRefused: true)
            case .noReadings: facts.failed = now.addingTimeInterval(-600)
            case .newSensor: facts.written = [:]
            case .following: facts.isOn = false
            default: break
            }
            (isHere, self.facts) = (true, facts)
        }
    #endif
}

/// What a person can ask of it.
protocol HealthAsks: AnyObject {
    func set(on: Bool) async -> Answer
}

nonisolated extension LocalizedStringResource {
    static func health(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Health")
    }
}
