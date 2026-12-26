// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// The accounts and sites glucose comes from, as the screens know them: plain values, like the other facts.

/// `accounts`: every account and site this iPhone knows, and the histories it keeps of people it no longer reads.
nonisolated struct AccountFacts: Equatable, Sendable {
    var known: [SourceKind: Account] = [:]
    var kept: [KeptPerson] = []

    subscript(kind: SourceKind) -> Account? { known[kind] }
}

/// One account or site that signed in.
nonisolated struct Account: Equatable, Sendable {
    struct Person: Hashable, Identifiable, Sendable {
        var id: String
        /// As the service says it; nil = it says none.
        var name: String?
    }

    /// The email, the username or the site, as the service was given it.
    var login: String
    /// Dexcom's: the country it was made in.
    var region: DexcomShare.Region?
    /// LibreLinkUp's: who shares with the account, and whom Sukrara reads (nil = not chosen).
    var people: [Person] = []
    var reads: String?
    /// How it does while it is read; nil = it isn't.
    var state: State?
    /// Its newest reading, and when it last answered.
    var newest: Date?
    var answered: Date?
    /// Nightscout's token can only read: treatments stay on this iPhone.
    var isReadOnly = false
    /// Nightscout's: its treatments come, and what is logged goes there; nil = not a site's.
    var bothWays: Bool?
    /// Nightscout's and CareLink's: from when to when its treatments were read, without a hole (`treatmentsRead` of their
    /// snapshots); nil = not yet.
    var treatmentsRead: ClosedRange<Date>?
    /// CareLink's: where it was made, and that it follows somebody.
    var careLink: CareLink?

    struct CareLink: Equatable, Sendable { var isUS: Bool, isCarePartner: Bool }
    /// Juggluco's own.
    var juggluco: JugglucoFacts?

    var person: Person? { people.first { $0.id == reads } }

    enum State: Equatable, Sendable {
        case connecting, works, late
        case trouble(AccountTrouble)
        case offline
        case warmUp(until: Date?)
        case maintenance(until: Date?)
    }
}

/// Why an account or a site gives no glucose, when it isn't the network or an expected wait.
nonisolated enum AccountTrouble: Hashable, Sendable {
    /// It answers and has nothing new; `never`: nothing at all yet.
    case silent(never: Bool)
    case unreachable
    /// The password or the token isn't taken any more, or what was kept of it is gone.
    case signedOut
    /// It asked to wait.
    case busy
    /// New terms to accept in its own app.
    case terms
    /// Nobody shares with the account.
    case notShared
    /// The person who was read stopped sharing; others still do.
    case personGone
    /// The company changed it, and it doesn't answer Sukrara.
    case stopped
    /// This iPhone can't read what it kept of the account now.
    case locked
    /// This iPhone's clock is behind by minutes: the new readings would look fresh for too long, so they are dropped.
    case clockBehind(minutes: Int)
    case juggluco(JugglucoTrouble)

    var isClock: Bool { if case .clockBehind = self { true } else { false } }

    /// Only the person can end it, on the account's page.
    var needsPerson: Bool {
        switch self {
        case .signedOut, .terms, .notShared, .personGone, .stopped: true
        case .silent, .unreachable, .busy, .locked, .clockBehind: false
        case .juggluco(let trouble): trouble.needsPerson
        }
    }
}

/// Readings and treatments kept of someone (or of a site) this iPhone no longer reads.
nonisolated struct KeptPerson: Equatable, Identifiable, Sendable {
    var id: String
    var kind: SourceKind
    var name: String?
    var since: Date
}

