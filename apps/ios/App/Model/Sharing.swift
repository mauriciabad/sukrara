// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare

// Sharing your own glucose, as the screens know it: plain values, like the other facts. Android's owner engine fills it.

/// `sharing`: who follows you, who asks to, and how it goes out.
nonisolated struct SharingFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        /// Not known yet: what was kept is being read.
        case starting
        /// This iPhone reads no sensor or account of yours now. Nothing goes out; whoever follows stays allowed.
        case notYours
        /// Nobody was ever invited. The first invite makes the identity.
        case never
        /// What this iPhone kept of it can't be read, so nobody gets anything. `passes`: iOS keeps it locked until the first
        /// unlock after a start, and it is tried again by itself. Never treated as `never`: that would cut everyone off.
        case unreadable(passes: Bool)
        /// This iPhone was put back from a backup, so its list of followers may be an old one (#410): nobody gets anything until
        /// the relays gave the newest, or `goOnWithOlderList()`. It is asked for again and again.
        case older
        case sharing
        /// Another phone shares as you. Followers and requests wait until `goOn()`; `reaches` = readings still arrive.
        case elsewhere(reaches: Bool)
    }

    /// The way to the followers. Nothing here says that a follower has read something.
    enum Reach: Equatable, Sendable { case off, connecting, connected }

    var state = State.starting
    /// How your followers see you; nil = never said.
    var name: String?
    var picture: Avatar?
    /// The switch. Off: nothing leaves this iPhone, and everyone stays allowed.
    var isOn = true
    /// It is off only because whether it was on can't be read. Until it can be, or the person says.
    var isUnknown = false
    var reach = Reach.off
    /// Allowed now, the first one first.
    var followers: [Follower] = []
    /// Waiting for your answer, the oldest first.
    var requests: [FollowRequest] = []
    /// Sent, not used and not expired.
    var invites: [SentInvite] = []
    /// Somebody with a newer Sukrara tried to join, or follows: this iPhone is the one to update.
    var updateHere = false
    /// Stopped following by themselves, the last one last: they get nothing any more. Until the person has seen it (`sawWhoLeft`).
    var left: [LeftFollower] = []
    /// The names of those who followed when this iPhone still had the keys of its sharing, as after a move to a new iPhone: they
    /// get nothing until they are invited again, and nobody tells them why. Until they follow, or `forgetLost`.
    var lost: [String] = []
    /// In `older`: who followed when that backup was made.
    var olderList: [String] = []
    /// In `older`: the newest list is looked for the first time, so there is nothing to decide yet.
    var olderIsSought = false
    /// In `unreadable(passes: true)`, and the iPhone is unlocked: it isn't about the lock.
    var isStuck = false
    /// The links of `invites` that this iPhone still has, to show one again.
    var links: [SentInvite.ID: URL] = [:]
    /// When a relay last took a reading, since the app started: it left this iPhone. Nothing says that a follower has it.
    var taken: Date?
    /// *Upload Interval*, in minutes: how often readings go out over the internet; 0 = each one.
    var every = 0
    /// The last one to go first; `left` are among them.
    var past: [PastFollower] = []
    var backup = SharingBackup()
    /// The identity is being replaced; until it is, `cancelReplace()` keeps it.
    var telling: TellingFollowers?
    /// Over Bluetooth; nil = this iPhone, or this version, can't.
    var nearby: SharingNearby?

    /// Entries, readings and alerts go out now, or as soon as there is internet.
    var shares: Bool {
        switch state {
        case .sharing, .elsewhere: isOn && !followers.isEmpty
        case .starting, .notYours, .never, .unreadable, .older: false
        }
    }
}

nonisolated struct Follower: Equatable, Identifiable, Sendable {
    /// Never shown: a key.
    var id: String
    var name: String
    var since: Date
    var canAdd: Bool
    /// Their Sukrara speaks another version: true = they update, false = this iPhone does; nil = the same.
    var updatesThere: Bool?
    var picture: Avatar?
}

nonisolated struct LeftFollower: Equatable, Identifiable, Sendable {
    var id: String
    var name: String
    var at: Date
    var picture: Avatar?
}

/// Someone opened an invite and asks to follow you.
nonisolated struct FollowRequest: Equatable, Identifiable, Sendable {
    var id: String
    /// As they call themselves.
    var name: String
    /// What you called the invite they used; empty = nothing.
    var label: String
    var asked: Date
    /// As you chose on the invite: where the switch starts.
    var canAdd: Bool
    /// Four digits; their phone shows the same.
    var code: String
    /// Other phones tried this invite too: the link got around. `allow` then needs the code, typed from their phone.
    var needsCode: Bool
    /// The invite they used: its page goes on by itself.
    var invite: SentInvite.ID
    var picture: Avatar?
    /// Asked beside this iPhone (`pairNearby`): `code` has six digits, and both people compare them.
    var isNearby = false
}

