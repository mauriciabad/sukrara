// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Network
import SukraraCore
import SukraraShare

/// What is kept of the choice of a source, for the next start.
nonisolated struct SourceChoice: Codable, Equatable, Sendable {
    struct Read: Codable, Equatable, Sendable {
        var person: Whose
        var kind: SourceKind
        /// Whom it reads there: LibreLinkUp's person, the Dexcom account, the site's address; "" where the source knows.
        var of = ""
    }

    /// The source in use, with its alerts.
    var current: Read?
    /// Chosen, and not giving glucose yet.
    var next: Read?
    /// When `current` changed for the last time; nil = there was none before it (`SourceFacts.since`).
    var since: Date?
    /// LibreLinkUp's person and Dexcom's account as last picked.
    var picks: [String: String] = [:]
    /// Nightscout's address, while one is signed in to.
    var site: String?
    /// The site's treatments come, and what is logged here goes there; nil = never changed, so they do.
    var nightscoutTreatments: Bool?
    /// The country CareLink was signed in for, an ISO code.
    var careLinkCountry: String?
    /// Juggluco's as it was typed ("" = found by itself), while it is known.
    var jugglucoAddress: String?
    /// Whose it is, that Juggluco: what was read of the one is never taken for the other's. nil = never said.
    var jugglucoIs: Whose?
    /// The wearer whose history the follower holds (`KeptHistory`'s key), for when the Keychain can't be read.
    var follows: String?
    /// Following is over, and the wearer may not have been told yet: the app ended in between.
    var isLeaving = false
    /// How far the pairing of this iPhone's own sensor is.
    var pairing = SourceFacts.Pairing.none

    /// Whether `current` is another one than in `before`: whose it is may be said anew of the same.
    mutating func changed(from before: SourceChoice, at now: Date) {
        guard current?.kind != before.current?.kind || current?.of != before.current?.of else { return }
        since = before.current == nil && before.since == nil ? nil : now
    }
}

/// THE one place that knows where the glucose comes from: which source is on, the change from one to the next, the
/// accounts and the follower. The hub hears one stream (`SourceNews`), always of one person. The rule of a change: the
/// source in use goes on, with its alerts, until the new one gives glucose, or until it is silent itself.
final class SourceDesk: Desk, Accounts, NearbyFollowing, LendsCareLink {
    /// A source that runs: in use, or waiting to be.
    private final class Running {
        var read: SourceChoice.Read
        let source: any LiveSource
        var newest: Date?
        /// Until it was started.
        var beginning: Task<Void, Never>?
        /// Stopped, maybe before it began.
        var isOver = false
        /// What it said while it waits, for the moment it takes over.
        var waiting: [SourceNews] = []

        init(_ read: SourceChoice.Read, _ source: any LiveSource) {
            self.read = read
            self.source = source
        }

        func stop() async {
            isOver = true
            await source.stop()
        }
    }

    private let places: SourcePlaces
    private let clock: any TimeSource
    private let sensor: (any SensorSource)?
    private let file: URL
    private let libreLinkUp: LibreLinkUpSource
    private let dexcomShare: DexcomShareSource
    private let careLink: CareLinkSource
    private let juggluco: JugglucoLive
    private let follower: FollowerRuntime
    /// Which pump, whose, and what it says.
    private let pumpDesk: PumpDesk

    private var tell: ((SourceNews) -> Void)?
    private var newest: (String) async -> Date? = { _ in nil }
    private var choice = SourceChoice()
    /// The files can be read: not before the phone was unlocked once since it started.
    private(set) var isOpen = false
    private var opening: Task<Void, Never>?
    /// The choice's file couldn't be read: it is tried again, and how often it was.
    private var openingAgain: Task<Void, Never>?
    private var tries = 0
    /// Time in the background, until what it gives is called.
    private let hold: (String) -> @Sendable () -> Void
    private var current: Running?
    private var next: Running?
    private var nightscout: NightscoutSnapshot = .off
    private var nightscoutFeed: Task<Void, Never>?
    private var llu = LibreLinkUpSnapshot.off
    private var dexcom = DexcomShareSnapshot.off
    private var care = CareLinkSnapshot.off
    @ObservationIgnored var onCareLink: ((CareLinkSnapshot) -> Void)?
    var careLinkReports: CareLinkSource { careLink }
    private var follow = FollowerSnapshot.empty
    private var followIsKnown = false
    private var kept: [KeptPerson] = []
    /// The newest reading of this iPhone's own sensors, which the hub keeps; nil = it has none.
    private var ownNewest: Date?
    private var feeds: [Task<Void, Never>] = []
    /// The changes of the source, one after the other.
    private var changes: Task<Void, Never>?
    private let monitor = NWPathMonitor()
    private(set) var isOnline = true
    /// This person's own, for whoever is followed next.
    var picture: Avatar?
    /// The invites looked up in this run, by their link.
    private var invites: [String: Invite] = [:]
    private var openedInvite: InviteFacts?
    /// The last link that was opened, while it is wanted: looked up now, or found.
    private var openedLink: UUID?
    private var told: (source: SourceFacts?, accounts: AccountFacts?, link: LinkFacts?) = (nil, nil, nil)

    init(
        places: SourcePlaces, sensor: (any SensorSource)?, clock: any TimeSource = SystemClock(),
        hold: @escaping (String) -> @Sendable () -> Void = { _ in {} }
    ) {
        self.places = places
        self.hold = hold
        self.sensor = sensor
        self.clock = clock
        let support = places.paths.appSupport
        file = support.appending(path: "source.json", directoryHint: .notDirectory)
        libreLinkUp = .files(
            directory: support.appending(path: "librelinkup", directoryHint: .isDirectory), kept: places.paths.kept,
            secrets: places.secrets, http: places.libreLinkUp, status: places.libreViewStatus)
        dexcomShare = .files(
            directory: support.appending(path: "dexcomshare", directoryHint: .isDirectory), kept: places.paths.kept,
            secrets: places.secrets, http: places.dexcomShare)
        careLink = .files(
            directory: support.appending(path: "carelink", directoryHint: .isDirectory), kept: places.paths.kept,
            secrets: places.secrets, http: places.careLink)
        pumpDesk = PumpDesk(places: places, clock: clock)
        juggluco = JugglucoLive(places, support: support)
        follower = FollowerRuntime(
            secrets: places.secrets, stores: .files(places.paths, clock: clock), crypto: NostrSDKCrypto(), clock: clock,
            me: Profile(name: SourceDesk.phoneName, avatar: nil), makeRelays: places.relays, makeNearby: places.nearby,
            nearbyStays: true)
    }

