// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

// What the screens know: plain values, each one whole. They are the states of docs/67 (how Sukrara for Windows and the
// same Kotlin talk), so one logic can fill both. No rule is worked out from them here: what rings, what is quiet and why
// there is no value arrive decided.

/// Whose glucose this iPhone shows.
nonisolated enum Whose: Hashable, Sendable { case yours, theirs }

/// `glucose`: whose it is. The value itself is the newest of `readings`.
nonisolated struct GlucoseFacts: Equatable, Sendable {
    var whose = Whose.yours
    /// The followed person's name; nil = yours, or not known yet.
    var name: String?
}

/// `why`: why there is no value, as a fact; the words are the screens'.
nonisolated struct WhyFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        /// Nothing to say: readings come.
        case live
        /// Nothing comes from the sensor.
        case sensorQuiet
        case bluetoothOff
        case warmUp
        case sensorEnded
        /// Following: their phone, or what it reads, is quiet.
        case wearerQuiet
        case offline
        /// This build has nothing that could read or follow (`UnconnectedLogic`).
        case noLogic
    }

    var state = State.live
    var since: Date?
    /// The warm-up's end.
    var until: Date?
}

/// A mute of everything.
nonisolated enum MuteAll: Hashable, Sendable {
    case until(Date)
    case untilTurnedOff

    func isOver(at now: Date) -> Bool {
        if case .until(let end) = self { end <= now } else { false }
    }
}

/// `alerts`: what rings, what is quiet, and the settings in force.
nonisolated struct AlertFacts: Equatable, Sendable {
    struct Active: Equatable, Sendable {
        var kind: AlertKind
        var firedAt: Date
    }

    struct Quiet: Equatable, Sendable {
        enum Reason: Equatable, Sendable {
            case treatment(Treatment.Kind, at: Date, until: Date)
            case muted(until: Date)
            case fallingBack
            case risingBack
        }

        /// The kind it quiets: a very low that rings beside a quiet low is never taken for quiet.
        var kind: AlertKind
        var reason: Reason
    }

    var active: [Active] = []
    var quiets: [Quiet] = []
    /// The sides that repeat less, with the minutes between.
    var relaxed: [AlertSide: Int] = [:]
    var muteAll: MuteAll?
    /// The wearer's settings apply (*Settings from*).
    var mirroring = false
    var rules = AlertSettings()
    /// What the card says of the alerts: its pill, the last treatment, the mute lines. docs/67 has no state for it yet.
    var card = CardAlerts.none
}

/// `link`: following someone.
nonisolated struct LinkFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        case none
        /// Asked, and they haven't answered; `code` = what they may ask for.
        case requested(code: String?)
        case following
        case declined
        case revoked
        case inviteUsed
        case inviteExpired
    }

    enum Path: Equatable, Sendable { case internet, nearby, offline }

    var state = State.none
    var name: String?
    /// The name they see for this phone.
    var me: String?
    /// They let you add treatments.
    var canWrite = false
    var path = Path.internet
    var heard: Date?
}

/// An invite that was looked up: its own words, not proven.
nonisolated struct InviteFacts: Hashable, Sendable {
    var link: String
    var by: String
}

/// Where the glucose can come from (`contracts/sources`): the choices of the first start.
nonisolated enum SourceKind: String, Hashable, CaseIterable, Sendable {
    case sensor, libreLinkUp, dexcomShare, careLink, nightscout, sukrara
}

/// `sources`: what was chosen; nil = not answered.
nonisolated struct SourceFacts: Equatable, Sendable {
    var person: Whose?
    var kind: SourceKind?
}

/// How the values are shown: settings this phone keeps.
nonisolated struct LookFacts: Equatable, Sendable {
    var unit = GlucoseUnit.mgdl
    var config = GraphConfig()
}

/// What iOS lets Sukrara do, and whether the first start is over. The app's own, never the logic's.
nonisolated struct PhoneFacts: Equatable, Sendable {
    enum Permission: Equatable, Sendable { case notAsked, allowed, denied }

    var notifications = Permission.notAsked
    var alarms = Permission.notAsked
    var bluetooth = Permission.notAsked
    var setUp = false
}

/// What happened when the phone was held to a sensor.
nonisolated enum ScanOutcome: Equatable, Sendable {
    /// It is Sukrara's now: a new one that warms up, or a running one.
    case paired
    /// The Libre app has it: its account is needed first.
    case libreAppHasIt
}
