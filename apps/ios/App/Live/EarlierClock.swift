// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The readings left out because this iPhone's clock was set back after them, by their times (#355; Android `EarlierClock`).
/// One stamped before would count as the newest until the clock caught up, and a new one, a low too, would reach neither
/// the alert rules nor the card. Nothing is moved or deleted. Only for a source that this iPhone's clock stamps, its own
/// sensor: any other brings its own times. A time zone or daylight saving changes nothing here.
nonisolated struct EarlierClock: Codable, Equatable, Sendable {
    /// What a new reading may be compared with, for its trend.
    static let near: TimeInterval = 40 * 60
    /// A clock set back by less is a correction (`ClockWatch.tolerance`): no reading of now is further ahead.
    static let tolerance: TimeInterval = 60
    /// Set back by no more than this, the trend goes on over the readings that are left.
    private static let little: TimeInterval = 5 * 60
    /// A reading this young was taken now, also at the very second of one left out.
    private static let justTaken: TimeInterval = 30
    /// A time comes again with a new reading at most this long before it.
    private static let again: TimeInterval = 10 * 60

    /// When the clock was last found set back, by the clock that runs since.
    private var at: Date?
    /// The newest of `ahead`, until the clock has gone well past it.
    private var until: Date?
    /// Later than `at`: their times come again.
    private var ahead: Set<Date> = []
    /// Shortly before `at`: they look taken just now, and are older than that by as much as the clock went back.
    private var close: Set<Date> = []

    func leavesOut(_ t: Date) -> Bool { ahead.contains(t) || close.contains(t) }

    /// The clock went back by `back` (nil = by how much isn't known: the app wasn't running); `times`: those not left out
    /// yet, oldest first.
    mutating func wentBack(_ back: TimeInterval?, _ times: some Collection<Date>, now: Date) {
        let later = times.filter { $0 > now }
        var before = times.filter { $0 <= now && $0 > now.addingTimeInterval(-Self.near) }
        if let back, back <= Self.little, let last = later.last ?? before.last {
            // only those that look as new as the last one is, or newer
            before = before.filter { $0 >= last.addingTimeInterval(-back - Self.tolerance) }
        }
        guard !later.isEmpty || !before.isEmpty else { return }
        at = now
        until = [until, later.last].compactMap(\.self).max()
        ahead.formUnion(later)
        close.formUnion(before)
    }

    /// `t` is the very second of one left out: a new reading takes its place, unless its source only sent the old one again.
    /// True: it counts.
    mutating func takes(_ t: Date, isOther: Bool, now: Date) -> Bool {
        guard leavesOut(t) else { return true }
        guard isOther || (0...Self.justTaken).contains(now.timeIntervalSince(t)) else { return false }
        ahead.remove(t)
        close.remove(t)
        return true
    }

    /// The clock has reached `newest`: what it has gone well past counts again. `times`: those not left out, oldest first.
    mutating func reached(_ newest: Date, _ times: some Collection<Date>) {
        guard let at else { return }
        if newest >= at.addingTimeInterval(Self.near) { close = [] }
        guard let until, newest >= until.addingTimeInterval(Self.near) else { return }
        // put forward past them, their times didn't come again: they are the only readings of theirs
        let covered = times.last { $0 >= at && $0 <= until } ?? at
        ahead = ahead.filter { $0 <= covered.addingTimeInterval(Self.again) }
        self.until = nil
    }

    /// Those from before `oldest` aren't looked at any more.
    mutating func forget(before oldest: Date) {
        ahead = ahead.filter { $0 >= oldest }
        close = close.filter { $0 >= oldest }
    }
}
