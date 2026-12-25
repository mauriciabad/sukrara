// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// Where the follower keeps the wearer's data. `files(in:)` = the real files under App Support.
public struct FollowerStores: Sendable {
    public var readings: any ReadingsStoring
    public var treatments: any TreatmentStoring
    public var sensor: SensorStateStore
    public var settings: WearerSettingsStore
    /// The `leave` messages still on their way (PROTOCOL-v2 "Leave"); never wiped with the wearer's data.
    public var leaves: LeaveOutboxStore
    /// Moves the wearer's readings and treatments aside as a kept history (`unfollow(keepHistory: true)`): the wearer's
    /// identity and name. nil = nothing to keep them in (they are wiped).
    public var keep: (@Sendable (_ identity: String, _ name: String?) async throws -> Void)?
    /// Takes a kept history of the wearer joined back into the (empty) stores: following the same person again shows
    /// what was kept at the leave (`KeptHistory`). nil = nothing kept.
    public var restore: (@Sendable (_ identity: String) async -> Void)?

    public init(
        readings: any ReadingsStoring, treatments: any TreatmentStoring, sensor: SensorStateStore,
        settings: WearerSettingsStore, leaves: LeaveOutboxStore,
        keep: (@Sendable (_ identity: String, _ name: String?) async -> Void)? = nil,
        restore: (@Sendable (_ identity: String) async -> Void)? = nil
    ) {
        self.readings = readings
        self.treatments = treatments
        self.sensor = sensor
        self.settings = settings
        self.leaves = leaves
        self.keep = keep
        self.restore = restore
    }

    public static func files(_ paths: SukraraPaths, clock: any TimeSource) -> FollowerStores {
        let readings = ReadingsFileStore(directory: paths.appSupport, clock: clock)
        let treatments = TreatmentFileStore(directory: paths.appSupport, clock: clock)
        return FollowerStores(
            readings: readings, treatments: treatments,
            sensor: SensorStateStore(url: paths.sensorFile, clock: clock),
            settings: WearerSettingsStore(url: paths.wearerSettingsFile, clock: clock),
            leaves: LeaveOutboxStore(url: paths.leaveOutboxFile, clock: clock),
            keep: { identity, name in
                let id = KeptHistory.id(.sukrara, identity)
                KeptHistory.putApart(id, in: paths.kept)
                try KeptHistory.keep(
                    from: paths.appSupport, files: ReadingsFileStore.files + [TreatmentFileStore.fileName],
                    as: KeptHistory.Info(id: id, name: name), in: paths.kept)
            },
            restore: { identity in
                let id = KeptHistory.id(.sukrara, identity)
                guard KeptHistory.info(id, in: paths.kept) != nil else { return }
                let kept = await TreatmentFileStore(directory: KeptHistory.folder(id, in: paths.kept), clock: clock)
                    .load()
                // the kept ones go only once they are written here (a full disk refuses that)
                do {
                    try await KeptHistory.restore(id, into: readings, in: paths.kept)
                    if !kept.entries.isEmpty {
                        var log = try await treatments.load()
                        log.entries.merge(kept.entries) { $0.treatment.u >= $1.treatment.u ? $0 : $1 }
                        try await treatments.save(log)
                    }
                } catch { return }
                KeptHistory.delete(id, in: paths.kept)
            })
    }
}

