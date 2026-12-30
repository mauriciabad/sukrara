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
        guard facts.sendsSomething else { return String(localized: "nothing is sent now") }
        switch facts.state {
        case .libreAppUnknown: return String(localized: "nothing is sent now")
        case .libreAppStopped: return String(localized: .sending("the Libre app stopped sending your glucose"))
        case .off, .waiting: return String(localized: "nothing sent yet")
        case .signIn: return String(localized: "needs your LibreView account")
        case .signInAgain: return String(localized: "needs you to sign in again")
        case .otherDevice: return String(localized: "another device uploads to this account")
        case .sent:
            if facts.refusesTreatments && facts.sends.treatments {
                return String(localized: "LibreView refused the latest treatments. Don't log the dose again.")
            }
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
            return String(localized: .sending("Off · for your clinic"))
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
        let lock = facts.lock(source)
        guard facts.isOn else {
            let what: LocalizedStringResource =
                if facts.beside != nil || lock == .libreApp {
                    .sending(
                        "The Libre app sends your glucose. Beside it, Sukrara can send your insulin, carbs and notes from the moment you turn this on."
                    )
                } else {
                    "Choose what to send. Only selected data is sent from the moment you turn this on."
                }
            return [lock.map(Self.lock), what].compactMap { $0.map { String(localized: $0) } }
                .joined(separator: "\n\n")
        }
        if let lock { return String(localized: Self.lock(lock)) }
        if facts.need != nil { return nil }
        if facts.state == .behind || facts.state == .failing { return keeps(facts.trouble) }
        guard facts.readsSensor, facts.sends.glucose, let from = facts.from else { return nil }
        return String(
            localized:
                "Glucose since \(dayAndTime(from, now: now, calendar: calendar)) is sent by itself, with the iPhone locked too."
        )
    }

    /// What keeps it from going up. It is tried again whatever it is.
    private static func keeps(_ trouble: LibreViewFacts.Trouble?) -> String {
        switch trouble {
        case .offline: String(localized: .sending("No internet. What waits is sent by itself once there is."))
        case .busy: String(localized: "LibreView takes too long to answer. Sukrara tries again by itself.")
        case .maintenance:
            String(localized: .sending("LibreView is down for maintenance. What waits is sent by itself afterwards."))
        case .refused: String(localized: "LibreView refused it. Sukrara tries again by itself.")
        case .password, .noAnswer:
            String(localized: "LibreView didn't answer as expected. Sukrara tries again by itself.")
        case nil: String(localized: "Sukrara tries again by itself.")
        }
    }

    static func lock(_ why: UploadLock) -> LocalizedStringResource {
        switch why {
        case .theirs: "Only your own glucose can be sent"
        case .libreApp:
            .sending(
                "LibreLinkUp doesn't say which Libre app you use. Sukrara can send once it does, or once this iPhone reads your sensor."
            )
        case .otherSource, .noSensor: "Needs a sensor read by this iPhone"
        }
    }

    /// `beside`: the device that this iPhone's treatments are sent as, beside the Libre app.
    static func title(_ need: UploadNeed, beside: String? = nil) -> String {
        switch need {
        case .takeOver where beside != nil:
            String(localized: .sending("Another device sends as \(beside ?? "")"))
        case .sendAgain: String(localized: .sending("The Libre app stopped sending your glucose"))
        case .signIn: String(localized: "Your LibreView account is missing")
        case .signInAgain: String(localized: "LibreView no longer takes the password")
        case .takeOver: String(localized: "Another device uploads to this account")
        }
    }

    static func text(_ need: UploadNeed, beside: String? = nil) -> String {
        switch need {
        case .takeOver where beside != nil:
            String(localized: .sending("LibreView takes treatments from only one device for each Libre app."))
        case .sendAgain:
            String(
                localized: .sending(
                    "It stopped right after Sukrara signed in to LibreView, so Sukrara stopped too. In the Libre app, sign out and sign in again with the same account."
                ))
        case .signIn, .signInAgain: String(localized: "Sign in, and it goes on from where it stopped.")
        case .takeOver: String(localized: "LibreView takes glucose from only one device for each account.")
        }
    }

    /// Before the place of another device is taken.
    static func takesOver(beside: String?) -> String {
        beside == nil
            ? String(
                localized:
                    "The device that uploads now, such as the Libre app or another phone, stops uploading to this account."
            )
            : String(
                localized: .sending(
                    "That device, such as another phone or Juggluco, stops sending. The Libre app that sends your glucose goes on."
                ))
    }

    /// Under *Insulin, Carbs and Notes*, while LibreView doesn't take them.
    static func treatmentsLine(_ facts: LibreViewFacts) -> String? {
        guard facts.refusesTreatments, facts.sends.treatments else { return nil }
        return String(
            localized: .sending("LibreView refused the last ones. They are sent again once you add or change one."))
    }

    /// Under the choice of what is sent.
    static func choiceNote(_ facts: LibreViewFacts) -> String {
        guard let device = facts.beside else {
            return String(localized: .sending("What you change or delete here is put right in LibreView too."))
        }
        return String(
            localized: .sending(
                "Your clinic finds your insulin, carbs and notes under the device \(device). Log each of them in one app only: in both it would be there twice."
            ))
    }

    /// Before the earlier glucose is sent.
    static func earlier(_ from: Date, now: Date, calendar: Calendar = .current) -> String {
        String(
            localized:
                "Your glucose since \(dayAndTime(from, now: now, calendar: calendar)) is sent too. If another phone or app already sent some of it, LibreView counts that twice."
        )
    }
}
