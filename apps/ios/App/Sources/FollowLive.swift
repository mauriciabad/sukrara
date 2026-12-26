// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// Following another Sukrara as a `LiveSource`. The follower itself (its key, relays and stores) is `SourceDesk`'s and goes
/// on while this isn't the source: a request waits for its answer beside the source in use.
final class FollowLive: LiveSource {
    let kind = SourceKind.sukrara
    private let follower: any FollowerService
    private let clock: any TimeSource
    private let known: () -> String?
    private let isOnline: () -> Bool
    private var tell: ((SourceNews) -> Void)?
    private var last: FollowerSnapshot?
    private var heard: Heard?
    private var told: FollowerSnapshot?
    private var since: Date?
    /// What their pump said before it is known whose it is: another history ends the alerts of the one before.
    private var early: PumpAlarmsNow?
    private var pump: PumpFeedTask?
    private var tasks: [Task<Void, Never>] = []

    /// `known`: whose history this iPhone holds, while the Keychain can't be read.
    init(
        _ follower: any FollowerService, clock: any TimeSource, known: @escaping () -> String?,
        isOnline: @escaping () -> Bool
    ) {
        self.follower = follower
        self.clock = clock
        self.known = known
        self.isOnline = isOnline
    }

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
        self.tell = tell
        self.since = since
        let feed = PumpFeedTask(glucose: PumpGlucose(source: .sukrara), clock: clock) { tell(.pump($0)) }
        pump = feed
        feed.run { [weak self, follower] feed in
            var info: PumpSourceInfo?
            for await message in await follower.pump() {
                guard !Task.isCancelled else { return }
                feed.take(message)
                switch message {
                case .source(let source, let update):
                    info = source
                    if let now = PumpAlarmsNow.of(update, info: source) { self?.hear(now) }
                case .update(let update):
                    if let info, let now = PumpAlarmsNow.of(update, info: info) { self?.hear(now) }
                case .detach:
                    info = nil
                    self?.hear(.noPump)
                case .forget:
                    info = nil
                    self?.early = nil
                }
            }
        }
        tasks = [
            Task { [weak self, follower] in
                for await snapshot in await follower.snapshots() {
                    guard !Task.isCancelled else { return }
                    await self?.take(snapshot)
                }
            },
            Task { [weak self, follower] in
                for await alert in await follower.alerts() {
                    guard !Task.isCancelled else { return }
                    self?.tell?(.wearerAlert(alert))
                }
            },
            Task { [weak self] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(30))
                    guard !Task.isCancelled, let self else { return }
                    if let last = self.last { await self.take(last) }
                }
            },
        ]
    }

    private func hear(_ alarms: PumpAlarmsNow) {
        guard heard != nil else { return early = alarms }
        tell?(.pumpAlarms(alarms))
    }

    private func take(_ snapshot: FollowerSnapshot) async {
        last = snapshot
        guard let new = snapshot.heard(known: known(), at: clock.now, online: isOnline(), behind: clock.behind)
        else { return }
        var kept: [Reading] = []
        if heard?.history != new.history {
            kept = await follower.readings(since: since ?? clock.now.addingTimeInterval(-90 * 86_400))
            guard tell != nil else { return }
        }
        let news = Heard.news(from: heard, to: new)
        heard = new
        for item in news {
            tell?(item)
            if case .history = item, !kept.isEmpty { tell?(.readings(kept)) }
        }
        if let alarms = early {
            early = nil
            tell?(.pumpAlarms(alarms))
        }
        if told != snapshot {
            told = snapshot
            tell?(.wearer(snapshot))
        }
    }

    func stop() async {
        tell = nil
        pump?.stop()
        pump = nil
        tasks.forEach { $0.cancel() }
        tasks = []
    }

    /// `SourceDesk` wakes the follower, whether it is the source or not.
    func look() {
        guard let last else { return }
        Task { await take(last) }
    }

    func log(_ entries: [Treatment]) async -> Answer? {
        let before = Dictionary((heard?.log.entries ?? []).map { ($0.id, $0) }, uniquingKeysWith: { $1 })
        for (index, entry) in entries.enumerated() {
            let answer = await follower.send(entry)
            if answer == .sending { continue }
            // all or none: the ones already sent go back to what they were
            for entry in entries[..<index] {
                var back = before[entry.id] ?? entry
                back.del = before[entry.id] == nil
                back.u = entry.u + 1
                _ = await follower.send(back)
            }
            return .failure(answer == .notAllowed ? .notAllowed : .notStored)
        }
        return .success(())
    }
}
