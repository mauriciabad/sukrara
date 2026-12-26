// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare

// What the screens know: plain values, each one whole. They are the states of docs/67 (how Sukrara for Windows and the
// same Kotlin talk), so one logic can fill both. No rule is worked out from them here: what rings, what is quiet and why
// there is no value arrive decided.

/// Whose glucose this iPhone shows.
nonisolated enum Whose: String, Codable, Hashable, Sendable { case yours, theirs }

/// `glucose`: whose it is. The value itself is the newest of `readings`.
nonisolated struct GlucoseFacts: Equatable, Sendable {
    var whose = Whose.yours
    /// The followed person's name; nil = yours, or not known yet.
    var name: String?
    /// Their first name alone, where the source has first and last name (LibreLinkUp, CareLink).
    var firstName: String?
    /// Whose readings and log are shown, as the logic names what it keeps of them: another one is another person's, or
    /// another account's. nil = nobody's.
    var history: String?
}

/// `why`: why there is no value, as a fact; the words are the screens'.
nonisolated struct WhyFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        /// Nothing to say: readings come.
        case live
        /// Scanned, and its first reading isn't here yet.
        case connecting(FirstLink)
        /// Nothing comes from the sensor.
        case sensorQuiet
        /// The same for an hour or more: another phone may have taken it without this iPhone being turned away
        /// (`WhyFacts.state(at:)`).
        case sensorSilent
        /// The last that was heard of the sensor is that it turned this iPhone away: most likely another phone or app scanned it
        /// and has it. Out of reach just after a glitch looks the same, so nobody says it for certain.
        case sensorElsewhere
        /// Another phone or app scanned the sensor since and reads it now: it turned this iPhone away again and again.
        case sensorTaken
        case bluetoothOff
        /// The person didn't let Sukrara use Bluetooth: turning it on in Control Center doesn't help.
        case bluetoothRefused
        case warmUp
        case sensorEnded
        /// Following: their phone isn't heard.
        case wearerQuiet
        /// Following: their phone is there and says why what it reads gives nothing (`StatusWords`).
        case theirSource(WearerStatus)
        case offline
        /// LibreView is down for maintenance, `until` its end (nil: not known).
        case maintenance
        /// The account or the site it comes from gives nothing.
        case account(AccountTrouble)
        /// Following: their Sukrara and this one are of two versions that don't understand each other; `thisApp`: this one is
        /// the older.
        case otherVersion(thisApp: Bool)
        /// This build has nothing that could read or follow (`UnconnectedLogic`).
        case noLogic
    }

    var state = State.live
    var since: Date?
    /// Since when this iPhone has listened for the sensor without a break; nil = all the time. Closed, or without Bluetooth, it
    /// didn't.
    var listensSince: Date?
    /// The end of the warm-up or of the maintenance.
    var until: Date?
    /// The sensor was scanned and has given no reading since: whatever `state` says, nothing here can warn of a low yet.
    var isFirst = false
    /// It turns this iPhone away. What iOS is given to ring later says it from the first time on: the app may not run again
    /// before that. Home waits until readings are missing (`sensorElsewhere`).
    var isRefused = false

    /// iOS finds a sensor it never met surest while Sukrara is on the screen (`BluetoothRadio.search`).
    var needsOpenApp: Bool { if case .connecting(let link) = state { !link.isConnected } else { false } }

    /// A sensor calls once a minute: listened for so long, one that is near and free has answered.
    static let answers: TimeInterval = 150

    /// As home says it: a sensor that is only silent might be back by itself, but not for ever. One that nobody listened to isn't
    /// silent.
    func state(at now: Date) -> State {
        guard state == .sensorQuiet, let since, now.timeIntervalSince(since) >= AlertText.silentTakes,
            listensSince.map({ now.timeIntervalSince($0) >= Self.answers }) ?? true
        else { return state }
        return .sensorSilent
    }
}

/// Between the scan and the first reading, as far as this iPhone can tell. Out of reach and held by another phone look the
/// same from here.
nonisolated struct FirstLink: Equatable, Sendable {
    /// The sensor let Sukrara in: only the value is missing.
    var isConnected = false
    /// It takes longer than it should: time to say what helps.
    var isLate = false
    /// Something else read it until the scan, and may still hold it.
    var tookOver = true
    /// The end of its warm-up, while that is to come.
    var ready: Date?
}