    /// iOS gives no app the phone's own name: what the wearer sees until the person types theirs.
    private static var phoneName: String { "iPhone" }

    // MARK: Starting

    func start(newest: @escaping (String) async -> Date?, telling tell: @escaping (SourceNews) -> Void) {
        self.newest = newest
        self.tell = { [pumpDesk] in
            tell($0)
            pumpDesk.hears($0)
        }
        opening = Task { await open() }
    }

    var accounts: any Accounts { self }
    var pumps: any Pumps { pumpDesk }

    /// Reads the choice and starts what it says. Before the phone's first unlock nothing can be read: then nothing is
    /// started either, for an unreadable file looks like an empty one. It is tried again by itself: without it nothing is read.
    private func open() async {
        guard !isOpen, tell != nil else { return }
        switch Self.read(file, now: clock.now) {
        case .unreadable: return openLater()
        case .none:
            // a first start: the Keychain outlives a deleted app, and what it still has is nobody's any more
            for account in [
                MacSettings.libreLinkUpSecretAccount, MacSettings.dexcomShareSecretAccount,
                MacSettings.nightscoutSecretAccount, MacSettings.careLinkSecretAccount,
                MacSettings.easyViewSecretAccount, MacSettings.jugglucoSecretAccount,
            ] + LiveShare.accounts + LiveLibreView.accounts + LiveUploads.accounts {
                try? places.secrets.delete(account: account)
            }
            await sensor?.forget()
            choice = SourceChoice(isLeaving: true)
        case .some(let kept): choice = kept
        }
        isOpen = true
        UnreadFiles.shared.remove(file)
        // the app ended between the scan and the choice's file
        if sensor?.isPaired == true { choice.pairing = .paired }
        juggluco.address = choice.jugglucoAddress
        if choice.jugglucoAddress != nil { await juggluco.open() }
        listen()
        if let tell { pumpDesk.start(follower, telling: tell) }
        await follower.start()
        // before anything is told: a follow that isn't known yet looked like nobody's, and the alerts about them started anew
        await readFollow()
        followIsKnown = true
        if choice.isLeaving {
            await follower.unfollow(keepHistory: true)
            choice.isLeaving = false
            choice.follows = nil
        }
        try? save()
        tellSource()
        if let read = choice.current, let source = source(read) {
            run(Running(read, source))
        } else {
            tell?(.history(nil))
        }
        if let read = choice.next, let source = source(read) { wait(Running(read, source)) }
        listKept()
        tellAll()
    }

