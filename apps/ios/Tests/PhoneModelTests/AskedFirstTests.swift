// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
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

    private typealias Loss = Quieter.Loss

    private func asked(
        _ before: AlertSettings = loud, alarms: Bool = true, _ change: (inout AlertSettings) -> Void
    ) -> [Loss]? {
        var after = before
        change(&after)
        return Quieter.from(before, to: after, alarmsAllowed: alarms)?.losses
    }

    @Test(arguments: [AlertKind.veryLow, .noData]) func offOrNoLongerAnAlarm(kind: AlertKind) {
        func loss(_ when: Quieter.When, _ to: Reach) -> [Loss] { [Loss(kind: kind, when: when, to: to)] }
        #expect(asked { $0[kind].on = false } == loss(.always, .off))
        #expect(asked { $0[kind].alarm = false } == loss(.always, .notification))
        // with a night of its own each is about its own hours
        #expect(asked(Self.atNight) { $0[kind].on = false } == loss(.day, .off))
        #expect(asked(Self.atNight) { $0[kind].alarm = false } == loss(.day, .notification))
        #expect(asked(Self.atNight) { $0.night[kind].alarm = false } == loss(.night, .notification))
        // a very low is always on at night, whatever is set
        #expect(asked(Self.atNight) { $0.night[kind].on = false } == (kind == .veryLow ? nil : loss(.night, .off)))
    }

    @Test func allOfThem() {
        var off = Self.loud
        off.on = false
        #expect(Quieter.from(Self.loud, to: off, alarmsAllowed: true)?.allOff == true)
        #expect(Quieter.from(off, to: Self.loud, alarmsAllowed: true) == nil)
        // also where neither of the two was on
        var few = Self.loud
        for kind in Quieter.kinds { few[kind].on = false }
        #expect(asked(few) { $0.on = false } == [])
    }

    @Test func noSound() {
        let (veryLow, noData) = (
            Loss(kind: .veryLow, when: .always, to: .silent), Loss(kind: .noData, when: .always, to: .silent)
        )
        #expect(asked { $0.sounds.kinds["very_low"] = "none" } == [veryLow])
        #expect(asked { $0.sounds.kinds["no_data"] = "none" } == [noData])
        #expect(asked { $0.sounds.pack = "none" } == [veryLow, noData])
        var own = Self.loud
        own.sounds.kinds["very_low"] = "kart"
        #expect(asked(own) { $0.sounds.pack = "none" } == [noData])
        // *Same as the Pack*, and the pack has none
        own.sounds.pack = "none"
        #expect(asked(own) { $0.sounds.kinds["very_low"] = nil } == [veryLow])
        // off by day and without a night there is nothing to silence
        var off = Self.loud
        for kind in Quieter.kinds { off[kind].on = false }
        #expect(asked(off) { $0.sounds.pack = "none" } == nil)
        off.night.on = true
        #expect(asked(off) { $0.sounds.pack = "none" }?.map(\.when) == [.night, .night])
    }

    /// By day one of the two was made quieter while the night kept it: the end of the night's own rules is asked too.
    @Test(arguments: [AlertKind.veryLow, .noData]) func theNightThatKeptIt(kind: AlertKind) {
        var rules = Self.atNight
        #expect(asked(rules) { $0.turnNight(on: false) } == nil)
        rules[kind].on = false
        #expect(asked(rules) { $0.turnNight(on: false) } == [Loss(kind: kind, when: .night, to: .off)])
        rules[kind] = Self.loud[kind]
        rules[kind].alarm = false
        #expect(asked(rules) { $0.turnNight(on: false) } == [Loss(kind: kind, when: .night, to: .notification)])
    }

    @Test func theNightThatIsQuieter() {
        var rules = Self.loud
        for kind in Quieter.kinds { rules.night[kind].alarm = false }
        let both = Quieter.kinds.map { Loss(kind: $0, when: .night, to: .notification) }
        #expect(asked(rules) { $0.turnNight(on: true) } == both)
        rules.night.on = true
        #expect(asked(rules) { $0.turnNight(on: false) } == nil)
        // longer at its end, at its start, and shorter
        let at = { (from: Int, to: Int) in both.map { Loss(kind: $0.kind, when: .hours(from: from, to: to), to: $0.to) }
        }
        #expect(asked(rules) { $0.night.to = 9 * 60 } == at(7 * 60, 9 * 60))
        #expect(asked(rules) { $0.night.from = 21 * 60 } == at(21 * 60, 22 * 60))
        #expect(asked(rules) { $0.night.to = 6 * 60 } == nil)
        // it never applies any more: the day's rules are louder
        #expect(asked(rules) { $0.night.to = $0.night.from } == nil)
    }

    @Test func theHoursOfALouderNight() {
        var rules = Self.atNight
        for kind in Quieter.kinds { rules[kind].alarm = false }
        let never = asked(rules) { $0.night.to = $0.night.from }
        #expect(never == Quieter.kinds.map { Loss(kind: $0, when: .night, to: .notification) })
        // over midnight in one piece
        let late = asked(rules) { $0.night.from = 60 }
        #expect(late?.map(\.when) == [.hours(from: 22 * 60, to: 60), .hours(from: 22 * 60, to: 60)])
        #expect(asked(rules) { $0.night.from = 21 * 60 } == nil)
        // other hours altogether: the old ones are what is lost
        let day = asked(rules) { ($0.night.from, $0.night.to) = (10 * 60, 12 * 60) }
        #expect(day?.map(\.when) == [.hours(from: 22 * 60, to: 7 * 60), .hours(from: 22 * 60, to: 7 * 60)])
    }

    @Test func nothingGetsQuieterNothingIsAsked() {
        var quiet = Self.loud
        for kind in [AlertKind.veryLow, .noData] { (quiet[kind].on, quiet[kind].alarm) = (false, false) }
        quiet.sounds.pack = "none"
        #expect(Quieter.from(quiet, to: Self.loud, alarmsAllowed: true) == nil)
        #expect(Quieter.from(Self.atNight, to: Self.atNight, alarmsAllowed: true) == nil)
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
        #expect(
            asked(alarms: false) { $0[.veryLow].on = false } == [Loss(kind: .veryLow, when: .always, to: .off)])
        // the night's rules aren't in force
        #expect(asked { $0.night[.veryLow].alarm = false } == nil)
    }

    /// The question that `change` by `control` is asked with, on the page.
    private func question(
        _ before: AlertSettings, _ control: AlertControl?, _ change: (inout AlertSettings) -> Void
    ) async -> (title: String, text: String, button: String)? {
        let (_, draft) = await draft(before)
        var after = before
        change(&after)
        draft.change(to: after, by: control)
        return draft.asked.map { (Words.title($0), Words.text($0), Words.button($0)) }
    }

    /// What it says is so also when the night goes on as it is set.
    @Test func theTextSaysWhichHours() async {
        let off = { (rules: inout AlertSettings) in rules[.veryLow].on = false }
        let switched = AlertControl.alert(.veryLow, atNight: false)
        #expect(await question(Self.loud, switched, off)?.text.hasPrefix("Nothing will alert you") == true)
        #expect(await question(Self.atNight, switched, off)?.text.hasPrefix("By day nothing will alert you") == true)
        let quiet = { (rules: inout AlertSettings) in rules[.noData].alarm = false }
        let alarm = AlertControl.alarm(.noData, atNight: false)
        #expect(await question(Self.atNight, alarm, quiet)?.text.hasPrefix("By day it will come") == true)
        var night = Self.atNight
        night.night[.noData].alarm = false
        #expect(await question(night, alarm, quiet)?.text.hasPrefix("It will come") == true)
    }

    @Test func whatTheNightAndItsHoursAskSaysWhatComes() async throws {
        var rules = Self.loud
        for kind in Quieter.kinds { rules.night[kind].alarm = false }
        let on = try #require(await question(rules, .night) { $0.turnNight(on: true) })
        #expect(on.title == "Turn on Night Alerts?" && on.button == "Turn On")
        #expect(
            on.text
                == "At night a very low and no readings will come as notifications: they sound once, and silent mode "
                + "or Focus keeps them quiet.")
        rules.night.on = true
        rules.night[.noData].alarm = true
        let longer = try #require(await question(rules, .nightEnd) { $0.night.to = 9 * 60 })
        #expect(longer.title == "Change the hours of Night Alerts?" && longer.button == "Change")
        let hours = "From \(Words.time(ofDay: 7 * 60)) to \(Words.time(ofDay: 9 * 60))"
        #expect(longer.text.hasPrefix(hours + " a very low will come as a notification: it sounds once"))
        // each its own sentence when they come differently
        var day = Self.atNight
        day[.veryLow].alarm = false
        day[.noData].on = false
        let ended = try #require(await question(day, .night) { $0.turnNight(on: false) })
        #expect(ended.title == "Turn off Night Alerts?" && ended.button == "Turn Off")
        #expect(ended.text.contains("At night a very low will come as a notification"))
        #expect(ended.text.contains("At night nothing will tell you when readings stop arriving"))
        let pack = try #require(await question(Self.loud, .sound) { $0.sounds.pack = "none" })
        #expect(pack.title == "No sound for a very low and no readings?" && pack.button == "No Sound")
        #expect(pack.text == "By day and at night a very low and no readings will make no sound: you only see them.")
    }

    /// *Settings From* takes the other levels and switches: judged by what would be in force then, not by the page's.
    @Test func whoseSettingsApply() async {
        var hers = AlertSettings()
        hers[.veryLow].on = false
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        let world = LiveWorld()
        await world.start(nil, nil)
        await world.tell([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
            .link(LinkFacts(state: .following)), .wearer(snapshot),
        ])
        func losses(_ source: AlertSource) -> [Loss]? {
            let rules = world.seen.alerts.rules
            var new = rules
            new.source = source
            let logic = world.logic
            return Quieter.from(logic.inForce(rules), to: logic.inForce(new), alarmsAllowed: true)?.losses
        }
        var mine = Self.loud
        mine.source = .own
        #expect(await world.logic.set(alerts: mine).isDone)
        #expect(losses(.wearer) == [Loss(kind: .veryLow, when: .always, to: .off)])
        #expect(losses(.own) == nil)
        mine.source = .wearer
        #expect(await world.logic.set(alerts: mine).isDone)
        #expect(!world.seen.alerts.rules[.veryLow].on && losses(.own) == nil)
        // and back, where this iPhone's own are the quieter ones
        hers[.veryLow].on = true
        snapshot.wearerSettings = MirroredSettings(
            u: 2, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        await world.tell(.wearer(snapshot))
        #expect(world.seen.alerts.rules[.veryLow].on && losses(.own) == nil)
        #expect(await world.logic.set(alerts: world.seen.alerts.rules).isDone)
        mine = world.seen.alerts.rules
        mine.source = .own
        #expect(await world.logic.set(alerts: mine).isDone)
        mine = world.seen.alerts.rules
        mine[.veryLow].on = false
        #expect(await world.logic.set(alerts: mine).isDone)
        mine.source = .wearer
        #expect(await world.logic.set(alerts: mine).isDone)
        #expect(world.seen.alerts.rules[.veryLow].on)
        #expect(losses(.own) == [Loss(kind: .veryLow, when: .always, to: .off)])
    }

    /// In the wearer's night where none was ever set on this iPhone, what is chosen by day goes for the night too: it is asked as
    /// that, and the night goes along. Once a night was set here, the same change is about the day alone.
    @Test(arguments: [AlertKind.veryLow, .noData]) func aFollowersDayThatGoesForTheNightToo(kind: AlertKind)
        async throws
    {
        var hers = AlertSettings()
        hers.turnNight(on: true)
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        let world = LiveWorld()
        let model = AppModel(logic: world.logic, phone: UnconnectedPhone())
        await world.logic.settled()
        world.logic.cameToFront()
        await world.tell([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
            .link(LinkFacts(state: .following)), .wearer(snapshot),
        ])
        let draft = AlertsDraft(model)
        func isKept() async -> Bool {
            for _ in 0..<200 where draft.rules != model.alerts.rules { try? await Task.sleep(for: .milliseconds(5)) }
            return draft.rules == model.alerts.rules
        }
        func change(_ alarm: Bool) {
            var new = draft.rules
            new[kind].alarm = alarm
            draft.change(to: new, by: .alarm(kind, atNight: false))
        }
        #expect(model.alerts.nightGoesByDay && model.alerts.rules.night.applies)
        // louder, both of them, without a question
        change(true)
        #expect(draft.asked == nil)
        #expect(await isKept())
        #expect(draft.rules.night[kind].alarm)
        change(false)
        let always = try #require(draft.asked)
        #expect(always.what.losses == [Loss(kind: kind, when: .always, to: .notification)])
        #expect(Words.text(always).hasPrefix("It will come as a notification"))
        draft.goOn(always)
        #expect(await isKept())
        #expect(!draft.rules[kind].alarm && !draft.rules.night[kind].alarm && model.alerts.nightGoesByDay)
        // two changes at once make no night of its own
        change(true)
        draft.rules[.low].alarm = true
        #expect(await isKept())
        #expect(draft.rules.night[kind].alarm && draft.rules.night[.low].alarm && model.alerts.nightGoesByDay)
        // off altogether: no readings at night too, a very low never then
        if kind == .noData {
            draft.rules[.noData].on = false
            #expect(draft.asked?.what.losses == [Loss(kind: .noData, when: .always, to: .off)])
            draft.cancel()
        }
        // the first change on a page of the night
        draft.rules[.low, atNight: true].alarm = false
        #expect(await isKept())
        #expect(draft.rules[.low].alarm && !draft.rules.night[.low].alarm && !model.alerts.nightGoesByDay)
        change(false)
        let byDay = try #require(draft.asked)
        #expect(byDay.what.losses == [Loss(kind: kind, when: .day, to: .notification)])
        #expect(Words.text(byDay).hasPrefix("By day it will come as a notification"))
        draft.goOn(byDay)
        #expect(await isKept())
        #expect(!draft.rules[kind].alarm && draft.rules.night[kind].alarm)
    }

    // MARK: what a page took when it opened

    /// This iPhone, with its own settings as they come, asked to follow Ana and has no answer yet.
    private func asking() async -> (LiveWorld, AppModel) {
        let world = LiveWorld()
        let model = AppModel(logic: world.logic, phone: UnconnectedPhone())
        await world.logic.settled()
        world.logic.cameToFront()
        await world.tell([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history(nil),
            .link(LinkFacts(state: .requested(code: "4821"))),
        ])
        return (world, model)
    }

    /// She said yes, and her settings are here.
    private func allowed(_ hers: AlertSettings) -> [SourceNews] {
        [.history("Ana"), .link(LinkFacts(state: .following)), sent(hers)]
    }

    private func sent(_ hers: AlertSettings, _ time: Int = 1) -> SourceNews {
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: time, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        return .wearer(snapshot)
    }

    @Test func highAlarmIsAnExplicitChoice() async {
        let (_, model) = await asking()
        let page = AlertsDraft(model, from: model.alerts.rules)
        #expect(!page.answered(low: true)[.high].alarm)
        page.rules[.high].alarm = true
        let chosen = page.answered(low: true)
        #expect(chosen.reach(.high, atNight: false, alarmsAllowed: true) == .alarm)
        #expect(chosen.reach(.low, atNight: false, alarmsAllowed: true) == .alarm)
        #expect(chosen.reach(.high, atNight: false, alarmsAllowed: false) == .notification)
        #expect(!model.alerts.rules[.high].alarm)
    }

    /// *Should a low ring in silent mode too?* is answered with the followed person's night on: it rings at night as was chosen.
    /// Also when the page opened before their settings came, and when it is come back to and answered again.
    @Test(arguments: [false, true]) func theFirstStartSetsNoNight(opensBefore: Bool) async {
        let (world, model) = await asking()
        var hers = AlertSettings()
        hers.turnNight(on: true)
        func open() -> AlertsDraft {
            var rules = model.alerts.rules
            for kind in Quieter.kinds { rules[kind].alarm = true }
            return AlertsDraft(model, from: rules)
        }
        let before = open()
        await world.tell(allowed(hers))
        let page = opensBefore ? before : open()
        // Continue, Back, Continue
        for _ in 0..<2 {
            #expect(await model.set(alerts: page.answered(low: true)) == nil)
            await world.logic.settled()
            let night = model.alerts.rules.night
            #expect(night.applies && night[.low].alarm && night[.noData].alarm && night[.veryLow].alarm)
            #expect(model.alerts.nightGoesByDay)
        }
        #expect(LiveFiles(paths: SukraraPaths(home: world.home)).loadAlertSettings().night.set != true)
        // an answer that is another one now
        #expect(await model.set(alerts: page.answered(low: false)) == nil)
        await world.logic.settled()
        #expect(!model.alerts.rules[.low].alarm && !model.alerts.rules.night[.low].alarm)
    }

    /// The followed person's night changes while a question stands open here, or begins to be one: *yes* is about what was
    /// asked, and sets no night on this iPhone.
    @Test(arguments: [false, true]) func theirNightChangesUnderAQuestion(isOnBefore: Bool) async throws {
        let (world, model) = await asking()
        var hers = AlertSettings()
        if isOnBefore { hers.turnNight(on: true) }
        await world.tell(allowed(hers))
        let draft = AlertsDraft(model)
        func isKept() async -> Bool {
            for _ in 0..<200 where draft.rules != model.alerts.rules { try? await Task.sleep(for: .milliseconds(5)) }
            return draft.rules == model.alerts.rules
        }
        draft.rules[.low].alarm = true
        #expect(await isKept())
        draft.rules[.veryLow].alarm = false
        let question = try #require(draft.asked)
        hers.turnNight(on: true)
        hers.night[.low].threshold = 65
        await world.tell([sent(hers, 2)])
        draft.goOn(question)
        #expect(await isKept())
        let rules = model.alerts.rules
        #expect(!rules[.veryLow].alarm && !rules.night[.veryLow].alarm)
        #expect(rules.night.applies && rules.night[.low].alarm && model.alerts.nightGoesByDay)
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
        #expect(draft.asked?.what.losses == [Loss(kind: .veryLow, when: .always, to: .off)])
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
        var silent = draft.rules
        silent.sounds.pack = "none"
        draft.change(to: silent, by: .sound)
        draft.rules[.high].threshold = 200
        #expect(draft.asked?.by == .sound && draft.asked?.what.losses.map(\.to) == [.silent, .silent])
        draft.rules.sounds.pack = "kart"
        #expect(draft.asked == nil)
        var wanted = Self.loud
        (wanted.sounds.pack, wanted[.high].threshold) = ("kart", 200)
        #expect(await kept(model, wanted))
    }

    /// A change whose control names no question still has one: the page's. Else it would show as picked and never be kept.
    @Test func whatNoControlAsksThePageDoes() async throws {
        let (model, draft) = await draft()
        draft.rules.sounds.kinds["no_data"] = "none"
        let question = try #require(draft.asked)
        #expect(question.by == nil && Words.title(question) == "Make alerts quieter?")
        draft.goOn(question)
        var wanted = Self.loud
        wanted.sounds.kinds["no_data"] = "none"
        #expect(await kept(model, wanted))
    }

    /// The wheel of the night's hours: what it passes on the way is nothing that was chosen. The question is about the time it was
    /// closed at, beside the one before it was opened, and *Cancel* goes back there.
    @Test func aWheelIsOneChange() async {
        var rules = Self.atNight
        rules.night[.noData].alarm = false
        rules.night[.low].alarm = true
        let (model, draft) = await draft(rules)
        func turn(_ hour: Int) {
            var new = draft.rules
            new.night.from = hour * 60
            draft.turn(to: new, by: .nightStart)
            #expect(draft.rules.night.from == hour * 60, "it shows where the wheel is")
        }
        turn(23)
        turn(21)
        #expect(draft.asked == nil)
        draft.closeWheel()
        #expect(draft.asked?.by == .nightStart)
        #expect(
            draft.asked?.what.losses == [
                Loss(kind: .noData, when: .hours(from: 21 * 60, to: 22 * 60), to: .notification)
            ])
        draft.cancel()
        #expect(draft.rules == rules)
        for _ in 0..<20 { await Task.yield() }
        #expect(model.alerts.rules == rules)
        // nothing gets quieter: kept, once it is closed
        turn(21)
        turn(23)
        for _ in 0..<20 { await Task.yield() }
        #expect(model.alerts.rules == rules)
        draft.closeWheel()
        rules.night.from = 23 * 60
        #expect(draft.asked == nil)
        #expect(await kept(model, rules))
        // closed as it was opened
        draft.closeWheel()
        #expect(draft.asked == nil && draft.rules == rules)
    }

    /// The first start keeps nothing before *Continue*, and asks all the same.
    @Test func theFirstStartAsksToo() async throws {
        let (model, _) = await draft(AlertSettings())
        let before = model.alerts.rules
        let page = AlertsDraft(model, from: Self.loud)
        page.rules[.veryLow].alarm = false
        #expect(page.asked?.what.losses == [Loss(kind: .veryLow, when: .always, to: .notification)])
        page.goOn(try #require(page.asked))
        #expect(!page.rules[.veryLow].alarm && page.rules[.noData].alarm)
        for _ in 0..<20 { await Task.yield() }
        #expect(model.alerts.rules == before)
    }
}
