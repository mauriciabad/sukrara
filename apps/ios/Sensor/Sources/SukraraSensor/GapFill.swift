// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How far a sensor's values are known, kept over restarts.
struct SensorProgress: Codable, Equatable {
    /// The newest minute told.
    var newest: Int?
    /// Up to this one nothing is missing that the sensor still had.
    var whole: Int?
}

/// The minutes missed while the sensor was away: its minute values where it still has them, its 5-minute values elsewhere.
/// The two differ a little (the 5-minute ones are smoothed), so no 5-minute value lies among minutes.
struct GapFill {
    private(set) var progress: SensorProgress
    private var minutes: [Int: Int] = [:]
    private var fives: [Int: Int] = [:]
    /// Told after `whole`.
    private var told: Set<Int> = []

    init(_ progress: SensorProgress) {
        self.progress = progress
        if let newest = progress.newest { told = [newest] }
    }

    var isEmpty: Bool { minutes.isEmpty && fives.isEmpty }

    private func isNew(_ minute: Int) -> Bool { minute > (progress.whole ?? -1) && !told.contains(minute) }

    /// The live value of `minute` was told.
    mutating func tell(_ minute: Int) {
        minutes[minute] = nil
        told.insert(minute)
        progress.newest = max(progress.newest ?? 0, minute)
        if progress.whole == minute - 1 { close() }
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
        let whole = told.union(ready.keys)
        let rest = fives.filter { five in
            five.key < now && !(five.key - 2...five.key + 2).contains { whole.contains($0) }
        }
        let out = ready.merging(rest) { a, _ in a }.sorted { $0.key < $1.key }
        told.formUnion(out.map(\.key))
        minutes = minutes.filter { $0.key >= now }
        fives = fives.filter { $0.key >= now }
        return out.map { ($0.key, $0.value) }
    }

    /// The sensor has nothing more for the gap.
    mutating func close() {
        guard let newest = progress.newest else { return }
        progress.whole = newest
        told = told.filter { $0 > newest }
    }
}
