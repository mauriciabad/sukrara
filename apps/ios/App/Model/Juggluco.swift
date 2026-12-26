// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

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

/// The one that answered when a person looked for it: on a network with two they see whose it is before it is read.
nonisolated struct FoundJuggluco: Equatable, Sendable {
    var host: String
    /// The sensor whose readings these are; nil = it hasn't said yet.
    var sensor: String?
    var newest: Reading?
    /// It has a sensor of the one that is read already.
    var isRead = false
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
        case .notHere: String(localized: .running("Juggluco isn't on this network"))
        case .secret: String(localized: .running("Juggluco refuses the API secret"))
        case .networkRefused: String(localized: .running("Sukrara may not use the local network"))
        case .notHomeAddress: String(localized: .running("Not an address on your network"))
        case .another: String(localized: .running("Another Juggluco answers on this network"))
        }
    }

    /// Where the one is that was found and what it reads: enough to see whose it is.
    static func found(_ one: FoundJuggluco, _ unit: GlucoseUnit, now: Date) -> String {
        let at = String(localized: .running("It answers at \(one.host)."))
        let sensor = one.sensor.map { String(localized: .running("Its sensor is \($0).")) }
        let newest = one.newest.map {
            let number = Freshness.valueText($0.mgdl, unit: unit)  // card-ok: with its time, in a question
            let value = "\(number) \(unit.symbol)"
            let when = spokenTimeAndAge(Int64($0.t.timeIntervalSince1970), now: now)
            return String(localized: .running("Its last reading: \(value), \(when)."))
        }
        let not = String(localized: .running("If it isn't the right one, type the address of the phone you want."))
        return [at, sensor, newest, not].compactMap(\.self).joined(separator: " ")
    }

    /// What it means and what helps.
    static func line(_ trouble: JugglucoTrouble) -> String {
        switch trouble {
        case .notHere:
            String(
                localized: .running(
                    "Sukrara reads it only on the same Wi-Fi as its phone. There, check that Juggluco's web server is on and that its Local only is off."
                ))
        case .secret: String(localized: .running("Type the one set in Juggluco › Settings › Web server."))
        case .networkRefused:
            String(localized: .running("In Settings, turn on Local Network for Sukrara."))
        case .notHomeAddress: String(localized: .running("It looks like 192.168.1.23."))
        case .another:
            String(
                localized: .running(
                    "Nothing of it is read until you say in Settings › Source whether it is the same person's."))
        }
    }
}
