// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// How home and the pages of the uploads word them (App/Texts/Sending.xcstrings).
extension Words {
    static func title(_ note: UploadNote) -> String {
        switch note.what {
        case .behind: String(localized: .sending("\(note.place.name) isn't getting your glucose"))
        case .waits: String(localized: .sending("Earlier glucose not sent to \(note.place.name)"))
        case .stopped: String(localized: .sending("The Libre app stopped sending your glucose"))
        }
    }

    static func line(_ note: UploadNote, now: Date, calendar: Calendar = .current) -> String {
        switch note.what {
        case .behind(let since):
            String(localized: .sending("Nothing since \(dayAndTime(since, now: now, calendar: calendar)).")).oneStop
        case .waits:
            String(localized: .sending("Another app or phone may have sent it already. You decide."))
        case .stopped(let since):
            String(
                localized: .sending("Since \(dayAndTime(since, now: now, calendar: calendar)). Sign in to it again.")
            ).oneStop
        }
    }

    // MARK: Nightscout and Tidepool

    /// How a place does, in a few words that can follow others; nil = it is off.
    static func sending(_ facts: PlaceFacts, now: Date, calendar: Calendar = .current) -> String? {
        guard facts.isOn else { return nil }
        if facts.waitsForChoice { return String(localized: .sending("waits for your choice")) }
        if facts.isLocked { return String(localized: "nothing is sent now") }
        switch facts.state {
        case .off: return String(localized: "nothing is sent now")
        case .signIn:
            return facts.place == .nightscout
                ? String(localized: .sending("needs your Nightscout site"))
                : String(localized: .sending("needs your Tidepool account"))
        case .signInAgain:
            return facts.place == .nightscout
                ? String(localized: .sending("needs a new token")) : String(localized: "needs you to sign in again")
        case .beside: return String(localized: .sending("another app uploads there too"))
        case .sameAsSource: return String(localized: .sending("your glucose comes from there"))
        case .waiting: return String(localized: "nothing sent yet")
        case .sent:
            guard let at = facts.at else { return String(localized: "nothing sent yet") }
            return calendar.isDate(at, inSameDayAs: now)
                ? String(localized: "last sent at \(Clock.time(at))")
                : String(localized: "last sent \(moment(at, now: now, calendar: calendar))")
        case .failing: return String(localized: "the last upload failed")
        }
    }

    /// The same as a line of its own, in the list of the places.
    static func sendingLine(_ facts: PlaceFacts, now: Date, calendar: Calendar = .current) -> String {
        guard let words = sending(facts, now: now, calendar: calendar) else {
            return facts.place == .nightscout
                ? String(localized: .sending("Off · for your own Nightscout site"))
                : String(localized: .sending("Off · for you and your clinic"))
        }
        return words.prefix(1).localizedUppercase + words.dropFirst()
    }

    /// Under the switch, once it is on. What the person has to do stands above it already.
    static func underSwitch(_ facts: PlaceFacts, now: Date, calendar: Calendar = .current) -> String {
        facts.need == nil
            ? sendingLine(facts, now: now, calendar: calendar) : String(localized: "Nothing is sent now")
    }

    static func lock(_ why: SendLock) -> LocalizedStringResource {
        switch why {
        case .theirs: "Only your own glucose can be sent"
        case .otherPhone: .sending("Your other phone can send it")
        case .noSource: .sending("Needs a glucose source")
        }
    }

    static func title(_ need: SendNeed, _ place: UploadPlace) -> String {
        switch (need, place) {
        case (.connect, .nightscout): String(localized: .sending("Your Nightscout site is missing"))
        case (.connect, _): String(localized: .sending("Your Tidepool account is missing"))
        case (.connectAgain, .nightscout):
            String(localized: .sending("Nightscout refuses the saved token or API secret"))
        case (.connectAgain, _): String(localized: .sending("Tidepool signed you out"))
        case (.beside, _): String(localized: .sending("Another app uploads to this Nightscout site"))
        }
    }

    static func text(_ need: SendNeed, _ place: UploadPlace) -> String {
        switch (need, place) {
        case (.connect, .nightscout):
            return String(localized: .sending("Connect it, and it goes on from where it stopped."))
        case (.connectAgain, .nightscout):
            return String(
                localized: .sending(
                    "Connect again with one that may write to the site, and it goes on from where it stopped."))
        case (.connect, _), (.connectAgain, _):
            return String(localized: "Sign in, and it goes on from where it stopped.")
        case (.beside(let other), _):
            let who = other ?? String(localized: .sending("Another app"))
            return String(
                localized: .sending(
                    "\(who) sends glucose there, so Sukrara waits: with both, each reading would show twice. Turn off the upload in the other app, or upload anyway."
                ))
        }
    }

    /// Under the switch: what it does, or what keeps it. What is said above it already isn't said again.
    static func note(_ facts: PlaceFacts, _ source: SourceFacts) -> String? {
        guard facts.isOn else { return what(facts.place, source) }
        if facts.waitsForChoice || facts.need != nil { return nil }
        if facts.isLocked { return source.sendLock.map { String(localized: lock($0)) } }
        return switch facts.state {
        case .sameAsSource:
            String(localized: .sending("Your glucose comes from this Nightscout site, so nothing is sent back to it."))
        case .failing: keeps(facts.trouble, facts.place)
        case .waiting, .sent:
            String(localized: .sending("The last 30 days are sent first, then all that is new by itself."))
        case .off, .signIn, .signInAgain, .beside: nil
        }
    }

