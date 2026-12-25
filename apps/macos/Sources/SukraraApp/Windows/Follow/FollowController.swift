// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore
import SukraraShare

/// Why following didn't start (`FollowerJoinError`, mapped by the runtime adapter).
public enum FollowFailure: Error, Equatable, Sendable {
    // an invite another device already used isn't known before the request: it arrives as the link's `inviteUsed`
    case invalidLink, notFound, expired, offline, fingerprintMismatch, alreadyFollowing, keychain, noQRCode
    /// The Keychain refuses to say whom this Mac follows (or asked to): nothing is asked over it.
    case keychainLocked
    /// What an earlier follow received can't be kept (a full disk): nobody is asked, as nothing may be deleted for it.
    case notKept
    /// *Follow* with no relay in reach: they may have taken it back.
    case unheard
    /// A nearby join the person ended because the two devices showed different pairing codes.
    case codesDiffered
    /// The invite is of a newer version (docs/48 "When versions differ"): this Mac updates (*Update…*).
    case updateToJoin
    /// The invite is of an older version: the inviter updates.
    case inviterUpdates

    /// The update notice's pattern for another version (the title names the app to update, the text what then), nil
    /// for every other failure (`message` alone).
    public var update: (title: String, text: String)? {
        switch self {
        case .updateToJoin:
            (
                L10n.t("Update Sukrara"),
                L10n.t("This invite needs a newer Sukrara. Open it again once this one is updated.")
            )
        case .inviterUpdates:
            (
                L10n.t("They need to update Sukrara"),
                L10n.t("Their Sukrara is older than this one. Open the invite again once they update it.")
            )
        default: nil
        }
    }

    /// The text the follow window shows; every one says what to do next.
    public var message: String {
        switch self {
        case .invalidLink: L10n.t("That isn't a Sukrara invite link. Copy the whole link from the phone and try again.")
        case .notFound: L10n.t("This invite wasn't found. Ask for a new invite on the phone.")
        case .expired: L10n.t("This invite has expired. Ask for a new invite on the phone.")
        case .offline: L10n.t("Can't connect over the internet. Check the internet connection and try again.")
        case .fingerprintMismatch: L10n.t("This invite doesn't match the link. Ask for a new invite on the phone.")
        case .alreadyFollowing:
            L10n.t(
                "This Mac already follows someone. Stop following in Settings › Following first, then open the link again."
            )
        case .keychain: L10n.t("Sukrara couldn't save the follow key in the Keychain. Try again.")
        case .keychainLocked:
            L10n.t(
                "This Mac can't read yet from the Keychain whom it follows. Sukrara keeps trying: try again in a moment."
            )
        case .notKept:
            L10n.t(
                "This Mac has no room left to keep the history it has, so nobody was asked and nothing was deleted. Free some space and try again."
            )
        case .unheard:
            L10n.t(
                "Sukrara couldn't check with their phone that they still allow you. Nothing changed: check your internet connection and try again."
            )
        case .noQRCode: L10n.t("No Sukrara invite QR code found in that image.")
        case .codesDiffered:
            L10n.t("The codes didn't match, so nothing was shared. Try again next to their phone.")
        case .updateToJoin, .inviterUpdates: update.map { "\($0.title). \($0.text)" } ?? ""
        }
    }
}

/// The link with the wearer as the windows show it (`LinkState`, mapped by the adapter).
public enum FollowStatus: Equatable, Sendable {
    case notFollowing
    case joining
    /// `pairing`: a nearby join's code comparison (nil for a link).
    case waiting(wearer: String?, pairing: LinkState.PairingCheck?)
    /// They allow this Mac, whose own source goes on until *Follow* (#392).
    case allowed(wearer: String?)
    case following(wearer: String?, lastReading: Date?, canWrite: Bool)
    case declined, inviteUsed, inviteExpired, revoked
    case broken(LinkProblem)

    /// A follow exists (waiting for the wearer or following): switching back to it needs no new invite.
    var hasFollow: Bool {
        switch self {
        case .waiting, .allowed, .following: true
        default: false
        }
    }

    /// How a request that stands like this was answered (link.json `asked.answer`).
    var answer: LinkRules.Answer {
        switch self {
        case .notFollowing: .cancelled
        case .joining: .none
        case .waiting(_, let pairing): pairing.map { $0.code != nil && !$0.confirmed } == true ? .compare : .none
        case .allowed, .following: .allowed
        case .revoked: .removed
        case .declined, .broken: .declined
        case .inviteUsed: .inviteUsed
        case .inviteExpired: .expired
        }
    }
}

extension LinkProblem {
    /// Why following stopped, in words (Settings › Following, the panel).
    var text: String {
        switch self {
        case .keyUnreadable: L10n.t("Can't read the key to follow them from the Keychain")
        case .stateDamaged: L10n.t("The data to follow them is damaged; stop following and join again")
        case .keyNotRemoved: L10n.t("Can't remove the key to follow them from the Keychain")
        }
    }
}

