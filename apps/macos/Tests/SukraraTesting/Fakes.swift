// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Synchronization

/// A clock tests set and advance. `steady`: it also has the clock that never jumps (`monotonic`), as a Mac does.
public final class FakeClock: TimeSource {
    private let current: Mutex<Date>
    private let slept = Mutex<TimeInterval>(0)
    private let passed: Mutex<TimeInterval?>

    public init(_ start: Date = Date(timeIntervalSince1970: 1_800_000_000), steady: Bool = false) {
        current = Mutex(start)
        passed = Mutex(steady ? 1000 : nil)
    }

    public var now: Date { current.withLock { $0 } }
    public var monotonic: TimeInterval? { passed.withLock { $0 } }

    public func advance(by seconds: TimeInterval) {
        current.withLock { $0 += seconds }
        passed.withLock { if let p = $0 { $0 = p + seconds } }
    }

    /// The person (or macOS) sets the clock forward by `seconds`: no time passes.
    public func set(forward seconds: TimeInterval) { current.withLock { $0 += seconds } }

    /// The Mac sleeps for `seconds`: the clock goes on, nothing runs.
    public func sleep(for seconds: TimeInterval) {
        advance(by: seconds)
        slept.withLock { $0 += seconds }
    }

    public var asleep: TimeInterval? { slept.withLock { $0 } }
}

/// Readings in memory, one per timestamp.
public actor InMemoryReadingsStore: ReadingsStoring {
    private var byTime: [Date: Reading] = [:]

    public init(_ readings: [Reading] = []) {
        for reading in readings { byTime[reading.t] = reading }
    }

    public func load(since: Date) -> [Reading] {
        byTime.values.filter { $0.t >= since }.sorted { $0.t < $1.t }
    }

    public func merge(_ readings: [Reading]) {
        for reading in readings where byTime[reading.t] == nil { byTime[reading.t] = reading }
    }

    public func correct(_ readings: [Reading]) {
        for reading in readings where byTime[reading.t]?.mgdl != reading.mgdl { byTime[reading.t] = reading }
    }

    public func remove(_ wrong: TakenAhead.Wrong) { byTime = byTime.filter { !wrong.has($0.key) } }
    public func removeAll() { byTime = [:] }
    public var issue: StoreIssue? { nil }
}

public actor InMemoryTreatmentStore: TreatmentStoring {
    private var log: FollowedTreatments

    public init(_ log: FollowedTreatments = FollowedTreatments()) {
        self.log = log
    }

    public func load() -> FollowedTreatments { log }
    public func save(_ log: FollowedTreatments) { self.log = log }
    public func removeAll() { log = FollowedTreatments() }
    public var issue: StoreIssue? { nil }
}

public final class InMemorySecretStore: SecretStoring {
    private let items = Mutex<[String: Data]>([:])

    public init() {}

    public func read(account: String) -> Data? { items.withLock { $0[account] } }
    public func write(_ data: Data, account: String) { items.withLock { $0[account] = data } }
    public func delete(account: String) { _ = items.withLock { $0.removeValue(forKey: account) } }
}

/// Secrets in a Keychain that can be locked, or that the person refuses when macOS asks: while it is, every call throws,
/// and what it holds stays. It counts the reads: each could be a question to the person.
public final class LockableSecretStore: SecretStoring {
    private let items = InMemorySecretStore()
    private let failure = Mutex<Int32?>(nil)
    private let count = Mutex(0)

    public init() {}

    /// -25308: macOS may not ask now (`errSecInteractionNotAllowed`).
    public func lock(_ on: Bool) { failure.withLock { $0 = on ? -25308 : nil } }
    /// -128: the person clicked *Deny* (`errSecUserCanceled`).
    public func refuse(_ status: Int32 = -128) { failure.withLock { $0 = status } }

    public var reads: Int { count.withLock { $0 } }

    private func check() throws { if let status = failure.withLock({ $0 }) { throw KeychainError.status(status) } }

    public func read(account: String) throws -> Data? {
        count.withLock { $0 += 1 }
        try check()
        return items.read(account: account)
    }

    public func write(_ data: Data, account: String) throws {
        try check()
        items.write(data, account: account)
    }

    public func delete(account: String) throws {
        try check()
        items.delete(account: account)
    }
}
