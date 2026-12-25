// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// How the upload to LibreView is worded.
extension Words {
    /// "today at 10:05", "yesterday at 10:05", "3 Dec, 10:05": inside a sentence.
    static func dayAndTime(_ at: Date, now: Date, calendar: Calendar = .current) -> String {
        calendar.isDate(at, inSameDayAs: now)
            ? String(localized: "today at \(Clock.time(at))") : moment(at, now: now, calendar: calendar)
    }

    /// How the upload does, in a few words that can follow others; nil = it is off.
    static func upload(_ facts: LibreViewFacts, now: Date, calendar: Calendar = .current) -> String? {
        guard facts.isOn else { return nil }
        guard facts.readsSensor else { return String(localized: "nothing is sent now") }
        switch facts.state {
        case .off, .waiting: return String(localized: "nothing sent yet")
        case .signIn: return String(localized: "needs your LibreView account")
        case .signInAgain: return String(localized: "needs you to sign in again")
        case .otherDevice: return String(localized: "another device uploads to this account")
        case .sent:
            guard let at = facts.at else { return String(localized: "nothing sent yet") }
            return calendar.isDate(at, inSameDayAs: now)
                ? String(localized: "last sent at \(Clock.time(at))")
                : String(localized: "last sent \(moment(at, now: now, calendar: calendar))")
        case .behind:
            guard let at = facts.at else { return String(localized: "the last upload failed") }
            return calendar.isDate(at, inSameDayAs: now)
                ? String(localized: "no glucose sent since \(Clock.time(at)) today")
                : String(localized: "no glucose sent since \(moment(at, now: now, calendar: calendar))")
        case .failing: return String(localized: "the last upload failed")
        }
    }

    /// The same as a line of its own.
    static func uploadLine(_ facts: LibreViewFacts, now: Date, calendar: Calendar = .current) -> String {
        guard let words = upload(facts, now: now, calendar: calendar) else {
            return String(localized: "Off · your glucose, for your clinic")
        }
        return words.prefix(1).localizedUppercase + words.dropFirst()
    }

    /// Under the switch, once it is on. What the person has to do stands above it already.
    static func underSwitch(_ facts: LibreViewFacts, now: Date, calendar: Calendar = .current) -> String {
        facts.need == nil ? uploadLine(facts, now: now, calendar: calendar) : String(localized: "Nothing is sent now")
    }

    /// Under *Share with Apps* in Settings; nil = this version sends nothing.
    static func row(_ facts: LibreViewFacts?, now: Date) -> String {
        guard let facts else { return String(localized: "Apple Health, Nightscout, your clinic") }
        guard let words = upload(facts, now: now) else { return String(localized: "LibreView, for your clinic") }
        return "LibreView · " + words
    }

    /// Under the switch: what it does, why it can't, or what keeps it.
    static func uploadNote(
        _ facts: LibreViewFacts, _ source: SourceFacts, now: Date, calendar: Calendar = .current
    ) -> String? {
        let lock = facts.lock(source).map { String(localized: Self.lock($0)) }
        guard facts.isOn else {
            let what = String(
                localized:
                    "Your clinic sees your glucose there, as the Libre app sends it. It is sent from the moment you turn this on. Insulin, carbs and notes aren't sent yet."
            )
            return [lock, what].compactMap(\.self).joined(separator: "\n\n")
        }
        if let lock { return lock }
        if facts.need != nil { return nil }
        if facts.state == .behind || facts.state == .failing { return keeps(facts.trouble) }
        guard let from = facts.from else { return nil }
        return String(
            localized:
                "Glucose since \(dayAndTime(from, now: now, calendar: calendar)) is sent by itself, with the iPhone locked too."
        )
    }

    /// What keeps it from going up. It is tried again whatever it is.
    private static func keeps(_ trouble: LibreViewFacts.Trouble?) -> String {
        switch trouble {
        case .offline: String(localized: "No internet. Your glucose is sent by itself once there is.")
        case .busy: String(localized: "LibreView takes too long to answer. Sukrara tries again by itself.")
        case .maintenance:
            String(localized: "LibreView is down for maintenance. Your glucose is sent by itself afterwards.")
        case .refused: String(localized: "LibreView refused it. Sukrara tries again by itself.")
        case .password, .noAnswer:
            String(localized: "LibreView didn't answer as expected. Sukrara tries again by itself.")
        case nil: String(localized: "Sukrara tries again by itself.")
        }
    }

    static func lock(_ why: UploadLock) -> LocalizedStringResource {
        switch why {
        case .theirs: "Only your own glucose can be sent"
        case .libreApp: "The Libre app sends it already"
        case .otherSource, .noSensor: "Needs a sensor read by this iPhone"
        }
    }

    static func title(_ need: UploadNeed) -> String {
        switch need {
        case .signIn: String(localized: "Your LibreView account is missing")
        case .signInAgain: String(localized: "LibreView no longer takes the password")
        case .takeOver: String(localized: "Another device uploads to this account")
        }
    }

    static func text(_ need: UploadNeed) -> String {
        switch need {
        case .signIn, .signInAgain: String(localized: "Sign in, and it goes on from where it stopped.")
        case .takeOver: String(localized: "LibreView takes glucose from only one device for each account.")
        }
    }

    /// Before the earlier glucose is sent.
    static func earlier(_ from: Date, now: Date, calendar: Calendar = .current) -> String {
        String(
            localized:
                "Your glucose since \(dayAndTime(from, now: now, calendar: calendar)) is sent too. If another phone or app already sent some of it, LibreView counts that twice."
        )
    }
}
