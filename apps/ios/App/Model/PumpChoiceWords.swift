// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// A text of `Texts/Pumps.xcstrings`.
nonisolated func pumpText(_ key: String.LocalizationValue) -> String { String(localized: key, table: "Pumps") }

/// The words of the pumps: their names, how they do, whose they are; and what is CareLink's own.
nonisolated extension Words {
    /// The pumps to choose from: makers' and apps' names, not translated.
    static func name(_ pump: PumpSystem) -> String {
        switch pump {
        case .miniMed: "MiniMed 780G"
        case .nightscout: "Loop, Trio"
        case .sukrara: "Sukrara"
        case .omnipod5: "Omnipod 5"
        case .aaps: "AAPS"
        case .medtrum: "Medtrum Nano"
        case .tandem: "Tandem t:slim X2"
        case .tandemMobi: "Tandem Mobi"
        case .other: pumpText("Your pump")
        }
    }

    /// The one in use: its model, when its data says it.
    static func name(_ pump: PumpSystem, model: String?) -> String {
        guard pump == .nightscout || pump == .sukrara, let known = PumpCatalog.of(model) else {
            return pump == .sukrara ? pumpText("Their pump") : name(pump)
        }
        return known.name
    }

    /// "With the glucose · 3m ago", "Not shown", "No data yet".
    static func state(_ use: PumpFacts, now: Date) -> String {
        guard let pump = use.pump else { return pumpText("You use pens, or no insulin") }
        if use.held != nil { return pumpText("Not shown") }
        if pump.unread { return pumpText("Only its infusion set's days") }
        guard let at = use.at else { return pumpText("No data yet") }
        let minutes = max(0, Int(now.timeIntervalSince(at)) / 60)
        let age = minutes < 1 ? pumpText("just now") : pumpText("\(Durations.compact(minutes, .current)) ago")
        return use.isWithGlucose ? pumpText("With the glucose · \(age)") : pumpText("Last data \(age)")
    }

    /// Why it doesn't show, whole.
    static func why(_ use: PumpFacts) -> String? {
        guard let held = use.held, let pump = use.pump else { return nil }
        return switch held {
        case .notSaid where use.easyView == nil:
            pumpText("Sign in to its EasyView account: Sukrara reads the pump there.")
        case .notSaid where use.account == nil: pumpText("Choose whose pump it is on its page.")
        case .notSaid:
            pumpText(
                "An EasyView account follows someone. Until you say if that's the person whose glucose you see, this pump doesn't show: another person's active insulin would be dangerous."
            )
        case .someoneElses:
            pumpText(
                "You said it's someone else's: another person's active insulin beside this glucose would be dangerous.")
        case .cantTell:
            pumpText("There is no glucose here yet. Once there is, Sukrara asks if this is the same person's pump.")
        case .ownGlucose:
            pumpText(
                "\(name(pump)) brings its own glucose, and yours comes from elsewhere. Sukrara reads both or none.")
        }
    }

    /// *Is this Ana's pump?*, by whose glucose shows.
    struct PumpQuestion: Equatable {
        let title: String, text: String, same: String, other: String

        init(_ pump: AccountPump, _ person: Whose?) {
            let follows =
                pump.follows.map { pumpText("This EasyView account follows \($0).") }
                ?? pumpText("This EasyView account follows someone.")
            let rule: String
            switch (person, pump.shownName) {
            case (.yours, _), (nil, _):
                title = pumpText("Is this your pump?")
                rule = pumpText(
                    "It shows beside your glucose only if it's yours: another person's active insulin would be dangerous."
                )
                same = pumpText("It's Mine")
            case (.theirs, let name?):
                title = pumpText("Is this \(name)'s pump?")
                rule = pumpText(
                    "It shows beside \(name)'s glucose only if it's the same person's: another person's active insulin would be dangerous."
                )
                same = pumpText("It's \(name)'s")
            case (.theirs, nil):
                title = pumpText("Is this their pump?")
                rule = pumpText(
                    "It shows beside their glucose only if it's the same person's: another person's active insulin would be dangerous."
                )
                same = pumpText("Same Person")
            }
            other = pumpText("Someone Else's")
            text = follows + " " + rule
        }
    }

    /// "Yours", "Ana's", "Someone else's".
    static func whose(_ pump: AccountPump, _ person: Whose?) -> String {
        switch pump.said {
        case true:
            person != .theirs
                ? pumpText("Yours") : pump.shownName.map { pumpText("\($0)'s") } ?? pumpText("The same person's")
        case false: pumpText("Someone else's")
        default: pumpText("Not said yet")
        }
    }

    // MARK: EasyView

    static func server(_ server: String) -> String {
        server == "fr" ? pumpText("France") : pumpText("Europe and Others")
    }

    /// How the account does. `isUsed`: the pump is asked for.
    static func state(_ easy: EasyViewFacts, now: Date) -> String {
        switch easy.health {
        case .off: pumpText("Signed in")
        case .connecting: pumpText("Connecting…")
        case .live:
            easy.newest.map {
                let minutes = max(0, Int(now.timeIntervalSince($0)) / 60)
                return minutes < 1
                    ? pumpText("Last data just now")
                    : pumpText("Last data \(Durations.compact(minutes, .current)) ago")
            } ?? pumpText("Works")
        case .offline: pumpText("No internet")
        case .unreachable: pumpText("No answer from EasyView")
        case .signedOut: pumpText("Sign in again")
        case .rateLimited: pumpText("EasyView asks to wait")
        case .notShared: pumpText("Nobody with a pump shares with it")
        case .choose: pumpText("Several people share with it")
        case .noPump: pumpText("No pump data in their account")
        }
    }

    /// What it means and what helps; nil = nothing to do.
    static func line(_ easy: EasyViewFacts) -> String? {
        switch easy.health {
        case .off, .connecting, .live: nil
        case .offline, .unreachable, .rateLimited: pumpText("Sukrara tries again by itself.")
        case .signedOut: pumpText("EasyView doesn't take the saved password any more.")
        case .notShared:
            pumpText("They share their pump with this account's email in their Medtrum app. Then try again.")
        case .choose: pumpText("Choose whose pump Sukrara reads.")
        case .noPump: pumpText("It comes once their Medtrum app uploads it.")
        }
    }

    /// Why a sign-in to EasyView didn't work; nil = it did.
    static func text(_ answer: EasyViewConnectResult) -> String? {
        switch answer {
        case .connected: nil
        case .badCredentials: pumpText("The email, the password or the server isn't right.")
        case .rateLimited: pumpText("EasyView asks to wait after too many tries. Try again in a few minutes.")
        case .unreachable: pumpText("No answer from EasyView. Try again in a moment.")
        case .offline: pumpText("No internet. Connect and try again.")
        }
    }

    // MARK: CareLink

    /// What an account's trouble means for CareLink, where it isn't what it means for every account; nil = it is.
    static func careLinkLine(_ trouble: AccountTrouble) -> String? {
        switch trouble {
        case .silent(never: true): pumpText("MiniMed Mobile sends it once the pump's sensor runs.")
        case .silent:
            pumpText("MiniMed Mobile hasn't uploaded. It catches up once that phone is online and near the pump.")
        case .signedOut:
            pumpText("CareLink keeps one sign-in per login: another device or app may have signed in with it since.")
        case .notShared:
            pumpText(
                "In their MiniMed Mobile app: Sync to CareLink › Manage Care Partners, add this account. Then accept it within 24 hours."
            )
        default: nil
        }
    }

    static func careLinkText(_ trouble: SignInTrouble) -> String? {
        switch trouble {
        case .refused: pumpText("CareLink didn't accept the sign-in. Try again.")
        case .otherRegion: pumpText("CareLink isn't in this country. Choose the one your account was made in.")
        default: nil
        }
    }

    /// Said where CareLink is chosen and where it is read.
    static var careLinkNote: String {
        pumpText(
            "CareLink is Medtronic's and isn't made for Sukrara: it may change or stop any day. Sukrara tells you when it does."
        )
    }
}
