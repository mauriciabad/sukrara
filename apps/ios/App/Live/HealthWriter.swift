// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Apple Health as the writer needs it: iOS's own (`AppleHealth`), or one that a test holds in its hand.
protocol HealthStoring: AnyObject {
    /// This iPhone has Health.
    var isThere: Bool { get }
    /// While the iPhone is locked, records can be written (iOS puts them in once it is unlocked) and none can be deleted.
    var isLocked: Bool { get }
    func allowed() async -> Set<HealthKind>
    /// iOS's own sheet, for what the person wasn't asked about yet; nothing comes up for the rest.
    func ask() async
    func save(_ records: [HealthRecord]) async throws(HealthRefusal)
    /// Those of them that are there.
    func delete(_ ids: [String], of kind: HealthKind) async throws(HealthRefusal)
}

nonisolated enum HealthRefusal: Error, Equatable, Sendable {
    case notAllowed, locked
    /// A company or a school keeps apps from Health on this iPhone.
    case blocked
    case failed(Int)
}

/// Writes one's own glucose, insulin and carbs into Apple Health while the person has it on: the last 30 days first, then what comes,
/// what is changed and what is deleted. All of it can be done twice: iOS may stop the app in the middle, and the next look goes on.
///
/// It asks iOS for no time of its own: a stretch in the background is short, and an alert needs it.
final class HealthWriter {
    private let store: any HealthStoring
    private let clock: any TimeSource
    private let stateFile: JSONFileStore<KeptHealth>
    private let logFile: JSONFileStore<KeptHealthLog>
    /// nil = the glucose that is open is somebody else's, comes from another Sukrara, or there is none: nothing goes in.
    private let own: () -> HealthOwn?
    private let tell: (HealthFacts) -> Void

    private(set) var facts = HealthFacts()
    private var state = KeptHealth()
    private var log = KeptHealthLog()
    private var work: Task<Void, Never>?
    private var isDue = false
    /// Counts the readings that came: a value read before the last ones may be an old one.
    private var changes = 0
    private var isBlocked = false
    private var isRefused = false
    /// On the screen everything that is due goes in at once; else one batch each time, for iOS counts what an app does there.
    var isInFront = false

    init(
        store: any HealthStoring, files: (state: URL, log: URL), clock: any TimeSource, own: @escaping () -> HealthOwn?,
        telling tell: @escaping (HealthFacts) -> Void
    ) {
        (self.store, self.clock, self.own, self.tell) = (store, clock, own, tell)
        stateFile = JSONFileStore(url: files.state, clock: clock)
        logFile = JSONFileStore(url: files.log, clock: clock)
    }

    func begin() async {
        state = await stateFile.load() ?? KeptHealth()
        log = await logFile.load() ?? KeptHealthLog()
        await update()
        look()
    }

    // MARK: what the hub says

    /// New readings, or other values of known ones.
    func added(_ readings: [Reading]) {
        changes += 1
        guard state.isOn else { return }
        state.owed.add(readings.map { MinuteRuns.minute($0.t) }.filter { state.written.contains($0) })
        look()
    }

    /// Something may have to go in, or Health may allow something else by now. Comes back at once.
    func look() {
        guard state.isOn else { return }
        isDue = true
        guard work == nil else { return }
        // behind everything of the alerts
        work = Task(priority: .utility) { [weak self] in
            while let self, self.isDue {
                self.isDue = false
                await self.pass()
            }
            self?.work = nil
        }
    }

    /// What the page shows, read again: the person may come back from Health.
    func lookAtPermission() {
        Task { await update() }
        look()
    }

    /// All that was due then has been tried.
    func settled() async { await work?.value }

    // MARK: the switch

    /// On: iOS's sheet first, and it stays off if that allows nothing. All of the last 30 days goes in again, once: what the person deleted in
    /// Health comes back, and nothing is there twice. Off: what is in Health stays.
    func set(on: Bool) async -> Answer {
        if on {
            guard store.isThere else { return .failure(.notAllowed) }
            await store.ask()
            let allowed = await store.allowed()
            guard !allowed.isEmpty else {
                isRefused = true
                await update()
                return .failure(.notAllowed)
            }
        }
        let before = (state, log)
        state.isOn = on
        if on {
            (state.written, state.others, state.owed) = (MinuteRuns(), MinuteRuns(), MinuteRuns())
            (state.failed, state.failures, state.retry) = (nil, 0, nil)
            for id in log.entries.keys { log.entries[id]?.amount = nil }
        }
        (isRefused, isBlocked) = (false, false)
        do {
            try await stateFile.save(state)
            if on { try await logFile.save(log) }
        } catch {
            (state, log) = before
            await update()
            return .failure(.notStored)
        }
        await update()
        look()
        return .success(())
    }

    // MARK: writing

