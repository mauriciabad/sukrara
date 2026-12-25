// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The life of the Live Activity, as far as it can be said without iOS: how old it is, and whether the person swiped it
/// away.
///
/// A swipe means "not now": opening Sukrara, which starts one otherwise, doesn't bring it back for as long as it would have
/// lived, unless the person asks for it in Settings › Live Activity. iOS says the same word (*dismissed*) of what it took
/// away itself: one that had ended hours ago, all of them when they are turned off, and each at an update of the app. None
/// of these is a swipe.
nonisolated struct ActivityLife: Codable, Equatable, Sendable {
    /// Its age at which opening Sukrara replaces it, at which it is ended before iOS does, and the most iOS gives it.
    static let old: TimeInterval = 3600
    static let ends: TimeInterval = 7 * 3600 + 45 * 60
    static let longest: TimeInterval = 8 * 3600

    /// The one that runs, as far as is known here.
    private(set) var running: String?
    private var started: Date?
    private var build: String?
    private(set) var swept: Date?

    func age(at now: Date) -> TimeInterval { started.map { now.timeIntervalSince($0) } ?? .infinity }

    /// Until when it stays away; nil = it doesn't.
    func staysAway(at now: Date) -> Date? {
        swept.map { $0.addingTimeInterval(Self.longest) }.flatMap { $0 > now ? $0 : nil }
    }

    mutating func started(_ id: String, at now: Date, build: String) {
        self = ActivityLife(running: id, started: now, build: build)
    }

    /// Ended by Sukrara: what becomes of it says nothing any more.
    mutating func ended() { running = nil }

    /// iOS says these were dismissed; `isAllowed`: Live Activities are on for Sukrara.
    mutating func look(dismissed: [String], isAllowed: Bool, build: String, at now: Date) {
        guard isAllowed, build == self.build, age(at: now) < Self.ends else { return running = nil }
        guard let running, dismissed.contains(running) else { return }
        self.running = nil
        swept = now
    }

    /// The person wants it back.
    mutating func broughtBack() { swept = nil }
}
