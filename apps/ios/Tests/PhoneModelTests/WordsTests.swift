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
        #expect(Words.level(.low, 70, .mgdl) == "Below 70")
        #expect(Words.level(.veryLow, 55, .mgdl) == "55 or less")
        #expect(Words.level(.high, 180, .mmol) == "10.0 or more")
        #expect(Words.level(.noData, 20, .mgdl) == "After 20 min")
    }

    @Test func undoneVersionsWinOverWhatTheyReplace() {
        let old = entry(.carbs, 20)
        let back = LogChange(.deleted, [old]).undone(at: 0)
        #expect(back.first?.del == false)
        #expect(back.first.map { $0.u > old.u + 1 } == true)
        #expect(LogChange(.added, [old]).undone(at: 9).first?.del == true)
    }
}
