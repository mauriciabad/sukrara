// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore

/// The last day's alerts of this iPhone, and what was done about them: what the alert rules leave to be listed
/// (`AlertController.onNote`). It is written down after the alert has rung, and no rule reads it.
@Observable
final class PastAlerts {
    nonisolated struct Kept: Codable, Equatable, Sendable {
        /// Whose glucose they were about (`SourceNews.history`).
        var of: String?
        /// Oldest first, as they happened.
        var notes: [AlertNote] = []
    }

    private var kept: Kept

    static let window: TimeInterval = 24 * 3600
    /// A night at the edge of a level brings many.
    static let most = 200

    @ObservationIgnored private var file: KeptFile<Kept>
    @ObservationIgnored private let clock: any TimeSource
    /// Keeps iOS from stopping the app while a line is written (`LiveLogic.hold`).
    @ObservationIgnored private let hold: (String) -> @Sendable () -> Void
    @ObservationIgnored private var writing: Task<Void, Never>?
    @ObservationIgnored private var isUnwritten = false

    init(
        _ file: URL, clock: any TimeSource, hold: @escaping (String) -> @Sendable () -> Void = { _ in {} }
    ) {
        (self.file, self.clock, self.hold) = (.json(file), clock, hold)
        kept = self.file.read(now: clock.now) ?? Kept()
    }

    /// Those of the last 24 hours, the newest first.
    func lately(at now: Date) -> [AlertNote] {
        kept.notes.filter { $0.at > now.addingTimeInterval(-Self.window) }.reversed()
    }

    func add(_ note: AlertNote) {
        let from = clock.now.addingTimeInterval(-Self.window)
        // what iOS rang while Sukrara was closed is heard later than it was
        let at = kept.notes.lastIndex { $0.at <= note.at }.map { $0 + 1 } ?? 0
        kept.notes.insert(note, at: at)
        kept.notes = Array(kept.notes.filter { $0.at > from }.suffix(Self.most))
        keep()
    }

    /// This glucose is read from here on (nil = nobody's: a sensor that was forgotten may be scanned again). What alerted
    /// before was about somebody else.
    func isAbout(_ history: String?) {
        guard let history, history != kept.of else { return }
        kept = Kept(of: history, notes: kept.of == nil ? kept.notes : [])
        keep()
    }

    // written beside the main thread: the line may come in the moment of a low, which waits for no disk. One that refuses costs a line
    // after a restart, never an alert
    private func keep() {
        isUnwritten = true
        guard writing == nil else { return }
        let release = hold("past alerts")
        writing = Task {
            while isUnwritten {
                isUnwritten = false
                file = await Self.write(kept, to: file, now: clock.now)
                // it couldn't be read until now
                guard let was = file.owed else { continue }
                kept = .joined(was, kept)
                file.taken()
                isUnwritten = true
            }
            writing = nil
            release()
        }
    }

    @concurrent nonisolated private static func write(
        _ kept: Kept, to file: KeptFile<Kept>, now: Date
    ) async -> KeptFile<Kept> {
        var file = file
        _ = try? file.save(kept, now: now)
        return file
    }

    /// All of it is on the disk.
    func settled() async { await writing?.value }
}
