// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How far a sensor's values are known, kept over restarts.
struct SensorProgress: Codable, Equatable {
    /// Whose minutes these are, a hash of its serial: a sensor forgotten and scanned again goes on where it was.
    var sensor: String?
    /// The newest minute told.
    var newest: Int?
    /// Up to this one nothing is missing that the sensor still had.
    var whole: Int?
    /// Told after `whole`: never told twice, for the two tellings would have slightly different times.
    var told: Set<Int> = []
}

/// The minutes missed while the sensor was away: its minute values where it still has them, its 5-minute values elsewhere.
/// The two differ a little (the 5-minute ones are smoothed), so no 5-minute value lies among minutes.
struct GapFill {
    /// Nothing older is asked for (minutes).
    static let back = 24 * 60

    private(set) var progress: SensorProgress
    private var minutes: [Int: Int] = [:]
    private var fives: [Int: Int] = [:]

    init(_ progress: SensorProgress) { self.progress = progress }

    var isEmpty: Bool { minutes.isEmpty && fives.isEmpty }

    private func isNew(_ minute: Int) -> Bool { minute > (progress.whole ?? -1) && !progress.told.contains(minute) }

    /// The live value of `minute` was told.
    mutating func tell(_ minute: Int) {
        minutes[minute] = nil
        tell([minute])
    }

    private mutating func tell(_ all: [Int]) {
        guard let last = all.max() else { return }
        progress.told.formUnion(all)
        progress.newest = max(progress.newest ?? 0, last)
        if let newest = progress.newest, newest - Self.back > progress.whole ?? 0, progress.told.count > Self.back {
            progress.whole = newest - Self.back
        }
        advance()
    }

    private mutating func advance() {
        guard var whole = progress.whole else { return }
        while progress.told.contains(whole + 1) { whole += 1 }
        progress.whole = whole
        progress.told = progress.told.filter { $0 > whole }
    }

    mutating func add(minute: Int, _ mgdl: Int) {
        if isNew(minute) { minutes[minute] = mgdl }
    }

    mutating func add(five minute: Int, _ mgdl: Int) {
        if isNew(minute) { fives[minute] = mgdl }
    }

    /// What there is to tell of the minutes before `now` (whose own value comes live), oldest first.
    mutating func take(before now: Int) -> [(minute: Int, mgdl: Int)] {
        let ready = minutes.filter { $0.key < now }
        let known = progress.told.union(ready.keys)
        let rest = fives.filter { five in
            five.key < now && !(five.key - 2...five.key + 2).contains { known.contains($0) }
        }
        let out = ready.merging(rest) { a, _ in a }.sorted { $0.key < $1.key }
        minutes = minutes.filter { $0.key >= now }
        fives = fives.filter { $0.key >= now }
        tell(out.map(\.key))
        return out.map { ($0.key, $0.value) }
    }

    /// The sensor has nothing more up to `minute`.
    mutating func close(upTo minute: Int) {
        progress.whole = max(progress.whole ?? 0, minute)
        advance()
    }
}