    private func update() async {
        let allowed = await store.allowed()
        if !allowed.isEmpty { isRefused = false }
        let now = HealthFacts(
            isOn: state.isOn, allowed: allowed, isBlocked: isBlocked || !store.isThere, isRefused: isRefused,
            written: Dictionary(
                uniqueKeysWithValues: state.last.compactMap { at in HealthKind(rawValue: at.key).map { ($0, at.value) }
                }),
            failed: state.failed)
        guard now != facts else { return }
        facts = now
        tell(now)
    }

    private func pass() async {
        await update()
        guard let own = own(), !facts.allowed.isEmpty, mayTry else { return }
        do throws(HealthRefusal) {
            try await writeLog(own)
            if facts.allowed.contains(.glucose) { try await writeGlucose(own) }
            isBlocked = false
            if state.failures > 0 {
                (state.failed, state.failures, state.retry) = (nil, 0, nil)
                await keep()
            }
        } catch {
            switch error {
            // goes on once the iPhone is unlocked, or once Health allows it again
            case .locked, .notAllowed: break
            case .blocked: isBlocked = true
            case .failed: await failed()
            }
        }
        await update()
    }

    /// Not while a failure is waited out; the clock may have been set back since.
    private var mayTry: Bool {
        guard let retry = state.retry else { return true }
        let left = retry.timeIntervalSince(clock.now)
        return left <= 0 || left > Self.longest
    }

    private static let longest: TimeInterval = 4 * 3600

    private func failed() async {
        let now = clock.now
        state.failed = now
        state.failures += 1
        state.retry = now.addingTimeInterval(min(300 * pow(2, Double(min(state.failures, 10) - 1)), Self.longest))
        await keep()
    }

    /// What the disk refuses is written again later: Health takes it twice.
    private func keep() async { try? await stateFile.save(state) }

    /// Still on, and still this person's (#402).
    private func goesOn(_ own: HealthOwn) -> Bool { state.isOn && self.own()?.history == own.history }

    private func writeGlucose(_ own: HealthOwn) async throws(HealthRefusal) {
        if state.history != own.history {
            state.others.add(state.written)
            state.history = own.history
        }
        let now = clock.now
        let oldest = MinuteRuns.minute(now.addingTimeInterval(-HealthRules.span))
        state.written.forget(before: oldest)
        state.others.forget(before: oldest)
        state.owed.forget(before: oldest)
        let before = changes
        let (due, gone) = await HealthRules.glucose(own, state, now: now)
        guard before == changes, goesOn(own) else { return }
        if !gone.isEmpty, !store.isLocked {
            try await store.delete(gone.map(HealthRules.glucoseID), of: .glucose)
            state.owed.remove(gone)
        }
        state.version = due.first?.version ?? state.version
        for batch in batches(due) {
            // values that came meanwhile for these minutes are owed again
            let minutes = batch.map { MinuteRuns.minute($0.at) }
            let owed = minutes.filter { state.owed.contains($0) }
            state.owed.remove(owed)
            state.written.add(minutes)
            do { try await store.save(Array(batch)) } catch {
                state.written.remove(minutes.filter { !owed.contains($0) })
                state.owed.add(owed)
                throw error
            }
            state.last[HealthKind.glucose.rawValue] = clock.now
            await keep()
            // one that came meanwhile may be for a minute of the next batch: all is looked at again
            guard before == changes, goesOn(own) else { return }
        }
    }

    private func writeLog(_ own: HealthOwn) async throws(HealthRefusal) {
        let (due, gone) = HealthRules.log(own.log, log, now: clock.now)
        let old = Int64(clock.now.timeIntervalSince1970 - HealthRules.logSpan)
        for kind in [HealthKind.insulin, .carbs] where facts.allowed.contains(kind) {
            let ids = gone.filter { log.entries[$0]?.kind == kind }
            if !ids.isEmpty, !store.isLocked {
                try await store.delete(ids.map { HealthRules.logID($0, kind) }, of: kind)
                for id in ids { log.entries[id]?.isIn = false }
                try? await logFile.save(log)
            }
        }
        for kind in [HealthKind.insulin, .carbs] where facts.allowed.contains(kind) {
            // one that is still in Health as something else goes in once that is gone
            let mine = due.filter { one in
                one.record.kind == kind
                    && log.entries[one.id].map { !$0.isIn || $0.kind == kind } ?? true
            }
            for batch in batches(mine) {
                guard goesOn(own) else { return }
                try await store.save(batch.map(\.record))
                for (id, record) in batch {
                    log.entries[id] = .init(
                        kind: kind, version: record.version, amount: record.amount,
                        t: Int64(record.at.timeIntervalSince1970), isBasal: record.isBasal)
                }
                log.entries = log.entries.filter { $0.value.t >= old }
                try? await logFile.save(log)
                state.last[kind.rawValue] = clock.now
                await keep()
            }
        }
    }

    private func batches<One>(_ all: [One]) -> [ArraySlice<One>] {
        let batches = stride(from: 0, to: all.count, by: HealthRules.batch).map {
            all[$0..<min($0 + HealthRules.batch, all.count)]
        }
        guard !isInFront, batches.count > 1 else { return batches }
        // the rest with the next reading
        return [batches[0]]
    }
}
