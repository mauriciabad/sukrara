// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// Before a very low can go unheard, or that no readings come, the person is asked: once, and only when something gets
/// quieter.
struct AskedFirstTests {
    /// Very low rings like an alarm, so does no readings; the night has the same.
    private static let loud: AlertSettings = {
        var rules = AlertSettings()
        rules.night.on = false
        for kind in [AlertKind.veryLow, .noData] {
            (rules[kind].on, rules[kind].alarm) = (true, true)
            (rules.night[kind].on, rules.night[kind].alarm) = (true, true)
        }
        rules.sounds = AlertSoundSettings(pack: "soft")
        return rules
    }()
    private static let atNight: AlertSettings = {
        var rules = loud
        rules.night.on = true
        return rules
    }()

    private func asked(
        _ before: AlertSettings = loud, alarms: Bool = true, _ change: (inout AlertSettings) -> Void
    ) -> Quieter? {
        var after = before
        change(&after)
        return before.quieter(after, alarmsAllowed: alarms)
    }

    @Test(arguments: [AlertKind.veryLow, .noData]) func offOrNoLongerAnAlarm(kind: AlertKind) {
        #expect(asked { $0[kind].on = false } == .off(kind, atNight: false))
        #expect(asked { $0[kind].alarm = false } == .noAlarm(kind, atNight: false))
        // with a night of its own each is about its own hours
        #expect(asked(Self.atNight) { $0[kind].on = false } == .off(kind, atNight: false))
        #expect(asked(Self.atNight) { $0[kind].alarm = false } == .noAlarm(kind, atNight: false))
        #expect(asked(Self.atNight) { $0.night[kind].alarm = false } == .noAlarm(kind, atNight: true))
        // a very low is always on at night, whatever is set
        #expect(
            asked(Self.atNight) { $0.night[kind].on = false } == (kind == .veryLow ? nil : .off(kind, atNight: true)))
    }

    @Test func allOfThem() { #expect(asked { $0.on = false } == .allOff) }

    @Test func noSoundForAVeryLow() {
        #expect(asked { $0.sounds.kinds["very_low"] = "none" } == .noSound(byPack: false))
        #expect(asked { $0.sounds.pack = "none" } == .noSound(byPack: true))
        var own = Self.loud
        own.sounds.kinds["very_low"] = "kart"
        #expect(asked(own) { $0.sounds.pack = "none" } == nil)
        // *Same as the Pack*, and the pack has none
        own.sounds.pack = "none"
        #expect(asked(own) { $0.sounds.kinds["very_low"] = nil } == .noSound(byPack: true))
        // off by day and without a night there is nothing to silence
        var off = Self.loud
        off[.veryLow].on = false
        #expect(asked(off) { $0.sounds.pack = "none" } == nil)
        off.night.on = true
        #expect(asked(off) { $0.sounds.pack = "none" } == .noSound(byPack: true))
    }

    /// By day a very low was made quieter while the night kept it: the end of the night's own rules is asked too.
    @Test func theNightThatKeptIt() {
        var rules = Self.atNight
        #expect(asked(rules) { $0.turnNight(on: false) } == nil)
        rules[.veryLow].on = false
        #expect(asked(rules) { $0.turnNight(on: false) } == .nightOff(.off))
        rules[.veryLow] = Self.loud[.veryLow]
        rules[.veryLow].alarm = false
        #expect(asked(rules) { $0.turnNight(on: false) } == .nightOff(.notification))
    }

    @Test func nothingGetsQuieterNothingIsAsked() {
        var quiet = Self.loud
        for kind in [AlertKind.veryLow, .noData] { (quiet[kind].on, quiet[kind].alarm) = (false, false) }
        quiet.sounds.pack = "none"
        #expect(quiet.quieter(Self.loud, alarmsAllowed: true) == nil)
        #expect(asked { $0.turnNight(on: true) } == nil)
        // the other alerts, and how often one repeats, are no safety net
        #expect(asked { $0[.low].on = false } == nil)
        #expect(asked { $0[.high].alarm = false } == nil)
        #expect(asked { $0.sounds.kinds["low"] = "none" } == nil)
        #expect(asked { $0.sounds.pack = "arcade" } == nil)
        #expect(asked { $0[.veryLow].repeatMin = 30 } == nil)
        // already without a sound, or iOS lets no alarm ring: it comes as before
        var silent = Self.loud
        silent.sounds.pack = "none"
        #expect(asked(silent) { $0.sounds.kinds["very_low"] = "none" } == nil)
        #expect(asked(silent) { $0[.veryLow].alarm = false } == nil)
        #expect(asked(alarms: false) { $0[.veryLow].alarm = false } == nil)
        #expect(asked(alarms: false) { $0[.veryLow].on = false } == .off(.veryLow, atNight: false))
        // the night's rules aren't in force
        #expect(asked { $0.night[.veryLow].alarm = false } == nil)
    }

    /// What it says is so also when the night goes on as it is set.
    @Test func theTextSaysWhichHours() {
        func text(_ rules: AlertSettings, _ asked: Quieter) -> String { Words.text(asked, rules) }
        var day = Self.loud
        day[.veryLow].on = false
        #expect(text(day, .off(.veryLow, atNight: false)).hasPrefix("Nothing will alert you"))
        day.night.on = true
        #expect(text(day, .off(.veryLow, atNight: false)).hasPrefix("By day nothing will alert you"))
        day[.noData].alarm = false
        #expect(text(day, .noAlarm(.noData, atNight: false)).hasPrefix("By day it will come"))
        day.night[.noData].alarm = false
        #expect(text(day, .noAlarm(.noData, atNight: false)).hasPrefix("It will come"))
    }

    // MARK: the page

    private func draft(_ rules: AlertSettings = loud) async -> (AppModel, AlertsDraft) {
        let model = DebugScene.ordinary.model()
        #expect(await model.set(alerts: rules) == nil)
        return (model, AlertsDraft(model))
    }

    private func kept(_ model: AppModel, _ rules: AlertSettings) async -> Bool {
        for _ in 0..<200 where model.alerts.rules != rules { try? await Task.sleep(for: .milliseconds(5)) }
        return model.alerts.rules == rules
    }

    @Test func cancelChangesNothing() async throws {
        let (model, draft) = await draft()
        draft.rules[.veryLow].on = false
        #expect(draft.asked?.what == .off(.veryLow, atNight: false))
        // it shows as picked, and is nowhere yet
        #expect(!draft.rules[.veryLow].on)
        for _ in 0..<20 { await Task.yield() }
        #expect(model.alerts.rules == Self.loud)
        draft.cancel()
        #expect(draft.asked == nil && draft.rules == Self.loud)
        for _ in 0..<20 { await Task.yield() }
        #expect(model.alerts.rules == Self.loud)
    }

    /// iOS may close the question before it tells what was answered.
    @Test(arguments: [false, true]) func yesKeepsItAndIsNotAskedAgain(closedFirst: Bool) async throws {
        let (model, draft) = await draft()
        var wanted = Self.loud
        wanted[.veryLow].alarm = false
        draft.rules = wanted
        let question = try #require(draft.asked)
        if closedFirst { draft.cancel() }
        draft.goOn(question)
        #expect(draft.asked == nil && draft.rules == wanted)
        #expect(await kept(model, wanted))
        // the same again is no change, and louder needs no question
        draft.rules = wanted
        #expect(draft.asked == nil)
        draft.rules[.veryLow].alarm = true
        #expect(draft.asked == nil)
        #expect(await kept(model, Self.loud))
    }

    /// Something else that is set while the question is open doesn't take its answer.
    @Test func anotherChangeDoesNotAnswerIt() async {
        let (model, draft) = await draft()
        draft.rules.sounds.pack = "none"
        draft.rules[.high].threshold = 200
        #expect(draft.asked?.what == .noSound(byPack: true))
        draft.rules.sounds.pack = "kart"
        #expect(draft.asked == nil)
        var wanted = Self.loud
        (wanted.sounds.pack, wanted[.high].threshold) = ("kart", 200)
        #expect(await kept(model, wanted))
    }

    /// The first start keeps nothing before *Continue*, and asks all the same.
    @Test func theFirstStartAsksToo() async throws {
        let (model, _) = await draft(AlertSettings())
        let before = model.alerts.rules
        let page = AlertsDraft(model, from: Self.loud)
        page.rules[.veryLow].alarm = false
        #expect(page.asked?.what == .noAlarm(.veryLow, atNight: false))
        page.goOn(try #require(page.asked))
        #expect(!page.rules[.veryLow].alarm && page.rules[.noData].alarm)
        for _ in 0..<20 { await Task.yield() }
        #expect(model.alerts.rules == before)
    }
}
