// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The follower side of protocol v2 as a pure state machine: the acceptance rules of PROTOCOL-v2 ("Acceptance rules",
/// "Treatments", "Settings", "Sensor life", "Alerts"), ported from the reference follower
/// (`poc/spec/reference/ogs/follower.py`) and pinned by the OGS vectors. Every transport (relays, Bluetooth) feeds
/// `receive`; no event is trusted for where it came from. No I/O, no clock: `now` is passed in.
///
/// Unfollowing = discarding the state (and its Keychain item); there is nothing to send.
public struct FollowerSession: Sendable {
    /// THE VERSION RULE (docs/48 "When versions differ"): the wearer's events are of another version, so the app to
    /// update is this one (theirs is newer) or the wearer's.
    public enum FollowUpdate: String, Equatable, Sendable {
        case thisApp = "this"
        case wearer
    }

    public enum Verdict: Equatable, Sendable, CustomStringConvertible {
        case accepted(String)
        case rejected(String)
        case ignored(String)

        /// `accepted:key`, `rejected:writer-not-creator`, … (the OGS vector strings).
        public var description: String {
            switch self {
            case .accepted(let what): "accepted:\(what)"
            case .rejected(let why): "rejected:\(why)"
            case .ignored(let why): "ignored:\(why)"
            }
        }
    }

    /// What changed for the app.
    public enum Delta: Equatable, Sendable {
        case readings([WireReading])
        /// The wearer's sensor from the newest live event; nil = the wearer knows none.
        case sensor(SensorLife?)
        case alert(AlertPayload)
        /// `fromWearer`: signed by a wearer device (its merged log). `creator`: store with the entry. `override`: the
        /// wearer's own entry replaces a writer's forged version whatever its `u`.
        case treatment(TreatmentPayload, fromWearer: Bool, creator: String, override: Bool)
        case settings(SettingsPayload)
        /// The wearer's newest source status (PROTOCOL-v2 "Source status").
        case wearerStatus(WearerStatus)
        /// The wearer's newest pump event (PROTOCOL-v2 "Pump"); `source == nil`: no pump any more.
        case pump(PumpPayload)
        /// An hour chunk's pump rows (`p`): the whole truth of the hour starting at `hour`.
        case pumpRows(hour: Int, PumpRows)
        case status(LinkStatus)
        /// Devices, writers, relays or the wearer's profile changed (persist the state, refresh the UI).
        case roster
    }

    public struct Outcome: Equatable, Sendable {
        public var verdict: Verdict
        public var deltas: [Delta] = []
        /// Events to send to the relays and the wearer's phone over Bluetooth (rekey requests).
        public var publish: [SignedEvent] = []
        /// The filters changed: re-issue `filters(now:newestStored:)`. Events dropped as `unknown-epoch` are not
        /// marked seen, so a re-fetch delivers them again; events rejected for another reason stay rejected.
        public var resubscribe = false

        init(_ verdict: Verdict) { self.verdict = verdict }
    }

    public private(set) var state: FollowerState
    /// The newest message of the wearer's phone was of another version (THE VERSION RULE): which app to update; nil once
    /// this app read a newer one. Not persisted: a phone in use sends again within its upload interval, an hour at most.
    public private(set) var update: FollowUpdate?
    /// When the wearer's phone sent the newest message that told its version (`spoke`); a start goes on from the marks it
    /// kept.
    private var spokeAt: Int
    private let crypto: any NostrCrypto
    private let messages: FollowerMessages
    private let followerPublic: String
    /// gk → (epoch, read key).
    private var epochKeys: [String: (n: Int, g: SecretKeyHex)] = [:]
    /// Event ids whose fate is final → when they may be forgotten (their expiry, at most a day) and when last seen.
    /// At most `seenLimit`: past it, the expired go first, then the least recently seen (down to 90 %).
    private var seen: [String: (until: Int, used: Int)] = [:]
    /// When the wearer's phone said each of the last readings (its event's time) and what: an older event changes none.
    private var said: [Int: (at: Int, sgv: Int)] = [:]
    private static let saidKept = 1440
    private var seenClock = 0
    /// Told what time a device of the wearer's says it is: with this Mac's clock behind, what comes isn't from the future
    /// (#396). nil = `now` alone counts.
    private let clock: (any TimeSource)?
    private let seenLimit: Int
    private var rekeyAskedAt: [String: Int] = [:]
    /// d tag → created_at of our last treatment event (strictly increasing per d).
    private var lastTreatmentCreatedAt: [String: Int] = [:]
    /// The most event ids remembered as seen (PROTOCOL-v2 "Relay rules"; Android `StreamFollower.SEEN_LIMIT`).
    public static let seenLimit = 5000

