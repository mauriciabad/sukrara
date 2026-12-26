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
    public var keep: (@Sendable (_ identity: String, _ name: String?) async -> Bool)?
    /// Takes a kept history of the wearer joined back into the (empty) stores: following the same person again shows
    /// what was kept at the leave (`KeptHistory`). nil = nothing kept.
    public var restore: (@Sendable (_ identity: String) async -> Void)?
    /// The files that can't be read for long (`UnreadFiles`).
    public var unread: @Sendable (_ now: Date) -> [StoreIssue] = { _ in [] }

    public init(
        readings: any ReadingsStoring, treatments: any TreatmentStoring, sensor: SensorStateStore,
        settings: WearerSettingsStore, leaves: LeaveOutboxStore,
        keep: (@Sendable (_ identity: String, _ name: String?) async -> Bool)? = nil,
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
        var stores = FollowerStores(
            readings: readings, treatments: treatments,
            sensor: SensorStateStore(url: paths.sensorFile, clock: clock),
            settings: WearerSettingsStore(url: paths.wearerSettingsFile, clock: clock),
            leaves: LeaveOutboxStore(url: paths.leaveOutboxFile, clock: clock),
            keep: { identity, name in
                KeptHistory.keep(
                    from: paths.appSupport, files: ReadingsFileStore.files + [TreatmentFileStore.fileName],
                    as: KeptHistory.Info(id: KeptHistory.id(.sukrara, identity), name: name), in: paths.kept)
            },
            restore: { identity in
                let id = KeptHistory.id(.sukrara, identity)
                let theirs = TreatmentFileStore(directory: KeptHistory.folder(id, in: paths.kept), clock: clock)
                // the kept ones go only once they are written here (a full disk refuses that, and so does a file of theirs that
                // can't be read now)
                do {
                    let log = try await theirs.all()
                    try await KeptHistory.restore(id, into: readings, in: paths.kept)
                    if !log.entries.isEmpty { try await treatments.save(log) }
                } catch { return }
                KeptHistory.delete(id, in: paths.kept)
            })
        stores.unread = { UnreadFiles.shared.lasting(in: paths.appSupport, now: $0) }
        return stores
    }
}

