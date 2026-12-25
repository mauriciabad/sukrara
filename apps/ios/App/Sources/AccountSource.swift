// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// What one service's shared source gives `AccountSource`, by the calls all of them have.
nonisolated struct AccountCalls<Snapshot: Sendable>: Sendable {
    var snapshots: @Sendable () async -> AsyncStream<Snapshot>
    /// Reads the person it was made for.
    var begin: @Sendable () async -> Void
    var end: @Sendable () async -> Void
    /// Asks now, never before a wait the service asked for.
    var ask: @Sendable () async -> Void
    var readings: @Sendable (_ since: Date) async -> [Reading]
    var write: @Sendable (Treatment) async -> Bool
    /// What a snapshot says of that person; nil = it speaks of someone else, or of nobody yet.
    var heard: @Sendable (Snapshot, Date) -> Heard?
    /// Older days are being read and stored now, a page at a time: no snapshot has them. nil = this service gives none.
    var isFilling: (@Sendable (Snapshot) -> Bool)?
}

/// An account or a site as a `LiveSource`: the shared code signs in, asks, waits and keeps; this tells what changed.
final class AccountSource<Snapshot: Sendable>: LiveSource {
    let kind: SourceKind
    private let calls: AccountCalls<Snapshot>
    private let clock: any TimeSource
    private var tell: ((SourceNews) -> Void)?
    private var last: Snapshot?
    private var heard: Heard?
    private var isFilling = false
    private var tasks: [Task<Void, Never>] = []
    private var asked = Date.distantPast

    /// iOS wakes the app for more than one reason at once: they ask one time.
    static var pause: TimeInterval { 45 }
    /// How far back what is stored is told.
    static var span: TimeInterval { 90 * 86_400 }

    init(_ kind: SourceKind, clock: any TimeSource = SystemClock(), calls: AccountCalls<Snapshot>) {
        self.kind = kind
        self.clock = clock
        self.calls = calls
    }

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
        self.tell = tell
        asked = clock.now
        tasks = [
            Task { [weak self, calls, clock] in
                await calls.begin()
                // what earlier runs stored, before anything of today. Older days may have come after newer ones, and iOS may
                // have ended the app before they were told: the hub's newest says nothing of them
                let all = clock.now.addingTimeInterval(-Self.span)
                let from = calls.isFilling == nil ? since ?? all : all
                let kept = await calls.readings(from)
                var isFirst = true
                for await snapshot in await calls.snapshots() {
                    guard !Task.isCancelled, let self else { return }
                    self.take(snapshot, kept: isFirst ? kept : [])
                    if self.heard != nil { isFirst = false }
                }
            },
            // "nothing new" comes with time, not with an answer
            Task { [weak self] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(30))
                    guard !Task.isCancelled else { return }
                    self?.again()
                }
            },
        ]
    }

    private func take(_ snapshot: Snapshot, kept: [Reading]) {
        last = snapshot
        guard let new = calls.heard(snapshot, clock.now) else { return }
        let news = Heard.news(from: heard, to: new)
        heard = new
        for item in news {
            tell?(item)
            // right after whose they are
            if case .history = item, !kept.isEmpty { tell?(.readings(kept)) }
        }
        let wasFilling = isFilling
        isFilling = calls.isFilling?(snapshot) ?? false
        if wasFilling, !isFilling { tellOlder(of: new.history) }
    }

    /// The older days have come, all or as many as did.
    private func tellOlder(of history: String) {
        Task { [weak self, calls, clock] in
            let kept = await calls.readings(clock.now.addingTimeInterval(-Self.span))
            guard let self, heard?.history == history, !kept.isEmpty else { return }
            tell?(.readings(kept))
        }
    }

    private func again() {
        if let last { take(last, kept: []) }
    }

    func stop() async {
        tell = nil
        tasks.forEach { $0.cancel() }
        tasks = []
        await calls.end()
    }

    func look() {
        again()
        if clock.now.timeIntervalSince(asked) >= Self.pause { ask() }
    }

    /// The person asks, or gave another token: at once.
    func ask() {
        asked = clock.now
        Task { [calls] in await calls.ask() }
    }

    func log(_ entries: [Treatment]) async -> Answer? {
        var done: [Treatment] = []
        let before = Dictionary((heard?.log.entries ?? []).map { ($0.id, $0) }, uniquingKeysWith: { $1 })
        for entry in entries {
            if await calls.write(entry) {
                done.append(entry)
                continue
            }
            // all or none: the ones already kept go back to what they were
            for entry in done {
                var back = before[entry.id] ?? entry
                back.del = before[entry.id] == nil
                back.u = entry.u + 1
                _ = await calls.write(back)
            }
            return .failure(.notStored)
        }
        return .success(())
    }
}

extension AccountSource where Snapshot == LibreLinkUpSnapshot {
    /// `patient`: whom the account shares with this iPhone.
    static func libreLinkUp(_ source: any LibreLinkUpSourcing, patient: String, clock: any TimeSource) -> AccountSource {
        AccountSource(
            .libreLinkUp, clock: clock,
            calls: AccountCalls(
                snapshots: { await source.snapshots() },
                begin: { await source.set(LibreLinkUpConfig(patient: patient)) },
                end: { await source.set(nil) }, ask: { await source.retry(byPerson: false) },
                readings: { await source.readings(since: $0) }, write: { await source.write($0) },
                heard: { $0.heard(of: patient, at: $1) }))
    }
}

extension AccountSource where Snapshot == DexcomShareSnapshot {
    /// `account`: `<region>:<account id>`.
    static func dexcomShare(_ source: any DexcomShareSourcing, account: String, clock: any TimeSource) -> AccountSource {
        AccountSource(
            .dexcomShare, clock: clock,
            calls: AccountCalls(
                snapshots: { await source.snapshots() },
                begin: { await source.set(DexcomShareConfig(account: account)) },
                end: { await source.set(nil) }, ask: { await source.retry(byPerson: false) },
                readings: { await source.readings(since: $0) }, write: { await source.write($0) },
                heard: { $0.heard(of: account, at: $1) }))
    }
}
