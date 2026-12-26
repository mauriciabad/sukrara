// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The words of the sources: their names, how they do, why they don't and why a sign-in failed.
nonisolated extension Words {
    static func name(_ kind: SourceKind?) -> String {
        switch kind {
        case .sensor: String(localized: "Your Sensor")
        case .libreLinkUp: "LibreLinkUp"
        case .dexcomShare: "Dexcom Share"
        case .careLink: "MiniMed CareLink"
        case .nightscout: "Nightscout"
        case .lanJuggluco: "Juggluco"
        case .sukrara, nil: "Sukrara"
        }
    }

    /// "Works · last reading 2m ago", or what is wrong, in one line.
    static func state(_ account: Account, _ kind: SourceKind, now: Date) -> String {
        let last = account.newest.map { lastReading($0, now: now) }
        return switch account.state {
        case nil: String(localized: "Not used now")
        case .connecting: String(localized: "Connecting…")
        case .works: [String(localized: "Works"), last].compactMap(\.self).joined(separator: " · ")
        case .late: [String(localized: "Late"), last].compactMap(\.self).joined(separator: " · ")
        case .trouble(let trouble): title(trouble, kind)
        case .offline: String(localized: "No internet")
        case .warmUp(let until):
            until.map { String(localized: "The sensor warms up until \(Clock.time($0))") }
                ?? String(localized: "The sensor warms up")
        case .maintenance(let until):
            until.map { String(localized: "LibreView maintenance until \(Clock.time($0))") }
                ?? String(localized: "LibreView maintenance")
        }
    }

    /// "last reading 2m ago".
    static func lastReading(_ at: Date, now: Date) -> String {
        let minutes = Int(now.timeIntervalSince(at)) / 60
        return minutes < 1
            ? String(localized: "last reading just now")
            : String(localized: "last reading \(Durations.compact(minutes, .current)) ago")
    }

    /// Why no glucose comes, as a title.
    static func title(_ trouble: AccountTrouble, _ kind: SourceKind?) -> String {
        let name = name(kind)
        return switch trouble {
        case .silent(never: true): String(localized: "\(name) has no glucose yet")
        case .silent(never: false): String(localized: "Nothing new from \(name)")
        case .unreachable: String(localized: "No answer from \(name)")
        case .signedOut: String(localized: "Sign in to \(name) again")
        case .busy: String(localized: "\(name) asks to wait")
        case .terms: String(localized: "LibreLinkUp has new terms")
        case .notShared: String(localized: "Nobody shares with this account")
        case .personGone: String(localized: "They stopped sharing with this account")
        case .stopped: String(localized: "\(name) no longer answers Sukrara")
        case .locked: String(localized: "This iPhone can't read the account now")
        case .clockBehind: String(localized: "This iPhone's clock is behind")
        case .juggluco(let trouble): title(trouble)
        }
    }

    /// What it means and what helps.
    static func line(_ trouble: AccountTrouble, _ kind: SourceKind?) -> String {
        if kind == .careLink, let line = careLinkLine(trouble) { return line }
        return switch (trouble, kind) {
        case (.silent(never: true), .libreLinkUp): String(localized: "The Libre app sends it once its sensor runs.")
        case (.silent(never: true), .dexcomShare):
            String(localized: "In the Dexcom app, check that Share is on and has a follower.")
        case (.silent, .libreLinkUp): String(localized: "Open the Libre app: it may have stopped uploading.")
        case (.silent, .lanJuggluco): String(localized: .running("Check Juggluco and its sensor."))
        case (.silent, .dexcomShare):
            String(localized: "Open the Dexcom app: its phone may be off, offline or away from the sensor.")
        case (.silent, _): String(localized: "Check the app that uploads to it.")
        case (.unreachable, _), (.busy, _): String(localized: "Sukrara tries again by itself.")
        case (.signedOut, .nightscout): String(localized: "Nightscout doesn't take the saved token any more.")
        case (.signedOut, _): String(localized: "It doesn't take the saved password any more.")
        case (.terms, _):
            String(localized: "Open the LibreLinkUp app, sign in and accept them. Sukrara never does it for you.")
        case (.notShared, _):
            String(
                localized: "In the Libre app: Menu › Connected apps › LibreLinkUp, invite the email of this account.")
        case (.personGone, _): String(localized: "Choose whose glucose to read now.")
        case (.stopped, _): String(localized: "They changed it. An update of Sukrara may bring it back.")
        case (.locked, _): String(localized: "Sukrara tries again by itself once the iPhone is unlocked.")
        case (.clockBehind(let minutes), _):
            String(
                localized:
                    "It is \(Durations.text(minutes)) behind the readings. Sukrara goes by their time, so the glucose and the alerts are right. In Settings › General › Date & Time, turn on Set Automatically."
            )
        case (.juggluco(let trouble), _): line(trouble)
        }
    }

    /// Why a sign-in didn't work, as an alert.
    static func title(_ trouble: SignInTrouble) -> String {
        switch trouble {
        case .notAnAddress, .notNightscout: String(localized: "No Nightscout Found")
        case .notSecure: String(localized: "The Address Isn't Secure")
        case .nobodyShares: String(localized: "Nobody Shares With It Yet")
        case .terms: String(localized: "LibreLinkUp Has New Terms")
        case .juggluco(let trouble): title(trouble)
        default: String(localized: "Not Signed In")
        }
    }

    static func text(_ trouble: SignInTrouble, _ kind: SourceKind, now: Date) -> String {
        let name = name(kind)
        if kind == .careLink, let text = careLinkText(trouble) { return text }
        switch trouble {
        case .refused(let again):
            switch kind {
            case .dexcomShare:
                let what = String(
                    localized:
                        "Dexcom doesn't say what is wrong: check the country, the username and the password. Some accounts only take the username, not the email."
                )
                return again
                    ? what + " "
                        + String(localized: "More wrong tries lock the account for a while, in the Dexcom app too.")
                    : what
            case .nightscout: return String(localized: "Nightscout doesn't take this token or API secret.")
            default: return String(localized: "The email or the password isn't right.")
            }
        case .terms: return line(.terms, kind)
        case .busy: return String(localized: "\(name) asks to wait after too many tries. Try again in a few minutes.")
        case .locked(let until):
            return String(
                localized:
                    "Dexcom locked the account after too many wrong tries, in the Dexcom app too. Try again after \(Clock.time(until))."
            ).oneStop
        case .nobodyShares: return line(.notShared, kind)
        case .unreachable: return String(localized: "No answer from \(name). Try again in a moment.")
        case .offline: return String(localized: "No internet. Connect and try again.")
        case .stopped: return title(.stopped, kind) + ". " + line(.stopped, kind)
        case .maintenance: return String(localized: "LibreView is down for maintenance. Try again later.")
        case .notAnAddress: return String(localized: "This isn't a web address.")
        case .notSecure:
            return String(localized: "Only addresses with https:// work: the token would travel unprotected.")
        case .notNightscout: return String(localized: "There is no Nightscout at this address.")
        case .juggluco(let trouble): return line(trouble)
        case .notStored: return String(localized: "This iPhone couldn't keep it. Try again.")
        case .otherRegion, .cancelled, .noLogic: return String(localized: "Something went wrong. Try again.")
        }
    }

    static func country(_ region: DexcomShare.Region) -> String {
        switch region {
        case .us: String(localized: "United States")
        case .jp: String(localized: "Japan")
        case .ous: String(localized: "Another Country")
        }
    }

    static func person(_ person: Account.Person) -> String {
        person.name ?? String(localized: "Someone without a name")
    }
}
