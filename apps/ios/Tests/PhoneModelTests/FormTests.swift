// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// What is typed: a level, and a treatment that is changed.
struct FormTests {
    init() { AppLanguage.forced = .en }

    private func level(_ text: String, _ unit: GlucoseUnit = .mgdl, was: Double = 70) -> Double? {
        var typed = TypedLevel(.low, unit, level: was)
        typed.text = text
        return typed.value
    }

    @Test func theFieldOpensWithTheLevelInForce() {
        #expect(TypedLevel(.low, .mgdl, level: 72).text == "72")
        #expect(TypedLevel(.low, .mmol, level: 70).text == "3.9")
    }

    @Test func onlyALevelOfThisAlertCounts() {
        #expect(level("80") == 80)
        #expect(level("45") == nil)
        #expect(level("8") == nil)
        #expect(level("") == nil)
        #expect(level("4.2", .mmol) == 76)
    }

    /// 72 shows as 4.0 mmol/L, which would be 72 or 73: untouched, it stays what it was.
    @Test func anUntouchedLevelStays() {
        for stored in stride(from: 50.0, through: 119, by: 1) {
            #expect(TypedLevel(.low, .mmol, level: stored).value == stored)
        }
    }

    // MARK: the levels keep their order

    /// Android's rule and its test's own numbers (`BandOrder`, SettingsPagesTest).
    @Test func aLevelCannotPassTheAlertsNextToIt() {
        let rules = AlertSettings()
        #expect(rules.room(.low, atNight: false).has(65))
        #expect(rules.room(.veryLow, atNight: false) == LevelRoom(under: 70))
        #expect(!rules.room(.veryLow, atNight: false).has(80))
        #expect(rules.room(.veryHigh, atNight: false) == LevelRoom(over: 180, under: 300))
        #expect(!rules.room(.veryHigh, atNight: false).has(160))
        #expect(rules.room(.noData, atNight: false) == LevelRoom())
        // the same number is no order either
        #expect(!rules.room(.low, atNight: false).has(55) && !rules.room(.low, atNight: false).has(180))
    }

    /// The day's levels say nothing about the night's.
    @Test func theNightHasAnOrderOfItsOwn() {
        var rules = AlertSettings()
        rules.night[.veryLow].threshold = 65
        #expect(rules.room(.low, atNight: true).over == 65 && rules.room(.low, atNight: false).over == 55)
        var low = TypedLevel(
            AlertLimits.threshold(.low), .mgdl, level: 70, room: rules.room(.low, atNight: true))
        #expect(low.presets == [70, 75, 80])
        #expect(low.limits == (66, 120) && low.isNarrowed)
        low.text = "65"
        #expect(low.value == nil)
        low.text = "66"
        #expect(low.value == 66)
        // off by itself it still keeps its place, as on Android
        rules.night[.low].on = false
        #expect(rules.room(.high, atNight: true).over == 70)
        // the least and the most of this alert alone, where nobody is in the way
        let high = TypedLevel(AlertLimits.threshold(.high), .mgdl, level: 180, room: rules.room(.high, atNight: true))
        #expect(high.limits == (120, 249) && high.isNarrowed)
        #expect(!TypedLevel(AlertLimits.threshold(.noData), .mgdl, level: 20, room: LevelRoom()).isNarrowed)
        #expect(!TypedLevel(AlertLimits.threshold(.risingFast), .mmol, level: 2, room: LevelRoom()).isNarrowed)
    }

    /// Set out of order before there was this rule: it shows, and can only be put right.
    @Test func whatIsOutOfOrderCanOnlyBePutRight() {
        var rules = AlertSettings()
        rules.night[.low].threshold = 52
        var low = TypedLevel(AlertLimits.threshold(.low), .mgdl, level: 52, room: rules.room(.low, atNight: true))
        #expect(low.value == 52 && !low.presets.contains(52))
        low.text = "54"
        #expect(low.value == nil)
        low.text = "60"
        #expect(low.value == 60)
    }

    @Test func mmolGoesByTheSameRule() {
        let rules = AlertSettings()
        var low = TypedLevel(AlertLimits.threshold(.low), .mmol, level: 70, room: rules.room(.low, atNight: false))
        for text in ["3.0", "10.0"] {
            low.text = text
            #expect(low.value == nil, "\(text)")
        }
        low.text = "3.5"
        #expect(low.value == 63)
        #expect(low.presets.allSatisfy { $0 > 55 && $0 < 180 } && !low.presets.isEmpty)
    }

    private func changed(_ entry: Treatment, _ change: (inout TreatmentForm.Fields) -> Void) -> Treatment? {
        var fields = TreatmentForm.Fields(entry, locale: Locale(identifier: "en_US"))
        change(&fields)
        return fields.changed(entry, at: 500)
    }

    @Test func aSetChangeNeedsOnlyItsTime() throws {
        let entry = Treatment(k: .site, a: 0, t: 100, u: 1, o: .phone, st: "quick-set", sd: 3)
        let new = try #require(changed(entry) { _ in })
        #expect(new.t == 500)
        #expect(new.a == 0)
        #expect(new.st == "quick-set")
        #expect(changed(entry) { $0.note = "Left side" }?.n == "Left side")
    }

    @Test func aDoseNeedsItsAmountAndANoteItsWords() {
        let dose = Treatment(k: .rapid, a: 4, t: 100, u: 1, o: .phone)
        #expect(changed(dose) { $0.rapid = "4.5" }?.a == 4.5)
        #expect(
            changed(dose) {
                $0.rapid = ""; $0.note = "Lunch"
            } == nil)
        #expect(changed(dose) { $0.rapid = "400" } == nil)
        let note = Treatment(k: .note, a: 0, t: 100, n: "Walk", u: 1, o: .phone)
        #expect(changed(note) { $0.note = "Run" }?.n == "Run")
        #expect(changed(note) { $0.note = " " } == nil)
    }
}