    public init(
        state: FollowerState, crypto: any NostrCrypto, clock: (any TimeSource)?,
        seenLimit: Int = FollowerSession.seenLimit
    ) throws(CryptoError) {
        self.state = state
        self.clock = clock
        self.crypto = crypto
        self.seenLimit = seenLimit
        spokeAt = max(state.sensorCreatedAt, state.wearerStatus?.at ?? -1)
        messages = FollowerMessages(crypto: crypto, follower: state.follower)
        followerPublic = try crypto.publicKey(of: state.follower)
        for epoch in state.epochs { try addEpoch(epoch) }
    }

    /// A new follower for an opened invite: makes the follower key `F` (never printed or logged). Status `new`.
    /// `commit`: a nearby offer's commitment; the join then makes its pairing nonce now, after the offer was read
    /// (PROTOCOL-v2 "Nearby pairing").
    public static func join(
        invite: Invite, me: Profile, commit: String?, crypto: any NostrCrypto, clock: (any TimeSource)?, now: Int,
        nonce: String = NearbyPairing.nonce()
    ) throws(JoinError) -> FollowerSession {
        guard invite.expiry > now else { throw .expired }
        let secret = crypto.generateSecret()
        guard let pub = try? crypto.publicKey(of: secret) else { throw .keyFailed }
        let state = FollowerState(
            follower: secret, identity: invite.identity, token: invite.token,
            code: Wire.matchCode(followerPublicKey: pub, token: invite.token),
            pair: commit.map { FollowerState.NearbyPair(commit: $0, nonce: nonce) }, me: me,
            wearer: invite.profile, relays: invite.relays.isEmpty ? Wire.defaultRelays : invite.relays)
        var withExpiry = state
        withExpiry.inviteExpiry = invite.expiry
        guard let session = try? FollowerSession(state: withExpiry, crypto: crypto, clock: clock) else {
            throw .keyFailed
        }
        return session
    }

    /// #181: the invite expired while waiting for the wearer's answer, which can't come any more (the wearer's phone
    /// refuses an expired invite): status `inviteExpired`. True when it ended now. A nearby join's key held for the code
    /// comparison is an answer (the wearer allowed it in time).
    public mutating func expireIfUnanswered(now: Int) -> Bool {
        guard state.status == .new || state.status == .requested, state.pair?.held == nil,
            let expiry = state.inviteExpiry, expiry <= now
        else { return false }
        state.status = .inviteExpired
        return true
    }

    public enum JoinError: Error, Equatable, Sendable {
        case expired
        case keyFailed
    }

    public var followerPublicKey: String { followerPublic }
    /// The newest epoch number, nil before the first key.
    public var epoch: Int? { state.epochs.map(\.n).max() }
    /// May add treatment entries: active and `F` is in the newest roster's writers.
    public var canWrite: Bool { state.status == .active && state.writers.contains(followerPublic) }

    // MARK: - outgoing

    /// The access request (gift wrap to the identity, 7 d). Status → `requested`. Sending it again is allowed (a
    /// retry while still waiting).
    public mutating func requestAccess(now: Int) throws(CryptoError) -> SignedEvent {
        let wrap = try messages.toOwner(
            FollowerMessages.requestBody(token: state.token, profile: state.me, nonce: state.pair?.nonce),
            identity: state.identity, ttl: Wire.ttlRequest, now: now)
        if state.status == .new {
            state.status = .requested
            state.requestedAt = now
        }
        return wrap
    }

    /// Changes how the wearer sees this follower; returns the profile update to send (the wearer applies it only from
    /// an approved follower).
    public mutating func setProfile(typedName: String, avatar: Avatar?, now: Int) throws(CryptoError) -> SignedEvent {
        state.me = Profile(name: Profile.normalisedName(typed: typedName, previous: state.me.name), avatar: avatar)
        return try messages.toOwner(
            FollowerMessages.profileBody(state.me), identity: state.identity, ttl: Wire.ttlRequest, now: now)
    }

