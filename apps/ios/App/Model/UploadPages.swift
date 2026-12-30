// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// What the pages of the uploads to Nightscout and Tidepool show in which state: only a choice, everything is Android's uploaders'.

/// What only the person can put right; until then nothing goes up, so the page says it first.
nonisolated enum SendNeed: Equatable, Sendable {
    /// On, and no site or account; the one it has isn't taken any more.
    case connect, connectAgain
    /// Another app sends glucose there too, by the name it gives itself; nil = it gives none.
    case beside(String?)
}

/// Why nothing of what this iPhone reads could go up.
nonisolated enum SendLock: Equatable, Sendable {
    /// The glucose is somebody else's; your other phone's, which sends it itself.
    case theirs, otherPhone
    /// Nothing gives glucose yet.
    case noSource
}

nonisolated extension SourceFacts {
    /// nil = one's own glucose, read here: what every upload may send.
    var sendLock: SendLock? {
        guard kind != nil else { return .noSource }
        if person == .theirs { return .theirs }
        return isLinked ? .otherPhone : nil
    }
}

nonisolated extension SendState {
    var need: SendNeed? {
        switch self {
        case .signIn: .connect
        case .signInAgain: .connectAgain
        case .beside(let other): .beside(other.isEmpty || other == "?" ? nil : other)
        case .off, .sameAsSource, .waiting, .sent, .failing: nil
        }
    }
}

nonisolated extension TidepoolFacts {
    /// On and signed in, and whether the followed person's data goes to this account is still to be said.
    func waitsForChoice(_ source: SourceFacts) -> Bool {
        isOn && isSignedIn && !sends.followed && Self.isFollowed(source)
    }

    /// Tidepool gets it only once it was chosen: what isn't one's own, or comes from another Sukrara.
    static func isFollowed(_ source: SourceFacts) -> Bool {
        source.sendLock == .theirs || source.sendLock == .otherPhone
    }

    /// A service that may send its glucose to Tidepool itself, so that it would count twice there.
    enum Service: Equatable, Sendable { case libreLinkUp, dexcom, nightscout, careLink }

    /// The one that is read now, or the one whose glucose was let go up and still would.
    func service(_ source: SourceFacts) -> Service? {
        switch source.kind {
        case .libreLinkUp: .libreLinkUp
        case .dexcomShare: .dexcom
        case .nightscout: .nightscout
        case .careLink: .careLink
        case .sensor, .lanJuggluco, .sukrara, nil: sends.fromSource ? .nightscout : nil
        }
    }

    func sends(_ service: Service) -> Bool {
        switch service {
        case .libreLinkUp: sends.fromLibreLinkUp
        case .dexcom: sends.fromDexcom
        case .nightscout, .careLink: sends.fromSource
        }
    }
}

nonisolated extension TidepoolFacts.Choice {
    mutating func set(_ service: TidepoolFacts.Service, _ isOn: Bool) {
        switch service {
        case .libreLinkUp: fromLibreLinkUp = isOn
        case .dexcom: fromDexcom = isOn
        case .nightscout, .careLink: fromSource = isOn
        }
    }
}

/// How a place does, for its row and under its switch.
nonisolated struct PlaceFacts: Equatable, Sendable {
    var place: UploadPlace
    var state: SendState
    var isOn: Bool
    var at: Date?
    var trouble: LibreViewFacts.Trouble?
    /// Nothing of what is read now could go up there.
    var isLocked = false
    var waitsForChoice = false

    init(_ facts: NightscoutUploadFacts, _ source: SourceFacts) {
        (place, state, isOn, at) = (.nightscout, facts.state, facts.isOn, facts.at)
        trouble = facts.trouble
        isLocked = source.sendLock != nil
    }

    init(_ facts: TidepoolFacts, _ source: SourceFacts) {
        (place, state, isOn, at) = (.tidepool, facts.state, facts.isOn, facts.at)
        trouble = facts.trouble
        isLocked = source.sendLock == .noSource
        waitsForChoice = facts.waitsForChoice(source)
    }

    /// Only the person can put it right, whatever is read now.
    var need: SendNeed? { isOn && !isLocked ? state.need : nil }
}

extension AppModel {
    /// Nightscout and Tidepool, where this build can send there.
    var otherUploads: [PlaceFacts] {
        let facts = doors.sending.facts
        return [
            facts.nightscout.map { PlaceFacts($0, source) }, facts.tidepool.map { PlaceFacts($0, source) },
        ].compactMap(\.self)
    }
}

/// What connecting a Nightscout site needs before it is asked, and why it wasn't connected.
nonisolated enum SiteTrouble: Error, Equatable, Sendable {
    case notAnAddress, notSecure, notNightscout, refused, offline, noAnswer, notStored

    /// nil = the site can be asked. A token without encryption could be read on its way: such a site isn't asked at all.
    init?(_ address: String) {
        switch NightscoutSite.parse(address).problem {
        case nil: return nil
        case .https: self = .notSecure
        default: self = .notAnAddress
        }
    }

    init(_ why: Refusal) {
        self =
            switch why {
            case .refused: .refused
            case .notFound: .notNightscout
            case .offline: .offline
            case .notStored: .notStored
            default: .noAnswer
            }
    }
}