    private static func what(_ place: UploadPlace, _ source: SourceFacts) -> String {
        if place == .nightscout {
            return String(
                localized: .sending(
                    "Your glucose, treatments and sensor changes go to your own Nightscout site, where LoopFollow, Nightguard and its reports see them from anywhere. The last 30 days are sent first."
                ))
        }
        return TidepoolFacts.isFollowed(source)
            ? String(
                localized: .sending(
                    "Tidepool keeps diabetes data in one place. If you choose to, the glucose and treatments of the person you follow go to a Tidepool account."
                ))
            : String(
                localized: .sending(
                    "Tidepool keeps your diabetes data in one place, for you and your clinic. The last 30 days are sent first."
                ))
    }

    /// What keeps it from going up. It is tried again whatever it is.
    private static func keeps(_ trouble: LibreViewFacts.Trouble?, _ place: UploadPlace) -> String {
        switch trouble {
        case .offline:
            String(localized: .sending("No connection to \(place.name). What waits is sent by itself later."))
        case .busy:
            String(localized: .sending("\(place.name) takes too long to answer. Sukrara tries again by itself."))
        case .maintenance:
            String(localized: .sending("\(place.name) is down for maintenance. What waits is sent by itself later."))
        case .refused: String(localized: .sending("\(place.name) refused it. Sukrara tries again by itself."))
        case .password, .noAnswer:
            String(localized: .sending("\(place.name) didn't answer as expected. Sukrara tries again by itself."))
        case nil: String(localized: "Sukrara tries again by itself.")
        }
    }

    // MARK: Connecting

    static func title(_ trouble: SiteTrouble) -> String {
        switch trouble {
        case .notAnAddress, .notNightscout: String(localized: "No Nightscout Found")
        case .notSecure: String(localized: "The Address Isn't Secure")
        case .refused, .offline, .noAnswer, .notStored: String(localized: .sending("Not Connected"))
        }
    }

    static func text(_ trouble: SiteTrouble) -> String {
        switch trouble {
        case .notAnAddress: String(localized: "This isn't a web address.")
        case .notSecure:
            String(
                localized: .sending(
                    "Sukrara sends your data only encrypted, to an address with https://. A Nightscout site at home needs a certificate: Let's Encrypt and Tailscale give one for free."
                ))
        case .notNightscout: String(localized: "There is no Nightscout at this address.")
        case .refused: String(localized: "Nightscout doesn't take this token or API secret.")
        case .offline: String(localized: "No internet. Connect and try again.")
        case .noAnswer:
            String(
                localized: .sending(
                    "The Nightscout site didn't answer as expected. Check the address, or try again later."))
        case .notStored: String(localized: "This iPhone couldn't keep it. Try again.")
        }
    }

    /// Why Tidepool didn't sign in.
    static func tidepoolText(_ why: Refusal) -> String {
        switch why {
        case .refused: String(localized: "The email or the password isn't right.")
        case .offline: String(localized: "No internet. Connect and try again.")
        default: String(localized: .sending("Tidepool didn't answer as expected. Try again later."))
        }
    }

    // MARK: What a service may send to Tidepool itself

    static func title(_ service: TidepoolFacts.Service) -> LocalizedStringResource {
        switch service {
        case .libreLinkUp: .sending("Glucose from LibreLinkUp")
        case .dexcom: .sending("Glucose from Dexcom")
        case .nightscout: .sending("Glucose and Treatments from Nightscout")
        case .careLink: .sending("Glucose from CareLink")
        }
    }

    static func line(_ service: TidepoolFacts.Service, isOn: Bool) -> LocalizedStringResource {
        switch (service, isOn) {
        case (.libreLinkUp, true):
            .sending("Turn it off if your Tidepool account gets it from LibreView (US): it would count twice")
        case (.libreLinkUp, false): .sending("Off: Tidepool gets it from LibreView itself")
        case (.dexcom, true):
            .sending("Turn it off if your Tidepool account gets it from Dexcom (US): it would count twice")
        case (.dexcom, false): .sending("Off: Tidepool gets it from Dexcom itself")
        case (.nightscout, true): .sending("If your Nightscout site sends them too, they count twice there")
        case (.nightscout, false):
            .sending("Off: your Nightscout site may send them itself, and twice would count double")
        case (.careLink, true): .sending("If CareLink sends it too, it counts twice there")
        case (.careLink, false): .sending("Off: CareLink may send it itself, and twice would count double")
        }
    }

    /// Under *Share with Apps* in Settings: the place that is on, or their names once there are more.
    static func apps(_ libreView: LibreViewFacts?, _ others: [PlaceFacts], now: Date) -> String {
        let others = others.filter(\.isOn)
        guard let first = others.first else { return row(libreView, now: now) }
        if libreView?.isOn != true, others.count == 1 {
            return first.place.name + " · " + (sending(first, now: now) ?? "")
        }
        let names = (libreView?.isOn == true ? [UploadPlace.libreView] : []) + others.map(\.place)
        return names.map(\.name).formatted(.list(type: .and))
    }
}
