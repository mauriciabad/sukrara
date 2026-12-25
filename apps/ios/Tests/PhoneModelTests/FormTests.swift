// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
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
