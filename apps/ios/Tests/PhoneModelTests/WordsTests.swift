// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// How things are written, in English: the package has no String Catalog, so a text is its key.
struct WordsTests {
    private let now = Date(timeIntervalSince1970: 1_798_135_200)
    private var at: Int64 { Int64(now.timeIntervalSince1970) }

    init() { AppLanguage.forced = .en }

    private func entry(_ kind: Treatment.Kind, _ amount: Double, note: String = "") -> Treatment {
        Treatment(k: kind, a: amount, t: at, n: note, u: 1, o: .phone)
    }

    /// The row says what the page says: hours that end as they start never come.
    @Test func theNightInItsRow() {
        var night = NightSettings()
        (night.on, night.from, night.to) = (true, 22 * 60, 7 * 60)
        #expect(Words.night(night, until: nil).contains("–"))
        night.from = night.to
        #expect(Words.night(night, until: nil) == "Never apply")
        night.on = false
        #expect(Words.night(night, until: nil) == "Off")
    }

    @Test func treatments() {
        #expect(Words.treatment(entry(.rapid, 6.5)) == "6.5u rapid insulin")
        #expect(Words.treatment(entry(.long, 12)) == "12u long-acting insulin")
        #expect(Words.treatment(entry(.carbs, 15)) == "15g carbs")
        #expect(Words.treatment(entry(.note, 0, note: "Walk")) == "Walk")
    }

    @Test func ages() {
        #expect(Words.age(at, now: now) == "now")
        #expect(Words.age(at - 480, now: now) == "8m")
        #expect(Words.age(at - 13_800, now: now) == "3h 50m")
    }

    @Test func undoSaysWhatItTakesBack() {
        let both = [entry(.rapid, 2), entry(.carbs, 20)]
        #expect(Words.undo(LogChange(.added, both)) == "Undo 2u rapid insulin, 20g carbs")
        #expect(Words.undo(LogChange(.deleted, [both[1]])) == "Undo deleting 20g carbs")
    }

    @Test func whatSavingMutes() {
        var rules = AlertSettings()
        func line(_ rapid: Bool, _ carbs: Bool, minutesAgo: Int64 = 0, mirroring: Bool = false) -> String? {
            Words.mutes(
                rapid: rapid, carbs: carbs, at: at - minutesAgo * 60, now: at, rules: rules, mirroring: mirroring)
        }
        #expect(line(true, true) == "Mutes highs for 1 h, lows for 15 min")
        // 20 min ago: the carbs' quarter of an hour is over
        #expect(line(true, true, minutesAgo: 20) == "Mutes highs for 40 min")
        #expect(line(false, true) == "Mutes lows for 15 min")
        #expect(line(false, false) == nil)
        #expect(line(true, true, mirroring: true) == nil)
        rules.on = false
        #expect(line(true, true) == nil)
    }

    @Test func levels() {
        #expect(Words.level(.low, 70, .mgdl) == "Below 70 mg/dL")
        #expect(Words.level(.veryLow, 55, .mgdl) == "55 mg/dL or less")
        #expect(Words.level(.high, 180, .mmol) == "10.0 mmol/L or more")
        #expect(Words.level(.noData, 20, .mgdl) == "After 20 min")
    }

    @Test func theSameRefusalMeansAnotherThingByWhatWasAsked() {
        func text(_ doing: Doing, _ why: Refusal) -> String { Words.text(Problem(doing: doing, why: why)) }
        #expect(text(.signIn, .refused) == "The email or the password isn't right.")
        #expect(text(.follow, .refused) == "Something went wrong. Try again.")
        #expect(text(.log, .notAllowed) == "This phone can't add or change treatments here.")
        #expect(text(.mute, .notAllowed) == "Something went wrong. Try again.")
        #expect(text(.picture, .notAnInvite) == "Choose a picture that shows the whole code.")
        #expect(text(.mute, .offline) == "No internet. Connect and try again.")
    }

