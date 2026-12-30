// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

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
        case .other: String(localized: .careLink("Your pump"))
        }
    }

    /// The one in use: its model, when its data says it.
    static func name(_ pump: PumpSystem, model: String?) -> String {
        guard pump == .nightscout || pump == .sukrara, let known = PumpCatalog.of(model) else {
            return pump == .sukrara ? String(localized: .careLink("Their pump")) : name(pump)
        }
        return known.name
    }

    /// "With the glucose · 3m ago", "Not shown", "No data yet".
    static func state(_ use: PumpFacts, now: Date) -> String {
        guard let pump = use.pump else { return String(localized: .careLink("You use pens, or no insulin")) }
        if use.held != nil { return String(localized: .careLink("Not shown")) }
        if pump.unread { return String(localized: .careLink("Only its infusion set's days")) }
        guard let at = use.at else { return String(localized: .careLink("No data yet")) }
        let minutes = max(0, Int(now.timeIntervalSince(at)) / 60)
        let age =
            minutes < 1
            ? String(localized: .careLink("just now"))
            : String(localized: .careLink("\(Durations.compact(minutes, .current)) ago"))
        return use.isWithGlucose
            ? String(localized: .careLink("With the glucose · \(age)"))
            : String(localized: .careLink("Last data \(age)"))
    }

    /// Why it doesn't show, whole.
    static func why(_ use: PumpFacts) -> String? {
        guard let held = use.held, let pump = use.pump else { return nil }
        return switch held {
        case .notSaid where use.easyView == nil:
            String(localized: .careLink("Sign in to its EasyView account: Sukrara reads the pump there."))
        case .notSaid where use.account == nil: String(localized: .careLink("Choose whose pump it is on its page."))
        case .notSaid:
            String(
                localized: .careLink(
                    "An EasyView account follows someone. Until you say if that's the person whose glucose you see, this pump doesn't show: another person's active insulin would be dangerous."
                ))
        case .someoneElses:
            String(
                localized: .careLink(
                    "You said it's someone else's: another person's active insulin beside this glucose would be dangerous."
                ))
        case .cantTell:
            String(
                localized: .careLink(
                    "There is no glucose here yet. Once there is, Sukrara asks if this is the same person's pump."))
        case .ownGlucose:
            String(
                localized: .careLink(
                    "\(name(pump)) brings its own glucose, and yours comes from elsewhere. Sukrara reads both or none.")
            )
        }
    }

    /// *Is this Ana's pump?*, by whose glucose shows.
    struct PumpQuestion: Equatable {
        let title: String, text: String, same: String, other: String

        init(_ pump: AccountPump, _ person: Whose?) {
            let follows =
                pump.follows.map { String(localized: .careLink("This EasyView account follows \($0).")) }
                ?? String(localized: .careLink("This EasyView account follows someone."))
            let rule: String
            switch (person, pump.shownName) {
            case (.yours, _), (nil, _):
                title = String(localized: .careLink("Is this your pump?"))
                rule = String(
                    localized: .careLink(
                        "It shows beside your glucose only if it's yours: another person's active insulin would be dangerous."
                    ))
                same = String(localized: .careLink("It's Mine"))
            case (.theirs, let name?):
                title = String(localized: .careLink("Is this \(name)'s pump?"))
                rule = String(
                    localized: .careLink(
                        "It shows beside \(name)'s glucose only if it's the same person's: another person's active insulin would be dangerous."
                    ))
                same = String(localized: .careLink("It's \(name)'s"))
            case (.theirs, nil):
                title = String(localized: .careLink("Is this their pump?"))
                rule = String(
                    localized: .careLink(
                        "It shows beside their glucose only if it's the same person's: another person's active insulin would be dangerous."
                    ))
                same = String(localized: .careLink("Same Person"))
            }
            other = String(localized: .careLink("Someone Else's"))
            text = follows + " " + rule
        }
    }

    /// "Yours", "Ana's", "Someone else's".
    static func whose(_ pump: AccountPump, _ person: Whose?) -> String {
        switch pump.said {
        case true:
            person != .theirs
                ? String(localized: .careLink("Yours"))
                : pump.shownName.map { String(localized: .careLink("\($0)'s")) }
                    ?? String(localized: .careLink("The same person's"))
        case false: String(localized: .careLink("Someone else's"))
        default: String(localized: .careLink("Not said yet"))
        }
    }

    // MARK: EasyView

    static func server(_ server: String) -> String {
        server == "fr" ? String(localized: .careLink("France")) : String(localized: .careLink("Europe and Others"))
    }

    /// How the account does. `isUsed`: the pump is asked for.
    static func state(_ easy: EasyViewFacts, now: Date) -> String {
        switch easy.health {
        case .off: String(localized: .careLink("Signed in"))
        case .connecting: String(localized: .careLink("Connecting…"))
        case .live:
            easy.newest.map {
                let minutes = max(0, Int(now.timeIntervalSince($0)) / 60)
                return minutes < 1
                    ? String(localized: .careLink("Last data just now"))
                    : String(localized: .careLink("Last data \(Durations.compact(minutes, .current)) ago"))
            } ?? String(localized: .careLink("Works"))
        case .offline: String(localized: .careLink("No internet"))
        case .unreachable: String(localized: .careLink("No answer from EasyView"))
        case .signedOut: String(localized: .careLink("Sign in again"))
        case .rateLimited: String(localized: .careLink("EasyView asks to wait"))
        case .notShared: String(localized: .careLink("Nobody with a pump shares with it"))
        case .choose: String(localized: .careLink("Several people share with it"))
        case .noPump: String(localized: .careLink("No pump data in their account"))
        }
    }

    /// What it means and what helps; nil = nothing to do.
    static func line(_ easy: EasyViewFacts) -> String? {
        switch easy.health {
        case .off, .connecting, .live: nil
        case .offline, .unreachable, .rateLimited: String(localized: .careLink("Sukrara tries again by itself."))
        case .signedOut: String(localized: .careLink("EasyView doesn't take the saved password any more."))
        case .notShared:
            String(
                localized: .careLink(
                    "They share their pump with this account's email in their Medtrum app. Then try again."))
        case .choose: String(localized: .careLink("Choose whose pump Sukrara reads."))
        case .noPump: String(localized: .careLink("It comes once their Medtrum app uploads it."))
        }
    }

    /// Why a sign-in to EasyView didn't work; nil = it did.
    static func text(_ answer: EasyViewConnectResult) -> String? {
        switch answer {
        case .connected: nil
        case .badCredentials: String(localized: .careLink("The email, the password or the server isn't right."))
        case .rateLimited:
            String(localized: .careLink("EasyView asks to wait after too many tries. Try again in a few minutes."))
        case .unreachable: String(localized: .careLink("No answer from EasyView. Try again in a moment."))
        case .offline: String(localized: .careLink("No internet. Connect and try again."))
        }
    }

    // MARK: CareLink

    /// What an account's trouble means for CareLink, where it isn't what it means for every account; nil = it is.
    static func careLinkLine(_ trouble: AccountTrouble) -> String? {
        switch trouble {
        case .silent(never: true): String(localized: .careLink("MiniMed Mobile sends it once the pump's sensor runs."))
        case .silent:
            String(
                localized: .careLink(
                    "MiniMed Mobile hasn't uploaded. It catches up once that phone is online and near the pump."))
        case .signedOut:
            String(
                localized: .careLink(
                    "CareLink keeps one sign-in per login: another device or app may have signed in with it since."))
        case .notShared:
            String(
                localized: .careLink(
                    "In their MiniMed Mobile app: Sync to CareLink › Manage Care Partners, add this account. Then accept it within 24 hours."
                ))
        default: nil
        }
    }

    static func careLinkText(_ trouble: SignInTrouble) -> String? {
        switch trouble {
        case .refused: String(localized: .careLink("CareLink didn't accept the sign-in. Try again."))
        case .otherRegion:
            String(localized: .careLink("CareLink isn't in this country. Choose the one your account was made in."))
        default: nil
        }
    }

    /// Said where CareLink is chosen and where it is read.
    static var careLinkNote: String {
        String(
            localized: .careLink(
                "CareLink is Medtronic's and isn't made for Sukrara: it may change or stop any day. Sukrara tells you when it does."
            ))
    }
}