/// What a sign-in page sends.
nonisolated enum SourceLogin: Sendable {
    case libreLinkUp(email: String, password: String)
    case dexcomShare(region: DexcomShare.Region, name: String, password: String)
    case nightscout(address: String, token: String)
    /// `browse`: opens Medtronic's page and gives the address it ended at; nil when the person closed it.
    case careLink(country: String, browse: @MainActor @Sendable (URL) async -> URL?)
    /// Both may be empty: found by itself, and without a secret or with the one that is kept.
    case juggluco(address: String, secret: String)

    var kind: SourceKind {
        switch self {
        case .libreLinkUp: .libreLinkUp
        case .dexcomShare: .dexcomShare
        case .nightscout: .nightscout
        case .careLink: .careLink
        case .juggluco: .lanJuggluco
        }
    }
}

/// It signed in.
nonisolated enum SignedIn: Equatable, Sendable {
    /// It can be read.
    case ready
    /// Several people share with the account: whose glucose?
    case choose([Account.Person])
    /// It has no glucose at all: maybe another account, or nothing is shared there yet.
    case noGlucose
}

/// Why a sign-in didn't work.
nonisolated enum SignInTrouble: Error, Equatable, Sendable {
    /// `again`: not the first time in a row.
    case refused(again: Bool)
    case terms
    case busy
    /// Too many wrong tries: a new one before `until` only makes it longer.
    case locked(until: Date)
    case nobodyShares
    case unreachable
    case offline
    case stopped
    case maintenance
    /// Not a web address; one without https; an address with no Nightscout.
    case notAnAddress, notSecure, notNightscout
    /// CareLink isn't in the country that was chosen.
    case otherRegion
    case juggluco(JugglucoTrouble)
    /// It signed in, and this iPhone couldn't keep it.
    case notStored
    /// The page was left.
    case cancelled
    case noLogic
}

/// What the screens ask about accounts. A state that changes with it is told first, as in `Logic`.
protocol Accounts: AnyObject {
    /// One try. The service's yes keeps the account on this iPhone; nothing is read before `Logic.choose`.
    func signIn(_ login: SourceLogin) async -> Result<SignedIn, SignInTrouble>
    /// After *nobody shares*, new terms or no glucose: asks again with the account that is kept, without its password.
    func signInAgain(_ kind: SourceKind) async -> Result<SignedIn, SignInTrouble>
    /// Whose glucose, of the people who share with the account.
    func read(_ person: Account.Person, from kind: SourceKind) async -> Answer
    /// *Try Again*.
    func retry(_ kind: SourceKind)
    /// Forgets the account. While it is the source, Sukrara then has none. The readings stay on this iPhone.
    func signOut(_ kind: SourceKind) async -> Answer
    /// The source that waits to take over (`SourceFacts.next`) isn't wanted any more.
    func keepCurrent() async -> Answer
    /// Deletes what was kept of someone who isn't read.
    func delete(_ kept: KeptPerson) async
    func tellJuggluco(_ ask: JugglucoAsk) async
    /// The one that `signIn` found.
    var foundJuggluco: FoundJuggluco? { get }
    /// Whether the Nightscout site's treatments come, and what is logged here goes there.
    func set(nightscoutTreatments isOn: Bool) async -> Answer
}

extension Accounts {
    func tellJuggluco(_ ask: JugglucoAsk) async {}
    var foundJuggluco: FoundJuggluco? { nil }
    func set(nightscoutTreatments isOn: Bool) async -> Answer { .failure(.noLogic) }
}

/// None: a build without sources.
final class NoAccounts: Accounts {
    func signIn(_ login: SourceLogin) async -> Result<SignedIn, SignInTrouble> { .failure(.noLogic) }
    func signInAgain(_ kind: SourceKind) async -> Result<SignedIn, SignInTrouble> { .failure(.noLogic) }
    func read(_ person: Account.Person, from kind: SourceKind) async -> Answer { .failure(.noLogic) }
    func retry(_ kind: SourceKind) {}
    func signOut(_ kind: SourceKind) async -> Answer { .failure(.noLogic) }
    func keepCurrent() async -> Answer { .failure(.noLogic) }
    func delete(_ kept: KeptPerson) async {}
}