    /// A treatment entry as a writer, encrypted to the newest epoch; nil when not allowed to write.
    public mutating func treatmentEvent(_ entry: TreatmentPayload, now: Int) throws(CryptoError) -> SignedEvent? {
        guard canWrite, let sid = state.sid, let newest = state.epochs.max(by: { $0.n < $1.n }) else { return nil }
        let d = Wire.treatmentD(sid: sid, id: entry.id)
        let createdAt = max(now, (lastTreatmentCreatedAt[d] ?? 0) + 1)
        lastTreatmentCreatedAt[d] = createdAt
        return try messages.treatment(entry, sid: sid, groupSecret: newest.g, createdAt: createdAt)
    }

    /// A history request for the hours from `since` (PROTOCOL-v2 "Missing history"; the caller throttles).
    /// The `leave` *Stop following* sends while the wearer knows this key (approved, or its request waits), sealed by
    /// the follower key before it goes (PROTOCOL-v2 "Leave"); nil for a follow that ended (the wearer knows already).
    public func leave(now: Int) throws(CryptoError) -> SignedEvent? {
        guard state.status == .requested || state.status == .active else { return nil }
        return try messages.toOwner(
            FollowerMessages.leaveBody(), identity: state.identity, ttl: Wire.ttlLeave, now: now)
    }

    /// The `version` notice to the wearer (docs/48: their events are older than this app reads).
    public func versionNotice(now: Int) throws(CryptoError) -> SignedEvent {
        try messages.toOwner(
            FollowerMessages.versionBody(), identity: state.identity, ttl: Wire.ttlVersion, now: now)
    }

    public func historyRequest(since hourStart: Int, now: Int) throws(CryptoError) -> SignedEvent {
        try messages.toOwner(
            FollowerMessages.historyBody(since: hourStart), identity: state.identity, ttl: Wire.ttlHistory, now: now)
    }

    // MARK: - subscriptions

    /// The REQ filters by subscription id. `newestStored` = newest reading already stored (sizes the backfill).
    public func filters(now: Int, newestStored: Int?) -> [String: RelayFilter] {
        var out = ["inbox": RelayFilter(kinds: [Wire.kindWrap], p: [followerPublic], since: now - 3 * 86_400)]
        guard let sid = state.sid, state.status == .active else { return out }
        out["roster"] = RelayFilter(kinds: [Wire.kindData], authors: [state.identity], d: [Wire.rosterD(sid: sid)])
        guard !state.devices.isEmpty else { return out }
        let devices = state.devices.sorted()
        out["chunks"] = RelayFilter(
            kinds: [Wire.kindData], authors: devices, c: [Wire.glucoseC(sid: sid)],
            since: Self.chunkSince(newestStored: newestStored, now: now))
        out["live"] = RelayFilter(kinds: [Wire.kindLive, Wire.kindAlert], authors: devices, since: now - 120)
        out["settings"] = RelayFilter(
            kinds: [Wire.kindData], authors: devices,
            d: [Wire.settingsD(sid: sid), Wire.statusD(sid: sid), Wire.pumpD(sid: sid)])
        out["treatments"] = RelayFilter(
            kinds: [Wire.kindData], authors: Array(Set(devices + state.writers)).sorted(),
            c: [Wire.treatmentsC(sid: sid)], since: now - Wire.ttlTreatment)
        return out
    }

    /// Chunk backfill window: an hour before the newest stored reading, at least the last 13 h, at most the chunks'
    /// 7-day relay expiry.
    public static func chunkSince(newestStored: Int?, now: Int) -> Int {
        max(now - 7 * 86_400, min(now - 13 * 3600, (newestStored ?? now) - 3600))
    }

    /// Hour starts among the last 12 whole hours without a stored reading; nil while the stream isn't live (newest
    /// reading > 15 min old: a real gap, nothing to ask for).
    public static func missingHours(stored: [Int], now: Int) -> [Int]? {
        guard let newest = stored.max(), now - newest <= 15 * 60 else { return nil }
        let current = now - now % 3600
        let have = Set(stored.map { $0 - $0 % 3600 })
        return (1...12).map { current - $0 * 3600 }.filter { !have.contains($0) }
    }

    // MARK: - incoming

    public mutating func receive(_ event: SignedEvent, now: Int) -> Outcome {
        let outcome = judge(event, now: now)
        if case .accepted = outcome.verdict, event.kind != Wire.kindWrap {
            spoke(newer: nil, event.pubkey, sentAt: event.createdAt, now: now)
        }
        return outcome
    }

