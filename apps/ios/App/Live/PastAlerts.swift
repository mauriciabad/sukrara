// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore

/// The last day's alerts of this iPhone, and what was done about them: what the alert rules leave to be listed
/// (`AlertController.noted`). It is written down after the alert has rung, and no rule reads it.
@Observable
final class PastAlerts {
    /// Oldest first, as they happened.
    private(set) var notes: [AlertNote] = []

    static let window: TimeInterval = 24 * 3600
    /// A night at the edge of a level brings many.
    static let most = 200

    @ObservationIgnored private let file: URL
    @ObservationIgnored private let clock: any TimeSource

    init(_ file: URL, clock: any TimeSource) {
        self.file = file
        self.clock = clock
        notes = (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode([AlertNote].self, from: $0) } ?? []
    }

    /// Those of the last 24 hours, the newest first.
    func lately(at now: Date) -> [AlertNote] {
        notes.filter { $0.at > now.addingTimeInterval(-Self.window) }.reversed()
    }

    func add(_ note: AlertNote) {
        let from = clock.now.addingTimeInterval(-Self.window)
        // what iOS rang while Sukrara was closed is heard later than it was
        let at = notes.lastIndex { $0.at <= note.at }.map { $0 + 1 } ?? 0
        notes.insert(note, at: at)
        notes = Array(notes.filter { $0.at > from }.suffix(Self.most))
        keep()
    }

    /// Somebody else's glucose is read from here on: what alerted before was about another person.
    func forget() {
        guard !notes.isEmpty else { return }
        notes = []
        keep()
    }

    // a disk that refuses costs a line after a restart, never an alert
    private func keep() {
        if let data = try? JSONEncoder().encode(notes) { try? StoreFiles.write(data, to: file) }
    }
}