/// A phone nearby offering pairing (`NearbyOffer`).
public struct NearbyPhone: Equatable, Sendable {
    public var wearer: String
    /// The wearer's generated picture from the offer (nil = the grey initial).
    public var avatar: Avatar?
    /// The offer is of another version (docs/48): which side updates; nothing to ask.
    public var update: FollowerSession.FollowUpdate?
    public init(wearer: String, avatar: Avatar? = nil, update: FollowerSession.FollowUpdate? = nil) {
        self.wearer = wearer
        self.avatar = avatar
        self.update = update
    }
}

/// What the follow UI needs from the follower runtime (`FollowerService`, behind an adapter).
public protocol FollowActions: AnyObject {
    /// Looks up the invite behind `link` (reads only): who is inviting, before anything is sent. nil = cancelled.
    func lookUp(link: String) async throws(FollowFailure) -> Invite?
    /// The person clicked *Follow* on `invite`: this Mac asks the wearer for access.
    func join(invite: Invite) async throws(FollowFailure)
    func joinNearby(name: String) async throws(FollowFailure)
    /// The pairing codes on both devices: the same (the wearer's key is used), or different (the join ends).
    func confirmNearby(same: Bool) async -> Bool
    /// How this Mac appears to the wearer (used by the next join; sent at once while following).
    func setProfile(name: String, avatar: Avatar?) async
    /// The name for the next join, keeping the picture the runtime has.
    func setName(_ name: String) async
    func cancelJoin() async
    func unfollow() async
    /// Takes back a request beside the source in use, or closes one that ended; false when the link is the source by now.
    func cancelRequest() async -> Bool
    /// *Follow* on a request they allowed: the link takes the place of the source in use.
    func followAllowed() async -> FollowTaken
}

extension FollowActions {
    public func cancelRequest() async -> Bool {
        await unfollow()
        return true
    }
    public func followAllowed() async -> FollowTaken { .done }
}

/// The follow UI's state: the link, the text typed or pasted, the invite waiting for *Follow*, the error shown, and the
/// nearby offer.
@Observable
public final class FollowModel {
    public var status: FollowStatus
    public var linkText = ""
    /// An invite looked up and waiting for *Follow* / *Cancel*: who is inviting comes from it. Nothing was sent yet.
    public internal(set) var invite: Invite?
    /// `linkText` came from a link opened on this Mac (not typed or pasted): *Cancel* removes it again.
    @ObservationIgnored private var opened = false
    public internal(set) var failure: FollowFailure?
    public var nearby: NearbyPhone?
    /// The name the wearer sees for this Mac (typed when following): the computer's name by default.
    public var macName: String
    /// How this Mac appears to the wearer while a follow exists (the How You Appear row), nil otherwise.
    public var me: Profile?
    /// The wearer's name and picture (Following, the nearby dialog), nil before any.
    public var wearer: Profile?
    /// While a link join waits: the match code the wearer types only when another device also tried the same link
    /// (PROTOCOL-v2 "Invite link / QR"); nil otherwise (a nearby join compares its pairing code instead).
    public var matchCode: String?
    /// Unfollow asks first ("the wearer has to invite again").
    public var confirmingUnfollow = false
    /// How the readings arrive while following ("Over the internet · Bluetooth: connected to Pixel"), nil otherwise.
    public var source: String?
    /// The wearer's source and how it is doing, from its phone's newest status (#265); nil before the first.
    public var wearerStatus: WearerStatus?
    /// The newest problem with the link in words (Bluetooth not allowed, a damaged file moved aside), nil = none.
    public var problem: String?
    /// Bluetooth isn't allowed while following: the problem line offers System Settings (docs/40).
    public var bluetoothBlocked = false
    /// This Mac stopped following and the wearer hasn't been told yet (offline): their name ("" = unknown), nil = told.
    public var untoldLeave: String?
    /// The follow was asked for beside the source in use, which goes on until they allow it (#392).
    public var beside = false
    /// Whether that source still has something to read (signed out, its address forgotten: nothing comes and nothing rings).
    @ObservationIgnored var sourceReads: () -> Bool = { true }
    /// The request beside the source in use, while it waits or until its end was closed; nil = none to show.
    var asked: LinkRules.Answer? {
        let answer = status.answer
        return beside && answer.request != .gone ? answer : nil
    }
    /// Whom this Mac asked, as the windows name them.
    var askedName: String { Profile.shownName(wearer?.name) ?? L10n.t("the person who invited you") }
    @ObservationIgnored private weak var actions: (any FollowActions)?
    /// Look for phones offering nearby pairing (on while a follow step is on screen and not following).
    @ObservationIgnored public var searchNearby: (Bool) -> Void = { _ in }
    /// *Update…* for an invite of a newer version: Sparkle's check, or the App Store page (the panel's).
    @ObservationIgnored public var updateSukrara: () -> Void = {}
    /// The QR scanner while it's open in the follow step (`startScanning`), nil otherwise.
    var scanner: QRScanner?
    /// Makes the scanner's camera (`AppServices.scannerCamera`); nil = this run doesn't use a camera.
    @ObservationIgnored var makeCamera: (() -> any QRCamera)?
    /// How long the scanner shows the invite it read before looking it up (tests: zero).
    @ObservationIgnored var scanHandoff: Duration = .milliseconds(450)