/// The live follower: the protocol session (`FollowerSession`) fed by the relays and the wearer's phone over
/// Bluetooth, the stores it fills, the follower state in the Keychain, the treatment outbox and the history check.
/// Constructed by the app (21's AppModel) only when the launch plan allows relays; tests pass a `FakeRelay`.
public actor FollowerRuntime: FollowerService {
    public typealias RelayFactory = @Sendable (_ relays: [String], _ authKey: SecretKeyHex) -> any RelayLink
    public typealias NearbyFactory = @Sendable (NearbyLink.Identity) -> any NearbyTransport

    static let joinTimeout: Double = 25
    /// The rest of it once the inviter's own invite can't be used (too old, another version): the `version` notice goes
    /// out meanwhile.
    static let verdictTime: Double = 2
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
    /// An iPhone's: Bluetooth goes on when the relays rest or connect again, for its words are what wakes the app then.
    private let nearbyStays: Bool
    private let sleep: @Sendable (Double) async throws -> Void
    /// Carries *Stop following*'s `leave` to the wearer until two relays keep it (PROTOCOL-v2 "Leave").
    private let leaver: LeaveSender

    private var session: FollowerSession?
    /// Bumped when a follow begins or ends: work that awaited across that change drops its writes, so a previous
    /// wearer's late readings or treatments never land in the next wearer's stores.
    private var generation = 0
    /// A join is between its lookup and its Keychain write (a second join is refused).
    private var beginning = false
    private var link: LinkState = .notFollowing
    private var relays: (any RelayLink)?
    private var relayURLs: [String] = []
    private var relayTask: Task<Void, Never>?
    private var subscribed: [String: RelayFilter] = [:]
    /// What the treatments are asked for as: another name each time, so that the end of an earlier question isn't taken for this one's.
    private var treatmentsAskedAs: String?
    private var timesAsked = 0
    /// Counts the ends of connections: a question that waited across one isn't asked on the next.
    private var disconnections = 0
    /// Whether the treatments of now are all there are (`FollowerSnapshot.treatmentsRead`).
    private var logRead = TreatmentsRead()
    private var nearby: (any NearbyTransport)?
    private var nearbyTask: Task<Void, Never>?
    private var nearbyState: NearbyState?
    /// The phone nearby that got the request, and whose it was (`greet`).
    private var greeted: (phone: UUID, follower: SecretKeyHex)?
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
    /// No more of them a run: anybody's phone can offer, each time as somebody else.
    static let toldNearbyMost = 20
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
    /// The Keychain refused to read the follower item: retrying (`load()`).
    private var keychainUnreadable = false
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
        makeNearby: NearbyFactory? = nil, nearbyStays: Bool = false,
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
        self.nearbyStays = nearbyStays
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

    /// `async` as `FollowerService` asks for it: else whoever has the runtime itself gets that one's stand-in, which says nothing.
    public func pump() async -> AsyncStream<FollowerPump> {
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
            if keychainRetry == nil { keychainRetry = Task { await self.retryKeychain() } }
            return await publishSnapshot()
        }
        endKeychainRetry()
        guard let data else {
            await clearStores()  // a crash between the wipe and the key removal in `unfollow` left data behind
            return await publishSnapshot()
        }
        do {
            let state = try FollowerState.decode(data)
            session = try FollowerSession(state: state, crypto: crypto)
            persisted = state
            persistedAt = clock.now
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

    /// Closes every connection and saves the state, until `reconnect()`: iOS is about to put the app to sleep, and a socket
    /// left open would only be found dead (an iPhone; a Mac never rests).
    public func rest() async {
        guard !stopped, session != nil else { return }
        await serially(.rest)
        persist(force: true)
    }

    /// The person allowed Bluetooth just now: it is looked at again.
    public func nearbyAllowed() async {
        guard nearby != nil else { return }
        await stopNearby()
        if session != nil || searchingNearby { startNearby() }
        await publishSnapshot()
    }

    private enum ConnectionChange { case connect, disconnect, reconnect, rest }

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
                await disconnect(isForNow: true)
                // from here on the treatments may lack the newest
                if current.treatmentsRead { await publishSnapshot() }
                await connect()
            case .rest:
                await disconnect(isForNow: true)
                // how the glucose comes now
                await publishSnapshot()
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

    public func lookUp(link text: String) async throws(FollowerJoinError) -> Invite {
        guard canJoin else { throw .alreadyFollowing }
        guard let parsed = InviteLink.parse(text) else { throw .invalidLink }
        link = .joining
        await publishSnapshot()
        let result = await find(parsed)
        // found or not, nothing was made or sent: back to not following until the person clicks Follow
        if session == nil { link = .notFollowing }
        await publishSnapshot()
        return try result.get()
    }

    /// `lookUp`, also while someone is followed or was asked: that follow goes on, and is shown, untouched.
    public func read(link text: String) async throws(FollowerJoinError) -> Invite {
        guard let parsed = InviteLink.parse(text) else { throw .invalidLink }
        return try await find(parsed).get()
    }

    private func find(_ link: InviteLink) async -> Result<Invite, FollowerJoinError> {
        let lookup = makeRelays(Wire.defaultRelays, link.inviteKey)
        let task = Task { [crypto, clock, sleep] in
            await Self.lookUpInvite(link, on: lookup, crypto: crypto, clock: clock, sleep: sleep)
        }
        joinTask = task
        let result = await task.value
        joinTask = nil
        return result
    }

    public func join(invite: Invite) async throws(FollowerJoinError) {
        guard canJoin else { throw .alreadyFollowing }
        try await begin(invite: invite, commit: nil)
    }

    public func cancelJoin() { joinTask?.cancel() }

    public func joinNearby(_ offer: NearbyOffer) async throws(FollowerJoinError) {
        switch offer.update {
        case .thisApp?: throw .updateToJoin
        case .wearer?: throw .inviterUpdates
        case nil: break
        }
        guard canJoin else { throw .alreadyFollowing }
        try await begin(invite: offer.invite, commit: offer.commit)
    }

    public func confirmNearby(same: Bool) async -> Bool {
        guard let pair = session?.state.pair, !pair.confirmed else { return false }
        guard same else {
            // the codes differ: whoever answered isn't the phone in front of the person; nothing of it was used, and
            // nothing is sent to it (PROTOCOL-v2 "Leave")
            await unfollow(tell: false)
            return true
        }
        guard var current = session else { return false }
        // the key that waited for this is new to the link: it says hello again, and gets what came before
        let before = current.state
        guard let outcome = current.confirmPairing() else { return false }
        let started = generation
        session = current
        persist(force: true)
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
        } else if !on {
            await stopNearbyIfOver()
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
        // sealed by the inviter, it is the last word: nobody waits 25 s to be told
        let settle: @Sendable () -> Void = {
            Task {
                try? await sleep(verdictTime)
                await relays.stop()
            }
        }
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
                        case .failure(.expired):
                            heard.found(.expired)
                            settle()
                        case .failure(.fingerprintMismatch): heard.found(.fingerprintMismatch)
                        case .failure(.newer):
                            heard.found(.updateToJoin)
                            settle()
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
                            settle()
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

    private func begin(invite: Invite, commit: String?) async throws(FollowerJoinError) {
        guard canJoin, !beginning else { throw .alreadyFollowing }
        beginning = true
        defer { beginning = false }
        endKeychainRetry()  // following someone new: the unreadable item is overwritten
        let joined: FollowerSession
        do {
            joined = try FollowerSession.join(invite: invite, me: me, commit: commit, crypto: crypto, now: now)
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
        logRead.anotherPerson()
        guard await clearStores(for: joined.state.identity) else {  // never mix a previous person's history in
            link = .notFollowing
            await publishSnapshot()
            throw .historyWaits
        }
        send(pump: pumpFeed.forget())
        await stores.restore?(joined.state.identity)  // the same person again: what was kept at the leave
        do {
            try secrets.write(try joined.state.encoded(), account: account)
        } catch {
            link = .notFollowing
            await publishSnapshot()
            throw .keychain
        }
        session = joined
        persisted = joined.state
        persistedAt = clock.now
        nearbyOffer = nil
        Self.log.info("joined a wearer (nearby: \(commit != nil, privacy: .public))")
        await serially(.reconnect)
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
        if let state = session?.state {
            if keepHistory {
                waiting = Waiting(identity: state.identity, name: state.wearer?.name)
                // before the move: a crash in the middle goes on at the next start
                if let data = try? JSONEncoder().encode(waiting) {
                    try? secrets.write(data, account: KeychainStore.followerKeptAccount)
                }
            } else {
                // nobody is followed: then one that waits to be kept goes on waiting
                waiting = nil
                try? secrets.delete(account: KeychainStore.followerKeptAccount)
            }
        }
        session = nil
        persisted = nil
        lastHistoryRequest = nil
        // Stores first: a crash before the key removal is healed at the next start (no key → wipe).
        await clearStores()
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

    /// Whose history is to be put aside (*Keep it*) and is in the stores still: nothing of it is deleted before it is there.
    private struct Waiting: Codable {
        var identity: String
        var name: String?
    }
    private var waiting: Waiting?

    /// Nothing of the person before stays in the stores. What is to be kept is put aside first; false = the disk refuses that, so it
    /// stays, shown to nobody, until the next start or the next person (`next`: who that is; the same one goes on with it).
    @discardableResult private func clearStores(for next: String? = nil) async -> Bool {
        let account = KeychainStore.followerKeptAccount
        do {
            if waiting == nil, let data = try secrets.read(account: account) {
                waiting = try? JSONDecoder().decode(Waiting.self, from: data)
            }
        } catch { return false }
        await stores.sensor.remove()
        await stores.settings.remove()
        if let kept = waiting {
            let goesOn = kept.identity == next
            if !goesOn, await stores.keep?(kept.identity, kept.name) == false { return false }
            waiting = nil
            try? secrets.delete(account: account)
            if goesOn { return true }
        }
        try? await stores.readings.removeAll()
        try? await stores.treatments.removeAll()
        return true
    }

    // MARK: - connections

    private func connect() async {
        guard let session, !stopped else { return }
        let state = session.state
        let pool = makeRelays(state.relays, state.follower)
        relays = pool
        relayURLs = state.relays
        subscribed = [:]
        (treatmentsAskedAs, timesAsked) = (nil, 0)
        await pool.start()
        relayTask = Task { [weak self] in
            for await message in pool.inbound { await self?.handle(message) }
        }
        startNearby()
        await resubscribe()
        if !expireIfUnanswered(), state.status == .new || state.status == .requested {
            if var current = self.session, let request = try? current.requestAccess(now: now) {
                self.session = current
                persist(force: true)
                await publish(request)
            }
            watchExpiry(state.inviteExpiry)
        }
        await stopNearbyIfOver()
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

    /// Ends the wait at the invite's expiry while connected.
    private func watchExpiry(_ expiry: Int?) {
        expiryTask?.cancel()
        guard let expiry else { return }
        let wait = TimeInterval(max(0, expiry - now) + 1)
        expiryTask = Task { [weak self, sleep] in
            try? await sleep(wait)
            guard !Task.isCancelled, let self else { return }
            if await self.expireIfUnanswered() {
                await self.stopNearbyIfOver()
                await self.publishSnapshot()
            }
        }
    }

    private func disconnect(isForNow: Bool = false) async {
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
        logRead.lostAll()
        disconnections += 1
        if isForNow, nearbyStays, nearbyIsWanted { return }
        await stopNearby()
    }

    /// An iPhone looks for the wearer's phone only while it follows or waits, or while the person looks for one: after a follow has
    /// ended both phones would be woken for nothing, for ever. A Mac, on its mains, goes on listing who offers pairing (#181).
    private var nearbyIsWanted: Bool { !nearbyStays || searchingNearby || !canJoin }

    private func stopNearbyIfOver() async {
        guard nearby != nil, !nearbyIsWanted else { return }
        await stopNearby()
        await publishSnapshot()
    }

    private func startNearby() {
        guard nearbyIsWanted else { return }
        if let nearby, nearbyStays {
            let identity = nearbyIdentity
            Task { await nearby.update(identity: identity) }
            return
        }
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
        logRead.nearbyLost()
    }

    private var nearbyIdentity: NearbyLink.Identity {
        guard let state = session?.state else { return NearbyLink.Identity() }
        return NearbyLink.Identity(identity: state.identity, sid: state.sid, follower: state.follower)
    }

    private func resubscribe() async {
        guard let session, let relays else { return }
        let connection = disconnections
        let newest = try? await stores.readings.load(since: clock.now.addingTimeInterval(-7 * 86_400)).last
        guard connection == disconnections else { return }
        let filters = session.filters(now: now, newestStored: newest.map { Int($0.t.timeIntervalSince1970) })
        let before = subscribed
        subscribed = filters
        for (id, filter) in filters.sorted(by: { Self.place($0.key) < Self.place($1.key) }) {
            guard connection == disconnections else { return }
            if id == Self.treatments {
                // also with the same filter: what couldn't be read then comes again
                let old = treatmentsAskedAs
                timesAsked += 1
                let name = timesAsked == 1 ? id : "\(id)-\(timesAsked)"
                treatmentsAskedAs = name
                logRead.asked()
                await relays.subscribe(name, filter)
                if let old { await relays.close(old) }
            } else if before[id] != filter {
                await relays.subscribe(id, filter)
            }
        }
        for id in before.keys where filters[id] == nil {
            guard id == Self.treatments else { await relays.close(id); continue }
            if let old = treatmentsAskedAs, connection == disconnections {
                treatmentsAskedAs = nil
                await relays.close(old)
            }
        }
    }

    private static let treatments = "treatments", chunks = "chunks"
    /// The order they are asked in, as a phone nearby sends its backlog (PROTOCOL-v2): the keys first, then the glucose of now, and
    /// the treatments before the hours, so that a reading from those comes with them.
    private static let asking = ["inbox", "live", "roster", "settings", treatments, chunks]
    private static func place(_ id: String) -> Int { asking.firstIndex(of: id) ?? asking.count }

    private func publish(_ event: SignedEvent) async {
        await relays?.publish(event)
        if let nearby { Task { _ = await nearby.send(event) } }
    }

    // MARK: - incoming

    private func handle(_ message: RelayInbound) async {
        switch message {
        case .event(let event, let subscription, let relay): await receive(event, .relay(relay, subscription))
        case .endOfStored(let subscription, let relay):
            if subscription == Self.chunks, historyTask == nil { scheduleHistoryCheck() }  // again after a reconnect
            if subscription == treatmentsAskedAs {
                logRead.ended(relay)
                if hasReadTreatments != current.treatmentsRead { await publishSnapshot() }
            }
        case .ok(let answer, _, _):
            if answer.kept { await markSent(eventId: answer.eventId) }
        case .connection(let state, let relay):
            var up = connectedRelays ?? []
            if state == .connected { up.insert(relay) } else { up.remove(relay) }
            // what it gives on its next connection counts anew
            if state != .connected { logRead.lost(relay) }
            guard up != connectedRelays else { return }
            connectedRelays = up
            await publishSnapshot()
        case .closed(let subscription, _, let relay):
            // it ended the question by itself: what comes from now on isn't given any more
            if subscription == treatmentsAskedAs {
                logRead.closed(relay)
                if hasReadTreatments != current.treatmentsRead { await publishSnapshot() }
            }
        }
    }

    private func handle(_ event: NearbyEvent) async {
        switch event {
        case .event(let signed): await receive(signed, .nearby)
        case .state(let state):
            nearbyState = state
            if case .connected = state { logRead.nearbyConnected() } else { logRead.nearbyLost() }
            if state == .searching { greeted = nil }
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
                    if offer.update == .wearer, toldNearby.count < Self.toldNearbyMost,
                        toldNearby.insert(offer.invite.identity).inserted
                    {
                        tellNearby(offer.invite)
                    }
                    await nearby?.leave(phone: phone, for: Self.nearbyLeaveNoPairing)
                } else {
                    // nothing to pair with: keep both radios idle
                    await nearby?.leave(phone: phone, for: Self.nearbyLeaveNoPairing)
                }
            } else if owner == .other {
                await nearby?.leave(phone: phone, for: Self.nearbyLeaveOther)  // another wearer's phone
            } else if owner == .ours {
                await greet(phone)
            }
        }
    }

    /// Their phone proved itself just now: without internet it gets here what no relay took. Once a connection's key: each
    /// HELLO has an INFO, and what is sent twice changes nothing there.
    private func greet(_ phone: UUID) async {
        guard let nearby, var session, greeted?.phone != phone || greeted?.follower != session.state.follower else {
            return
        }
        greeted = (phone, session.state.follower)
        if session.state.status == .requested, session.state.pair?.code == nil,
            let request = try? session.requestAccess(now: now)
        {
            self.session = session
            persist(force: true)
            if !(await nearby.send(request)) { greeted = nil }
        } else {
            await resendUnsentTreatments()
        }
    }

    private enum Way { case relay(String, _ subscription: String), nearby }

    private var hasReadTreatments: Bool {
        let listed = Set(Relays.valid(relayURLs).map { URL(string: $0)?.host() ?? $0 }).count
        return session?.state.status == .active && logRead.isWhole(of: listed, now: now)
    }

    /// What `event` says of how much of the stored treatments is here.
    private func note(_ event: SignedEvent, _ verdict: FollowerSession.Verdict, _ way: Way) {
        guard let sid = session?.state.sid, event.kind == Wire.kindData else { return }
        let group = event.tag("c")
        let isKnown =
            switch verdict {
            case .accepted: true
            case .ignored(let why): why != "unknown-epoch" && why != "expired"
            case .rejected: false
            }
        if group == Wire.treatmentsC(sid: sid) {
            var isNearby = false
            if case .nearby = way { isNearby = true }
            let entry = event.tag("d") ?? event.id
            if isKnown { logRead.isKnown(entry, by: event.pubkey, sentAt: event.createdAt) }
            if verdict == .rejected("version") {
                logRead.isOfAnotherVersion(entry, by: event.pubkey, sentAt: event.createdAt)
            } else if verdict == .ignored("unknown-epoch") {
                logRead.cantRead(event.id, sentAt: event.createdAt, now: now, nearby: isNearby)
            } else if isKnown, case .relay(let relay, let subscription) = way, subscription == treatmentsAskedAs {
                logRead.treatment(event.id, from: relay)
            }
        } else if isKnown, group == Wire.glucoseC(sid: sid) {
            switch way {
            case .relay(let relay, _): logRead.hour(from: relay)
            case .nearby: logRead.nearbyHour()
            }
        } else if isKnown, case .nearby = way {
            logRead.nearbyBegan()
        }
    }

    private func receive(_ event: SignedEvent, _ way: Way) async {
        guard var session else { return }
        let started = generation
        let before = session.state
        let updateBefore = session.update
        let outcome = session.receive(event, now: now)
        self.session = session
        note(event, outcome.verdict, way)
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
        if !outcome.deltas.isEmpty || session.update != updateBefore || hasReadTreatments != current.treatmentsRead {
            await publishSnapshot()
        }
        await stopNearbyIfOver()
        // removed and let in again
        if nearbyStays, nearby == nil, relays != nil { startNearby() }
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
        if let state = session?.state {
            switch state.status {
            case .new, .requested:
                link = .requested(
                    code: state.code, wearer: Profile.shownName(state.wearer?.name),
                    pairing: state.pair.map { LinkState.PairingCheck(code: $0.code, confirmed: $0.confirmed) })
            case .active:
                link = .following(wearer: Profile.shownName(state.wearer?.name), canWrite: session?.canWrite ?? false)
            case .declined: link = .declined
            case .inviteUsed: link = .inviteUsed
            case .revoked: link = .revoked
            case .inviteExpired: link = .inviteExpired
            }
        }
        let since = clock.now.addingTimeInterval(-Self.snapshotWindow)
        let isTheirs = waiting == nil || session != nil
        // before the log is loaded: what comes meanwhile isn't in it
        let isRead = hasReadTreatments
        let kept = isTheirs ? try? await stores.treatments.load() : nil
        let log = kept ?? FollowedTreatments()
        let issues =
            [
                await stores.readings.issue, await stores.treatments.issue, await stores.sensor.issue,
                await stores.settings.issue,
            ].compactMap { $0 }.filter { $0.quarantined != nil } + stores.unread(clock.now)
        var snapshot = FollowerSnapshot(
            link: link, readings: isTheirs ? (try? await stores.readings.load(since: since)) ?? [] : [],
            sensor: await stores.sensor.load(), treatments: log.log.live.reversed(), unsentTreatments: log.unsentCount,
            deliveries: log.entries.compactMapValues(\.delivery), wearerSettings: await stores.settings.load(),
            storeIssues: issues, nearby: nearbyState, relaysConnected: connectedRelays?.count,
            nearbyOffer: canJoin ? nearbyOffer : nil, keychainUnreadable: keychainUnreadable,
            me: session?.state.me ?? me, wearer: session?.state.wearer,
            untoldLeave: await leaver.outbox().untold.map(\.wearer), identity: session?.state.identity)
        snapshot.treatmentsRead = isRead && hasReadTreatments && kept != nil
        snapshot.update = session?.update
        snapshot.wearerStatus = session?.state.wearerStatus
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
    public static func treatment(_ p: TreatmentPayload) -> Treatment? {
        guard let kind = Treatment.Kind(rawValue: p.kind) else { return nil }
        // an origin this app doesn't know never loses the entry (contracts/treatments/received.json)
        let origin = Treatment.Origin(rawValue: p.origin) ?? .follower
        return Treatment(
            id: p.id, k: kind, a: p.amount, t: Int64(p.t), n: p.note, u: Int64(p.u), del: p.deleted, o: origin,
            pr: p.primed, pen: p.pen,
            pd: p.doses?.map { Treatment.PenDose(t: Int64($0.t), a: $0.a, p: $0.primed ?? false) }, st: p.setType,
            sd: p.setDays)
    }

    public static func payload(_ t: Treatment) -> TreatmentPayload {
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
        told.withLock { was in
            defer { was = true }
            return !was
        }
    }

    /// expired / mismatched when such an invite came, else not found when a relay answered, else offline.
    var failure: FollowerJoinError {
        state.withLock { $0.failure ?? ($0.answered ? .notFound : .offline) }
    }
}