    /// Soon once, for iOS may have started the app for a moment only, then as often as every file that can't be read. The person hears of
    /// it when it lasts, as of those (`LiveLogic.lookAgain`).
    private func openLater() {
        UnreadFiles.shared.add(file, now: clock.now)
        guard openingAgain == nil else { return }
        let wait = tries == 0 ? 1 : StoreFiles.lookEvery
        // the first tries come also with the app in the background; iOS gives half a minute at most
        let release = tries < 3 ? hold("source") : nil
        tries += 1
        openingAgain = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait))
            if let self, !Task.isCancelled {
                openingAgain = nil
                openAgain()
                await opening?.value
            }
            release?()
        }
    }

    private func openAgain() {
        let before = opening
        opening = Task {
            await before?.value
            await open()
        }
    }

    private enum Kept { case none, unreadable, some(SourceChoice) }

    private static func read(_ file: URL, now: Date) -> Kept {
        switch StoreFiles.look(file) {
        case .none: return .none
        case .unread: return .unreadable
        case .data(let data):
            if let choice = try? JSONDecoder().decode(SourceChoice.self, from: data) { return .some(choice) }
            // damaged: nothing is chosen, and the accounts stay. It is written over only once there is a copy of it
            return StoreFiles.quarantine(file, now: now).quarantined == nil ? .unreadable : .some(SourceChoice())
        }
    }

    private func save() throws {
        // what is there and wasn't read is never written over
        guard isOpen else { throw CocoaError(.fileReadUnknown) }
        try StoreFiles.write(JSONEncoder().encode(choice), to: file)
    }

    /// Changes the choice on the disk first; false = it couldn't be kept, and nothing changed.
    private func change(_ edit: (inout SourceChoice) -> Void) -> Bool {
        let before = choice
        edit(&choice)
        choice.changed(from: before, at: clock.now)
        do { try save() } catch {
            choice = before
            return false
        }
        return true
    }

    private func listen() {
        monitor.pathUpdateHandler = { [weak self] path in
            let isOnline = path.status == .satisfied
            let isOnWiFi = path.usesInterfaceType(.wifi)
            Task { @MainActor in
                self?.network(isOnline)
                // home again: with the phone company's network in between, being online changes nothing
                if self?.juggluco.moved(isOnWiFi: isOnWiFi) == true { self?.askJuggluco(anew: true) }
            }
        }
        monitor.start(queue: DispatchQueue(label: "app.mauri.sukrara.network"))
        feeds = [
            Task { [weak self, libreLinkUp] in
                for await snapshot in await libreLinkUp.snapshots() {
                    self?.llu = snapshot
                    self?.tellAccounts()
                }
            },
            Task { [weak self, dexcomShare] in
                for await snapshot in await dexcomShare.snapshots() {
                    self?.dexcom = snapshot
                    self?.tellAccounts()
                }
            },
            Task { [weak self, careLink] in
                for await snapshot in await careLink.snapshots() { self?.take(snapshot) }
            },
            juggluco.listen { [weak self] isAnother in
                if isAnother { self?.listKept() } else { self?.tellAccounts() }
            },
            Task { [weak self, follower] in
                for await snapshot in await follower.snapshots() { self?.take(snapshot) }
            },
            Task { [weak self] in
                // this iPhone's clock was moved
                for await _ in NotificationCenter.default.notifications(named: .NSSystemClockDidChange).map({ _ in }) {
                    await self?.timeChanged()
                }
            },
            Task { [weak self] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(30))
                    self?.minute()
                }
            },
        ]
    }

    /// Ends everything (the app does not; tests do).
    func end() async {
        tell = nil
        openingAgain?.cancel()
        monitor.cancel()
        feeds.forEach { $0.cancel() }
        nightscoutFeed?.cancel()
        await current?.stop()
        await next?.stop()
        await pumpDesk.end()
        await follower.stop()
    }

    // MARK: The phone's own life

    /// iOS woke the app, or it came to the front: every connection is looked at again.
    func look() {
        guard isOpen else { return openAgain() }
        current?.source.look()
        next?.source.look()
        pumpDesk.look()
        Task { [follower] in await follower.reconnect() }
    }

    /// iOS is about to put the app to sleep: the relays are let go of cleanly. The accounts have nothing open.
    func rest() async { await follower.rest() }

    /// A wake in the background, about 25 s: asks and waits until something new came or the time is over.
    func refresh(within seconds: Double = 20) async {
        await opening?.value
        look()
        await opening?.value
        let before = current?.newest
        let end = ContinuousClock.now + .seconds(seconds)
        while ContinuousClock.now < end, !Task.isCancelled, current != nil, current?.newest == before {
            try? await Task.sleep(for: .milliseconds(300))
        }
        // what comes with the glucose: alerts of the wearer, treatments
        try? await Task.sleep(for: .seconds(1))
    }

    private func network(_ isOnline: Bool) {
        let isBack = isOnline && !self.isOnline
        self.isOnline = isOnline
        let nightscout = [current, next].compactMap { ($0?.source as? NightscoutLive)?.source }
        Task { [libreLinkUp, dexcomShare, careLink, pumpDesk, follower] in
            await libreLinkUp.network(online: isOnline)
            await dexcomShare.network(online: isOnline)
            await careLink.network(online: isOnline)
            await pumpDesk.network(online: isOnline)
            for site in nightscout { await site.network(online: isOnline) }
            if isBack { await follower.reconnect() }
        }
        minute()
    }

    private func timeChanged() async {
        await libreLinkUp.timeChanged()
        await dexcomShare.timeChanged()
        for running in [current, next] { await (running?.source as? NightscoutLive)?.source.timeChanged() }
        await follower.reconnect()
    }

    /// What changes with time alone.
    private func minute() {
        if current?.read.kind == .sukrara { current?.source.look() }
        takeOverIfReady()
        tellAccounts()
        tellLink()
        pumpDesk.minute()
    }

    // MARK: Choosing

    var facts: SourceFacts {
        SourceFacts(
            person: choice.current?.person, kind: choice.current?.kind, pairing: choice.pairing,
            next: choice.next?.kind,
            nextPerson: choice.next?.person, since: choice.current == nil ? nil : choice.since)
    }

    /// Reads `kind` from now on; with another source in use, as soon as `kind` gives glucose.
    func choose(_ person: Whose, _ kind: SourceKind) async -> Answer {
        await opening?.value
        guard isOpen else { return .failure(.notStored) }
        if kind == .dexcomShare, dexcom.pending != nil {
            // each account has a history of its own: this one never goes on with another's
            let identity = dexcom.account
            await dexcomShare.adopt(same: false)
            choice.picks[SourceKind.dexcomShare.rawValue] = identity
        }
        var read = SourceChoice.Read(person: person, kind: kind)
        switch kind {
        case .sensor: if sensor == nil { return .failure(.noLogic) }
        case .sukrara: if !isLinked { return .failure(.notAllowed) }
        case .libreLinkUp, .dexcomShare, .careLink: read.of = choice.picks[kind.rawValue] ?? ""
        case .nightscout: read.of = choice.site ?? ""
        case .lanJuggluco:
            guard choice.jugglucoAddress != nil else { return .failure(.notAllowed) }
            if case .failure(let why) = await readsJuggluco(of: person) { return .failure(why) }
            read.of = juggluco.snapshot.whose
        }
        if [.libreLinkUp, .dexcomShare, .careLink, .nightscout].contains(kind), read.of.isEmpty {
            return .failure(.notAllowed)
        }
        return await pick(read)
    }

    private func pick(_ read: SourceChoice.Read) async -> Answer {
        if read == choice.current {
            guard change({ $0.next = nil }) else { return .failure(.notStored) }
            await drop()
            tellAll()
            return .success(())
        }
        if let now = choice.current, now.kind == read.kind, now.of == read.of {
            // the same glucose, and only whose it is was said anew
            guard change({ $0.current = read }) else { return .failure(.notStored) }
            tellAll()
            // said once more: whether it goes out to followers is bound to it
            if let current { hear(.history(history(read)), from: current) }
            return .success(())
        }
        // one service reads one person at a time: its other one can't go on meanwhile. Nor can a sensor that was chosen and
        // never scanned, while someone is asked
        let isUnused = choice.current?.kind == .sensor && choice.pairing != .paired && ownNewest == nil
        let replaces =
            choice.current == nil || (choice.current?.kind == read.kind && read.kind != .nightscout)
            || (isUnused && read.kind == .sukrara)
        guard
            change({
                if replaces {
                    ($0.current, $0.next) = (read, nil)
                } else {
                    $0.next = read
                }
            })
        else { return .failure(.notStored) }
        guard let source = source(read) else { return .failure(.noLogic) }
        await drop()
        let new = Running(read, source)
        if replaces {
            let old = current
            current = nil
            await old?.stop()
            tellSource()
            run(new)
        } else {
            wait(new)
            tellSource()
            takeOverIfReady()
        }
        listKept()
        tellAll()
        return .success(())
    }

    /// The one that waited isn't wanted.
    private func drop() async {
        let old = next
        next = nil
        await old?.stop()
    }

    private func source(_ read: SourceChoice.Read) -> (any LiveSource)? {
        switch read.kind {
        case .sensor: return sensor
        case .careLink: return AccountSource.careLink(careLink, whose: read.of, clock: clock)
        case .libreLinkUp: return AccountSource.libreLinkUp(libreLinkUp, patient: read.of, clock: clock)
        case .dexcomShare: return AccountSource.dexcomShare(dexcomShare, account: read.of, clock: clock)
        case .sukrara:
            return FollowLive(
                follower, clock: clock, known: { [weak self] in self?.choice.follows },
                isOnline: { [weak self] in self?.isOnline ?? true })
        case .nightscout:
            let site = NightscoutSource.files(kept: places.paths.kept, http: places.nightscout)
            let secrets = places.secrets
            let root = read.of
            return NightscoutLive(site, root: root, clock: clock) { [weak self] in
                let bothWays = await self?.choice.nightscoutTreatments ?? true
                return SourceDesk.config(root, secrets, treatments: bothWays)
            }
        case .lanJuggluco: return juggluco.live(clock: clock)
        }
    }

    nonisolated private static func config(
        _ root: String, _ secrets: any SecretStoring, treatments: Bool
    ) -> NightscoutConfig {
        do {
            let token = try secrets.read(account: MacSettings.nightscoutSecretAccount)
            return NightscoutConfig(
                site: root, secret: token.map { String(decoding: $0, as: UTF8.self) } ?? "", treatments: treatments)
        } catch {
            return NightscoutConfig(site: root, secret: "", treatments: treatments, unreadable: true)
        }
    }

    private static let ownSensor = "sensor-own"

    func stored(of history: String) async -> (any ReadingsStoring)? {
        guard let current, self.history(current.read) == history else { return nil }
        return await (current.source as? NightscoutLive)?.source.store
    }

    /// The history a source reads, known before it says so; nil = it says so itself.
    private func history(_ read: SourceChoice.Read) -> String? {
        switch read.kind {
        case .sensor: choice.pairing == .paired ? Self.ownSensor : nil
        case .libreLinkUp: KeptHistory.id(.libreLinkUp, read.of)
        case .dexcomShare: KeptHistory.id(.dexcomShare, read.of)
        case .nightscout: KeptHistory.id(.nightscout, read.of)
        case .lanJuggluco: juggluco.history
        // before their yes it is nobody's
        case .sukrara:
            follow.link.isFollowing || follow.keychainUnreadable
                ? (follow.identity ?? choice.follows).map { KeptHistory.id(.sukrara, $0) } : nil
        case .careLink: KeptHistory.id(.miniMed, read.of)
        }
    }

    /// In use from now on.
    private func run(_ running: Running) {
        current = running
        begin(running)
    }

    private func wait(_ running: Running) {
        next = running
        begin(running)
    }

    private func begin(_ running: Running) {
        let id = history(running.read)
        // whose it is, before the first answer: *No data* counts from here
        hear(.history(id), from: running)
        // it holds the source no longer than until it has started; the source itself never holds `running`
        running.beginning = Task { [weak self, running] in
            let since = await id.asyncFlatMap { await self?.newest($0) }
            guard let self, !running.isOver else { return }
            running.source.start(since: since) { [weak self, weak running] news in
                guard let self, let running else { return }
                hear(news, from: running)
            }
        }
        if running.read.kind == .nightscout, let site = (running.source as? NightscoutLive)?.source {
            nightscoutFeed?.cancel()
            let root = running.read.of
            nightscoutFeed = Task { [weak self] in
                for await snapshot in await site.snapshots() {
                    guard !Task.isCancelled else { return }
                    self?.nightscout = snapshot
                    self?.pumpDesk.hears(nightscout: snapshot, of: root, site)
                    self?.tellAccounts()
                }
            }
            let isOnline = isOnline
            Task { await site.network(online: isOnline) }
        }
    }

    private func hear(_ news: SourceNews, from running: Running) {
        // the scan's sheet is still there, or was closed: what the sensor says is somebody's from its first word on
        if running.read.kind == .sensor, sensor?.isPaired == true { paired(.paired) }
        if case .readings(let readings) = news, let newest = readings.map(\.t).max() {
            running.newest = max(running.newest ?? newest, newest)
        }
        if running === current {
            tell?(news)
        } else if running === next {
            // another person: nothing said before is about them
            if case .history = news { running.waiting = [] }
            if case .said(let words, let done) = news {
                // it may wait for hours: iOS gets its time back now
                done()
                running.waiting.append(.said(words, done: {}))
            } else {
                running.waiting.append(news)
            }
        } else {
            return
        }
        takeOverIfReady()
    }

    /// Whether the one that waits may take over: it gives glucose, or the one in use gives none anyway.
    nonisolated static func takesOver(old: Date?, new: Date?, now: Date) -> Bool {
        func gives(_ newest: Date?) -> Bool {
            newest.map { now.timeIntervalSince($0) <= SourceHealth.silentAfter } ?? false
        }
        return gives(new) || !gives(old)
    }

    private func takeOverIfReady() {
        guard let next, let old = current,
            // a request to follow has nobody yet: until they answer, whatever is there goes on
            next.read.kind != .sukrara || follow.link.isFollowing,
            // no sensor is paired yet: silence isn't a reason to leave a source that may come back
            next.read.kind != .sensor || choice.pairing == .paired,
            // a sensor that warms up gives nothing for an hour: whatever is there goes on, also when it is silent now
            Self.takesOver(
                old: next.read.kind == .sensor ? clock.now : old.newest, new: next.newest, now: clock.now)
        else { return }
        // on a full disk it is kept with the next change: the new one's lows don't wait for that
        let before = choice
        (choice.current, choice.next) = (next.read, nil)
        choice.changed(from: before, at: clock.now)
        try? save()
        self.next = nil
        current = next
        let leaves = old.read.kind == .sukrara
        if leaves { _ = change { $0.isLeaving = true } }
        tellSource()
        for news in next.waiting { tell?(news) }
        next.waiting = []
        Task { [weak self] in
            await old.stop()
            if leaves { await self?.leave(keepHistory: true) }
            self?.listKept()
            self?.tellAll()
        }
    }

    /// No source from now on.
    private func none() async -> Answer {
        guard change({ ($0.current, $0.next) = (nil, nil) }) else { return .failure(.notStored) }
        await drop()
        let old = current
        current = nil
        await old?.stop()
        tellSource()
        tell?(.history(nil))
        return .success(())
    }

    // MARK: This iPhone's own sensor

    func scanSensor() async -> Result<ScanOutcome, Refusal> {
        guard let sensor else { return .failure(.noLogic) }
        let result = await sensor.scan()
        if sensor.isPaired {
            paired(.paired)
        } else if case .success(.libreAppHasIt) = result {
            paired(.libreAppHasIt)
        }
        return result
    }

    func signInToLibreView(email: String, password: String) async -> Answer {
        guard let sensor else { return .failure(.noLogic) }
        let answer = await sensor.signInToLibreView(email: email, password: password)
        if case .success = answer { paired(.signedIn) }
        return answer
    }

    func forgetSensor() async -> Answer {
        // iOS may have started the app for just this
        await opening?.value
        guard isOpen else { return .failure(.notStored) }
        guard let sensor else { return .failure(.noLogic) }
        guard change({ $0.pairing = .none }) else { return .failure(.notStored) }
        await sensor.forget()
        tellSource()
        for running in [current, next] {
            if let running, running.read.kind == .sensor { hear(.history(nil), from: running) }
        }
        listKept()
        return .success(())
    }

    func resend(from minute: Int) { if current?.read.kind == .sensor { sensor?.resend(from: minute) } }

    /// Once `paired` it stays so: a later scan only answers.
    private func paired(_ pairing: SourceFacts.Pairing) {
        guard choice.pairing != .paired, choice.pairing != pairing else { return }
        // on a full disk it is kept with the next change: the sensor has let go of the other phone already
        choice.pairing = pairing
        try? save()
        tellSource()
        guard pairing == .paired else { return }
        // read again: no longer among what is only kept
        listKept()
        for running in [current, next] {
            if let running, running.read.kind == .sensor { hear(.history(Self.ownSensor), from: running) }
        }
    }

    // MARK: Following

    private var isLinked: Bool {
        switch follow.link {
        case .notFollowing, .joining: false
        default: true
        }
    }

    private func take(_ snapshot: FollowerSnapshot) {
        follow = snapshot
        if let identity = snapshot.identity, identity != choice.follows { _ = change { $0.follows = identity } }
        // following, and nothing says so (the file was damaged): they are never dropped without a word
        if isOpen, followIsKnown, snapshot.link.isFollowing, !choice.isLeaving, choice.current?.kind != .sukrara,
            choice.next?.kind != .sukrara
        {
            Task { _ = await pick(SourceChoice.Read(person: .theirs, kind: .sukrara)) }
        }
        tellLink()
        takeOverIfReady()
    }

    /// Only reads the invite: nobody hears of it.
    func lookUp(invite text: String) async -> Result<InviteFacts, Refusal> {
        guard isOpen else { return .failure(.notStored) }
        // said at once, not after the relays' time is over. Made-up ones are on this computer
        guard isOnline || places.isMadeUp else { return .failure(.offline) }
        do {
            let invite = try await follower.read(link: Self.link(in: text))
            let facts = InviteFacts(
                link: text, by: Profile.shownName(invite.profile?.name) ?? String(localized: "Someone"),
                of: invite.identity, picture: invite.profile?.avatar)
            invites[text] = invite
            return .success(facts)
        } catch {
            return .failure(Self.refusal(error))
        }
    }

    /// The invite in what was pasted: a link alone, or a message with one.
    nonisolated static func link(in text: String) -> String {
        text.split(whereSeparator: \.isWhitespace).map(String.init).first { InviteLink.parse($0) != nil } ?? text
    }

    /// A link that was opened, maybe the one that started the app: looked up, and kept until it is answered. A newer link
    /// takes its place.
    func open(invite text: String) async -> Answer {
        await opening?.value
        await forgetInvite()
        let mine = UUID()
        openedLink = mine
        let found = await lookUp(invite: text)
        guard openedLink == mine else { return .failure(.cancelled) }
        switch found {
        case .success(let invite):
            openedInvite = invite
            tellLink()
            return .success(())
        case .failure(let why):
            openedLink = nil
            return .failure(why)
        }
    }

    func forgetInvite() async {
        if openedLink != nil, openedInvite == nil { await follower.cancelJoin() }
        (openedLink, openedInvite) = (nil, nil)
        tellLink()
    }

    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer {
        guard isOpen else { return .failure(.notStored) }
        if invites[invite.link] == nil {
            // iOS ended the app since it was looked up
            if case .failure(let why) = await lookUp(invite: invite.link) { return .failure(why) }
        }
        guard let found = invites[invite.link] else { return .failure(.notAnInvite) }
        return await join(found.identity, whose: whose, as: name) { [follower] () async throws(FollowerJoinError) in
            try await follower.join(invite: found)
        }
    }

    /// `ask` makes this iPhone's key and asks `identity`, over the internet or beside their phone.
    private func join(
        _ identity: String, whose: Whose, as name: String, ask: () async throws(FollowerJoinError) -> Void
    ) async -> Answer {
        // one person at a time: the page said that whoever is followed or was asked is left for this one
        let isInstead = isAskedOrFollowed && follow.identity != identity
        if isInstead, !(await makeRoom()) { return .failure(.notStored) }
        await follower.setProfile(name: name.orNil ?? Self.phoneName, avatar: picture)
        do { try await ask() } catch {
            // left already: nobody is followed then, and another source goes on
            if isInstead, choice.current == nil { _ = await none() }
            if isInstead, choice.next?.kind == .sukrara, change({ $0.next = nil }) { await drop() }
            tellAll()
            return .failure(Self.refusal(error))
        }
        (openedLink, openedInvite) = (nil, nil)
        invites = [:]
        _ = change { $0.follows = identity }
        let answer = await pick(SourceChoice.Read(person: whose, kind: .sukrara, of: identity))
        // asked, and this iPhone couldn't keep that it is the source: better not asked at all
        if case .failure = answer { await follower.unfollow(keepHistory: false) }
        return answer
    }

    /// Nobody hears of it before somebody is followed or was asked: then the next `join` says it.
    func set(me: Me) async -> Answer {
        picture = me.picture ?? picture ?? follow.me?.avatar
        guard isAskedOrFollowed else { return .success(()) }
        guard isOpen else { return .failure(.notStored) }
        await follower.setProfile(name: me.name.orNil ?? Self.phoneName, avatar: picture)
        tellLink()
        return .success(())
    }

    // MARK: Nearby

    var nearby: any NearbyFollowing { self }

    func search(nearby isOn: Bool) async { await follower.searchNearby(isOn) }

    func bluetoothAllowed() async { await follower.nearbyAllowed() }

    func join(nearby offer: PhoneNearby, whose: Whose, as name: String) async -> Answer {
        guard isOpen else { return .failure(.notStored) }
        guard let found = follow.nearbyOffer, found.invite.identity == offer.of else { return .failure(.used) }
        return await join(found.invite.identity, whose: whose, as: name) {
            [follower] () async throws(FollowerJoinError) in try await follower.joinNearby(found)
        }
    }

    func compared(isSame: Bool) async -> Answer {
        guard isSame else {
            // whoever answered isn't who is beside the person: nothing of theirs was used, and nobody is told
            guard await follower.confirmNearby(same: false) else { return .failure(.used) }
            return await stopFollowing()
        }
        return await follower.confirmNearby(same: true) ? .success(()) : .failure(.used)
    }

    /// Also takes back a request, and forgets one that ended without a yes.
    func stopFollowing() async -> Answer {
        let had = follow.link.isFollowing
        guard change({ $0.isLeaving = true }) else { return .failure(.notStored) }
        if choice.current?.kind == .sukrara {
            // another one waits: it is the source now
            let other = choice.next
            if case .failure(let why) = await none() { return .failure(why) }
            await leave(keepHistory: had)
            if let other { return await pick(other) }
        } else {
            if choice.next?.kind == .sukrara {
                _ = change { $0.next = nil }
                await drop()
            }
            await leave(keepHistory: had)
        }
        listKept()
        tellAll()
        return .success(())
    }

    private var isAskedOrFollowed: Bool {
        if case .requested = follow.link { return true }
        return follow.link.isFollowing
    }

    /// Leaves whoever is followed or was asked, for the next one to take their place at once: until then the source is told
    /// to nobody. false = nothing changed.
    private func makeRoom() async -> Bool {
        let had = follow.link.isFollowing
        let isSource = choice.current?.kind == .sukrara
        guard
            change({
                $0.isLeaving = true
                if isSource { $0.current = nil }
            })
        else { return false }
        // before it ends: that they are no longer followed is no news to alert about
        tellLink()
        if isSource { await current?.stop() }
        await leave(keepHistory: had)
        return true
    }

    /// Tells the wearer; what came from them stays in the list of what is kept, or goes.
    private func leave(keepHistory: Bool) async {
        await follower.unfollow(keepHistory: keepHistory)
        _ = change { ($0.isLeaving, $0.follows) = (false, nil) }
        // how it stands now is told before the answer
        await readFollow()
    }

    /// How following stands now: the snapshots of `listen` come when they come.
    private func readFollow() async {
        for await snapshot in await follower.snapshots() {
            take(snapshot)
            break
        }
    }

    nonisolated private static func refusal(_ error: FollowerJoinError) -> Refusal {
        switch error {
        case .invalidLink, .fingerprintMismatch: .notAnInvite
        case .notFound: .notFound
        case .expired: .expired
        case .offline: .offline
        case .updateToJoin: .updateHere
        case .inviterUpdates: .updateThere
        case .alreadyFollowing: .following
        case .cancelled: .cancelled
        case .keychain, .keyFailed, .historyWaits: .notStored
        }
    }

    // MARK: The log

    func begun() async {
        await opening?.value
        await current?.beginning?.value
    }

    /// nil = the source keeps none: the hub's own is the log. Never said before it is known where the glucose comes from: a dose for the
    /// person who is followed would stay on this iPhone. The hub's line may wait for it: nothing that opens here waits for the line.
    func log(_ entries: [Treatment]) async -> Answer? {
        await begun()
        if let current { return await current.source.log(entries) }
        return isOpen && choice.current == nil ? nil : .failure(.notStored)
    }

    // MARK: Accounts

    func signIn(_ login: SourceLogin) async -> Result<SignedIn, SignInTrouble> {
        guard isOpen else { return .failure(.notStored) }
        switch login {
        case .libreLinkUp(let email, let password):
            return signedIn(await libreLinkUp.connect(email: email, password: password))
        case .dexcomShare(let region, let name, let password):
            return signedIn(await dexcomShare.connect(region: region, name: name, password: password))
        case .nightscout(let address, let token): return await signIn(site: address, token: token)
        case .careLink(let country, let browse): return await signIn(careLinkIn: country, browse)
        case .juggluco(let address, let secret): return await connectJuggluco(at: address, secret: secret)
        }
    }

    /// Keeps where it is and its secret once it has answered there.
    private func connectJuggluco(at typed: String, secret: String) async -> Result<SignedIn, SignInTrouble> {
        let address = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        let secret = secret.trimmingCharacters(in: .whitespacesAndNewlines)
        let answer = await juggluco.tryOut(address: address, secret: secret)
        guard case .success = answer else { return answer }
        do { try juggluco.keep(secret: secret) } catch { return .failure(.notStored) }
        guard change({ $0.jugglucoAddress = address }) else { return .failure(.notStored) }
        juggluco.address = address
        // read already: at that address from now on
        askJuggluco(anew: true)
        tellAccounts()
        return answer
    }

    /// `anew`: a secret that was refused may be the right one now.
    private func askJuggluco(anew: Bool = false) {
        guard !anew else {
            Task { [weak self, source = juggluco.source] in
                await source.sendsSecretAgain()
                self?.askJuggluco()
            }
            return
        }
        for running in [current, next] where running?.read.kind == .lanJuggluco {
            (running?.source as? AccountSource<LanSnapshot>)?.ask()
        }
    }

    func tellJuggluco(_ ask: JugglucoAsk) async {
        if case .answer(.someoneElse, let host) = ask {
            // said to be another's before a word of theirs is read: nothing of it goes to one's own followers or uploads
            guard juggluco.snapshot.state == .another(host), jugglucoIsTheirs() else { return }
        }
        await juggluco.does(ask)
    }

    var foundJuggluco: FoundJuggluco? { juggluco.found?.what }

    private var whoseJuggluco: Whose? {
        choice.jugglucoIs
            ?? [choice.current, choice.next].compactMap { $0?.kind == .lanJuggluco ? $0?.person : nil }.first
    }

    /// Juggluco is chosen for `person`. For the other one than until now, the Juggluco that was just found is the one to read, and
    /// nothing that was read before is in its history.
    private func readsJuggluco(of person: Whose) async -> Answer {
        if let before = whoseJuggluco, before != person {
            guard juggluco.found != nil else { return .failure(.notAllowed) }
            // whoever's it was: nobody else gets it while this goes on
            guard jugglucoIsTheirs() else { return .failure(.notStored) }
            guard await juggluco.readsAnother() else { return .failure(.notAllowed) }
        }
        return change { $0.jugglucoIs = person } ? .success(()) : .failure(.notStored)
    }

    /// What it reads is another person's from now on, and the hub knows it; false = that couldn't be kept.
    private func jugglucoIsTheirs() -> Bool {
        // whom it reads now: who is chosen next is another one than them, or the same
        let who = juggluco.snapshot.whose
        guard
            change({
                $0.jugglucoIs = .theirs
                let theirs = SourceChoice.Read(person: .theirs, kind: .lanJuggluco, of: who)
                if $0.current?.kind == .lanJuggluco { $0.current = theirs }
                if $0.next?.kind == .lanJuggluco { $0.next = theirs }
            })
        else { return false }
        for running in [current, next] where running?.read.kind == .lanJuggluco { running?.read.person = .theirs }
        tellSource()
        if let current, current.read.kind == .lanJuggluco { hear(.history(juggluco.history), from: current) }
        return true
    }

    func set(nightscoutTreatments isOn: Bool) async -> Answer {
        guard change({ $0.nightscoutTreatments = isOn }) else { return .failure(.notStored) }
        tellAccounts()
        for running in [current, next] { await (running?.source as? NightscoutLive)?.takesChoice() }
        return .success(())
    }

    func signInAgain(_ kind: SourceKind) async -> Result<SignedIn, SignInTrouble> {
        switch kind {
        case .libreLinkUp: signedIn(await libreLinkUp.recheck(saved: choice.picks[kind.rawValue]))
        case .dexcomShare: signedIn(await dexcomShare.check())
        case .careLink: await signedIn(careLink.recheck(saved: picked.orNil))
        case .sensor, .nightscout, .lanJuggluco, .sukrara: .failure(.noLogic)
        }
    }

    private func signedIn(_ answer: LluConnectResult) -> Result<SignedIn, SignInTrouble> {
        switch answer {
        case .connected(let people, let picked):
            if let picked {
                guard change({ $0.picks[SourceKind.libreLinkUp.rawValue] = picked }) else {
                    return .failure(.notStored)
                }
                return .success(.ready)
            }
            return .success(.choose(people.map { Account.Person(id: $0.id, name: $0.name.orNil) }))
        case .badCredentials: return .failure(.refused(again: false))
        case .terms: return .failure(.terms)
        case .rateLimited: return .failure(.busy)
        case .noOne: return .failure(.nobodyShares)
        case .unreachable: return .failure(.unreachable)
        case .offline: return .failure(.offline)
        case .stopped: return .failure(.stopped)
        case .maintenance: return .failure(.maintenance)
        }
    }

    private func signedIn(_ answer: DexcomShareResult?) -> Result<SignedIn, SignInTrouble> {
        switch answer {
        case .connected(let identity, let glucose, _):
            guard change({ $0.picks[SourceKind.dexcomShare.rawValue] = identity }) else { return .failure(.notStored) }
            return .success(glucose ? .ready : .noGlucose)
        case .refused(let again): return .failure(.refused(again: again))
        case .locked(let until): return .failure(.locked(until: until))
        case .rateLimited: return .failure(.busy)
        case .unreachable: return .failure(.unreachable)
        case .offline: return .failure(.offline)
        case .stopped: return .failure(.stopped)
        case nil: return .failure(.cancelled)
        }
    }

    /// Whom a care partner account reads.
    private var picked: String { CareLinkSource.patient(of: choice.picks[SourceKind.careLink.rawValue] ?? "") }

    /// Medtronic's own page takes the password; `browse` opens it and gives what it answered, nil when it was closed.
    private func signIn(careLinkIn country: String, _ browse: @MainActor (URL) async -> URL?) async -> Result<
        SignedIn, SignInTrouble
    > {
        let begun = await careLink.begin(country: country)
        guard case .page(let page) = begun else { return .failure(begun.trouble ?? .unreachable) }
        let answer = await careLink.finish(callback: await browse(page))
        if case .connected = answer { _ = change { $0.careLinkCountry = country } }
        if case .noOne = answer { _ = change { $0.careLinkCountry = country } }
        return await signedIn(answer)
    }

    private func signedIn(_ answer: CareLinkConnectResult) async -> Result<SignedIn, SignInTrouble> {
        // who is signed in is told before the answer
        for await snapshot in await careLink.snapshots() {
            take(snapshot)
            break
        }
        switch answer.answer {
        case .success((let pick?, _)):
            guard change({ $0.picks[SourceKind.careLink.rawValue] = pick }) else { return .failure(.notStored) }
            return .success(.ready)
        case .success((nil, let people)): return .success(.choose(people))
        case .failure(let why): return .failure(why)
        }
    }

    private func take(_ snapshot: CareLinkSnapshot) {
        care = snapshot
        pumpDesk.hears(careLink: snapshot)
        tellAccounts()
        onCareLink?(snapshot)
    }

    /// Asks the site once, with nothing kept: a wrong address or token never takes the place of what works.
    private func signIn(site typed: String, token: String) async -> Result<SignedIn, SignInTrouble> {
        let site = NightscoutSite.parse(typed)
        switch site.problem {
        case .url: return .failure(.notAnAddress)
        case .https: return .failure(.notSecure)
        case nil: break
        }
        guard places.allowsLoopback || site.url?.scheme == "https" else { return .failure(.notSecure) }
        let token = (token.trimmingCharacters(in: .whitespacesAndNewlines).orNil ?? site.token) ?? ""
        let trial = FileManager.default.temporaryDirectory.appending(
            path: "nightscout-\(UUID().uuidString)", directoryHint: .isDirectory)
        let source = NightscoutSource.files(kept: trial, http: places.nightscout)
        await source.network(online: isOnline)
        // treatments aren't sent by a try
        await source.set(NightscoutConfig(site: site.root, secret: token, treatments: false))
        var answer: NightscoutSnapshot?
        for await snapshot in await source.snapshots() where snapshot.outcome != nil {
            answer = snapshot
            break
        }
        await source.set(nil)
        try? FileManager.default.removeItem(at: trial)
        guard !Task.isCancelled else { return .failure(.cancelled) }
        switch answer?.outcome {
        case .ok: break
        case .refused: return .failure(.refused(again: false))
        case .notFound: return .failure(.notNightscout)
        case .rateLimited: return .failure(.busy)
        case .network: return .failure(isOnline ? .unreachable : .offline)
        case .server, .terms, .notShared, .retired, .maintenance, nil: return .failure(.unreachable)
        }
        do {
            if token.isEmpty {
                try places.secrets.delete(account: MacSettings.nightscoutSecretAccount)
            } else {
                try places.secrets.write(Data(token.utf8), account: MacSettings.nightscoutSecretAccount)
            }
        } catch { return .failure(.notStored) }
        guard change({ $0.site = site.root }) else { return .failure(.notStored) }
        // the same site with another token, already read: it is asked with that one now
        for running in [current, next] where running?.read.of == site.root {
            (running?.source as? NightscoutLive)?.ask()
        }
        tellAccounts()
        return .success(answer?.readings.isEmpty == false ? .ready : .noGlucose)
    }

    func read(_ person: Account.Person, from kind: SourceKind) async -> Answer {
        guard kind == .libreLinkUp || kind == .careLink, change({ $0.picks[kind.rawValue] = person.id }) else {
            return .failure(.notStored)
        }
        return .success(())
    }

    func retry(_ kind: SourceKind) {
        Task { [libreLinkUp, dexcomShare, careLink, follower] in
            switch kind {
            case .libreLinkUp: await libreLinkUp.retry(byPerson: true)
            case .dexcomShare: await dexcomShare.retry(byPerson: true)
            case .careLink: await careLink.retry(byPerson: true)
            case .sukrara: await follower.reconnect()
            case .nightscout, .lanJuggluco, .sensor: break
            }
        }
        if kind == .lanJuggluco { askJuggluco(anew: true) }
        for running in [current, next] where running?.read.kind == kind {
            if kind == .sensor { running?.source.look() }
            (running?.source as? NightscoutLive)?.ask()
        }
    }

    func signOut(_ kind: SourceKind) async -> Answer {
        if choice.current?.kind == kind {
            let other = choice.next.flatMap { $0.kind == kind ? nil : $0 }
            if case .failure(let why) = await none() { return .failure(why) }
            if let other { _ = await pick(other) }
        } else if choice.next?.kind == kind {
            _ = await keepCurrent()
        }
        _ = change {
            $0.picks[kind.rawValue] = nil
            if kind == .nightscout { $0.site = nil }
            if kind == .lanJuggluco { $0.jugglucoAddress = nil }
        }
        switch kind {
        case .libreLinkUp:
            await libreLinkUp.signOut()
            for await snapshot in await libreLinkUp.snapshots() {
                llu = snapshot
                break
            }
        case .dexcomShare:
            await dexcomShare.signOut()
            for await snapshot in await dexcomShare.snapshots() {
                dexcom = snapshot
                break
            }
        case .careLink:
            await careLink.signOut()
            for await snapshot in await careLink.snapshots() {
                take(snapshot)
                break
            }
        case .nightscout:
            try? places.secrets.delete(account: MacSettings.nightscoutSecretAccount)
            nightscoutFeed?.cancel()
            nightscout = .off
            pumpDesk.hears(nightscout: .off, of: nil, nil)
        case .lanJuggluco: juggluco.forget()
        case .sensor, .sukrara: break
        }
        listKept()
        tellAll()
        return .success(())
    }

    func keepCurrent() async -> Answer {
        let isRequest = choice.next?.kind == .sukrara
        guard change({ $0.next = nil }) else { return .failure(.notStored) }
        await drop()
        if isRequest { await leave(keepHistory: false) }
        tellAll()
        return .success(())
    }

    // MARK: What is kept of people no longer read

    /// `asks`: the hub is asked again what it has of this iPhone's own sensors.
    private func listKept(asks: Bool = true) {
        let used = Set([choice.current, choice.next].compactMap { $0.flatMap(history) })
        kept = KeptHistory.notShown(with: used, in: places.paths.kept).compactMap { info in
            let kind: SourceKind? =
                switch info.kind {
                case .libreLinkUp: .libreLinkUp
                case .dexcomShare: .dexcomShare
                case .nightscout: .nightscout
                case .sukrara: .sukrara
                case .miniMed: .careLink
                case .lanJuggluco: .lanJuggluco
                case nil: nil
                }
            return kind.map {
                KeptPerson(
                    id: info.id, kind: $0, name: info.name?.orNil,
                    since: Date(timeIntervalSince1970: TimeInterval(info.keptAt)))
            }
        }
        if let ownNewest, !used.contains(Self.ownSensor) {
            kept.insert(KeptPerson(id: Self.ownSensor, kind: .sensor, name: nil, since: ownNewest), at: 0)
        }
        tellAccounts()
        guard asks else { return }
        Task {
            let newest = await newest(Self.ownSensor)
            guard newest != ownNewest else { return }
            ownNewest = newest
            listKept(asks: false)
        }
    }

    func delete(_ kept: KeptPerson) async {
        listKept()
        // it may be read again since the question was asked
        guard self.kept.contains(where: { $0.id == kept.id }) else { return }
        KeptHistory.delete(kept.id, in: places.paths.kept)
        await libreLinkUp.deleted(kept.id)
        await dexcomShare.deleted(kept.id)
        await careLink.deleted(kept.id)
        await juggluco.source.deleted(kept.id)
        tell?(.forgotten(kept.id))
        if kept.id == Self.ownSensor { ownNewest = nil }
        // the hub is only now told: what it said would be from before
        listKept(asks: false)
    }

    // MARK: Telling

    private func tellAll() {
        tellSource()
        tellAccounts()
        tellLink()
    }

    private func tellSource() {
        guard told.source != facts else { return }
        told.source = facts
        tell?(.source(facts))
    }

    private func tellAccounts() {
        guard isOpen else { return }
        let now = clock.now
        var known: [SourceKind: Account] = [:]
        known[.libreLinkUp] = llu.account(at: now)
        known[.dexcomShare] = dexcom.account(at: now)
        known[.careLink] = care.account(at: now, isUS: CareLink.isUS(choice.careLinkCountry ?? ""))
        if let site = choice.site {
            known[.nightscout] = nightscout.account(site: site, at: now)
            known[.nightscout]?.bothWays = choice.nightscoutTreatments ?? true
        }
        if let address = choice.jugglucoAddress {
            let isRead = [choice.current, choice.next].contains { $0?.kind == .lanJuggluco }
            known[.lanJuggluco] = juggluco.snapshot.account(address: address, isRead: isRead, at: now)
        }
        let accounts = AccountFacts(known: known, kept: kept)
        guard told.accounts != accounts else { return }
        told.accounts = accounts
        tell?(.accounts(accounts))
    }

    private func tellLink() {
        guard isOpen, followIsKnown else { return }
        var link = follow.linkFacts(at: clock.now, me: follow.me, opened: openedInvite)
        // its last goodbye is under way
        if choice.isLeaving { link.state = .none }
        if !isOnline, link.path != .nearby { link.path = .offline }
        guard told.link != link else { return }
        told.link = link
        tell?(.link(link))
    }
}

nonisolated extension Optional where Wrapped: Sendable {
    /// `flatMap` with a question that takes a moment.
    fileprivate func asyncFlatMap<T>(_ ask: (Wrapped) async -> T?) async -> T? {
        guard let self else { return nil }
        return await ask(self)
    }
}