    @Test func shakingSaysWhatItTakesBack() {
        let carbs = entry(.carbs, 20)
        #expect(Words.undoName(LogChange(.added, [carbs])) == "20g carbs")
        #expect(Words.undoName(LogChange(.deleted, [carbs])) == "Deleting 20g carbs")
    }

    @Test func whatIsOffIsNamed() {
        func off(
            _ notifications: PhoneFacts.Permission, _ alarms: PhoneFacts.Permission, _ bluetooth: PhoneFacts.Permission
        )
            -> String
        {
            Words.off(
                PhoneFacts(notifications: notifications, alarms: alarms, bluetooth: bluetooth), readsSensor: true)
        }
        #expect(off(.denied, .allowed, .allowed) == "Notifications are off")
        #expect(off(.allowed, .denied, .allowed) == "Alarms are off")
        #expect(off(.allowed, .allowed, .denied) == "Bluetooth is off for Sukrara")
        #expect(off(.denied, .denied, .denied) == "Some permissions are off")
    }

    @Test func whoIsFollowed() {
        let unnamed = Followed(whose: .theirs, name: nil)
        #expect(Words.pageTitle(unnamed) == "Following")
        #expect(Words.sentence(unnamed) == "The person you follow")
        #expect(Words.pageTitle(Followed(whose: .yours, name: nil)) == "Your Other Phone")
        #expect(Words.noReadings(.wearerQuiet, Followed(whose: .theirs, name: "Ana")) == "No readings from Ana")
    }

    @Test func undoneVersionsWinOverWhatTheyReplace() {
        let old = entry(.carbs, 20)
        let back = LogChange(.deleted, [old]).undone(at: 0)
        #expect(back.first?.del == false)
        #expect(back.first.map { $0.u > old.u + 1 } == true)
        #expect(LogChange(.added, [old]).undone(at: 9).first?.del == true)
    }

    /// Each stage says another thing, and only a late one that was taken over names the other phone.
    @Test func theStagesOfTheFirstReading() {
        func title(_ link: FirstLink) -> String {
            Words.noReadings(.connecting(link), Followed(whose: .yours, name: nil))
        }
        let stages = [(false, false), (false, true), (true, false), (true, true)]
            .map { FirstLink(isConnected: $0.0, isLate: $0.1) }
        #expect(Set(stages.map(title)).count == 4 && Set(stages.map(Words.line)).count == 4)
        #expect(stages.map { Words.line($0).contains("another phone") } == [false, true, false, false])
        #expect(!Words.line(FirstLink(isLate: true, tookOver: false)).contains("another phone"))
        let ready = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(Words.line(FirstLink(tookOver: false, ready: ready)).contains(Clock.time(ready)))
    }

    /// An import's numbers are the same alone and in a text, whatever separators are chosen; its days as every other date.
    @Test func whatAnImportBrought() {
        for number in [7, 999, 1_204, 69_984, 350_306] {
            #expect(String(localized: "\(number) readings") == "\(FileWords.count(number)) readings")
        }
        var one = KeptImport(source: .libreView, at: now, readings: 69_984, entries: 3)
        #expect(FileWords.amounts(one) == "\(FileWords.count(69_984)) readings · 3 treatments")
        #expect(FileWords.days(one) == nil)
        (one.from, one.to) = (now, now)
        #expect(FileWords.days(one) == now.formatted(date: .abbreviated, time: .omitted))
        one.from = now.addingTimeInterval(-400 * 86_400)
        #expect(FileWords.days(one)?.hasSuffix(" – \(now.formatted(date: .abbreviated, time: .omitted))") == true)
    }

    @Test func aTimeAtASentencesEndHasOneFullStop() {
        #expect("Nada desde hoy a las 2:47\u{a0}a.\u{202f}m..".oneStop == "Nada desde hoy a las 2:47\u{a0}a.\u{202f}m.")
        #expect("Desde las 9:12 p. m.. Vuelve a entrar.".oneStop == "Desde las 9:12 p. m. Vuelve a entrar.")
        #expect("Starting... Nothing since 9:12 PM.".oneStop == "Starting... Nothing since 9:12 PM.")
    }
}