/// The live follower: the protocol session (`FollowerSession`) fed by the relays and the wearer's phone over
/// Bluetooth, the stores it fills, the follower state in the Keychain, the treatment outbox and the history check.
/// Constructed by the app (21's AppModel) only when the launch plan allows relays; tests pass a `FakeRelay`.
public actor FollowerRuntime: FollowerService {
    public typealias RelayFactory = @Sendable (_ relays: [String], _ authKey: SecretKeyHex) -> any RelayLink
    public typealias NearbyFactory = @Sendable (NearbyLink.Identity) -> any NearbyTransport

    static let joinTimeout: Double = 25
    static let historyDelay: Double = 90
    static let historyInterval = 30 * 60
    static let persistInterval: TimeInterval = 300
    static let snapshotWindow: TimeInterval = 24 * 3600
    /// PROTOCOL-v2 "Bluetooth link" (link-rules.json): another wearer's phone is avoided for 10 minutes.
    public static let nearbyLeaveOther: Double = 600
    /// A phone with nothing to pair with (it may open pairing in a moment): 5 s, as Android's *Find phones nearby*
    /// (link-rules.json).
    public static let nearbyLeaveNoPairing: Double = 5
    /// How long *Stop following* waits for the wearer's phone to take the `leave` over Bluetooth.
    static let nearbyLeaveWait: Double = 3
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "follower")

    private let secrets: any SecretStoring
    private let account: String
    private let stores: FollowerStores
    private let crypto: any NostrCrypto
    private let clock: any TimeSource
    private var me: Profile
    private let makeRelays: RelayFactory
    private let makeNearby: NearbyFactory?
    private let sleep: @Sendable (Double) async throws -> Void
    /// Carries *Stop following*'s `leave` to the wearer until two relays keep it (PROTOCOL-v2 "Leave").
    private let leaver: LeaveSender

    private var session: FollowerSession?
    /// Bumped when a follow begins or ends: work that awaited across that change drops its writes, so a previous
    /// wearer's late readings or treatments never land in the next wearer's stores.
    private var generation = 0
    /// A join is between its lookup and its Keychain write (a second join is refused).
    private var beginning = false
    /// A request beside another source is being taken back: an answer that comes meanwhile is too late, and the app never sees it.
    private var cancelling = false
    private var link: LinkState = .notFollowing
    private var relays: (any RelayLink)?
    private var relayURLs: [String] = []
    private var relayTask: Task<Void, Never>?
    private var subscribed: [String: RelayFilter] = [:]
    private var nearby: (any NearbyTransport)?
    private var nearbyTask: Task<Void, Never>?
    private var nearbyState: NearbyState?
    /// The relays connected now (from the pool's connection events); nil until the first one, after each connect.
    private var connectedRelays: Set<String>?
    private var nearbyOffer: NearbyOffer?
    private var searchingNearby = false
    private var joinTask: Task<Result<Invite, FollowerJoinError>, Never>?
    private var historyTask: Task<Void, Never>?
    /// Ends the wait for the wearer's answer at the invite's expiry (#181).
    private var expiryTask: Task<Void, Never>?
    private var lastHistoryRequest: Int?
    /// When this follower last sent its `version` notice (once a run, then at most daily).
    private var versionToldAt: Int?
    /// The older wearers a *Pair nearby* offer of another version told this run (docs/48).
    private var toldNearby: Set<String> = []
    private var persisted: FollowerState?
    private var persistedAt = Date.distantPast
    private var started = false
    private var stopped = false
    /// The last connection change (connect / disconnect / reconnect): each one waits for the one before, because an
    /// actor only serializes between awaits and these suspend (overlapping ones leaked relay pools and Bluetooth
    /// centrals).
    private var lifecycle: Task<Void, Never>?
    /// A reconnect is queued and hasn't started: more triggers (wake, network, clock) join it instead of adding one.
    private var reconnectQueued = false
    private var loading = false
    /// A relay handed over everything it kept for this Mac since it connected.
    private var inboxRead = false
    /// How long the end of a wait for the wearer's answer waits for the relays.
    static let inboxWait: Double = 30
    /// The Keychain refused to read the follower item: retrying (`load()`).
    private var keychainUnreadable = false
    /// It was the person who refused (*Deny*): asking to follow someone is theirs to decide again.
    private var keychainRefused = false
    private var keychainRetry: Task<Void, Never>?
    public static let keychainBackoff = Backoff(base: 5, cap: 300)
    private var snapshotSubscribers: [UUID: AsyncStream<FollowerSnapshot>.Continuation] = [:]
    private var alertSubscribers: [UUID: AsyncStream<AlertPayload>.Continuation] = [:]
    private var pumpSubscribers: [UUID: AsyncStream<FollowerPump>.Continuation] = [:]
    /// The wearer's pump as the app's hub gets it (PROTOCOL-v2 "Pump").
    private var pumpFeed = FollowerPumpFeed()
    private var current = FollowerSnapshot.empty

    public init(
        secrets: any SecretStoring, account: String = KeychainStore.followerAccount, stores: FollowerStores,
        crypto: any NostrCrypto, clock: any TimeSource, me: Profile, makeRelays: @escaping RelayFactory,
        makeNearby: NearbyFactory? = nil,
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
        leaveRelays: RelayFactory? = nil
    ) {
        self.secrets = secrets
        self.account = account
        self.stores = stores
        self.crypto = crypto
        self.clock = clock
        self.me = me
        self.makeRelays = makeRelays
        self.makeNearby = makeNearby
        self.sleep = sleep
        leaver = LeaveSender(
            store: stores.leaves, crypto: crypto, clock: clock, makeRelays: leaveRelays ?? makeRelays, sleep: sleep)
    }

    private var now: Int { Int(clock.now.timeIntervalSince1970) }

    // MARK: - subscribers

    public func snapshots() -> AsyncStream<FollowerSnapshot> {
        let (stream, continuation) = AsyncStream.makeStream(
            of: FollowerSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        snapshotSubscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.removeSubscriber(id) } }
        continuation.yield(current)
        return stream
    }

    public func alerts() -> AsyncStream<AlertPayload> {
        let (stream, continuation) = AsyncStream.makeStream(of: AlertPayload.self, bufferingPolicy: .unbounded)
        let id = UUID()
        alertSubscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.removeSubscriber(id) } }
        return stream
    }

    public func pump() -> AsyncStream<FollowerPump> {
        let (stream, continuation) = AsyncStream.makeStream(of: FollowerPump.self, bufferingPolicy: .unbounded)
        let id = UUID()
        pumpSubscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.removeSubscriber(id) } }
        // the follow's source as it stands (a subscriber after the start still gets it)
        if let info = pumpFeed.info, let held = session?.state.pump {
            continuation.yield(.source(info, FollowerPumpFeed.update(held.payload)))
        }
        return stream
    }

    private func removeSubscriber(_ id: UUID) {
        snapshotSubscribers[id] = nil
        alertSubscribers[id] = nil
        pumpSubscribers[id] = nil
    }

    private func send(pump messages: [FollowerPump]) {
        for m in messages { for continuation in pumpSubscribers.values { continuation.yield(m) } }
    }

    // MARK: - lifecycle

    public func start() async {
        guard !started, !stopped else { return }
        started = true
        await leaver.onChange { [weak self] in await self?.publishSnapshot() }
        await load()
        sendLeaves()
    }

    /// A `leave` still waiting goes now (start, wake, network back, *Stop following*), in the background.
    private func sendLeaves() {
        Task { [leaver] in await leaver.flush() }
    }

    /// Reads the follower state from the Keychain and starts following.
    ///
    /// A read error (the login keychain not unlocked yet at a login-item launch, a denied access prompt after the app
    /// was re-signed) is usually temporary: never wipe, keep the wearer's stored data as theirs (the snapshot says
    /// `keychainUnreadable`, so the app keeps alerting on it, the no-data alarm included), and try again with backoff
    /// and on every `reconnect()` (wake, network back, panel opened). A damaged state is final: stop following, join
    /// again.
    private func load() async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        let data: Data?
        do {
            data = try secrets.read(account: account)
        } catch {
            Self.log.error("follower state unreadable: \(String(describing: error), privacy: .public)")
            link = .broken(.keyUnreadable)
            keychainUnreadable = true
            keychainRefused = KeychainError.isRefusal(error)
            if keychainRetry == nil { keychainRetry = Task { await self.retryKeychain() } }
            return await publishSnapshot()
        }
        endKeychainRetry()
        guard let data else {
            // data without its key (the person's Keychain was reset, a delete cut in the middle): kept without a name, never shown
            if await setAside().kept { await wipeStores() }
            return await publishSnapshot()
        }
        do {
            let state = try FollowerState.decode(data)
            session = try FollowerSession(state: state, crypto: crypto)
            persisted = state
            persistedAt = clock.now
            // followed right before the app ended
            if state.status == .active, state.beside != true { await bringBack() }
            // the newest pump event kept: the source (and the rows the hub stored for it) is back before the relays
            if let held = state.pump { send(pump: pumpFeed.pump(held.payload)) }
        } catch {
            link = .broken(.stateDamaged)
            return await publishSnapshot()
        }
        await serially(.connect)
    }

    /// Reads the Keychain again after 5 s, doubling to 5 min, until it answers or something else ended the wait.
    private func retryKeychain() async {
        var attempt = 0
        while keychainUnreadable, !stopped {
            do { try await sleep(Self.keychainBackoff.delay(attempt: attempt, jitter: 1)) } catch { return }
            attempt += 1
            guard keychainUnreadable, !stopped, session == nil, !beginning else { return }
            await load()
        }
    }

    /// The Keychain answered, or the person joined / stopped following meanwhile: no more retries.
    private func endKeychainRetry() {
        keychainUnreadable = false
        keychainRetry?.cancel()
        keychainRetry = nil
    }

    public func stop() async {
        guard !stopped else { return }
        stopped = true
        endKeychainRetry()
        joinTask?.cancel()
        await serially(.disconnect)
        persist(force: true)
        for continuation in snapshotSubscribers.values { continuation.finish() }
        for continuation in alertSubscribers.values { continuation.finish() }
        for continuation in pumpSubscribers.values { continuation.finish() }
        snapshotSubscribers = [:]
        alertSubscribers = [:]
        pumpSubscribers = [:]
    }

    public func reconnect() async {
        sendLeaves()
        if keychainUnreadable, !stopped, session == nil, !beginning { return await load() }  // try the Keychain now
        guard !stopped, session != nil, !reconnectQueued else { return }
        reconnectQueued = true
        await serially(.reconnect)
    }

    private enum ConnectionChange { case connect, disconnect, reconnect }

    /// Runs `change` after every earlier connection change has finished.
    private func serially(_ change: ConnectionChange) async {
        let previous = lifecycle
        let task = Task {
            await previous?.value
            switch change {
            case .connect: await connect()
            case .disconnect: await disconnect()
            case .reconnect:
                reconnectQueued = false
                await disconnect()
                await connect()
            }
        }
        lifecycle = task
        await task.value
    }

    // MARK: - joining

    /// Nobody followed, or a follow that ended (the wearer declined, another device used the invite, the wearer
    /// removed this Mac): a new invite replaces it, as on Android. A follow that waits or runs is never replaced.
    private var canJoin: Bool {
        guard let status = session?.state.status else { return true }
        return status == .declined || status == .inviteUsed || status == .revoked || status == .inviteExpired
    }

    /// Nothing is asked or replaced while the Keychain refuses the follower item: it may be a follow, or a request that waits. It
    /// is read once more here (the person is at the Mac, so the Keychain is probably unlocked by now).
    private func checkJoin() async throws(FollowerJoinError) {
        if keychainUnreadable { await load() }
        if keychainUnreadable, !keychainRefused { throw .keychainLocked }
        guard canJoin else { throw .alreadyFollowing }
    }

    public func lookUp(link text: String) async throws(FollowerJoinError) -> Invite {
        try await checkJoin()
        guard let parsed = InviteLink.parse(text) else { throw .invalidLink }
        link = .joining
        await publishSnapshot()
        let lookup = makeRelays(Wire.defaultRelays, parsed.inviteKey)
        let task = Task { [crypto, clock, sleep] in
            await Self.lookUpInvite(parsed, on: lookup, crypto: crypto, clock: clock, sleep: sleep)
        }
        joinTask = task
        let result = await task.value
        joinTask = nil
        // found or not, nothing was made or sent: back to not following until the person clicks Follow
        if session == nil { link = .notFollowing }
        await publishSnapshot()
        return try result.get()
    }

    public func join(invite: Invite) async throws(FollowerJoinError) { try await join(invite: invite, beside: false) }

    public func join(invite: Invite, beside: Bool) async throws(FollowerJoinError) {
        try await checkJoin()
        try await begin(invite: invite, commit: nil, beside: beside)
    }

    /// *Follow* on a request the wearer allowed (#392), while they still do: a relay handed over what it kept since this Mac
    /// connected, so a removal that waited there was read. The app makes the link the source once this says `done`.
    public func take() async -> FollowTaken {
        guard let state = session?.state, state.beside == true, state.status == .active, !cancelling else {
            return .notAllowed
        }
        guard inboxRead else { return .offline }
        await taken()
        return .done
    }

    /// The link is the source: the request waits beside nothing any more, and all of theirs is asked for.
    public func taken() async {
        guard var current = session, current.state.beside == true else { return }
        current.taken()
        session = current
        persist(force: true)
        let started = generation
        if current.state.status == .active { await bringBack() }
        guard generation == started else { return }
        await resubscribe()
        await publishSnapshot()
    }

    /// Decided and closed to the wearer's answer in one turn of the actor: the leaving that follows waits for Bluetooth and disk.
    public func cancelRequest() async -> Bool {
        guard session?.state.beside == true, !cancelling else { return false }
        cancelling = true
        await unfollow(tell: true, keepHistory: true)
        return true
    }

    public func cancelJoin() { joinTask?.cancel() }

    public func joinNearby(_ offer: NearbyOffer) async throws(FollowerJoinError) {
        try await joinNearby(offer, beside: false)
    }

    public func joinNearby(_ offer: NearbyOffer, beside: Bool) async throws(FollowerJoinError) {
        switch offer.update {
        case .thisApp?: throw .updateToJoin
        case .wearer?: throw .inviterUpdates
        case nil: break
        }
        try await checkJoin()
        try await begin(invite: offer.invite, commit: offer.commit, beside: beside)
    }

    public func confirmNearby(same: Bool) async -> Bool {
        guard let pair = session?.state.pair, !pair.confirmed else { return false }
        guard same else {
            // the codes differ: whoever answered isn't the phone in front of the person; nothing of it was used, and
            // nothing is sent to it (PROTOCOL-v2 "Leave")
            await unfollow(tell: false)
            return true
        }
        guard var current = session, let outcome = current.confirmPairing() else { return false }
        let started = generation
        let before = current.state
        session = current
        persist(force: true)
        if before.status != .active, current.state.status == .active, current.state.beside != true { await bringBack() }
        await apply(outcome.deltas, generation: started)
        guard generation == started else { return true }
        if current.state.relays != relayURLs {
            await reconnect()  // the key moved the stream to other relays
        } else {
            if outcome.resubscribe { await resubscribe() }
            if before.sid != current.state.sid || before.epochs != current.state.epochs {
                await nearby?.update(identity: nearbyIdentity)
            }
        }
        await publishSnapshot()
        return true
    }

    /// *Find phones nearby* while the follow window can follow (nobody followed, or a follow that ended, #181: an ended
    /// follow still listed used to keep the search off).
    public func searchNearby(_ on: Bool) async {
        searchingNearby = on
        if on, nearby == nil, canJoin {
            startNearby()
        } else if !on, session == nil {
            await stopNearby()
        }
    }

    /// Fetches the invite wrap for `link` (`#p` = the invite key) and opens it; waits up to 25 s on a live subscription
    /// (the phone shows the link before its wrap reaches the relays).
    private static func lookUpInvite(
        _ link: InviteLink, on relays: any RelayLink, crypto: any NostrCrypto, clock: any TimeSource,
        sleep: @escaping @Sendable (Double) async throws -> Void
    ) async -> Result<Invite, FollowerJoinError> {
        guard let invitePub = try? crypto.publicKey(of: link.inviteKey) else { return .failure(.invalidLink) }
        await relays.start()
        await relays.subscribe("invite", RelayFilter(kinds: [Wire.kindWrap], p: [invitePub]))
        let opener = InviteOpener(crypto: crypto)
        // what the lookup learnt: a relay answered (connected or ended its stored events), the invite's state
        let heard = LookupState()
        let result = await withTaskGroup(of: Result<Invite, FollowerJoinError>?.self) { group in
            // reads everything that arrives until the invite opens or the stream ends (the timeout ends it), so the
            // verdict counts every answer that came in time
            group.addTask {
                for await message in relays.inbound {
                    switch message {
                    case .connection(.connected, _), .endOfStored: heard.answered()
                    case .event(let wrap, _, _):
                        heard.answered()
                        switch opener.open(wrap, link: link, now: Int(clock.now.timeIntervalSince1970)) {
                        case .success(let invite): return .success(invite)
                        case .failure(.expired): heard.found(.expired)
                        case .failure(.fingerprintMismatch): heard.found(.fingerprintMismatch)
                        case .failure(.newer): heard.found(.updateToJoin)
                        case .failure(.older):
                            heard.found(.inviterUpdates)
                            // docs/48: the inviter's Sukrara is older: the frozen `version` notice tells its phone
                            // (from a key of its own: nothing of this Mac's is made before Follow)
                            let at = Int(clock.now.timeIntervalSince1970)
                            if heard.tell(), let inviter = opener.inviter(wrap, link: link),
                                let notice = try? crypto.giftWrap(
                                    kind: Wire.kindToOwner, content: JSONText.encode(FollowerMessages.versionBody()),
                                    from: crypto.generateSecret(), to: inviter, expiration: at + Wire.ttlVersion)
                            {
                                await relays.publish(notice)
                            }
                        case .failure(.notAnInvite): break
                        }
                    default: break
                    }
                }
                return Task.isCancelled ? .failure(.cancelled) : .failure(heard.failure)
            }
            group.addTask {
                do { try await sleep(joinTimeout) } catch { return .failure(.cancelled) }
                await relays.stop()
                return nil
            }
            var first: Result<Invite, FollowerJoinError>?
            while first == nil, let next = await group.next() { first = next }
            group.cancelAll()
            return first ?? .failure(heard.failure)
        }
        await relays.stop()
        return Task.isCancelled ? .failure(.cancelled) : result
    }

    private func begin(invite: Invite, commit: String?, beside: Bool) async throws(FollowerJoinError) {
        guard canJoin, !beginning else { throw .alreadyFollowing }
        beginning = true
        defer { beginning = false }
        endKeychainRetry()  // following someone new: the unreadable item is overwritten
        let joined: FollowerSession
        do {
            joined = try FollowerSession.join(
                invite: invite, me: me, commit: commit, crypto: crypto, now: now, beside: beside)
        } catch .expired {
            link = .notFollowing
            await publishSnapshot()
            throw .expired
        } catch {
            link = .notFollowing
            await publishSnapshot()
            throw .keyFailed
        }
        generation += 1
        // the request that ended here: they may have allowed it, and their phone would go on listing this Mac
        let replaced = leaveOf(session)
        if let replaced { await leaver.add(replaced) }
        // never mix a previous person's history in, and never delete one: asking says nothing of what was received before
        let (kept, before) = await setAside()
        guard kept else {
            if let replaced { await leaver.drop(replaced.wrap.id) }
            if session == nil { link = .notFollowing }
            await publishSnapshot()
            throw .notKept
        }
        await wipeStores()
        send(pump: pumpFeed.forget())
        do {
            try secrets.write(try joined.state.encoded(), account: account)
        } catch {
            if let replaced { await leaver.drop(replaced.wrap.id) }
            if let before { await stores.restore?(before) }
            link = .notFollowing
            await publishSnapshot()
            throw .keychain
        }
        session = joined
        persisted = joined.state
        persistedAt = clock.now
        nearbyOffer = nil
        Self.log.info("joined a wearer (nearby: \(commit != nil, privacy: .public))")
        if replaced != nil { sendLeaves() }
        await serially(.reconnect)
    }

    /// What the follow that was here received goes under its wearer's name (`KeptHistory`): theirs again once they allow this Mac
    /// (`bringBack`), or listed on Settings › Source. What is in the stores decides, not how the follow stands: a request waiting
    /// since before this rule has the kept history of the person asked there already. When the follower state is gone or damaged nobody
    /// can say whose it was: kept without a name. `id` = whose it was, nil = nothing was there; `kept` false = it can't be set
    /// aside (a full disk), so it is where it was, and nothing may be wiped.
    @discardableResult private func setAside() async -> (kept: Bool, id: String?) {
        guard let keep = stores.keep else { return (true, nil) }
        let readings = (try? await stores.readings.load(since: .distantPast)) ?? []
        let treatments = (try? await stores.treatments.load())?.entries ?? [:]
        guard !readings.isEmpty || !treatments.isEmpty else { return (true, nil) }
        let state = session?.state
        let id = state?.identity ?? "unknown-\(now)"
        // one that a full disk kept from coming back: joined now, if it can be
        if state != nil { await stores.restore?(id) }
        do {
            try await keep(id, state?.wearer?.name)
            return (true, id)
        } catch {
            Self.log.error("a history can't be set aside: \(String(describing: error), privacy: .public)")
            return (false, id)
        }
    }

    /// The link is followed: what was kept of its wearer at an earlier leave comes back. Never before: a request changes nothing of
    /// a history, however it ends (#392). Saved as followed first, so a cut in between is made good at the next start.
    private func bringBack() async {
        guard let identity = session?.state.identity else { return }
        await stores.restore?(identity)
    }

    // MARK: - history

    public func readings(since: Date) async -> [Reading] {
        guard session != nil || keychainUnreadable else { return [] }
        return (try? await stores.readings.load(since: since)) ?? []
    }

    // MARK: - profile

    public func setProfile(name: String, avatar: Avatar?) async {
        let current = session?.state.me ?? me
        me = Profile(name: Profile.normalisedName(typed: name, previous: current.name), avatar: avatar)
        // the wearer applies an update only from an approved follower; a request still waiting carries the name it
        // was sent with
        if var active = session, active.state.status == .active,
            let update = try? active.setProfile(typedName: name, avatar: avatar, now: now)
        {
            session = active
            persist(force: true)
            await publish(update)
        }
        // without a follow the snapshot doesn't show `me`: publishing would only race the join's own status
        if session != nil { await publishSnapshot() }
    }

    // MARK: - unfollowing

    public func unfollow(keepHistory: Bool) async { await unfollow(tell: true, keepHistory: keepHistory) }

    /// Stop following. While the wearer knows this key (approved, or its request waits) and `tell`, a `leave` sealed by
    /// it is saved in the outbox before the key goes, written to the wearer's phone if it's connected over Bluetooth,
    /// and sent to the relays until two keep it (PROTOCOL-v2 "Leave"). `tell` false: *Different code* in a nearby
    /// pairing (the phone that answered isn't the wearer's). `keepHistory`: the readings and treatments received are
    /// moved aside as the wearer's kept history (one person, one link) instead of wiped.
    func unfollow(tell: Bool, keepHistory: Bool = false) async {
        endKeychainRetry()
        generation += 1
        joinTask?.cancel()
        let leave = tell ? leaveOf(session) : nil
        if let leave { await leaver.add(leave) }  // before the key goes: a crash after can't lose it
        if let leave, let nearby, await sendNearby(leave.wrap, over: nearby) { await leaver.tookNearby(leave.wrap.id) }
        await serially(.disconnect)
        // one person, one link: the history received may stay, moved aside as the wearer's (the wipe below then
        // finds nothing of it)
        let wipes = keepHistory ? await setAside().kept : true
        session = nil
        cancelling = false
        persisted = nil
        lastHistoryRequest = nil
        // Stores first: a crash before the key removal is healed at the next start (no key → set aside, as what couldn't be now).
        if wipes { await wipeStores() }
        send(pump: pumpFeed.forget())
        do {
            try secrets.delete(account: account)
            link = .notFollowing
        } catch {
            link = .broken(.keyNotRemoved)
        }
        if searchingNearby { startNearby() }
        await publishSnapshot()
        if leave != nil { sendLeaves() }
    }

    /// The `leave` for `session` with its outbox entry, nil when nothing is to be sent.
    private func leaveOf(_ session: FollowerSession?) -> PendingLeave? {
        guard let session, let wrap = try? session.leave(now: now) else { return nil }
        let relays = session.state.relays.isEmpty ? Wire.defaultRelays : session.state.relays
        return PendingLeave(
            wrap: wrap, relays: relays, expiry: now + Wire.ttlLeave,
            wearer: Profile.shownName(session.state.wearer?.name) ?? "")
    }

    /// Writes `wrap` to the wearer's phone over Bluetooth (one that proved it's the wearer's); false after 3 s.
    private func sendNearby(_ wrap: SignedEvent, over nearby: any NearbyTransport) async -> Bool {
        await withTaskGroup(of: Bool.self) { group in
            group.addTask { await nearby.send(wrap) }
            group.addTask { [sleep] in
                try? await sleep(Self.nearbyLeaveWait)
                return false
            }
            let first = await group.next() ?? false
            group.cancelAll()
            return first
        }
    }

    private func wipeStores() async {
        try? await stores.readings.removeAll()
        try? await stores.treatments.removeAll()
        try? await stores.sensor.save(nil)
        try? await stores.settings.save(nil)
    }

    // MARK: - connections

    private func connect() async {
        guard let session, !stopped else { return }
        let state = session.state
        let pool = makeRelays(state.relays, state.follower)
        relays = pool
        relayURLs = state.relays
        subscribed = [:]
        inboxRead = false
        await pool.start()
        relayTask = Task { [weak self] in
            for await message in pool.inbound { await self?.handle(message) }
        }
        startNearby()
        await resubscribe()
        if session.waits {
            // past the invite's end too: no request can be allowed by then, but a wearer who allowed this one in time answers it with
            // the key, whatever the relays still keep of the first answer
            if var current = self.session, let request = try? current.requestAccess(now: now) {
                self.session = current
                persist(force: true)
                await publish(request)
            }
            watchExpiry(state.inviteExpiry)
        }
        await resendUnsentTreatments()
        await publishSnapshot()
    }

    /// #181: the wait ends at the invite's expiry ([FollowerSession.expireIfUnanswered]); saved at once.
    @discardableResult private func expireIfUnanswered() -> Bool {
        guard var current = session, current.expireIfUnanswered(now: now) else { return false }
        session = current
        persist(force: true)
        return true
    }

    /// Ends the wait at the invite's expiry while connected. One that is over already ends once the relays were read, as the wearer
    /// may have allowed this Mac in time while it was off; with no relay in reach, after `inboxWait` all the same.
    private func watchExpiry(_ expiry: Int?) {
        expiryTask?.cancel()
        guard let expiry, session?.state.status != .inviteExpired else { return }
        let wait = expiry > now ? TimeInterval(expiry - now + 1) : Self.inboxWait
        expiryTask = Task { [weak self, sleep] in
            try? await sleep(wait)
            guard !Task.isCancelled, let self else { return }
            if await self.expireIfUnanswered() { await self.publishSnapshot() }
        }
    }

    private func disconnect() async {
        expiryTask?.cancel()
        expiryTask = nil
        relayTask?.cancel()
        relayTask = nil
        historyTask?.cancel()
        historyTask = nil
        await relays?.stop()
        relays = nil
        subscribed = [:]
        connectedRelays = nil
        await stopNearby()
    }

    private func startNearby() {
        guard nearby == nil, let makeNearby, !stopped else { return }
        let transport = makeNearby(nearbyIdentity)
        nearby = transport
        nearbyTask = Task { [weak self] in
            await transport.start()
            for await event in transport.events { await self?.handle(event) }
        }
    }

    private func stopNearby() async {
        nearbyTask?.cancel()
        nearbyTask = nil
        await nearby?.stop()
        nearby = nil
        nearbyState = nil
    }

    private var nearbyIdentity: NearbyLink.Identity {
        guard let state = session?.state else { return NearbyLink.Identity() }
        return NearbyLink.Identity(identity: state.identity, sid: state.sid, follower: state.follower)
    }

    private func resubscribe() async {
        guard let session, let relays else { return }
        let newest = try? await stores.readings.load(since: clock.now.addingTimeInterval(-7 * 86_400)).last
        let filters = session.filters(now: now, newestStored: newest.map { Int($0.t.timeIntervalSince1970) })
        for (id, filter) in filters.sorted(by: { $0.key < $1.key }) where subscribed[id] != filter {
            await relays.subscribe(id, filter)
        }
        for id in subscribed.keys where filters[id] == nil { await relays.close(id) }
        subscribed = filters
    }

    private func publish(_ event: SignedEvent) async {
        await relays?.publish(event)
        if let nearby { Task { _ = await nearby.send(event) } }
    }

    // MARK: - incoming

    private func handle(_ message: RelayInbound) async {
        switch message {
        case .event(let event, _, _): await receive(event)
        case .endOfStored(let subscription, _):
            if subscription == "chunks", historyTask == nil { scheduleHistoryCheck() }  // again after a reconnect
            if subscription == "inbox" {
                inboxRead = true
                if expireIfUnanswered() { await publishSnapshot() }
            }
        case .ok(let answer, _, _):
            if answer.kept { await markSent(eventId: answer.eventId) }
        case .connection(let state, let relay):
            var up = connectedRelays ?? []
            if state == .connected { up.insert(relay) } else { up.remove(relay) }
            guard up != connectedRelays else { return }
            connectedRelays = up
            await publishSnapshot()
        case .closed: break
        }
    }

    private func handle(_ event: NearbyEvent) async {
        switch event {
        case .event(let signed): await receive(signed)
        case .state(let state):
            nearbyState = state
            await publishSnapshot()
        case .info(let info, let owner, let phone):
            // nobody followed or a follow that ended: phones offering *Pair nearby* are listed (#181)
            if canJoin {
                if let offer = info.offer(now: now) {
                    nearbyOffer = offer
                    await publishSnapshot()
                } else if let offer = info.otherOffer() {
                    // another version (docs/48): listed to say who updates; an older wearer's phone is told
                    if nearbyOffer != offer {
                        nearbyOffer = offer
                        await publishSnapshot()
                    }
                    if offer.update == .wearer, toldNearby.insert(offer.invite.identity).inserted {
                        tellNearby(offer.invite)
                    }
                    await nearby?.leave(phone: phone, for: Self.nearbyLeaveNoPairing)
                } else {
                    // nothing to pair with: keep both radios idle
                    await nearby?.leave(phone: phone, for: Self.nearbyLeaveNoPairing)
                }
            } else if owner == .other {
                await nearby?.leave(phone: phone, for: Self.nearbyLeaveOther)  // another wearer's phone
            }
        }
    }

    private func receive(_ event: SignedEvent) async {
        guard var session else { return }
        let started = generation
        let before = session.state
        let updateBefore = session.update
        let outcome = session.receive(event, now: now)
        self.session = session
        if before.status != .active, session.state.status == .active {
            persist(force: true)
            if session.state.beside != true { await bringBack() }
        }
        for event in outcome.publish { await publish(event) }
        await apply(outcome.deltas, generation: started)
        guard generation == started else { return }  // unfollowed or joined someone else meanwhile
        if session.state.relays != relayURLs {
            persist(force: true)
            return await reconnect()
        }
        if outcome.resubscribe { await resubscribe() }
        if before.sid != session.state.sid || before.epochs != session.state.epochs {
            await nearby?.update(identity: nearbyIdentity)
        }
        persist(force: false)
        if !outcome.deltas.isEmpty || session.update != updateBefore { await publishSnapshot() }
    }

    /// Store writes are skipped once `generation` moved on (each check runs right before its write is enqueued on the
    /// store actor, ahead of any later wipe).
    private func apply(_ deltas: [FollowerSession.Delta], generation started: Int) async {
        for delta in deltas {
            guard generation == started else { return }
            switch delta {
            case .readings(let readings):
                try? await stores.readings.correct(readings.map(Self.reading))
            case .sensor(let sensor):
                try? await stores.sensor.save(
                    sensor.map { WearerSensor(start: $0.start, end: $0.end, warmupEnd: $0.warmupEnd) })
            case .alert(let alert):
                for continuation in alertSubscribers.values { continuation.yield(alert) }
            case .treatment(let payload, let fromWearer, let creator, _):
                await store(treatment: payload, fromWearer: fromWearer, creator: creator, generation: started)
            case .settings(let settings):
                try? await stores.settings.save(MirroredSettings(u: settings.u, json: settings.json))
            case .pump(let payload):
                send(pump: pumpFeed.pump(payload))
            case .pumpRows(let hour, let rows):
                send(pump: pumpFeed.rows(hour: hour, rows))
            case .status, .roster, .wearerStatus: break
            }
        }
    }

    private func store(treatment payload: TreatmentPayload, fromWearer: Bool, creator: String, generation started: Int)
        async
    {
        guard var log = try? await stores.treatments.load(), generation == started,
            let treatment = Self.treatment(payload)
        else { return }
        let held = log.entries[payload.id]
        var delivery = held?.delivery
        if fromWearer, let held, held.delivery != nil, payload.u >= held.treatment.u { delivery = .accepted }
        log.entries[payload.id] = FollowedTreatments.Entry(
            treatment: treatment, creator: creator, delivery: delivery, sentEventId: held?.sentEventId)
        try? await stores.treatments.save(log)
    }

    // MARK: - treatments out

    public func send(_ treatment: Treatment) async -> TreatmentSendResult {
        guard var session, session.canWrite else { return .notAllowed }
        var entry = treatment
        entry.o = .follower
        guard let event = try? session.treatmentEvent(Self.payload(entry), now: now) else { return .notAllowed }
        self.session = session
        guard var log = try? await stores.treatments.load() else { return .notAllowed }
        let before = log.entries[entry.id]
        log.entries[entry.id] = FollowedTreatments.Entry(
            treatment: entry, creator: session.followerPublicKey, delivery: .sending, sentEventId: event.id)
        // an entry this Mac couldn't store isn't sent either: the windows say so, and it can be saved again
        do { try await stores.treatments.save(log) } catch {
            // the store goes on with what it couldn't write: this entry leaves it again
            if var kept = try? await stores.treatments.load() {
                kept.entries[entry.id] = before
                try? await stores.treatments.save(kept)
            }
            return .notStored
        }
        await publish(event)
        await publishSnapshot()
        return .sending
    }

    private func markSent(eventId: String) async {
        guard var log = try? await stores.treatments.load(),
            let (id, entry) = log.entries.first(where: { $0.value.sentEventId == eventId }), entry.delivery == .sending
        else { return }
        log.entries[id]?.delivery = .sent
        try? await stores.treatments.save(log)
        await publishSnapshot()
    }

    /// Entries still `sending` after a restart are signed again (a new `created_at`) and re-sent.
    private func resendUnsentTreatments() async {
        let started = generation
        guard var log = try? await stores.treatments.load(), generation == started,
            var session = self.session, session.canWrite
        else { return }
        // Sign everything before the next await, so the session written back is the current one.
        var events: [SignedEvent] = []
        for (id, entry) in log.entries where entry.delivery == .sending {
            guard let event = try? session.treatmentEvent(Self.payload(entry.treatment), now: now) else { continue }
            log.entries[id]?.sentEventId = event.id
            events.append(event)
        }
        guard !events.isEmpty else { return }
        self.session = session
        try? await stores.treatments.save(log)
        for event in events { await publish(event) }
    }

    // MARK: - history

    /// PROTOCOL-v2 "Missing history": 90 s after the backfill, ask for the hours still missing; check once more 90 s
    /// later; at most one request per 30 minutes.
    private func scheduleHistoryCheck() {
        historyTask = Task { [weak self, sleep] in
            for _ in 0..<2 {
                do { try await sleep(Self.historyDelay) } catch { return }
                await self?.checkHistory()
            }
            await self?.historyCheckDone()
        }
    }

    private func historyCheckDone() { historyTask = nil }

    /// docs/48: the wearer's events are older than this app reads, and the wearer's phone can't read this app's: the
    /// frozen `version` notice (PROTOCOL-v2 "Version notice") tells it, so its own Sharing page says to update.
    /// docs/48: a *Pair nearby* offer of an older version: the frozen `version` notice tells the wearer's phone (from a
    /// key of its own, as for an older invite), so its *Pair nearby* says to update.
    private func tellNearby(_ invite: Invite) {
        let key = crypto.generateSecret()
        guard
            let notice = try? crypto.giftWrap(
                kind: Wire.kindToOwner, content: JSONText.encode(FollowerMessages.versionBody()), from: key,
                to: invite.identity, expiration: now + Wire.ttlVersion)
        else { return }
        let pool = makeRelays(invite.relays.isEmpty ? Wire.defaultRelays : invite.relays, key)
        let sleep = sleep
        // on its own: the search goes on meanwhile
        Task {
            await pool.start()
            await pool.publish(notice)
            try? await sleep(2)
            await pool.stop()
        }
    }

    private func tellVersion() async {
        guard let session, session.update == .wearer, now - (versionToldAt ?? Int.min / 2) >= 86_400,
            let notice = try? session.versionNotice(now: now)
        else { return }
        versionToldAt = now
        await publish(notice)
    }

    private func checkHistory() async {
        guard let session, session.state.status == .active else { return }
        let stored = (try? await stores.readings.load(since: clock.now.addingTimeInterval(-13 * 3600))) ?? []
        guard
            let missing = FollowerSession.missingHours(
                stored: stored.map { Int($0.t.timeIntervalSince1970) }, now: now),
            let since = missing.min(), now - (lastHistoryRequest ?? Int.min / 2) >= Self.historyInterval,
            let request = try? session.historyRequest(since: since, now: now)
        else { return }
        lastHistoryRequest = now
        await publish(request)
    }

    // MARK: - state and snapshots

    /// Trust decisions (status, keys, roster, alert dedupe) are written to the Keychain at once; the rest (sensor
    /// event time, treatment versions) at most every 5 minutes and on stop.
    private func persist(force: Bool) {
        guard let state = session?.state, state != persisted else { return }
        let urgent = force || persisted.map { Self.trustPart($0) != Self.trustPart(state) } ?? true
        guard urgent || clock.now.timeIntervalSince(persistedAt) >= Self.persistInterval else { return }
        do {
            try secrets.write(try state.encoded(), account: account)
            persisted = state
            persistedAt = clock.now
        } catch {
            Self.log.error("follower state not saved: \(String(describing: error), privacy: .public)")
        }
    }

    private static func trustPart(_ state: FollowerState) -> FollowerState {
        var part = state
        part.sensorCreatedAt = 0
        part.treatments = [:]
        // a heartbeat only moves the status's time: saved with the next periodic write, a change at once
        part.wearerStatus?.at = 0
        // the pump changes every few minutes: saved with the periodic write; a new source or none at once
        part.pump = part.pump.map {
            FollowerState.HeldPump(
                payload: PumpPayload(source: $0.payload.source, status: nil, maxBasal: nil, rows: PumpRows()), at: 0)
        }
        return part
    }

    private func publishSnapshot() async {
        if cancelling { return }
        if let state = session?.state {
            switch state.status {
            case .new, .requested:
                link = .requested(
                    code: state.code, wearer: Profile.shownName(state.wearer?.name),
                    pairing: state.pair.map { LinkState.PairingCheck(code: $0.code, confirmed: $0.confirmed) })
            case .active where state.beside == true:
                link = .allowed(wearer: Profile.shownName(state.wearer?.name))
            case .active:
                link = .following(wearer: Profile.shownName(state.wearer?.name), canWrite: session?.canWrite ?? false)
            case .declined: link = .declined
            case .inviteUsed: link = .inviteUsed
            case .revoked: link = .revoked
            case .inviteExpired: link = .inviteExpired
            }
        }
        let since = clock.now.addingTimeInterval(-Self.snapshotWindow)
        let log = (try? await stores.treatments.load()) ?? FollowedTreatments()
        let issues = [
            await stores.readings.issue, await stores.treatments.issue, await stores.sensor.issue,
            await stores.settings.issue,
        ].compactMap { $0 }
        var snapshot = FollowerSnapshot(
            link: link, readings: (try? await stores.readings.load(since: since)) ?? [],
            sensor: await stores.sensor.load(), treatments: log.log.live.reversed(), unsentTreatments: log.unsentCount,
            deliveries: log.entries.compactMapValues(\.delivery), wearerSettings: await stores.settings.load(),
            storeIssues: issues, nearby: nearbyState, relaysConnected: connectedRelays?.count,
            nearbyOffer: canJoin ? nearbyOffer : nil, keychainUnreadable: keychainUnreadable,
            me: session?.state.me ?? me, wearer: session?.state.wearer,
            untoldLeave: await leaver.outbox().untold.map(\.wearer), identity: session?.state.identity)
        snapshot.update = session?.update
        snapshot.wearerStatus = session?.state.wearerStatus
        snapshot.beside = session?.state.beside == true
        await tellVersion()
        guard snapshot != current else { return }
        current = snapshot
        for continuation in snapshotSubscribers.values { continuation.yield(snapshot) }
    }

    // MARK: - conversions

    /// A wire reading as stored: LO / HI normalised to the flags (the decoder already refused values outside 1…1000).
    static func reading(_ wire: WireReading) -> Reading {
        GlucoseRange.normalised(
            Reading(t: Date(timeIntervalSince1970: Double(wire.t)), mgdl: wire.sgv, sensorRate: wire.rate))
    }

    /// nil for an entry Core's model refuses (unknown kind or origin): it is not stored.
    static func treatment(_ p: TreatmentPayload) -> Treatment? {
        guard let kind = Treatment.Kind(rawValue: p.kind) else { return nil }
        // an origin this app doesn't know never loses the entry (contracts/treatments/received.json)
        let origin = Treatment.Origin(rawValue: p.origin) ?? .follower
        return Treatment(
            id: p.id, k: kind, a: p.amount, t: Int64(p.t), n: p.note, u: Int64(p.u), del: p.deleted, o: origin,
            pr: p.primed, pen: p.pen,
            pd: p.doses?.map { Treatment.PenDose(t: Int64($0.t), a: $0.a, p: $0.primed ?? false) }, st: p.setType,
            sd: p.setDays)
    }

    static func payload(_ t: Treatment) -> TreatmentPayload {
        TreatmentPayload(
            id: t.id, kind: t.k.rawValue, amount: t.a, t: Int(t.t), note: t.n, u: Int(t.u), deleted: t.del,
            origin: t.o.rawValue, primed: t.pr, pen: t.pen,
            doses: t.pd?.map { TreatmentPayload.Dose(t: Int($0.t), a: $0.a, primed: $0.p) }, setType: t.st,
            setDays: t.sd)
    }
}

/// What an invite lookup learnt, shared by its listening and timeout tasks: whether any relay answered (none = this
/// Mac couldn't reach the internet: `offline`, not "not found") and the most telling failure seen.
private final class LookupState: Sendable {
    private let state = OSAllocatedUnfairLock(initialState: (answered: false, failure: FollowerJoinError?.none))

    func answered() { state.withLock { $0.answered = true } }
    func found(_ failure: FollowerJoinError) { state.withLock { $0.failure = failure } }

    private let told = OSAllocatedUnfairLock(initialState: false)

    /// true the first time: the `version` notice goes once a lookup.
    func tell() -> Bool {
        told.withLock {
            defer { $0 = true }
            return !$0
        }
    }

    /// expired / mismatched when such an invite came, else not found when a relay answered, else offline.
    var failure: FollowerJoinError {
        state.withLock { $0.failure ?? ($0.answered ? .notFound : .offline) }
    }
}
