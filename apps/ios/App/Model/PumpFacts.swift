// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare

// Which pump, whose it is and whether it shows, as the screens know them. The pump itself is `Fact.pump` (`PumpState`).

/// `pumpUse`: the pump in use beside the glucose, and why it doesn't show if it doesn't.
nonisolated struct PumpFacts: Equatable, Sendable {
    /// The one in use (`PumpSystem.inUse`); nil = none, or nobody said.
    var pump: PumpSystem?
    /// Somebody said which pump, or that there is none.
    var isAnswered = false
    /// Why it doesn't show; nil = it does, or only its data is missing.
    var held: PumpHeld?
    /// The pump an EasyView account reads, and what was said of whose it is; nil = nobody signed in, or nobody picked.
    var account: AccountPump?
    /// Whose glucose it stands beside.
    var person: Whose?
    /// When it last spoke; nil = nothing of it shows.
    var at: Date?
    /// The EasyView account on this iPhone, in use or not.
    var easyView: EasyViewFacts?
    /// The pump's own clock, as CareLink last placed it; nil = no other pump says it.
    var clock: Clock?

    struct Clock: Equatable, Sendable {
        /// How far it is ahead of UTC, in seconds.
        var offsetS: Int64
        /// When CareLink last held it (epoch s).
        var t: Int64
    }

    /// *Set changed*, the set's days and the high's checklist are for whoever uses a pump.
    var usesPump: Bool { pump != nil || at != nil }

    /// It comes with the glucose, from the same account.
    var isWithGlucose: Bool { pump?.source != nil && held == nil }
}

/// A Medtrum follower account that signed in.
nonisolated struct EasyViewFacts: Equatable, Sendable {
    var email: String
    /// `eu` or `fr`.
    var server: String
    /// Those of its people who have a pump, and whose is read.
    var people: [Account.Person] = []
    var reads: String?
    /// Whom it follows, as it names them.
    var name: String?
    var health = EasyViewSnapshot.Health.off
    /// When the pump last spoke.
    var newest: Date?

    /// nil: nobody signed in.
    init?(_ snapshot: EasyViewSnapshot) {
        guard !snapshot.email.isEmpty else { return nil }
        email = snapshot.email
        server = snapshot.server
        people = snapshot.people.filter(\.pump).map { Account.Person(id: $0.uid, name: $0.name.orNil) }
        reads = snapshot.picked.orNil
        name = snapshot.name.orNil
        health = snapshot.signInAgain && snapshot.health == .off ? .signedOut : snapshot.health
        newest = snapshot.lastData
    }

    init(email: String, server: String = "eu") { (self.email, self.server) = (email, server) }
}

/// What the screens ask about the pump. A state that changes with it is told first, as in `Logic`.
protocol Pumps: AnyObject {
    /// The pump used, nil = none. One that brings the glucose too is only chosen with its source.
    func choose(_ pump: PumpSystem?) async -> Answer
    /// Whose pump `asked` is: the person's whose glucose shows (`same`), or someone else's. It holds only while it is still the
    /// question.
    func answer(_ asked: AccountPump, same: Bool) async -> Answer
    /// One try with a Medtrum follower account. Its yes keeps the account on this iPhone.
    func signInToEasyView(email: String, password: String, server: String) async -> EasyViewConnectResult
    /// Whose pump, of the people the account follows.
    func read(_ person: Account.Person) async
    func retryEasyView()
    /// Forgets the account; what the pump showed stays.
    func signOutOfEasyView() async
}

/// None: a build, or a page's picture, without them.
final class NoPumps: Pumps {
    func choose(_ pump: PumpSystem?) async -> Answer { .failure(.noLogic) }
    func answer(_ asked: AccountPump, same: Bool) async -> Answer { .failure(.noLogic) }
    func signInToEasyView(email: String, password: String, server: String) async -> EasyViewConnectResult {
        .unreachable
    }
    func read(_ person: Account.Person) async {}
    func retryEasyView() {}
    func signOutOfEasyView() async {}
}

extension Logic {
    var pumps: any Pumps { NoPumps() }
}

extension Desk {
    var pumps: any Pumps { NoPumps() }
}
