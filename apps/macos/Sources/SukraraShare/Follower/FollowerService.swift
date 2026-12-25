// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the menu, panel, widget feed and follow window see of the follower (one value, replaced on every change).
public struct FollowerSnapshot: Sendable, Equatable {
    public var link: LinkState
    /// The last 24 hours of readings, oldest first.
    public var readings: [Reading]
    public var sensor: WearerSensor?
    /// Visible treatments, newest first.
    public var treatments: [Treatment]
    /// Treatments this Mac wrote that no relay confirmed yet (warn before "Stop following").
    public var unsentTreatments: Int
    /// How far each treatment this Mac wrote has got, by id (the Treatments window's per-entry state).
    public var deliveries: [String: TreatmentDelivery] = [:]
    public var wearerSettings: MirroredSettings?
    /// Files that were unreadable and moved aside.
    public var storeIssues: [StoreIssue]
    /// nil when the Bluetooth path isn't running.
    public var nearby: NearbyState?
    /// The relays connected now; nil until the pool has said (not following, or just started).
    public var relaysConnected: Int?
    /// A phone nearby offering to pair (while not following).
    public var nearbyOffer: NearbyOffer?
    /// The Keychain wouldn't read the follower key (`link` is `.broken` with the reason) and the runtime keeps trying.
    /// This Mac still follows the wearer: `readings` are still theirs, and the app keeps alerting on them (the
    /// no-data alarm fires if it doesn't recover) instead of treating it as "not following".
    public var keychainUnreadable = false
    /// How this Mac appears to the wearer (the name and picture sent with the request and in profile updates).
    public var me: Profile?
    /// The wearer's name and picture (from the invite, then the roster), nil before any.
    public var wearer: Profile?
    /// This Mac stopped following and no relay or the wearer's phone took its `leave` yet: the wearer's name ("" when
    /// unknown), nil when nothing waits (PROTOCOL-v2 "Leave").
    public var untoldLeave: String?
    /// The wearer's identity key while a follow record exists (whose history the stores hold: `KeptHistory.id`).
    public var identity: String?
    /// The wearer's events are of another version (THE VERSION RULE): which app to update; nil while they match.
    public var update: FollowerSession.FollowUpdate?
    /// The wearer's newest source status (PROTOCOL-v2 "Source status", #265); nil before the first or not following.
    public var wearerStatus: WearerStatus?
    /// The follow was asked for beside another source, which goes on until the wearer allows it (link.json `asked`, #392).
    public var beside = false

    public static let empty = FollowerSnapshot(
        link: .notFollowing, readings: [], sensor: nil, treatments: [], unsentTreatments: 0, deliveries: [:],
        wearerSettings: nil,
        storeIssues: [], nearby: nil, nearbyOffer: nil)
}

/// How the wearer's readings reach this Mac now (the panel's mark at the end of the mute row; Android's `LinkPath`
/// makes the same choice): Bluetooth names the path while it's connected (a reading over it doesn't wait for the
/// internet), else the internet while a relay is connected, else nothing can arrive.
public enum LinkPath: Sendable, Equatable {
    case nearby, internet, offline

    /// nil while not following, or before the relays have said anything and Bluetooth isn't connected.
    public static func of(_ snapshot: FollowerSnapshot) -> LinkPath? {
        guard snapshot.link.isFollowing else { return nil }
        if case .connected = snapshot.nearby { return .nearby }
        guard let relays = snapshot.relaysConnected else { return nil }
        return relays > 0 ? .internet : .offline
    }
}

/// "Pair nearby" open on a wearer's phone in Bluetooth range: its invite and `commit`, the wearer's commitment to its
/// pairing nonce. Only a name and a picture until both devices show the same pairing code.
public struct NearbyOffer: Sendable, Equatable {
    public let invite: Invite
    public let commit: String
    /// The offer is of another version (docs/48 "When versions differ"): which side updates; it can't be joined.
    public let update: FollowerSession.FollowUpdate?

    public init(invite: Invite, commit: String, update: FollowerSession.FollowUpdate? = nil) {
        self.invite = invite
        self.commit = commit
        self.update = update
    }

    public var wearerName: String? { Profile.shownName(invite.profile?.name) }
    public var wearerAvatar: Avatar? { invite.profile?.avatar }
}

/// What came of *Follow* on a request that the wearer allowed (`FollowerService.take`); only `done` changed anything.
public enum FollowTaken: Sendable, Equatable {
    case done
    /// They took it back.
    case notAllowed
    /// No relay was read since this Mac connected: they may have taken it back.
    case offline
}

public enum FollowerJoinError: Error, Equatable, Sendable {
    /// The text isn't a Sukrara invite link.
    case invalidLink
    /// No invite for this link reached the relays in time (the phone may be offline, or the link was replaced).
    case notFound
    /// No relay answered the lookup at all: this Mac couldn't reach the internet.
    case offline
    case expired
    /// The invite was sealed by someone else than the link names.
    case fingerprintMismatch
    /// The invite is of a newer version (docs/48): this app updates first.
    case updateToJoin
    /// The invite is of an older version: the inviter updates first.
    case inviterUpdates
    /// A follow waits or runs (one that ended, declined, used elsewhere or removed, is replaced by a new join).
    case alreadyFollowing
    case cancelled
    /// The follower key couldn't be stored in the Keychain.
    case keychain
    /// The Keychain refuses to say whom this Mac follows, or asked to follow: nothing is asked over it (`checkJoin`).
    case keychainLocked
    /// What an earlier follow received can't be set aside (a full disk): nothing is deleted for a new request.
    case notKept
    /// This Mac's follower key couldn't be made.
    case keyFailed
}

