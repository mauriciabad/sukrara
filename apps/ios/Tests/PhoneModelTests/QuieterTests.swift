// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// Nothing makes a very low or no readings quieter without a question, whatever was changed: the review of 2026-12-25 found
/// four ways round it.
struct QuieterTests {
    /// Whether the page asks before `change` to `rules`; without a question it must be kept.
    private func asks(_ rules: AlertSettings, _ change: (inout AlertSettings) -> Void) async -> Bool {
        let model = DebugScene.ordinary.model()
        #expect(await model.set(alerts: rules) == nil)
        let draft = AlertsDraft(model)
        var new = rules
        change(&new)
        draft.rules = new
        if draft.asked == nil {
            for _ in 0..<200 where model.alerts.rules != new { try? await Task.sleep(for: .milliseconds(5)) }
        } else {
            for _ in 0..<20 { await Task.yield() }
        }
        #expect(model.alerts.rules == (draft.asked == nil ? new : rules))
        return draft.asked != nil
    }

    /// The day's rules, with the night a copy of them, off.
    private func day(veryLow: Bool, noData: Bool) -> AlertSettings {
        var rules = AlertSettings()
        rules[.veryLow].alarm = veryLow
        rules[.noData] = AlertRule(on: true, threshold: 20, repeatMin: 15, alarm: noData)
        rules.sounds = AlertSoundSettings(pack: "soft")
        rules.night = rules.nightOrDay
        return rules
    }

    /// Night Alerts were set up while a very low came as a notification; since then it rings like an alarm by day.
    @Test(arguments: [AlertKind.veryLow, .noData]) func theNightOnAgain(kind: AlertKind) async {
        var rules = day(veryLow: false, noData: false)
        rules.turnNight(on: true)
        rules.turnNight(on: false)
        rules[kind].alarm = true
        #expect(await asks(rules) { $0.turnNight(on: true) })
        // the night as loud as the day: nothing to ask
        rules.night[kind].alarm = true
        #expect(await asks(rules) { $0.turnNight(on: true) } == false)
    }

    @Test func noSoundForNoReadings() async {
        var rules = day(veryLow: true, noData: true)
        #expect(await asks(rules) { $0.sounds.kinds["no_data"] = "none" })
        // the pack, while a very low has a sound of its own
        rules.sounds.kinds["very_low"] = "kart"
        #expect(await asks(rules) { $0.sounds.pack = "none" })
        rules.sounds.kinds["no_data"] = "kart"
        #expect(await asks(rules) { $0.sounds.pack = "none" } == false)
    }

    /// No readings ring like an alarm only at night, and by day they come as a notification, or not at all.
    @Test(arguments: [true, false]) func theNightOffThatHadThem(onByDay: Bool) async {
        var rules = day(veryLow: true, noData: false)
        rules.night[.noData].alarm = true
        rules.night.on = true
        rules[.noData].on = onByDay
        #expect(await asks(rules) { $0.turnNight(on: false) })
    }

    /// The end put on the start: the night never applies. And hours in which the quieter rules get more of the day.
    @Test func theHoursOfTheNight() async {
        var loud = day(veryLow: false, noData: false)
        loud.night[.veryLow].alarm = true
        loud.night.on = true
        #expect(await asks(loud) { $0.night.to = $0.night.from })
        #expect(await asks(loud) { $0.night.to -= 60 })
        #expect(await asks(loud) { $0.night.to += 60 } == false)
        var quiet = day(veryLow: true, noData: true)
        quiet.night[.noData].alarm = false
        quiet.night.on = true
        #expect(await asks(quiet) { $0.night.from -= 60 })
        #expect(await asks(quiet) { $0.night.from += 60 } == false)
        #expect(await asks(quiet) { $0.night.to = $0.night.from } == false)
    }

    /// Fine-Tuning's *Low Alerts Wait*: a low that comes later is asked, one that comes sooner isn't, and nothing about the highs.
    @Test func aLowThatWaitsLonger() async {
        var rules = day(veryLow: true, noData: true)
        #expect(await asks(rules) { $0.persistence.lowMin = 15 })
        #expect(await asks(rules) { $0.persistence.highMin = 30 } == false)
        rules.persistence.lowMin = 15
        #expect(await asks(rules) { $0.persistence.lowMin = 20 })
        #expect(await asks(rules) { $0.persistence.lowMin = 10 } == false)
        #expect(await asks(rules) { $0.persistence = PersistenceSettings() } == false)
    }

    /// Nothing comes later where no low comes: its alert is off, by day and at night, or all of them are.
    @Test func aWaitForNoLow() async {
        var rules = day(veryLow: true, noData: true)
        rules[.low].on = false
        rules.night[.low].on = false
        #expect(await asks(rules) { $0.persistence.lowMin = 15 } == false)
        var atNight = rules
        atNight.night = atNight.nightOrDay
        atNight.night[.low].on = true
        atNight.night.on = true
        #expect(await asks(atNight) { $0.persistence.lowMin = 15 })
        rules[.low].on = true
        rules.on = false
        #expect(await asks(rules) { $0.persistence.lowMin = 15 } == false)
    }

    /// The question says how long, and that a very low doesn't wait, unless it is a low like any other: its own alert is off.
    @Test func whatALongerWaitSays() throws {
        func asked(_ rules: AlertSettings) throws -> AlertsDraft.Asked {
            var new = rules
            new.persistence.lowMin = 15
            let what = try #require(Quieter.from(rules, to: new, alarmsAllowed: true))
            #expect(what == Quieter(losses: [], lowWaits: 15))
            return AlertsDraft.Asked(by: nil, what: what, before: rules, rules: new)
        }
        var rules = day(veryLow: true, noData: true)
        #expect(Words.title(try asked(rules)) == "Alert later for a low?")
        #expect(Words.text(try asked(rules)).contains("15 min"))
        #expect(Words.text(try asked(rules)).contains("very low still alerts at once"))
        rules[.veryLow].on = false
        #expect(!Words.text(try asked(rules)).contains("at once"))
    }
}