    public init(
        status: FollowStatus, actions: (any FollowActions)?, macName: String = Host.current().localizedName ?? "Mac"
    ) {
        self.status = status
        self.actions = actions
        self.macName = macName
    }

    /// The pasted, typed or opened link: looks the invite up and shows who is inviting with *Follow* / *Cancel*.
    /// Nothing goes to the relays until the text parses as an invite, and nothing is sent before *Follow*.
    public func lookUp() async {
        failure = nil
        invite = nil
        stopScanning()
        let link = linkText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard InviteLink.parse(link) != nil else {
            failure = .invalidLink
            return
        }
        // following or waiting: a new link changes nothing and the status stays what it is
        guard canFollow else {
            failure = .alreadyFollowing
            return
        }
        let before = status
        status = .joining
        do {
            let found = try await actions?.lookUp(link: link)
            if status == .joining { status = before }
            invite = found
        } catch {
            failure = error
            status = error == .alreadyFollowing ? before : .notFollowing
        }
    }

    /// A `sukrara:` or `https://sukrara.mauri.app/join#…` link opened on this Mac: fills the field and looks it up,
    /// so the confirmation shows; it never follows by itself.
    public func open(link: String) async {
        linkText = link
        opened = true
        await lookUp()
    }

    /// The QR image's text (QRImport) goes the same way as a pasted link.
    public func lookUp(qrText: String?) async {
        guard let qrText else {
            failure = .noQRCode
            return
        }
        linkText = qrText
        opened = false
        await lookUp()
    }

    /// *Follow* on the invite shown: this Mac asks the wearer, with the name typed for it.
    public func confirmInvite() async {
        guard let pending = invite else { return }
        failure = nil
        invite = nil
        opened = false
        let before = status
        status = .joining
        await actions?.setName(macName)
        do {
            try await actions?.join(invite: pending)
        } catch {
            failure = error
            status = error == .alreadyFollowing ? before : .notFollowing
        }
    }

    /// *Cancel* (or Escape) on the invite shown: nothing was sent. A link opened on this Mac leaves the field too.
    public func cancelInvite() {
        guard invite != nil else { return }
        invite = nil
        if opened { linkText = "" }
        opened = false
    }

    public func askNearby() async {
        failure = nil
        guard let phone = nearby else { return }
        status = .waiting(wearer: phone.wearer, pairing: .init(code: nil, confirmed: false))
        do {
            try await actions?.joinNearby(name: macName)
        } catch {
            failure = error
            status = .notFollowing
        }
    }

    /// *Same Code* lets the wearer's key in; *Different Code* ends the join and says why.
    public func confirmNearby(same: Bool) async {
        failure = nil
        guard await actions?.confirmNearby(same: same) == true, !same else { return }
        failure = .codesDiffered
        status = .notFollowing
    }

    /// Saves How You Appear: the wearer sees it as soon as it reaches them.
    public func saveProfile(name: String, avatar: Avatar?) async {
        me = Profile(name: Profile.normalisedName(typed: name, previous: me?.name ?? macName), avatar: avatar)
        await actions?.setProfile(name: name, avatar: avatar)
    }

    public func cancel() async {
        await actions?.cancelJoin()
        status = .notFollowing
        invite = nil
    }

    public func unfollow() async {
        confirmingUnfollow = false
        await actions?.unfollow()
        status = .notFollowing
        linkText = ""
    }

    /// The panel's *Not Now*: the offer stays in Settings › Source and on the follow step (for this run of the app).
    public var offerPutOff = false

    /// *Follow* on a request they allowed (#392): the one tap that changes the source. It asks nothing: each source keeps its own
    /// history on this Mac.
    public func followAllowed() async {
        guard asked == .allowed else { return }
        failure = nil
        if await actions?.followAllowed() == .offline { failure = .unheard }
    }

    /// *Cancel*, or *Close* on one that ended: they are told. It does nothing once the link is the source: *Stop Following* asks
    /// its own questions.
    public func cancelRequest() async {
        guard beside else { return await unfollow() }
        guard await actions?.cancelRequest() ?? true else { return }
        offerPutOff = false
        status = .notFollowing
        linkText = ""
    }

    public func clearFailure() { failure = nil }

    /// Nobody followed and nothing on its way: the states where a nearby phone may be offered.
    public var canFollow: Bool {
        switch status {
        case .notFollowing, .declined, .inviteUsed, .inviteExpired, .revoked, .broken: true
        case .joining, .waiting, .allowed, .following: false
        }
    }
}