/// `treatments`: the log, and which of its entries this phone can't change.
nonisolated struct LogFacts: Equatable, Sendable {
    enum Lock: String, Codable, Equatable, Sendable {
        /// Someone else logged it: only they and the wearer may change it (PROTOCOL-v2 "Writer scope").
        case others
        /// The pump gave it.
        case pump
        /// It came from a Nightscout site and is changed there.
        case nightscout
    }

    /// Changed and deleted ones too, as they are kept.
    var entries: [Treatment] = []
    /// By the entry's id; one that isn't here can be changed.
    var locks: [String: Lock] = [:]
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
    /// The night's rules are in force now, until then; nil = the day's are.
    var nightUntil: Date?
    /// The wearer's settings apply (*Settings from*).
    var mirroring = false
    /// *Settings From* is the followed person: the levels, repeats and night in `rules` are theirs, or stand in for theirs
    /// until those come. Nothing chosen on this iPhone changes them.
    var settingsFromThem = false
    /// In the wearer's night, and none was ever set on this iPhone: what each device chooses for itself by day goes for the
    /// night too (SPEC §1 "The first night").
    var nightGoesByDay = false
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
        /// What this iPhone kept to follow them is damaged: it can only start again.
        case broken
    }

    enum Path: Equatable, Sendable { case internet, nearby, offline }

    var state = State.none
    /// Whom `state` is about, as `InviteFacts.of`; nil = nobody.
    var of: String?
    var name: String?
    var picture: Avatar?
    /// The name they see for this phone.
    var me: String?
    var myPicture: Avatar?
    /// They let you add treatments.
    var canWrite = false
    var path = Path.internet
    var heard: Date?
    /// What their phone last said of its source and its sensor; nil = nothing yet.
    var status: WearerStatus?
    /// The invite whose link was opened and that nobody answered yet, already looked up. It goes with the app: the link
    /// is still where it was.
    var opened: InviteFacts?
    /// Bluetooth to their phone, and what is asked beside it.
    var nearby = NearbyLinkFacts()
}

/// An invite that was looked up: its own words, not proven.
nonisolated struct InviteFacts: Hashable, Sendable {
    var link: String
    var by: String
    /// Their sharing identity: the same person's next invite has the same.
    var of: String?
    var picture: Avatar?
}

/// What an invite asks of this iPhone, which follows one person at a time.
nonisolated enum InviteQuestion: Equatable, Sendable {
    case follow
    /// Theirs is the glucose followed now: there is nothing to ask.
    case following
    /// They were asked already.
    case asked
    /// Someone else is followed or was asked, which ends with *Follow*.
    case instead(of: Followed, isAsked: Bool)

    static func of(_ invite: InviteFacts, _ link: LinkFacts, _ source: SourceFacts) -> InviteQuestion {
        let isAsked: Bool
        switch link.state {
        case .requested: isAsked = true
        case .following: isAsked = false
        case .none, .declined, .revoked, .inviteUsed, .inviteExpired, .broken: return .follow
        }
        if let of = link.of, of == invite.of { return isAsked ? .asked : .following }
        let whose = source.isLinked ? source.person : source.nextPerson
        return .instead(of: Followed(whose: whose ?? .theirs, name: link.name), isAsked: isAsked)
    }
}

/// Where the glucose can come from (`contracts/sources`): the choices of the first start.
nonisolated enum SourceKind: String, Codable, Hashable, CaseIterable, Sendable {
    case sensor, libreLinkUp, dexcomShare, careLink, nightscout, lanJuggluco, sukrara
}

/// `sources`: what was chosen; nil = not answered.
nonisolated struct SourceFacts: Codable, Equatable, Sendable {
    /// How far the pairing of the first sensor is. Once `paired` it stays so: a later scan only answers.
    enum Pairing: String, Codable, Equatable, Sendable {
        case none
        /// The Libre app has the sensor, and its account is still to be given.
        case libreAppHasIt
        /// The account is known; the Libre app has to let go before the next scan.
        case signedIn
        case paired
    }

    var person: Whose?
    var kind: SourceKind?
    var pairing = Pairing.none
    /// Chosen, and not giving glucose yet: `kind` goes on, with its alerts, until it does.
    var next: SourceKind?
    var nextPerson: Whose?
    /// When this source took another's place: each has a log of its own, so what was logged before isn't in this one's. nil = it is the
    /// first one.
    var since: Date?

    /// This phone reads the sensor itself, so it needs Bluetooth and scans.
    var readsSensor: Bool { person == .yours && kind == .sensor }

    /// It should read a sensor, and none is paired: never scanned, or forgotten.
    var lacksSensor: Bool { readsSensor && pairing != .paired }

    /// Nothing wakes this iPhone for it (an account, a site, another Sukrara): it is asked while the app may run, and
    /// *No data* can't ring without it.
    var mustBeAsked: Bool { kind != nil && kind != .sensor }

    /// The glucose comes from another Sukrara: someone else's, or your own other phone.
    var isLinked: Bool { kind == .sukrara }
}

