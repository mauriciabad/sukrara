// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A history's readings together with those its source keeps by itself: a Nightscout site's years are read once, into the
/// source's own files, and never copied. Only to look back; the hub's own reading of a moment goes first, and what is
/// written goes to the hub's.
nonisolated struct WithOlder: ReadingsStoring {
    let own: any ReadingsStoring
    let older: any ReadingsStoring

    func load(since: Date) async throws -> [Reading] { try await load(from: since, to: .distantFuture) }

    func load(from: Date, to: Date) async throws -> [Reading] {
        let mine = try await own.load(from: from, to: to)
        // one file that can't be read takes nothing from the other's
        return ImportRules.joined(mine, (try? await older.load(from: from, to: to)) ?? [])
    }

    func oldest() async throws -> Date? {
        [try await own.oldest(), try? await older.oldest()].compactMap(\.self).min()
    }

    func merge(_ readings: [Reading]) async throws { try await own.merge(readings) }
    func correct(_ readings: [Reading]) async throws { try await own.correct(readings) }
    func remove(_ wrong: TakenAhead.Wrong) async throws { try await own.remove(wrong) }
    func removeAll() async throws { try await own.removeAll() }
    var issue: StoreIssue? { get async { await own.issue } }
}
