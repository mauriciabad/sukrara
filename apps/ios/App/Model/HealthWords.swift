// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Why nothing of this iPhone's glucose goes into Apple Health, whatever the switch says.
nonisolated enum HealthLock: Equatable, Sendable {
    /// It is somebody else's.
    case theirs
    /// It is yours, from your other phone, which can write it itself.
    case otherPhone
}

nonisolated extension SourceFacts {
    var healthLock: HealthLock? { person == .theirs ? .theirs : isLinked ? .otherPhone : nil }
}

extension Words {
    static func why(_ lock: HealthLock) -> LocalizedStringResource {
        switch lock {
        case .theirs: .health("Only your own glucose goes into Health")
        case .otherPhone: .health("Your other phone has the sensor: turn it on there")
        }
    }

    static func name(_ kind: HealthKind) -> LocalizedStringResource {
        switch kind {
        case .glucose: .health("Glucose")
        case .insulin: .health("Insulin")
        case .carbs: .health("Carbs")
        }
    }

    /// The row in Settings.
    static func healthLine(_ facts: HealthFacts?, _ lock: HealthLock?) -> LocalizedStringResource {
        guard let facts else { return .health("Glucose, insulin and carbs, for your other apps") }
        if facts.isOn, lock != nil { return .health("Paused") }
        return switch facts.state {
        case .off, .refused: .health("Glucose, insulin and carbs, for your other apps")
        case .blocked, .notAllowed: .health("Not allowed")
        case .failing: .health("Didn’t work, trying again")
        case .waiting, .written: .health("On")
        }
    }

    /// Under the switch; nil = nothing to say.
    static func underHealthSwitch(_ facts: HealthFacts, _ lock: HealthLock?, now: Date) -> String? {
        if facts.isOn, let lock {
            return switch lock {
            case .theirs: String(localized: .health("Paused: only your own glucose goes into Health"))
            case .otherPhone: String(localized: .health("Paused: your other phone has the sensor"))
            }
        }
        return switch facts.state {
        case .off, .refused, .blocked, .notAllowed: nil
        case .waiting: String(localized: .health("Waiting for a reading"))
        case .written(let at): String(localized: .health("Last written: \(moment(at, now: now))"))
        case .failing(let since):
            String(
                localized: .health("Health didn’t take it: \(moment(since, now: now)). Sukrara tries again by itself.")
            ).oneStop
        }
    }

    /// What only the person can put right, in Health.
    static func healthNeed(_ facts: HealthFacts, _ lock: HealthLock?) -> LocalizedStringResource? {
        guard lock == nil else { return nil }
        return switch facts.state {
        case .refused: .health("Health didn’t allow it, so it stays off")
        case .notAllowed: .health("Health doesn’t allow it any more")
        case .off, .blocked: nil
        case .waiting, .written, .failing: facts.missing.isEmpty ? nil : .health("Health doesn’t allow everything")
        }
    }

    static func health(_ facts: HealthFacts, _ kind: HealthKind, now: Date) -> String {
        guard facts.allowed.contains(kind) else { return String(localized: .health("Not allowed")) }
        return facts.written[kind].map { moment($0, now: now) } ?? String(localized: .health("None yet"))
    }
}