/// How the values are shown: settings this phone keeps.
nonisolated struct LookFacts: Codable, Equatable, Sendable {
    var unit = GlucoseUnit.mgdl
    var config = GraphConfig()
    /// Which sensor (`SensorCatalog`) a person wears whose source doesn't say it, by whose glucose it is
    /// (`GlucoseFacts.history`): another person never has it.
    var wears: [String: String]?
    /// What the Live Activity shows otherwise than the app (Settings › Live Activity), this iPhone's own also while
    /// following; nil = nothing.
    var activity: PlaceOverrides?
    var place: PlaceOverrides {
        get { activity ?? PlaceOverrides() }
        set { activity = newValue == PlaceOverrides() ? nil : newValue }
    }
    /// What Sukrara opens on on the Apple Watch, this iPhone's own also while following; nil = nobody has chosen here yet, so
    /// a watch that knows it from before keeps it.
    var watchOpensOn: WatchOpensOn?

    /// The watch says what it opens on: taken over where nobody has chosen; nil = nothing to change.
    func takingOver(_ theirs: WatchOpensOn) -> LookFacts? {
        guard watchOpensOn == nil else { return nil }
        var new = self
        new.watchOpensOn = theirs
        return new
    }

    /// In `old`'s place. Once the watch was told something it has to hear of the way back too: without a choice it would keep the last.
    func after(_ old: LookFacts) -> LookFacts {
        guard watchOpensOn == nil, old.watchOpensOn != nil else { return self }
        var new = self
        new.watchOpensOn = .overview
        return new
    }
}

/// What iOS lets Sukrara do, and whether the first start is over. The app's own, never the logic's.
nonisolated struct PhoneFacts: Equatable, Sendable {
    enum Permission: Equatable, Sendable { case notAsked, allowed, denied }

    /// iOS has said what follows; until then nothing is claimed of it.
    var isKnown = true
    var notifications = Permission.notAsked
    var alarms = Permission.notAsked
    var bluetooth = Permission.notAsked
    /// The first start was over once: its levels and permissions aren't asked again.
    var setUp = false
    /// Notifications are allowed, but the person turned this off for Sukrara in Settings: their sound, their banners, or
    /// that what rings like an alarm goes through a Focus (*Time Sensitive Notifications*).
    var sounds = true
    var banners = true
    var throughFocus = true
    /// Low Power Mode is on: iOS doesn't open Sukrara by itself to look for readings. A sensor's still come.
    var lowPower = false
    /// *Background App Refresh* is on for Sukrara (and for the iPhone).
    var refreshes = true

    /// Nothing the alerts need was refused.
    func canAlert(readsSensor: Bool) -> Bool {
        notifications != .denied && alarms != .denied && (!readsSensor || bluetooth != .denied)
    }

    /// iOS never asked about something the alerts need, though the first start is over: a new iPhone has the old one's
    /// backup, which holds what was set up here and not what iOS allowed there.
    var isUnasked: Bool { isKnown && setUp && (notifications == .notAsked || alarms == .notAsked) }

    /// Everything the alerts need was allowed.
    func hasEverything(readsSensor: Bool) -> Bool {
        notifications == .allowed && alarms == .allowed && (!readsSensor || bluetooth == .allowed)
    }

    /// What becomes of an alert on this iPhone, in one word for Settings.
    enum Reach: Equatable, Sendable {
        /// iOS hasn't said yet.
        case unknown
        /// It may not sound: something isn't allowed, or sounds or the way through a Focus were turned off.
        case mayNotRing
        /// It sounds, and waits in Notification Center.
        case mayNotShow
        /// All is on, and still an account or another phone brings the glucose only while Sukrara may ask.
        case whileOpen
        case all
    }

    func reach(_ source: SourceFacts) -> Reach {
        guard isKnown else { return .unknown }
        guard hasEverything(readsSensor: source.readsSensor), sounds, throughFocus else { return .mayNotRing }
        guard banners else { return .mayNotShow }
        return source.mustBeAsked ? .whileOpen : .all
    }
}

/// What happened when the phone was held to a sensor.
nonisolated enum ScanOutcome: Equatable, Sendable {
    /// It is Sukrara's now: a new one that warms up, or a running one.
    case paired
    /// The Libre app has it: its account is needed first.
    case libreAppHasIt
    /// Never started, and no account is known: a sensor belongs for its whole life to the account that starts it.
    case newNeedsAccount
}
