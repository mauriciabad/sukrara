// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraShare

// How the others see you, and how your followers come along to a new iPhone: plain values, Android's engine does all of it.

/// How the others see you: whoever follows you, and whom you follow (PROTOCOL-v2 "Profiles").
nonisolated struct Me: Equatable, Sendable {
    var name: String
    /// The numbers it is drawn from; nil = none was chosen. Given to `set(me:)`, nil leaves it as it is.
    var picture: Avatar?
}

/// Followed you and doesn't any more.
nonisolated struct PastFollower: Equatable, Identifiable, Sendable {
    var id: String
    var name: String
    var since: Date
    var until: Date
    /// By themselves; false = you ended it.
    var hasLeft: Bool
    var picture: Avatar?
}

/// A sharing identity that this person's own keychain in iCloud has, from this iPhone or another one of theirs.
nonisolated struct KeptIdentity: Equatable, Identifiable, Sendable {
    /// Its account there; the same for the same identity.
    var id: String
    /// How its followers see you; nil = not known.
    var name: String?
    var kept: Date?
}

/// Where the identity is besides this iPhone, without which a new one loses the followers.
nonisolated struct SharingBackup: Equatable, Sendable {
    /// In the person's keychain in iCloud: `isInCloud` as chosen, `cloudFailed` = iOS refused to keep it.
    var isInCloud = false
    var cloudFailed = false
    /// The person was never asked: the first invite does, or the sharing page, once. Until they say yes no key goes there.
    var asksForCloud = false
    /// When a recovery code was last copied.
    var codeKept: Date?
    /// When the relays last got the encrypted list of followers: a new iPhone reads who follows from it.
    var list: Date?
    /// Of other iPhones, or of this one before it was erased: never the one in use.
    var others: [KeptIdentity] = []

    /// How the switch of the first invite stands before it is touched.
    var startsInCloud: Bool { isInCloud || asksForCloud }

    /// The identity itself, and not only the list, is somewhere else.
    var isSafe: Bool { isInCloud && !cloudFailed || codeKept != nil }
}

/// The identity is being replaced: so many of its followers were told that it ends.
nonisolated struct TellingFollowers: Equatable, Sendable {
    var told: Int
    var of: Int
}

/// Which identity the followers are brought here with.
nonisolated enum BringWith: Equatable, Sendable {
    /// A recovery code with its password, or the plain key that Android keeps in a password manager.
    case code(String, password: String?)
    case cloud(KeptIdentity.ID)
}

/// Why they couldn't be brought. Nothing has changed then.
nonisolated enum NotBrought: Error, Equatable, Sendable {
    case needsPassword, wrongPassword, notACode
    /// No relay answered.
    case offline
    /// The relays have no list for it: another code, or it never shared.
    case noList
    case unreadable
    /// Another phone still shares as it.
    case otherShares
    /// It is the one that shares here.
    case same
    case cancelled
    /// No glucose of one's own here, or another phone shares as you.
    case notAllowed
    case notStored
    /// iCloud's keychain doesn't give it, or not any more.
    case notInCloud
}

extension Sharing {
    /// As it is seen now, with another name.
    func set(name: String) async -> Answer { await set(me: Me(name: name)) }

    // a logic that only pretends has none of these
    func recoveryCode(password: String) async -> String? { nil }
    func codeIsKept() async {}
    func set(inCloud: Bool) async -> Answer { .failure(.noLogic) }
    func bring(_ with: BringWith, replaces: Bool) async -> Result<Int, NotBrought> { .failure(.notAllowed) }
    func startAnew() async -> Answer { .failure(.noLogic) }
    func cancelReplace() {}
    func goOnWithOlderList() async -> Answer { .failure(.noLogic) }
}

// Its part of the door, for the screens `model.doors.sharing`: the states they show are stored in `SharingDoor`, what a person can do is a function of
// `SharingAsks`. Its words: `Text(.sharing("…"))`, `String(localized: .sharing("…"))`, English and Spanish in Texts/Sharing.xcstrings.

/// Sharing, the rest: what the screens see.
@Observable
final class SharingDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SharingAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol SharingAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func sharing(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Sharing")
    }
}
