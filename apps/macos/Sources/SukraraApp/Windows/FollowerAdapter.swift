// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// The treatment windows' actions while Nightscout is the source: each entry goes into this Mac's own log (and from
/// there to the site, with *Treatments both ways*).
final class NightscoutTreatmentActions: TreatmentActions {
    private weak var model: AppModel?

    init(model: AppModel) { self.model = model }

    func send(_ treatment: Treatment) async -> Bool { await model?.writeNightscout(treatment) ?? false }
}

/// The treatment windows' actions while LibreLinkUp is the source: each entry goes into this Mac's own log (LibreLinkUp
/// takes no treatments; nothing is uploaded).
final class JugglucoTreatmentActions: TreatmentActions {
    private weak var model: AppModel?

    init(model: AppModel) { self.model = model }

    func send(_ treatment: Treatment) async -> Bool { await model?.writeLan(treatment) ?? false }
}

final class LibreLinkUpTreatmentActions: TreatmentActions {
    private weak var model: AppModel?

    init(model: AppModel) { self.model = model }

    func send(_ treatment: Treatment) async -> Bool { await model?.writeLibreLinkUp(treatment) ?? false }
}

/// The treatment windows' actions while Dexcom Share is the source: each entry goes into this Mac's own log (Dexcom Share
/// takes no treatments; nothing is uploaded).
final class DexcomShareTreatmentActions: TreatmentActions {
    private weak var model: AppModel?

    init(model: AppModel) { self.model = model }

    func send(_ treatment: Treatment) async -> Bool { await model?.writeDexcomShare(treatment) ?? false }
}

/// The treatment windows' actions while MiniMed is the source: each entry goes into this Mac's own log beside the
/// pump's (CareLink takes no treatments; nothing is uploaded).
final class CareLinkTreatmentActions: TreatmentActions {
    private weak var model: AppModel?

    init(model: AppModel) { self.model = model }

    func send(_ treatment: Treatment) async -> Bool { await model?.writeCareLink(treatment) ?? false }
}

/// The windows' follow and treatment actions over the follower runtime (`FollowerService`), and the runtime's
/// snapshot in the windows' words. The only place the window layer meets SukraraShare's types.
final class FollowerAdapter: FollowActions, TreatmentActions {
    private let follower: any FollowerService
    /// The phone offering nearby pairing in the newest snapshot ("Ask to follow" joins this one).
    private var offer: NearbyOffer?
    /// This Mac's profile in the newest snapshot.
    private var me: Profile?

    init(follower: any FollowerService) { self.follower = follower }

    func lookUp(link: String) async throws(FollowFailure) -> Invite? {
        do {
            return try await follower.lookUp(link: link)
        } catch {
            if let failure = Self.failure(error) { throw failure }
            return nil
        }
    }

    func join(invite: Invite) async throws(FollowFailure) {
        let beside = willJoin()
        do {
            try await follower.join(invite: invite, beside: beside)
        } catch {
            if let failure = Self.failure(error) { throw failure }
        }
    }

    /// The typed name goes with the request (the runtime keeps the picture it has).
    func joinNearby(name: String) async throws(FollowFailure) {
        guard let offer else { throw .notFound }
        let beside = willJoin()
        await setName(name)
        do {
            try await follower.joinNearby(offer, beside: beside)
        } catch {
            if let failure = Self.failure(error) { throw failure }
        }
    }

    func confirmNearby(same: Bool) async -> Bool { await follower.confirmNearby(same: same) }

    func setProfile(name: String, avatar: Avatar?) async { await follower.setProfile(name: name, avatar: avatar) }

    func setName(_ name: String) async { await follower.setProfile(name: name, avatar: me?.avatar) }

    func cancelJoin() async { await follower.cancelJoin() }
    /// A request withdrawn (*Cancel* while waiting): the link left through `AppModel.leaveLink`. Nothing was received, unless they
    /// allowed it that very moment: then it stays, as nobody asked to delete it.
    func unfollow() async { await withdraw() }

    /// Nothing of theirs was received beside another source: only the request goes.
    func cancelRequest() async -> Bool { await follower.cancelRequest() }

    /// *Follow* on a request they allowed. The follow first: when the app ends in between, the source in use goes on, and the next
    /// start asks *Keep following?*.
    func followAllowed() async -> FollowTaken {
        let taken = await follower.take()
        if taken == .done { makeSource() }
        return taken
    }

