// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// A Nightscout site as a `LiveSource`: its glucose and log like the accounts', and its pump.
final class NightscoutLive: LiveSource {
    let kind = SourceKind.nightscout
    let source: any NightscoutSourcing
    private let site: AccountSource<NightscoutSnapshot>
    private let glucose: PumpGlucose
    private let clock: any TimeSource
    private let config: @Sendable () async -> NightscoutConfig
    private var pump: PumpFeedTask?

    /// `root`: the site's address; `config`: how to read it now, with the token as the Keychain gives it.
    init(
        _ source: any NightscoutSourcing, root: String, clock: any TimeSource,
        config: @escaping @Sendable () async -> NightscoutConfig
    ) {
        self.source = source
        self.clock = clock
        self.config = config
        glucose = PumpGlucose(source: .nightscout, site: NightscoutPump.sourceId(root: root))
        site = AccountSource(
            .nightscout, clock: clock,
            calls: AccountCalls(
                snapshots: { await source.snapshots() }, begin: { await source.set(await config()) },
                end: { await source.set(nil) },
                ask: {
                    // a token the Keychain didn't give before the first unlock, or treatments the other way; the same changes
                    // nothing
                    await source.set(await config())
                    await source.retry()
                },
                readings: { await source.readings(since: $0) }, write: { await source.write($0) },
                heard: { $0.heard(of: root, at: $1) }, isFilling: { $0.bringingBackTo != nil }))
    }

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
        let feed = PumpFeedTask(glucose: glucose, clock: clock) { tell(.pump($0)) }
        pump = feed
        site.start(since: since, telling: tell)
        feed.run { [source] feed in
            var attached: PumpSourceInfo?
            var updates: Task<Void, Never>?
            for await snapshot in await source.snapshots() {
                guard !Task.isCancelled else { break }
                guard snapshot.pump != attached else { continue }
                attached = snapshot.pump
                updates?.cancel()
                guard let info = attached else {
                    feed.take(.detach)
                    continue
                }
                feed.take(.source(info, PumpUpdate()))
                updates = Task {
                    for await update in await source.pumpUpdates() {
                        guard !Task.isCancelled else { return }
                        feed.take(.update(update))
                    }
                }
            }
            updates?.cancel()
        }
    }

    func stop() async {
        pump?.stop()
        pump = nil
        await site.stop()
    }

    func look() { site.look() }
    /// The person asks, or gave another token: at once.
    func ask() { site.ask() }
    /// Something about how it is read was chosen: it goes by that once this comes back, what is logged next too.
    func takesChoice() async { await source.set(await config()) }
    func log(_ entries: [Treatment]) async -> Answer? { await site.log(entries) }
}

/// The one pump that comes with the glucose, through the shared pump code: a state after each update, and each minute, for
/// a pump that goes silent says nothing.
final class PumpFeedTask {
    private var hub = PumpHub()
    private var attached: String?
    private let glucose: PumpGlucose
    private let clock: any TimeSource
    private var tell: ((PumpState) -> Void)?
    private var told: PumpState?
    private var tasks: [Task<Void, Never>] = []

    init(glucose: PumpGlucose, clock: any TimeSource, telling tell: @escaping (PumpState) -> Void) {
        self.glucose = glucose
        self.clock = clock
        self.tell = tell
    }

    func run(_ feed: @escaping (PumpFeedTask) async -> Void) {
        tasks = [
            Task { await feed(self) },
            Task { [weak self] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(60))
                    guard !Task.isCancelled else { return }
                    self?.say()
                }
            },
        ]
    }

    func stop() {
        tell = nil
        tasks.forEach { $0.cancel() }
        tasks = []
    }

    func take(_ message: FollowerPump) {
        let now = Int64(clock.now.timeIntervalSince1970)
        switch message {
        case .source(let info, let update):
            if let attached, attached != info.id { hub.detach(attached) }
            hub.attach(info)
            attached = info.id
            hub.apply(update, from: info.id, now: now)
        case .update(let update):
            guard let attached else { return }
            hub.apply(update, from: attached, now: now)
        case .detach:
            if let attached { hub.detach(attached) }
            attached = nil
        case .forget:
            hub = PumpHub()
            attached = nil
        }
        say()
    }

    private func say() {
        let state = hub.state(Int64(clock.now.timeIntervalSince1970), glucose: glucose)
        guard state != told, told != nil || attached != nil else { return }
        told = state
        tell?(state)
    }
}
