// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// Apple Health, as the screens know it: plain values. `HealthWriter` (App/Live) fills them.

/// What Sukrara writes into Apple Health. The person allows each one there.
nonisolated enum HealthKind: String, Codable, CaseIterable, Sendable { case glucose, insulin, carbs }

/// Whether one's own glucose, insulin and carbs go into Apple Health, and if not, why.
nonisolated struct HealthFacts: Equatable, Sendable {
    var isOn = false
    /// What Health lets Sukrara write now. The person changes it there, at any moment.
    var allowed: Set<HealthKind> = []
    /// No app can use Health on this iPhone: a company or a school that manages it doesn't allow it.
    var isBlocked = false
    /// It was turned on here, and Health allowed nothing: it stayed off.
    var isRefused = false
    /// When something of each went in last.
    var written: [HealthKind: Date] = [:]
    /// The last try failed then: tried again by itself.
    var failed: Date?

    enum State: Equatable, Sendable {
        case off, refused, blocked
        /// On, and Health allows nothing any more: nothing goes in until it does.
        case notAllowed
        case failing(since: Date)
        /// On, and nothing went in yet.
        case waiting
        case written(Date)
    }

    var state: State {
        if isBlocked { return .blocked }
        guard isOn else { return isRefused ? .refused : .off }
        if allowed.isEmpty { return .notAllowed }
        if let failed { return .failing(since: failed) }
        return written.values.max().map(State.written) ?? .waiting
    }

    /// On, and Health doesn't take these: the rest goes in.
    var missing: [HealthKind] { isOn ? HealthKind.allCases.filter { !allowed.contains($0) } : [] }
}