    /// A payload error's outcome: another version may say which app to update (read only after the event's signature,
    /// epoch and author passed: a stranger can't ask for an update), anything else is invalid.
    private mutating func refused(_ error: PayloadError, _ author: String, sentAt: Int, now: Int) -> Outcome {
        guard let newer = error.newer else { return Outcome(.rejected("invalid")) }
        spoke(newer: newer, author, sentAt: sentAt, now: now)
        return Outcome(.rejected("version"))
    }

    /// THE VERSION RULE (PROTOCOL-v2 "Another version"): the message the wearer's phone sent last says who updates, not
    /// the one that came last. At a start the relays bring back what it sent before its own update (#408), so a message
    /// of an older version counts only within `Wire.versionWindow`. `newer` nil: this app read the message. Another
    /// follower's entry (`author`) says nothing of the wearer's phone.
    private mutating func spoke(newer: Bool?, _ author: String, sentAt: Int, now: Int) {
        guard author == state.identity || state.devices.contains(author) else { return }
        let at = min(sentAt, now)
        if let newer {
            guard at > spokeAt, newer || now - at <= Wire.versionWindow else { return }
            spokeAt = at
            update = newer ? .thisApp : .wearer
        } else if at >= spokeAt {
            spokeAt = at
            update = nil
        }
    }

    /// What was said of these readings was dated by a clock ahead of the right one: what comes for those times is new.
    public mutating func forget(_ wrong: TakenAhead.Wrong) {
        said = said.filter { !wrong.has(Date(timeIntervalSince1970: TimeInterval($0.key))) }
    }

    private func heard(_ event: SignedEvent) -> Int? {
        guard let clock, state.devices.contains(event.pubkey) else { return nil }
        clock.heard(Date(timeIntervalSince1970: TimeInterval(event.createdAt)), live: event.kind == Wire.kindLive)
        return Int(clock.now.timeIntervalSince1970)
    }

    private mutating func judge(_ event: SignedEvent, now: Int) -> Outcome {
        if seen[event.id] != nil {
            seenClock += 1
            seen[event.id]?.used = seenClock  // the most recent now
            return Outcome(.ignored("duplicate"))
        }
        guard crypto.verify(event) else { return Outcome(.rejected("bad-signature")) }
        remember(event, now: now)
        if event.isExpired(now: now) { return Outcome(.ignored("expired")) }
        if event.kind == Wire.kindWrap { return receiveWrap(event, now: now) }
        if state.status == .revoked { return Outcome(.ignored("revoked")) }
        guard let gk = event.tag("gk") else { return Outcome(.ignored("no-gk")) }
        guard let (n, g) = epochKeys[gk] else { return unknownEpoch(event, gk: gk, now: now) }
        guard let sid = state.sid else { return Outcome(.ignored("no-sid")) }
        let now = heard(event) ?? now
        do throws(PayloadError) {
            switch event.kind {
            case Wire.kindData: return try receiveData(event, epoch: n, key: g, sid: sid, now: now)
            case Wire.kindLive, Wire.kindAlert:
                guard state.devices.contains(event.pubkey) else { return notInRosterYet(event, "author-not-device") }
                let plain = try decrypt(event, key: g)
                return event.kind == Wire.kindLive
                    ? try receiveLive(event, plain: plain, now: now) : try receiveAlert(plain: plain, now: now)
            default: return Outcome(.ignored("unknown-kind"))
            }
        } catch {
            return refused(error, event.pubkey, sentAt: event.createdAt, now: now)
        }
    }

    /// Readable later, once the key arrives, so not remembered. A rekey request only when it can mean a missed
    /// rotation: signed by the identity or a roster device (a stranger can't make us send requests) and newer than our
    /// latest key (a backfill of old hours isn't a missed rotation), at most one per gk per 5 min. `have` = the newest
    /// gk we hold.
    private mutating func unknownEpoch(_ event: SignedEvent, gk: String, now: Int) -> Outcome {
        seen[event.id] = nil
        var outcome = Outcome(.ignored("unknown-epoch"))
        let fromStream = event.pubkey == state.identity || state.devices.contains(event.pubkey)
        guard state.status == .active, fromStream, event.createdAt > (state.lastKeyAt ?? 0),
            now - (rekeyAskedAt[gk] ?? Int.min / 2) >= Wire.rekeyInterval,
            let have = epochKeys.max(by: { $0.value.n < $1.value.n })?.key,
            let request = try? messages.toOwner(
                FollowerMessages.rekeyBody(have: have), identity: state.identity, ttl: Wire.ttlRequest, now: now)
        else { return outcome }
        rekeyAskedAt[gk] = now
        outcome.publish = [request]
        return outcome
    }