public enum TreatmentSendResult: Equatable, Sendable {
    /// Signed and on its way (delivery shown per entry: sending → sent → accepted).
    case sending
    /// The wearer hasn't allowed this Mac to add treatments (or this Mac isn't following).
    case notAllowed
    /// This Mac couldn't store it (a full disk): nothing was sent.
    case notStored
}

/// The follower runtime as the app sees it (`FollowerRuntime`; 21's AppModel and 23's follow window code against
/// this). Every call is safe in every state.
public protocol FollowerService: Sendable {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<FollowerSnapshot>
    /// Alerts the wearer's phone mirrors (PROTOCOL-v2 "Alerts"), deduped across restarts. Not buffered for absent
    /// subscribers: subscribe before `start()`.
    func alerts() async -> AsyncStream<AlertPayload>
    /// The wearer's pump for the app's pump hub (PROTOCOL-v2 "Pump"): the follow's `sukrara` source attached,
    /// updated, detached or forgotten. Subscribe before `start()` (the newest pump kept comes at the start).
    func pump() async -> AsyncStream<FollowerPump>
    func start() async
    /// Terminal: closes every connection and saves the state.
    func stop() async
    /// The Mac woke or the network came back: reconnect now instead of waiting for the watchdog.
    func reconnect() async
    /// Looks up the invite behind a link (web link, `sukrara:` link or a QR code's text) on the relays. Reads only: no
    /// key is made and nothing is sent, so the person sees who is inviting (`Invite.profile`) before asking.
    func lookUp(link: String) async throws(FollowerJoinError) -> Invite
    /// The person clicked *Follow* on an invite `lookUp` found: makes this Mac's follower key and asks the wearer.
    func join(invite: Invite) async throws(FollowerJoinError)
    func cancelJoin() async
    /// Follows the wearer whose phone offers nearby pairing (nothing of theirs is used until `confirmNearby(same: true)`).
    func joinNearby(_ offer: NearbyOffer) async throws(FollowerJoinError)
    /// `join(invite:)`, or `joinNearby`, `beside` a source that is read here and goes on whatever the wearer answers: the
    /// snapshots say so (`beside`, over restarts too), and once they allow it (`LinkState.allowed`) the person's *Follow* is
    /// `take()`. `taken()`: the link is the source another way.
    func join(invite: Invite, beside: Bool) async throws(FollowerJoinError)
    func joinNearby(_ offer: NearbyOffer, beside: Bool) async throws(FollowerJoinError)
    func take() async -> FollowTaken
    func taken() async
    /// *Cancel* on a request beside another source, allowed or not, or closing one that ended. False when the link is the source by
    /// now: leaving it is another question. A request is cancelled or taken, never both.
    func cancelRequest() async -> Bool
    /// The person compared the pairing codes on both devices: `same` lets the wearer's key in (held, or the next one);
    /// a different code ends the join (the follower key goes, nothing is sent). False when there was nothing to confirm.
    func confirmNearby(same: Bool) async -> Bool
    /// The wearer's stored readings since `since`, oldest first (the store keeps them all); empty while not following.
    func readings(since: Date) async -> [Reading]
    /// How this Mac appears to the wearer: used by the next join, and sent at once (end-to-end encrypted) while a
    /// follow exists. A blank name keeps the previous one.
    func setProfile(name: String, avatar: Avatar?) async
    /// Looks for phones offering nearby pairing while not following (the follow window is open).
    func searchNearby(_ on: Bool) async
    /// Stops following: tells the wearer (a `leave`, kept until two relays have it), keeps the wearer's readings and
    /// treatments aside as their history (`keepHistory`) or wipes them, wipes their sensor and settings, then the
    /// follower key. The app calls it from one place, `AppModel.leaveLink`.
    func unfollow(keepHistory: Bool) async
    func send(_ treatment: Treatment) async -> TreatmentSendResult
}

extension FollowerService {
    /// Stops following, the history wiped (a request withdrawn, a fake in tests).
    public func unfollow() async { await unfollow(keepHistory: false) }

    /// Fakes that never ask beside a source.
    public func join(invite: Invite, beside: Bool) async throws(FollowerJoinError) { try await join(invite: invite) }
    public func joinNearby(_ offer: NearbyOffer, beside: Bool) async throws(FollowerJoinError) {
        try await joinNearby(offer)
    }
    public func take() async -> FollowTaken { .done }
    public func taken() async {}
    public func cancelRequest() async -> Bool {
        await unfollow(keepHistory: false)
        return true
    }

    /// No pump (fakes that don't follow one).
    public func pump() async -> AsyncStream<FollowerPump> { AsyncStream { $0.finish() } }
}

/// A relay connection the runtime can start and stop (`RelayPool`; tests use `FakeRelay`).
public protocol RelayLink: RelayTransport {
    func start() async
    func stop() async
}

extension RelayPool: RelayLink {}
