// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// What the pages of sharing show in which state: only a choice, everything is Android's engine's.

/// None: a version that can't share. It tells no `Fact.sharing`, and Settings keeps the row greyed.
final class NoSharing: Sharing {
    private let no = Answer.failure(.noLogic)

    func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal> { .failure(.noLogic) }
    func allow(_ request: FollowRequest.ID, canAdd: Bool, code: String?) async -> Answer { no }
    func deny(_ request: FollowRequest.ID) async -> Answer { no }
    func remove(_ follower: Follower.ID) async -> Answer { no }
    func set(canAdd: Bool, for follower: Follower.ID) async -> Answer { no }
    func set(name: String) async -> Answer { no }
    func set(on: Bool) async -> Answer { no }
    func stop() async -> Answer { no }
    func goOn() async -> Answer { no }
}

/// Why nobody can be let in or changed now.
nonisolated enum SharingLock: Equatable, Sendable {
    case starting, notYours, unreadable, elsewhere
    /// The switch, by the person's own hand.
    case off
}

/// What Settings › Sharing is.
nonisolated enum SharingPage: Equatable, Sendable {
    case starting
    /// iOS keeps it locked for a moment more.
    case locked
    /// Not to be read any more: nobody gets anything until it is begun again.
    case broken
    /// Nobody follows, asks or was invited. `isYours`: there is glucose of one's own to share.
    case nobody(isYours: Bool)
    case people
}

nonisolated extension SharingFacts {
    var page: SharingPage {
        switch state {
        case .starting: .starting
        case .unreadable(let passes): passes ? .locked : .broken
        case .never: .nobody(isYours: true)
        case .notYours: isEmpty ? .nobody(isYours: false) : .people
        // another phone shares as you: that is said also with nobody here
        case .elsewhere: .people
        case .sharing: isEmpty ? .nobody(isYours: true) : .people
        }
    }

    private var isEmpty: Bool { followers.isEmpty && requests.isEmpty && invites.isEmpty }

    /// What stops a follower's own switch, or taking one out.
    var lock: SharingLock? {
        switch state {
        case .starting: .starting
        case .notYours: .notYours
        case .unreadable: .unreadable
        case .elsewhere: .elsewhere
        case .never, .sharing: nil
        }
    }

    /// What stops letting somebody in: that has to reach them now.
    var lockForNew: SharingLock? { lock ?? (isOn ? nil : .off) }

    /// The one who used `invite`.
    func request(of invite: SentInvite) -> FollowRequest? {
        requests.first { request in
            request.label == invite.label
                && (request.invited.map { abs($0.timeIntervalSince(invite.sent)) < 1 } ?? (request.asked >= invite.sent))
        }
    }
}

/// Where an invite is, from making it to the answer: its page goes on by itself.
nonisolated enum InviteStep: Equatable, Sendable {
    case form
    case waits(SentInvite)
    case asks(FollowRequest)
    case allowed(FollowRequest)
    case denied(FollowRequest)
    /// Nobody used it in time.
    case tooOld
    /// It was used, and the request ended without an answer from here: taken back, too old, or answered elsewhere.
    case gone

    enum Given: Equatable, Sendable { case allowed, denied }

    /// `seen`: the request that was shown last; `isAnswering`: its answer is on the way, and the state may be told first.
    static func of(
        _ facts: SharingFacts, invite: SentInvite?, seen: FollowRequest?, isAnswering: Bool, given: Given?, now: Date
    ) -> InviteStep {
        if let seen {
            switch given {
            case .allowed: return .allowed(seen)
            case .denied: return .denied(seen)
            case nil: break
            }
            if let now = facts.requests.first(where: { $0.id == seen.id }) { return .asks(now) }
            return isAnswering ? .asks(seen) : .gone
        }
        guard let invite else { return .form }
        if let request = facts.request(of: invite) { return .asks(request) }
        if now >= invite.ends { return .tooOld }
        return facts.invites.contains { $0.id == invite.id } ? .waits(invite) : .gone
    }
}

/// The quiet line on home, under what rings: somebody waits for an answer, or nobody gets what the person thinks they get.
nonisolated enum SharingSign: Equatable, Sendable {
    case asks([FollowRequest])
    case broken
    case elsewhere
    /// The switch is off, by the person's own hand, and somebody follows: easy to forget.
    case off

    static func of(_ facts: SharingFacts?) -> SharingSign? {
        guard let facts else { return nil }
        return switch facts.state {
        case .unreadable(passes: false): .broken
        case .elsewhere(reaches: false): .elsewhere
        case .sharing where !facts.requests.isEmpty: .asks(facts.requests)
        case .sharing where !facts.isOn && !facts.followers.isEmpty: .off
        case .starting, .notYours, .never, .unreadable, .sharing, .elsewhere: nil
        }
    }
}

/// A name typed for the others, as Android keeps it.
nonisolated enum SharedName {
    static let most = 40

    static func clean(_ typed: String) -> String {
        String(typed.trimmingCharacters(in: .whitespacesAndNewlines).prefix(most))
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