    /// The author isn't in the roster held now: rejected but not remembered, because the roster that adds it (a new
    /// phone after a restore, a new writer) may still be on its way; the event is judged again when it comes back.
    private mutating func notInRosterYet(_ event: SignedEvent, _ reason: String) -> Outcome {
        seen[event.id] = nil
        return Outcome(.rejected(reason))
    }

    private mutating func receiveData(_ event: SignedEvent, epoch n: Int, key g: SecretKeyHex, sid: String, now: Int)
        throws(PayloadError) -> Outcome
    {
        let d = event.tag("d"), c = event.tag("c"), author = event.pubkey
        if d == Wire.rosterD(sid: sid) {
            guard author == state.identity else { return Outcome(.rejected("roster-not-by-identity")) }
            return receiveRoster(event, roster: try RosterPayload.decode(try decrypt(event, key: g)), epoch: n)
        }
        if c == Wire.treatmentsC(sid: sid) {
            guard state.devices.contains(author) || state.writers.contains(author) else {
                return notInRosterYet(event, "author-not-in-roster")
            }
            let entry = try TreatmentPayload.decode(try decrypt(event, key: g))
            guard d == Wire.treatmentD(sid: sid, id: entry.id) else { return Outcome(.rejected("d-mismatch")) }
            return receiveTreatment(entry, author: author)
        }
        if c == Wire.glucoseC(sid: sid) {
            guard state.devices.contains(author) else { return notInRosterYet(event, "author-not-device") }
            let chunk = try ChunkPayload.decode(try decrypt(event, key: g))
            guard d == Wire.chunkD(sid: sid, hour: chunk.hour) else { return Outcome(.rejected("d-mismatch")) }
            let latest = now + Wire.futureTolerance
            guard chunk.hour <= latest, !chunk.readings.contains(where: { $0.t > latest }),
                !(chunk.pump?.times ?? []).contains(where: { $0 > Int64(latest) })
            else {
                return Outcome(.rejected("reading-in-future"))
            }
            var outcome = Outcome(.accepted("chunk"))
            let news = news(chunk.readings, at: event.createdAt)
            if !news.isEmpty { outcome.deltas = [.readings(news)] }
            if let rows = chunk.pump { outcome.deltas.append(.pumpRows(hour: chunk.hour, rows)) }
            return outcome
        }
        if d == Wire.settingsD(sid: sid) {
            guard state.devices.contains(author) else { return notInRosterYet(event, "author-not-device") }
            let settings = try SettingsPayload.decode(try decrypt(event, key: g))
            guard settings.u > (state.settingsU ?? Int.min) else { return Outcome(.ignored("settings-older")) }
            state.settingsU = settings.u
            var outcome = Outcome(.accepted("settings"))
            outcome.deltas = [.settings(settings)]
            return outcome
        }
        if d == Wire.statusD(sid: sid) {
            guard state.devices.contains(author) else { return notInRosterYet(event, "author-not-device") }
            let status = try StatusPayload.decode(try decrypt(event, key: g))
            // a clock ahead would keep a dead phone "connected"
            guard event.createdAt <= now + Wire.futureTolerance else { return Outcome(.rejected("status-in-future")) }
            guard event.createdAt > (state.wearerStatus?.at ?? Int.min) else {
                return Outcome(.ignored("status-older"))
            }
            let kept = WearerStatus(
                src: status.src, st: status.st, sensor: status.sensor, until: status.until, every: status.every,
                at: event.createdAt)
            state.wearerStatus = kept
            var outcome = Outcome(.accepted("status"))
            outcome.deltas = [.wearerStatus(kept)]
            return outcome
        }
        if d == Wire.pumpD(sid: sid) {
            guard state.devices.contains(author) else { return notInRosterYet(event, "author-not-device") }
            let pump = try PumpPayload.decode(try decrypt(event, key: g))
            guard event.createdAt <= now + Wire.futureTolerance else { return Outcome(.rejected("pump-in-future")) }
            guard event.createdAt > (state.pump?.at ?? Int.min) else { return Outcome(.ignored("pump-older")) }
            state.pump = FollowerState.HeldPump(payload: pump, at: event.createdAt)
            var outcome = Outcome(.accepted("pump"))
            outcome.deltas = [.pump(pump)]
            return outcome
        }
        return Outcome(.ignored("unknown-30078"))
    }

