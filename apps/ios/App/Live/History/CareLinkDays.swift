// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

import Foundation
import SukraraCore
import SukraraShare
import Synchronization

// CareLink's last 90 days, which come back by themselves while it is the person's own source, as on Android: the rules are Android's
// (`CareLinkFill` in Kotlin), the session is the source's, and what comes is one import like the others.

/// How far it is.
nonisolated struct FillState: Equatable, Sendable {
    enum Stage: Sendable { case fills, running, stopped, retrying, refused }
    enum Wait: Sendable { case preparing, internet, busy }

    var stage = Stage.fills
    var daysDone = 0
    /// 0 = nothing was begun.
    var days = 0
    /// The days asked for now, each at its noon.
    var asked: ClosedRange<Date>?
    var wait: Wait?
    /// CareLink's first day, when it is later than 90 days ago.
    var since: Date?
    var hasNothing = false
    var why: ImportRefusal?
    /// When it goes on by itself.
    var nextTry: Date?
}

/// The fill, as the app asks it.
protocol CareLinkDays: AnyObject {
    /// CareLink answered, signed in as `account`, the person's own.
    func heard(_ account: String)
    func bringBack(_ account: String)
    /// It sticks until `bringBack`.
    func stop()
    /// What came was deleted: nothing begins by itself any more.
    func removed() async
    func network(isOnline: Bool)
}

/// Whose session it is asked with (`SourceDesk`).
protocol LendsCareLink: AnyObject {
    var careLinkReports: CareLinkSource { get }
    var onCareLink: ((CareLinkSnapshot) -> Void)? { get set }
}

/// Where the days go, and whom they are asked of. It speaks for one account at a time.
actor FillPlace: ImportKeeping {
    let source: CareLinkSource
    private let shelf: ImportShelf
    /// The person's own history now; nil = it isn't one's own that is read.
    private let own: @Sendable () async -> ImportShelf.Own?
    private let file: URL
    private(set) var account = ""
    /// Whether this iPhone has internet, as the source last knew.
    nonisolated let online = Mutex(true)

    init(
        _ source: CareLinkSource, _ shelf: ImportShelf, file: URL, own: @escaping @Sendable () async -> ImportShelf.Own?
    ) {
        (self.source, self.shelf, self.file, self.own) = (source, shelf, file, own)
    }

    func speaks(for account: String) { self.account = account }

    func readings(from: Date, to: Date) async -> [ImportFolder.Here] {
        guard let own = await own() else { return [] }
        return await shelf.sourced(own, from: from, to: to)
    }

    func all() async -> [ImportFolder.HereEntry] {
        guard let own = await own() else { return [] }
        return await shelf.here(own)
    }

    func keep(_ some: [Reading]) async -> Bool {
        guard let id = await folder() else { return false }
        return await shelf.fill(id, some)
    }

    func keep(_ some: [Treatment]) async -> Bool {
        guard let id = await folder() else { return false }
        return await shelf.fill(id, some)
    }

    func keep(_ info: PumpSourceInfo, _ rows: PumpUpdate) async -> Bool {
        guard let id = await folder() else { return false }
        return await shelf.fill(id, info, rows)
    }

    /// nil: somebody else's glucose is read since it was asked, so nothing of it is kept.
    private func folder() async -> String? {
        guard !account.isEmpty, await source.reads(account), await own() != nil else { return nil }
        return KeptHistory.id(.miniMed, account)
    }

    // MARK: its place, for the next start

    nonisolated var saved: String? { try? String(contentsOf: file, encoding: .utf8) }

    nonisolated func save(_ state: String) { try? StoreFiles.write(Data(state.utf8), to: file) }
}

/// The fill as the page *From CareLink* shows it.
@Observable
final class CareLinkFillDesk {
    /// Whether CareLink can bring them, and why not.
    enum Access: Equatable {
        /// CareLink isn't the source of one's own glucose.
        case none
        /// A care partner's account: the reports are the patient's.
        case carePartner
        case signedOut
        case open
    }

    private(set) var state = FillState()
    private(set) var access = Access.none
    /// How often it said how far it is, for tests.
    @ObservationIgnored private(set) var said = 0

    @ObservationIgnored private var engine: (any CareLinkDays)?
    @ObservationIgnored private let place: FillPlace
    /// Whether the glucose that shows is one's own, from CareLink.
    @ObservationIgnored private let isOwn: () -> Bool
    /// More came, or all of it went.
    @ObservationIgnored private let changed: () async -> Void
    @ObservationIgnored private var account = ""
    @ObservationIgnored private var answered: Date?
    @ObservationIgnored private var isOnline = true

    init(
        _ engine: any HistoryEngine, _ place: FillPlace, isOwn: @escaping () -> Bool,
        changed: @escaping () async -> Void
    ) {
        (self.place, self.isOwn, self.changed) = (place, isOwn, changed)
        self.engine = engine.careLinkDays(place) { [weak self] now in Task { @MainActor in self?.take(now) } }
    }

    private func take(_ now: FillState) {
        let before = state
        state = now
        said += 1
        guard now.daysDone != before.daysDone || (before.stage == .running && now.stage != .running) else { return }
        Task { await changed() }
    }

    func hears(_ said: CareLinkSnapshot) {
        access =
            if !said.running || !isOwn() { .none } else if said.role == .carepartner {
                .carePartner
            } else if said
                .signInAgain
            { .signedOut } else { .open }
        account = access == .open ? said.whose : ""
        if said.online != isOnline {
            isOnline = said.online
            place.online.withLock { $0 = said.online }
            engine?.network(isOnline: isOnline)
        }
        guard access == .open, !account.isEmpty, said.outcome == .ok, let at = said.lastAnswer, at != answered else {
            return
        }
        answered = at
        ask { $0.heard($1) }
    }

    /// *Bring Back 90 Days*, *Continue*, *Try Now*.
    func bringBack() { ask { $0.bringBack($1) } }

    func stop() { engine?.stop() }

    /// All that came was deleted. It would come again by itself: so it doesn't until the person asks.
    func removed() async { await engine?.removed() }

    private func ask(_ what: @escaping (any CareLinkDays, String) -> Void) {
        guard let engine, !account.isEmpty else { return }
        Task { [place, account] in
            await place.speaks(for: account)
            what(engine, account)
        }
    }
}
