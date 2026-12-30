// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import Testing

@testable import PhoneModel

/// What Alert Reliability says to somebody with an Apple Watch: which alerts a locked iPhone leaves to the watch alone.
struct WristAlertsTests {
    /// The first start's: very low and no readings ring like an alarm.
    private static var usual: AlertSettings {
        var rules = AlertSettings()
        rules[.noData].alarm = true
        rules.night.on = false
        return rules
    }

    @Test func aNotificationComesOnlyToTheWatch() {
        let wrist = WristAlerts(
            Self.usual, alarmsAllowed: true, kinds: [.veryHigh, .high, .low, .veryLow, .noData, .risingFast])
        #expect(wrist.byDay == [.veryHigh, .high, .low])
        #expect(wrist.atNight == wrist.byDay)
        #expect(wrist.areOn && !wrist.isNone)
        // one line, for they don't differ
        #expect(wrist.lines == ["Very High, High, and Low"])
    }

    @Test func theNightHasRulesOfItsOwn() {
        var rules = Self.usual
        rules.turnNight(on: true)
        for kind in AlertKind.allCases { rules.night[kind].alarm = true }
        rules[.veryHigh].on = false
        let wrist = WristAlerts(rules, alarmsAllowed: true, kinds: [.veryHigh, .high, .low, .veryLow, .noData])
        #expect(wrist.byDay == [.high, .low] && wrist.atNight.isEmpty)
        #expect(!wrist.isNone)
        #expect(wrist.lines == ["By day: High and Low", "At night: none"])
    }

    @Test func allAlarms() {
        var rules = Self.usual
        for kind in AlertKind.allCases { rules[kind].alarm = true }
        let wrist = WristAlerts(rules, alarmsAllowed: true)
        #expect(wrist.isNone && wrist.areOn)
        #expect(wrist.lines == ["All your alerts ring like an alarm"])
    }

    /// iOS lets Sukrara ring no alarm: then every alert is a notification, a very low too.
    @Test func alarmsRefused() {
        #expect(WristAlerts(Self.usual, alarmsAllowed: false).byDay.contains(.veryLow))
    }

    /// *No Sound* only shows, there too.
    @Test func withoutASound() {
        var rules = Self.usual
        rules.sounds.pack = "none"
        #expect(WristAlerts(rules, alarmsAllowed: true).byDay.contains(.veryLow))
    }

    @Test func alertsOff() {
        var rules = Self.usual
        rules.on = false
        #expect(!WristAlerts(rules, alarmsAllowed: true).areOn)
    }
}