    private mutating func receiveRoster(_ event: SignedEvent, roster: RosterPayload, epoch n: Int) -> Outcome {
        guard roster.epoch == n else { return Outcome(.rejected("roster-epoch-mismatch")) }
        guard (roster.epoch, event.createdAt) > (state.rosterEpoch, state.rosterCreatedAt) else {
            return Outcome(.ignored("roster-older"))
        }
        let wasWriter = canWrite
        let filtersChange = roster.devices.sorted() != state.devices.sorted() || roster.writers != state.writers
        state.rosterEpoch = roster.epoch
        state.rosterCreatedAt = event.createdAt
        state.devices = roster.devices
        state.writers = roster.writers
        if !roster.relays.isEmpty { state.relays = roster.relays }
        if let profile = roster.profile { state.wearer = profile }
        var outcome = Outcome(.accepted("roster"))
        outcome.deltas = [.roster]
        if wasWriter != canWrite { outcome.deltas.append(.status(state.status)) }
        outcome.resubscribe = filtersChange
        return outcome
    }

    /// Writer scope: a writer changes only entries it created; the wearer's own entry (`o` ≠ follower) beats a copy a
    /// writer created first, whatever its `u`; the newest `(u, o)` wins otherwise. A wearer device's copy of the
    /// version already held (the echo of this writer's entry, after the relay sent the writer's own copy back) is passed
    /// on too: it is what tells the writer the wearer accepted it (PROTOCOL-v2 "Writers": `u` ≥ the sent `u`).
    private mutating func receiveTreatment(_ entry: TreatmentPayload, author: String) -> Outcome {
        let fromWearer = state.devices.contains(author)
        let held = state.treatments[entry.id]
        var override = false
        if !fromWearer {
            if let held, held.creator != author {
                if state.devices.contains(held.creator), held.origin == "follower" {
                    return Outcome(.ignored("treatment-held-by-wearer"))  // its echo came first
                }
                return Outcome(.rejected("writer-not-creator"))
            }
        } else if entry.origin != "follower", let held, !state.devices.contains(held.creator) {
            override = true
        }
        let creator = (held == nil || override) ? author : held!.creator
        let newer = held.map { (entry.u, entry.origin) > ($0.u, $0.origin) } ?? true
        let echo = fromWearer && !newer && held.map { (entry.u, entry.origin) == ($0.u, $0.origin) } == true
        guard newer || override || echo else { return Outcome(.ignored("treatment-older")) }
        state.treatments[entry.id] = .init(creator: creator, u: entry.u, origin: entry.origin)
        var outcome = Outcome(.accepted(echo ? "treatment-echo" : "treatment"))
        outcome.deltas = [.treatment(entry, fromWearer: fromWearer, creator: creator, override: override)]
        return outcome
    }

    private mutating func receiveLive(_ event: SignedEvent, plain: String, now: Int) throws(PayloadError) -> Outcome {
        let live = try LivePayload.decode(plain)
        if let reading = live.reading, reading.t > now + Wire.futureTolerance {
            return Outcome(.rejected("reading-in-future"))
        }
        var outcome = Outcome(.accepted(live.reading == nil ? "sensor" : "live"))
        if event.createdAt >= state.sensorCreatedAt {
            state.sensorCreatedAt = event.createdAt
            outcome.deltas.append(.sensor(live.sensor))
        }
        let news = news(live.reading.map { [$0] } ?? [], at: event.createdAt)
        if !news.isEmpty { outcome.deltas.append(.readings(news)) }
        return outcome
    }

    /// `readings` without those a newer event already said otherwise: the wearer's phone may correct a reading, and what
    /// it said last holds, whichever way came first.
    private mutating func news(_ readings: [WireReading], at createdAt: Int) -> [WireReading] {
        let news = readings.filter { r in said[r.t].map { $0.sgv == r.sgv || $0.at <= createdAt } ?? true }
        for r in news { said[r.t] = (max(createdAt, said[r.t]?.at ?? 0), r.sgv) }
        if said.count > Self.saidKept + 60 {
            for t in said.keys.sorted().prefix(said.count - Self.saidKept) { said[t] = nil }
        }
        return news
    }

