// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// What a settings file's sheet says of the alerts before *Use*: which of them get quieter, by name, and the list of all of them,
/// where one that lost its alarm is none that stays the same.
struct HistoryFiledAlertsTests {
    private static let old: AlertSettings = {
        var rules = AlertSettings()
        for kind in AlertKind.allCases { rules[kind].on = true }
        rules[.noData].alarm = true
        return rules
    }()

    private func said(_ change: (inout AlertSettings) -> Void) -> [String] {
        var new = OwnSettings(alerts: Self.old)
        change(&new.alerts)
        let quieter = QuieterFile(from: OwnSettings(alerts: Self.old), to: new, alarmsAllowed: true) { $0 }
        return (quieter.asked.map(Words.file) ?? []).map(\.title)
    }

    @Test func eachThatIsLostHasItsName() {
        #expect(
            said {
                $0[.veryLow].alarm = false
                $0[.noData].on = false
            } == ["Very Low: No Alarm", "No Readings: Off"])
        #expect(
            said {
                $0.turnNight(on: true)
                $0.night[.veryLow].alarm = false
                $0.night[.noData].on = false
            } == ["Very Low at Night: No Alarm", "No Readings at Night: Off"])
        #expect(said { $0.sounds.kinds["very_low"] = "none" } == ["Very Low: No Sound"])
        #expect(said { $0.persistence.lowMin = 15 } == ["Low: Later"])
        #expect(
            said {
                $0.on = false
                $0[.veryLow].alarm = false
            } == ["All Alerts: Off"], "of the alerts there is no more to say then")
        #expect(said { $0[.low].threshold = 60 } == [], "that one is below, with its two levels")
    }

    private func listed(_ change: (inout AlertSettings) -> Void) -> [String] {
        var new = Self.old
        change(&new)
        return FiledAlert.all(Self.old, to: new, .mgdl).filter { $0.now != nil }
            .map { "\($0.name): \($0.then), now \($0.now ?? "")" }
    }

    @Test func theListShowsWhateverDiffers() {
        #expect(listed { _ in } == [])
        #expect(FiledAlert.all(Self.old, to: Self.old, .mgdl).map(\.name) == AlertKind.asListed.map { Words.alert($0) })
        #expect(
            listed { $0[.veryLow].alarm = false } == ["Very Low: 55 mg/dL or less · Notification, now Alarm"])
        let often = Durations.text(Self.old[.veryHigh].repeatMin)
        #expect(
            listed { $0[.veryHigh].repeatMin = 90 } == [
                "Very High: 250 mg/dL or more · every 1 h 30 min, now Every \(often)"
            ])
        #expect(listed { $0[.low].threshold = 60 } == ["Low: Below 60 mg/dL, now Below 70 mg/dL"])
        #expect(listed { $0[.low].on = false } == ["Low: Off, now Below 70 mg/dL"])
        #expect(
            listed { $0.sounds.kinds["low"] = "none" }.map { $0.hasPrefix("Low: Below 70 mg/dL · No Sound, now ") } == [
                true
            ])
    }

    /// With the night's own rules a low by day may stay as it is while the one at night doesn't.
    @Test func whatChangesOnlyAtNightHasALineOfItsOwn() {
        func night(_ change: (inout AlertSettings) -> Void) -> [String] {
            listed {
                $0.turnNight(on: true)
                change(&$0)
            }
        }
        let asItComes = night { _ in }
        #expect(
            night { $0.night[.veryLow].alarm = false }.filter { !asItComes.contains($0) } == [
                "Very Low at Night: 55 mg/dL or less · Notification, now Alarm"
            ])
        // the same by day and at night is one line
        var both = Self.old
        both[.veryLow].alarm = false
        both.turnNight(on: true)
        both.night[.veryLow] = both[.veryLow]
        let names = FiledAlert.all(Self.old, to: both, .mgdl).filter { $0.now != nil }.map(\.name)
        #expect(names.contains("Very Low") && !names.contains("Very Low at Night"))
    }
}
