// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// Juggluco on the network this iPhone is on: an app on an Android phone, whose web server Sukrara reads over Wi-Fi. What the
// other sources don't have is here; the rest is theirs (`Account`, `SignInTrouble`).

/// `Account.juggluco`: what its page shows beside an account's state.
nonisolated struct JugglucoFacts: Equatable, Sendable {
    /// Where it answers now; nil = nowhere (yet).
    var host: String?
    /// The sensor whose readings these are and the other one, while Juggluco reads two.
    var counts: String?
    var other: String?
}

/// Why Juggluco gives nothing.
nonisolated enum JugglucoTrouble: Hashable, Sendable {
    /// None answers on this network, or this iPhone isn't on Wi-Fi: away from home that is always so.
    case notHere
    /// It wants its API secret, or another one than Sukrara has.
    case secret
    /// iOS doesn't let Sukrara use the network it is on (Settings › Privacy & Security › Local Network).
    case networkRefused
    /// What was typed isn't an address of a home network.
    case notHomeAddress
    /// The one at this address has none of the sensors this iPhone has read: nothing of it is read until the person says whose it is.
    case another(String)

    /// Only the person can end it.
    var needsPerson: Bool { self != .notHere }
}

/// What a person says or asks on its page.
nonisolated enum JugglucoAsk: Equatable, Sendable {
    enum Whose: Equatable, Sendable { case samePerson, someoneElse, notNow }

    /// *Is it the same person?* about the one at `host`.
    case answer(Whose, host: String)
    /// This sensor's readings count from now on.
    case use(String)
}

/// Juggluco's words, in a table of their own (`Texts/Running.xcstrings`).
nonisolated extension Words {
    /// Why no glucose comes, as a title.
    static func title(_ trouble: JugglucoTrouble) -> String {
        switch trouble {
        case .notHere: String(localized: "Juggluco isn't on this network", table: "Running")
        case .secret: String(localized: "Juggluco refuses the API secret", table: "Running")
        case .networkRefused: String(localized: "Sukrara may not use the local network", table: "Running")
        case .notHomeAddress: String(localized: "Not an address on your network", table: "Running")
        case .another: String(localized: "Another Juggluco answers on this network", table: "Running")
        }
    }

    /// What it means and what helps.
    static func line(_ trouble: JugglucoTrouble) -> String {
        switch trouble {
        case .notHere:
            String(
                localized:
                    "Sukrara reads it only on the same Wi-Fi as its phone. There, check that Juggluco's web server is on and that its Local only is off.",
                table: "Running")
        case .secret: String(localized: "Type the one set in Juggluco › Settings › Web server.", table: "Running")
        case .networkRefused:
            String(localized: "In Settings, turn on Local Network for Sukrara.", table: "Running")
        case .notHomeAddress: String(localized: "It looks like 192.168.1.23.", table: "Running")
        case .another:
            String(
                localized: "Nothing of it is read until you say in Settings › Source whether it is the same person's.",
                table: "Running")
        }
    }
}