    private mutating func receiveAlert(plain: String, now: Int) throws(PayloadError) -> Outcome {
        let alert = try AlertPayload.decode(plain)
        guard now - alert.at <= Wire.alertMaxAge else { return Outcome(.ignored("alert-stale")) }
        // an escalated copy of a firing (#39: the same id sent again with `esc`), an answer and the clear of a silent show
        // (#195: its `id` repeated) are news, not duplicates
        let what = alert.fires ? "fire" : alert.answered ? "answered" : alert.shows ? "show" : "clear"
        let key = "\(alert.id)|\(what)|\(alert.count)|\(alert.esc.map(String.init) ?? "")"
        guard !state.alertKeys.contains(key) else { return Outcome(.ignored("alert-duplicate")) }
        state.alertKeys.append(key)
        if state.alertKeys.count > FollowerState.alertKeysKept { state.alertKeys.removeFirst() }
        var outcome = Outcome(.accepted("alert"))
        outcome.deltas = [.alert(alert)]
        return outcome
    }

    private mutating func receiveWrap(_ wrap: SignedEvent, now: Int) -> Outcome {
        guard wrap.tag("p") == followerPublic else { return Outcome(.ignored("wrap-not-for-us")) }
        guard let rumor = try? crypto.unwrap(wrap, with: state.follower) else { return Outcome(.rejected("unwrap")) }
        // Only the stream identity may send keys and notices: a forged delivery sealed by anyone else is dropped.
        guard rumor.kind == Wire.kindToFollower, rumor.sender == state.identity else {
            return Outcome(.rejected("wrap-not-from-identity"))
        }
        // a wrap's own time is made up (NIP-59): its message has the real one
        let message: ToFollowerMessage
        do throws(PayloadError) { message = try ToFollowerMessage.decode(rumor.content) } catch {
            return refused(error, rumor.sender, sentAt: rumor.createdAt, now: now)
        }
        spoke(newer: nil, rumor.sender, sentAt: rumor.createdAt, now: now)
        switch message {
        case .key(let delivery): return receiveKey(delivery, sentAt: rumor.createdAt)
        case .revoked:
            // A notice older than the newest key delivery was overtaken by a re-approval (relays replay both).
            if rumor.createdAt < (state.lastKeyAt ?? 0) { return Outcome(.ignored("revoked-before-latest-key")) }
            if state.status == .revoked { return Outcome(.ignored("revoked-already")) }
            state.status = .revoked
            state.revokedAt = rumor.createdAt
            var outcome = Outcome(.accepted("revoked"))
            outcome.deltas = [.status(.revoked)]
            outcome.resubscribe = true
            return outcome
        case .inviteUsed, .declined:
            let name = message == .inviteUsed ? "invite-used" : "declined"
            guard state.status == .requested else { return Outcome(.ignored(name)) }
            state.status = message == .inviteUsed ? .inviteUsed : .declined
            var outcome = Outcome(.accepted(name))
            outcome.deltas = [.status(state.status)]
            return outcome
        case .pair(let nonce): return receivePairNonce(nonce)
        case .unknown: return Outcome(.ignored("unknown-type"))
        }
    }

    /// The wearer opened its nonce `nb` (only for a nearby join still waiting, once): it must match the offer's
    /// commitment, else it isn't from the phone that made the offer. Then both devices can show the code.
    private mutating func receivePairNonce(_ nonce: String) -> Outcome {
        guard var pair = state.pair, state.status == .requested else { return Outcome(.ignored("pair")) }
        guard pair.code == nil else { return Outcome(.ignored("pair-known")) }
        guard NearbyPairing.commit(nonce) == pair.commit else { return Outcome(.rejected("pair-commit")) }
        pair.code = NearbyPairing.code(
            identity: state.identity, follower: followerPublic, token: state.token, followerNonce: pair.nonce,
            wearerNonce: nonce)
        state.pair = pair
        var outcome = Outcome(.accepted("pair"))
        outcome.deltas = [.status(state.status)]
        return outcome
    }