    /// The link becomes the source (set by the coordinator).
    var makeSource: () -> Void = {}

    /// THE one way out of a link (`AppModel.leaveLink`, set by the coordinator), for a request.
    var withdraw: () async -> Void = {}
    /// A join begins (a link or nearby): true = beside a source that is read here, which goes on until the wearer allows this
    /// Mac (#392); with none, the source becomes another Sukrara first (one person, one link).
    var willJoin: () -> Bool = { false }

    func send(_ treatment: Treatment) async -> Bool { await follower.send(treatment) == .sending }

    /// Looks for phones offering nearby pairing while the follow step is on screen.
    func searchNearby(_ on: Bool) { Task { await follower.searchNearby(on) } }

    /// Keeps the newest nearby offer (the follow model shows it; joining uses it).
    func update(_ snapshot: FollowerSnapshot) {
        offer = snapshot.nearbyOffer
        me = snapshot.me
    }

    // MARK: mapping

    /// nil = nothing to show (the user cancelled).
    static func failure(_ error: FollowerJoinError) -> FollowFailure? {
        switch error {
        case .invalidLink: .invalidLink
        case .notFound: .notFound
        case .offline: .offline
        case .expired: .expired
        case .fingerprintMismatch: .fingerprintMismatch
        case .updateToJoin: .updateToJoin
        case .inviterUpdates: .inviterUpdates
        case .alreadyFollowing: .alreadyFollowing
        case .keychain, .keyFailed: .keychain
        case .keychainLocked: .keychainLocked
        case .notKept: .notKept
        case .cancelled: nil
        }
    }

    static func status(_ snapshot: FollowerSnapshot) -> FollowStatus {
        switch snapshot.link {
        case .notFollowing: .notFollowing
        case .joining: .joining
        case .requested(_, let wearer, let pairing): .waiting(wearer: wearer, pairing: pairing)
        case .allowed(let wearer): .allowed(wearer: wearer)
        case .following(let wearer, let canWrite):
            .following(wearer: wearer, lastReading: snapshot.readings.last?.t, canWrite: canWrite)
        case .declined: .declined
        case .inviteUsed: .inviteUsed
        case .inviteExpired: .inviteExpired
        case .revoked: .revoked
        case .broken(let why): .broken(why)
        }
    }

    /// The match code while a link join waits for the wearer (PROTOCOL-v2 "Invite link / QR": they type it only when
    /// another device also tried the same link); nil for a nearby join (its pairing code is compared instead) and in
    /// every other state.
    static func matchCode(_ snapshot: FollowerSnapshot) -> String? {
        guard case .requested(let code, _, nil) = snapshot.link, !code.isEmpty else { return nil }
        return code
    }

    /// How the readings arrive while following: always over the relays, and the Bluetooth path's state when it runs.
    static func source(_ snapshot: FollowerSnapshot) -> String? {
        guard snapshot.link.isFollowing else { return nil }
        let internet = L10n.t("Internet")
        switch snapshot.nearby {
        case nil: return internet
        case .off: return internet + " · " + L10n.t("Bluetooth off")
        case .unauthorized: return internet + " · " + L10n.t("Bluetooth not allowed")
        case .searching: return internet + " · " + L10n.t("Looking for the phone over Bluetooth")
        case .connected(let phone): return internet + " · " + L10n.t("Bluetooth: connected to \(phone)")
        }
    }

    /// The newest problem worth a line under the source, with what to do (nil = none).
    static func problem(_ snapshot: FollowerSnapshot) -> String? {
        if let issue = snapshot.storeIssues.last {
            return L10n.t("\(issue.file) couldn't be read and was moved aside; Sukrara started it again.")
        }
        if snapshot.link.isFollowing, snapshot.nearby == .unauthorized {
            return L10n.t(
                "Sukrara may not use Bluetooth: allow it in System Settings › Privacy & Security › Bluetooth to get readings from the phone nearby."
            )
        }
        return nil
    }

    static func wearerName(_ link: LinkState) -> String? {
        switch link {
        case .requested(_, let wearer, _), .allowed(let wearer), .following(let wearer, _): wearer
        default: nil
        }
    }

    static func delivery(_ d: TreatmentDelivery?) -> TreatmentDeliveryState? {
        switch d {
        case .sending: .sending
        case .sent: .sent
        case .accepted: .accepted
        case nil: nil
        }
    }
}