nonisolated struct SentInvite: Equatable, Identifiable, Sendable {
    var id: String
    var label: String
    var sent: Date
    var ends: Date
    var canAdd: Bool
}

/// THE seam for sharing your own glucose, beside `Logic` (`Logic.sharing`); its state comes as `Fact.sharing(SharingFacts)`,
/// told before the answer of what changed it.
/// Refusals: `.notStored` the disk or the keychain refused; `.notAllowed` the state doesn't let you (`starting`, `notYours`,
/// `unreadable`, `elsewhere`); `.offline` the switch is off and it has to go over the internet.
protocol Sharing: AnyObject {
    /// A link for one person, good for a day and for one phone. The first one ever makes the identity and needs `name`
    /// (`set(name:)` before, or `.notAllowed`). It works without internet: it goes out once there is some.
    func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal>
    /// Success = they get your glucose from now on, with the last day of it and the last 30 of the log. `.used` = the request is gone or expired: a new invite.
    /// `.otherCode` = it needs the code of their phone, and `code` isn't it.
    func allow(_ request: FollowRequest.ID, canAdd: Bool, code: String?) async -> Answer
    /// They hear it. The invite is used up.
    func deny(_ request: FollowRequest.ID) async -> Answer
    /// They hear it, and get nothing more from now on: what goes out next has a new key.
    func remove(_ follower: Follower.ID) async -> Answer
    func set(canAdd: Bool, for follower: Follower.ID) async -> Answer
    /// How your followers see you; they hear it at once.
    func set(me: Me) async -> Answer
    /// The switch: a pause. Nobody is told; on their side it looks like no data.
    func set(on: Bool) async -> Answer
    /// Ends it for everyone: each follower hears it and is removed, each request is denied. Whoever still has an unused invite
    /// can ask until it ends, and gets nothing without your answer. Afterwards the state is `sharing` with nobody in it.
    /// In `unreadable(passes: false)` it gives up what can't be read; the state is `never`, and the next invite begins anew.
    func stop() async -> Answer
    /// `elsewhere`: the other phone doesn't share any more, so this one goes on.
    func goOn() async -> Answer
    /// The person has seen who is in `left`.
    func sawWhoLeft() async
    /// The person needn't hear of those in `lost` any more.
    func forgetLost() async

    /// The identity as text, protected by `password`: it takes some seconds; nil = it can't be made. Whoever has both can share as
    /// you, so nothing keeps it here. `codeIsKept` once the person has copied it.
    func recoveryCode(password: String) async -> String?
    func codeIsKept() async
    /// Whether the person's keychain in iCloud has the identity: off takes it out of there.
    func set(inCloud: Bool) async -> Answer
    /// The followers of another identity come to this iPhone, each with a new key, and the phone that shared until now stops reaching
    /// them. `replaces`: this iPhone shares already, and that ends; its followers are told first (`SharingFacts.telling`). Success =
    /// how many follow now.
    func bring(_ with: BringWith, replaces: Bool) async -> Result<Int, NotBrought>
    /// A new identity in place of this one: nobody follows it until invited. Its followers are told first.
    func startAnew() async -> Answer
    func cancelReplace()
    /// In `older`: who is on this iPhone's list follows.
    func goOnWithOlderList() async -> Answer

    /// *Upload Interval*, in minutes; 0 = every reading.
    func set(every minutes: Int) async -> Answer
    /// The switch of Bluetooth alone.
    func set(nearby: Bool) async -> Answer
    /// For 10 minutes, or until `endPairing`, whoever is beside this iPhone can ask to follow without a link. The first one ever
    /// makes the identity and needs `name`, as `invite`.
    func pairNearby() async -> Answer
    func endPairing() async
    /// The person allowed Bluetooth just now.
    func bluetoothAllowed()
}

extension Sharing {
    func set(every minutes: Int) async -> Answer { .failure(.noLogic) }
    func set(nearby: Bool) async -> Answer { .failure(.noLogic) }
    func pairNearby() async -> Answer { .failure(.noLogic) }
    func endPairing() async {}
    func bluetoothAllowed() {}
}

extension SentInvite {
    nonisolated struct Link: Equatable, Sendable {
        var invite: SentInvite
        var url: URL
    }
}