    /// The person saw the same pairing code on the wearer's phone: a key held until now is used (the outcome of that
    /// key), otherwise the next one is. nil when there is no code to confirm yet (or no nearby join).
    public mutating func confirmPairing() -> Outcome? {
        guard var pair = state.pair, pair.code != nil, !pair.confirmed else { return nil }
        let held = pair.held
        pair.confirmed = true
        pair.held = nil
        state.pair = pair
        guard let held else {
            var outcome = Outcome(.ignored("confirmed"))
            outcome.deltas = [.status(state.status)]
            return outcome
        }
        return receiveKey(held.delivery, sentAt: held.sentAt)
    }

    /// A key delivery sealed by the identity. One newer than the revoked notice re-approves a removed follower (the
    /// wearer invited it again), even when it carries a key already held; otherwise a removed follower stays removed.
    /// A nearby join holds it until the person confirmed the pairing code.
    private mutating func receiveKey(_ delivery: KeyDelivery, sentAt: Int) -> Outcome {
        if var pair = state.pair, !pair.confirmed {
            if sentAt >= (pair.held?.sentAt ?? Int.min) { pair.held = .init(delivery: delivery, sentAt: sentAt) }
            state.pair = pair
            return Outcome(.ignored("unconfirmed"))
        }
        if let sid = state.sid, sid != delivery.sid { return Outcome(.rejected("sid-changed")) }
        guard let g = try? crypto.nsecDecode(delivery.nsec), let gPub = try? crypto.publicKey(of: g) else {
            return Outcome(.rejected("invalid"))
        }
        let gk = Wire.gk(groupPublicKey: gPub)
        let lastKeyAt = max(state.lastKeyAt ?? 0, sentAt)
        let stillRevoked = state.status == .revoked && (state.revokedAt ?? 0) >= lastKeyAt
        if epochKeys[gk] != nil {
            guard state.status == .revoked, !stillRevoked else { return Outcome(.ignored("key-known")) }
            state.lastKeyAt = lastKeyAt
            return activated(Outcome(.accepted("key")))
        }
        state.lastKeyAt = lastKeyAt
        let newest = epoch ?? 0
        state.sid = delivery.sid
        state.epochs.append(.init(n: delivery.epoch, g: g))
        epochKeys[gk] = (delivery.epoch, g)
        if delivery.epoch >= newest {
            if !delivery.devices.isEmpty { state.devices = delivery.devices }
            if !delivery.relays.isEmpty { state.relays = delivery.relays }
        }
        // A newer epoch's key outranks every roster of older epochs (sync/rotation.json): a late
        // or refreshed roster from the replaced device can't bring its devices back before the new roster arrives.
        if delivery.epoch > state.rosterEpoch {
            state.rosterEpoch = delivery.epoch
            state.rosterCreatedAt = -1
        }
        var outcome = Outcome(.accepted("key"))
        outcome.resubscribe = true
        return stillRevoked ? outcome : activated(outcome)
    }

    /// Status → active (re-subscribing for the stream); a status delta only when it changed.
    private mutating func activated(_ outcome: Outcome) -> Outcome {
        var outcome = outcome
        outcome.resubscribe = true
        guard state.status != .active else { return outcome }
        state.status = .active
        outcome.deltas.append(.status(.active))
        return outcome
    }

    // MARK: - helpers

    private func decrypt(_ event: SignedEvent, key: SecretKeyHex) throws(PayloadError) -> String {
        do { return try crypto.nip44Decrypt(event.content, with: key, from: event.pubkey) } catch {
            throw PayloadError("decrypt failed")
        }
    }

    private mutating func addEpoch(_ epoch: FollowerState.Epoch) throws(CryptoError) {
        epochKeys[Wire.gk(groupPublicKey: try crypto.publicKey(of: epoch.g))] = (epoch.n, epoch.g)
    }

    private mutating func remember(_ event: SignedEvent, now: Int) {
        seenClock += 1
        seen[event.id] = (min(event.expiration ?? now + 86_400, now + 86_400), seenClock)
        guard seen.count > seenLimit else { return }
        seen = seen.filter { $0.value.until > now }
        guard seen.count > seenLimit else { return }
        let keep = Swift.max(1, seenLimit * 9 / 10)
        for (id, _) in seen.sorted(by: { $0.value.used < $1.value.used }).prefix(seen.count - keep) { seen[id] = nil }
    }
}
