// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// Whether the two are near, and what gets lost on the way.
private final class WristAir: WatchCarrying {
    var isNear = true
    var losesAnswer = false
    var lies: Data?
    var phone: (Data) async -> Data? = { _ in nil }

    func ask(_ parcel: Data) async -> Data? {
        guard isNear else { return nil }
        let answer = await phone(parcel)
        return losesAnswer ? nil : answer
    }
    func leave(_ parcel: Data?) { lies = parcel }
}

/// An evening with a watch: the real hub, rules, notifier and center over a made-up iOS, and the watch's own outbox.
@MainActor private final class WristEvening {
    let evening: Evening
    let air = WristAir()
    private(set) var desk: WatchDesk
    let post: WatchPost
    private let wrist: WristNotes
    /// Sukrara is on a paired watch, as iOS says.
    private final class There { var isIt = true }
    private let there = There()
    var hasWatch: Bool {
        get { there.isIt }
        set { there.isIt = newValue }
    }

    var ios: MadeUpIOS { evening.ios }
    var model: AppModel { evening.model! }
    var clock: FakeClock { evening.clock }
    var now: TimeInterval { clock.now.timeIntervalSince1970 }
    var whose: String? { WatchOffer.whose(model.glucose.history) }
    var bell: WatchBell { WatchBell(model) }
    var trouble: WatchOutbox.Trouble? { post.box.answers.first?.trouble }

    init(like alarm: Bool = true, _ source: [SourceNews]? = nil) async {
        let evening = if let source { await Evening(source, hasModel: true) } else { await Evening(hasModel: true) }
        self.evening = evening
        let (logic, model) = (evening.logic!, evening.model!)
        wrist = WristNotes(isThere: { [there] in there.isIt }) { [weak logic, weak model] in
            guard let logic, let model else { return nil }
            return logic.wristAlert(model.glucose, inOneTap: model.logsInOneTap)
        }
        evening.notifier.carries = wrist.info
        logic.alerts.canLog = { [weak model] in model?.canLog ?? false }
        desk = WatchDesk(
            app: .init(logic, model) { side in evening.center.answeredOnWatch(side, by: logic.alerts) },
            clock: evening.clock, paths: evening.paths, patience: 120)
        post = WatchPost(file: WatchOutboxFile(folder: evening.home), line: air) { evening.clock.now }
        air.phone = { [weak self] in
            guard let self else { return nil }
            let answer = await desk.take($0, atOnce: true)
            await evening.settled()
            return answer
        }
        var rules = model.alerts.rules
        rules[.low].alarm = alarm
        rules[.low].repeatMin = 5
        #expect(await model.set(alerts: rules) == nil)
        await evening.settled()
    }

    @discardableResult func press(_ what: WatchAct.What) async -> String {
        let id = post.press(what, whose: whose)
        await post.send()
        return id ?? ""
    }
    /// iOS brings what lies with it.
    func deliver(_ parcel: Data? = nil) async {
        guard let parcel = parcel ?? air.lies else { return }
        if let answer = await desk.take(parcel, atOnce: false) { post.hear(answer, asked: nil) }
        await evening.settled()
    }
    func pass(_ minutes: Double, reading: Int) async {
        evening.pass(minutes: minutes)
        await evening.read(reading)
        ios.pass()
    }
    /// A low that rings by now.
    func low() async {
        await evening.read(64)
        evening.pass(minutes: 0.1)
    }

    /// All that iOS has and all that it has sounded, with the times.
    var stands: [String] {
        [
            "shown " + ios.delivered.map { "\($0.key) \($0.value.title)" }.sorted().joined(separator: ", "),
            "sounded "
                + zip(ios.sounded, ios.soundedAt).map { "\($0) \(Int($1.timeIntervalSince(Evening.nine)))" }
                .joined(separator: ", "),
            "rings \(ios.ringing.values.map(\.title))",
            "to come "
                + ios.toCome.map { "\($0.key) \(Int($0.value.at.timeIntervalSince(Evening.nine)))" }.sorted()
                .joined(separator: ", "),
            "alarms \(ios.alarmsToCome.values.map { Int($0.at.timeIntervalSince(Evening.nine)) }.sorted())",
        ]
    }
}

@MainActor @Suite struct WristAlertTests {
    // MARK: the same as on the iPhone

    /// Each answer from the wrist, and the same one pressed on the iPhone: iOS holds and sounds the same, then and for an hour after.
    @Test(arguments: [
        WatchAct.What.mute(.low, minutes: 30), .mute(.low, minutes: 120), .mute(.all, minutes: 60),
        .mute(.all, minutes: 0),
        .repeatLess(.low), .mute(.high, minutes: 15),
    ])
    func anAnswerIsTheIPhonesOwn(what: WatchAct.What) async throws {
        let (there, here) = (await WristEvening(), await WristEvening())
        await there.low()
        await here.low()
        #expect(there.ios.ringing.count == 1)
        await there.press(what)
        // on the iPhone: the notification's own way, for whoever answers there has heard it
        let answer = try #require(WristAnswer(what, at: here.now, now: here.now))
        if let side = answer.side, answer.side == .low {
            here.evening.center.answeredOnWatch(side, by: here.evening.logic.alerts)
        }
        #expect(await here.model.take(answer) == nil)
        await here.evening.settled()
        #expect(there.post.box.items.isEmpty)
        #expect(there.model.alerts == here.model.alerts)
        #expect(there.stands == here.stands)
        for minute in 1...60 {
            await there.pass(1, reading: 62)
            await here.pass(1, reading: 62)
            #expect(there.stands == here.stands, "after \(minute) min")
        }
    }

    @Test func aMuteEndsTheAlarmAndSaysUntilWhen() async throws {
        let w = await WristEvening()
        await w.low()
        #expect(w.ios.ringing.count == 1)
        let id = await w.press(.mute(.low, minutes: 30))
        #expect(w.ios.ringing.isEmpty)
        guard case .alerts(let bell)? = w.post.said[id] else {
            Issue.record("no answer")
            return
        }
        #expect(w.post.bell == bell)
        let side = try #require(bell.side(.low))
        guard case .muted(let until)? = side.quiet else {
            Issue.record("not muted")
            return
        }
        #expect(abs(until - w.now - 1800) < 60)
        #expect(bell.isAnyMuted(at: w.now) && !bell.isAllMuted(at: w.now))
        // a very low is of the same side, as on the iPhone
        await w.pass(1, reading: 50)
        #expect(w.ios.ringing.isEmpty)
    }

    @Test func repeatLessEndsTheAlarmAndTheAlertGoesOn() async {
        let w = await WristEvening()
        await w.low()
        await w.press(.repeatLess(.low))
        #expect(w.ios.ringing.isEmpty)
        #expect(w.bell.side(.low)?.isLess == true)
        #expect(w.bell.side(.low)?.every == 30)
        let before = w.ios.sounded.count
        for _ in 1...29 { await w.pass(1, reading: 64) }
        #expect(w.ios.sounded.count == before)
        for _ in 1...3 { await w.pass(1, reading: 64) }
        #expect(w.ios.sounded.count == before + 1)
        await w.press(.repeatAsUsual(.low))
        #expect(w.bell.side(.low)?.isLess == false)
        #expect(w.bell.side(.low)?.every == 5)
    }

    /// *Unmute* at a low that goes on rings at once, and nobody has heard that one yet.
    @Test func unmutedAtALowItRings() async {
        let w = await WristEvening()
        await w.low()
        await w.press(.mute(.low, minutes: 30))
        await w.pass(5, reading: 63)
        #expect(w.ios.ringing.isEmpty)
        await w.press(.unmute(.low))
        w.evening.pass(minutes: 0.1)
        #expect(w.ios.ringing.count == 1)
        #expect(w.bell.side(.low)?.quiet == nil)
    }

    /// Opened on the wrist: the alarm is silent, the alert is not answered.
    @Test func heardItRingsAgainAsEver() async {
        let w = await WristEvening()
        await w.low()
        await w.press(.heard(.low))
        #expect(w.ios.ringing.isEmpty)
        #expect(w.ios.delivered.values.map(\.title) == ["Low"])
        #expect(w.post.box.items.isEmpty && w.post.box.answers.isEmpty)
        let before = w.ios.sounded.count
        for _ in 1...6 { await w.pass(1, reading: 64) }
        #expect(w.ios.sounded.count == before + 1)
    }

    /// Nobody was near for two hours: more than one alarm of the plan rings on the iPhone, and one answer on the wrist ends them all.
    @Test(arguments: [WatchAct.What.heard(.noData), .repeatLess(.noData), .mute(.noData, minutes: 30)])
    func allThatIOSRangEndWithTheAnswer(_ what: WatchAct.What) async {
        let w = await WristEvening()
        var rules = w.model.alerts.rules
        rules[.noData].alarm = true
        #expect(await w.model.set(alerts: rules) == nil)
        await w.evening.read(120)
        w.evening.pass(minutes: 120)
        #expect(w.ios.ringing.count > 1)
        await w.press(what)
        #expect(w.ios.ringing.isEmpty)
    }

    /// The low is answered on the wrist as a very low comes, whose alarm is with iOS and hasn't sounded: it rings.
    @Test(arguments: [WatchAct.What.heard(.low), .repeatLess(.low)])
    func anAnswerToTheLowEndsNoVeryLowNobodyHeard(_ what: WatchAct.What) async {
        let w = await WristEvening(like: false)
        await w.evening.read(65)
        w.evening.pass(minutes: 1)
        await w.evening.read(50)
        #expect(w.ios.ringing.isEmpty)
        await w.press(what)
        w.evening.pass(minutes: 0.05)
        #expect(w.ios.ringing.values.map(\.title) == ["Very low"])
    }

    // MARK: on the way

    @Test func aLostAnswerAndBothWaysAtOnceMuteOnce() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        await w.press(.mute(.low, minutes: 30))
        let copy = w.air.lies
        let end = w.bell.side(.low)?.quiet
        #expect(w.post.box.waiting.count == 1)
        await w.pass(2, reading: 64)
        await w.deliver(copy)
        w.air.losesAnswer = false
        await w.post.send()
        #expect(w.bell.side(.low)?.quiet == end)
        #expect(w.post.box.items.isEmpty)
        // unmuted since: a copy of the first one changes nothing
        await w.press(.unmute(.low))
        await w.deliver(copy)
        #expect(w.bell.side(.low)?.quiet == nil)
    }

    @Test func aFewMinutesLateItEndsWhenItWouldHave() async {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        let at = w.now
        await w.press(.mute(.low, minutes: 30))
        await w.pass(6, reading: 64)
        #expect(w.bell.side(.low)?.quiet == nil)
        w.air.isNear = true
        await w.post.send()
        guard case .muted(let until)? = w.bell.side(.low)?.quiet else {
            Issue.record("not muted")
            return
        }
        #expect(abs(until - at - 1800) < 60)
    }

    @Test func tooLateItMutesNothing() async {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        await w.press(.mute(.low, minutes: 120))
        let copy = w.air.lies
        await w.pass(11, reading: 64)
        await w.post.send()
        // whether it arrived only the iPhone knows
        #expect(w.trouble == nil && w.post.box.answers.first?.isUnsure == true)
        // what lies with iOS comes all the same, and does nothing
        w.air.isNear = true
        await w.deliver(copy)
        #expect(w.bell.side(.low)?.quiet == nil)
        #expect(w.trouble == .refused(.tooLate))
        await w.post.send()
        #expect(w.bell.side(.low)?.quiet == nil)
        w.post.seen(w.post.box.answers[0].id)
        #expect(w.post.box.items.isEmpty)
    }

    /// It was done, both answers were lost, and the watch was away for ten minutes: it asks again, and nothing ends unasked.
    @Test func doneButNeverHeardOfItStaysDone() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        let id = await w.press(.mute(.low, minutes: 120))
        let end = w.bell.side(.low)?.quiet
        #expect(end != nil)
        w.air.isNear = false
        await w.pass(11, reading: 64)
        await w.post.send()
        #expect(w.post.box[id]?.isUnsure == true && w.trouble == nil && w.post.box.waiting.count == 1)
        // it is about an alert, and none of the log
        #expect(w.post.box.logWaiting.isEmpty && w.post.box.late(now: w.clock.now, isNear: false).isEmpty)
        let sounded = w.ios.sounded
        (w.air.isNear, w.air.losesAnswer) = (true, false)
        await w.post.send()
        #expect(w.post.said[id] == .alerts(w.bell) && w.post.box.items.isEmpty)
        w.evening.pass(minutes: 0.1)
        #expect(w.bell.side(.low)?.quiet == end && w.ios.sounded == sounded)
    }

    /// The iPhone did it from iOS's queue, and its *yes* lies there while the watch looks in the background.
    @Test func aYesThatIsReadLateFindsTheMuteAsItWas() async throws {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        let id = await w.press(.mute(.low, minutes: 120))
        let yes = await w.desk.take(try #require(w.air.lies), atOnce: false)
        await w.evening.settled()
        let end = w.bell.side(.low)?.quiet
        await w.pass(40, reading: 64)
        await w.post.send()
        w.post.hear(try #require(yes), asked: nil)
        await w.deliver()
        #expect(end != nil && w.bell.side(.low)?.quiet == end)
        #expect(w.post.box[id] == nil && w.trouble == nil)
    }

    /// Only *Cancel* takes it back.
    @Test func anAnswerNobodyHeardOfGoesWithCancel() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        let id = await w.press(.mute(.low, minutes: 120))
        w.air.isNear = false
        await w.pass(11, reading: 64)
        await w.post.send()
        #expect(w.post.undo(id, whose: w.whose))
        (w.air.isNear, w.air.losesAnswer) = (true, false)
        await w.post.send()
        #expect(w.bell.side(.low)?.quiet == nil && w.post.box.items.isEmpty)
    }

    /// It never arrived, and *Mute* was pressed again: the second one holds, and the first says nothing any more.
    @Test func pressedAgainTheNewOneHolds() async {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        await w.press(.mute(.low, minutes: 120))
        await w.pass(11, reading: 64)
        w.air.isNear = true
        await w.press(.mute(.low, minutes: 30))
        #expect(w.bell.isMuted(.low, at: w.now) && w.post.box.items.isEmpty)
    }

    /// *Repeat Less* chosen anew on the iPhone isn't the one that *Cancel* on the watch is about.
    @Test func whatWasChosenAnewOnTheIPhoneStaysWithCancel() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        let id = await w.press(.repeatLess(.low))
        await w.pass(1, reading: 64)
        #expect(await w.model.repeatAsUsual(.low) == nil)
        await w.pass(1, reading: 64)
        #expect(await w.model.repeatLess(.low) == nil)
        w.air.losesAnswer = false
        #expect(w.post.undo(id, whose: w.whose))
        await w.post.send()
        #expect(w.bell.side(.low)?.isLess == true && w.post.box.items.isEmpty)
    }

    /// What makes the alerts ring as ever is never taken back unasked.
    @Test func whatRingsMoreIsNotTakenBackByItself() async {
        let w = await WristEvening()
        await w.low()
        await w.press(.repeatLess(.low))
        w.air.losesAnswer = true
        await w.press(.repeatAsUsual(.low))
        w.air.isNear = false
        await w.pass(11, reading: 64)
        await w.post.send()
        (w.air.isNear, w.air.losesAnswer) = (true, false)
        await w.post.send()
        #expect(w.bell.side(.low)?.isLess == false)
    }

    /// The same act once more, after the iPhone was told otherwise: how it stands now, and the page goes by that.
    @Test func aRepeatedAnswerSaysHowItStandsNow() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        await w.press(.mute(.low, minutes: 30))
        let unmute = await w.press(.unmute(.low))
        #expect(w.bell.side(.low)?.quiet == nil)
        await w.pass(1, reading: 64)
        #expect(await w.model.mute(.low, minutes: 60) == nil)
        w.air.losesAnswer = false
        await w.post.send()
        guard case .alerts(let bell)? = w.post.said[unmute] else {
            Issue.record("no answer")
            return
        }
        #expect(bell == w.bell && bell.isMuted(.low, at: w.now) && !bell.isMuted(.all, at: w.now))
        #expect(!bell.isMuted(.high, at: w.now))
    }

    @Test func anOldStateSaysSinceWhen() {
        let bell = WatchBell(at: 1000, whose: "me")
        #expect(bell.asOf(isNear: true) == nil && bell.asOf(isNear: false) == 1000)
    }

    /// By iOS's queue, from a watch whose clock goes ahead: hours later it would pass for one of now.
    @Test func oneFromTheFutureIsRefused() async throws {
        let w = await WristEvening()
        await w.low()
        func late(by seconds: TimeInterval) async throws -> [WatchSaid.Outcome] {
            let act = WatchAct(at: w.now + seconds, whose: w.whose, what: .mute(.low, minutes: 30))
            let answer = await w.desk.take(try WatchParcel(sent: w.now, acts: [act]).packed(), atOnce: false)
            guard case .value(let said) = WatchBytes.read(answer ?? Data(), as: WatchSaid.self) else { return [] }
            return said.words.map(\.outcome)
        }
        #expect(try await late(by: 3600) == [.refused(.tooLate)])
        #expect(w.bell.side(.low)?.quiet == nil)
        // some seconds are no other clock
        #expect(try await late(by: 30) != [.refused(.tooLate)])
        #expect(w.bell.side(.low)?.quiet != nil)
    }

    /// The child's alert is up on the wrist, and the iPhone shows one's own glucose by now.
    @Test func muteUnderAnAlertIsForThePersonWhoseItWas() async throws {
        let w = await WristEvening()
        await w.low()
        let content = try #require(w.ios.delivered.values.first { $0.title == "Low" })
        let note = WristNote(title: content.title, body: content.body, info: content.userInfo, at: w.clock.now)
        let other = WatchBell(at: w.now, whose: "somebody else")
        #expect(note.whose(other) == w.whose)
        #expect(note.whose(nil) == w.whose)
        #expect(WristNote(title: "Low", body: "", info: [:], at: w.clock.now).whose(other) == "somebody else")
        // the way round: refused, and never pressed again for the one who is shown now
        let id = w.post.press(.mute(.low, minutes: 30), whose: note.whose(other).map { $0 + " of before" })
        await w.post.send()
        #expect(w.post.box[id ?? ""]?.trouble == .refused(.otherLog))
        #expect(!WatchSaid.Refusal.otherLog.canTryAgain && WatchSaid.Refusal.tooLate.canTryAgain)
        #expect(w.bell.side(.low)?.quiet == nil)
    }

    @Test func takenBackOnItsWayItNeverHolds() async {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        let id = await w.press(.mute(.low, minutes: 30))
        let copy = w.air.lies
        let sounded = w.ios.sounded
        #expect(w.post.undo(id, whose: w.whose))
        w.air.isNear = true
        await w.post.send()
        await w.deliver(copy)
        #expect(w.post.box.items.isEmpty)
        #expect(w.bell.side(.low)?.quiet == nil)
        // and it rang nothing for it
        #expect(w.ios.sounded == sounded)
    }

    @Test func takenBackAfterItWasDoneAlsoWhenThatWasNotHeard() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        let id = await w.press(.mute(.low, minutes: 30))
        #expect(w.bell.side(.low)?.quiet != nil)
        w.air.losesAnswer = false
        #expect(w.post.undo(id, whose: w.whose))
        await w.post.send()
        #expect(w.bell.side(.low)?.quiet == nil)
        #expect(w.post.box.items.isEmpty)
    }

    @Test func anotherMuteSinceStaysWhenTheFirstIsTakenBack() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        let id = await w.press(.mute(.low, minutes: 30))
        w.air.losesAnswer = false
        await w.pass(1, reading: 64)
        #expect(await w.model.mute(.low, minutes: 120) == nil)
        let end = w.bell.side(.low)?.quiet
        #expect(w.post.undo(id, whose: w.whose))
        await w.post.send()
        #expect(w.bell.side(.low)?.quiet == end)
    }

    @Test func answeredOnTheIPhoneMeanwhileThatHolds() async {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        await w.press(.mute(.low, minutes: 120))
        await w.pass(2, reading: 64)
        #expect(await w.model.mute(.low, minutes: 15) == nil)
        #expect(await w.model.unmute(.low) == nil)
        w.air.isNear = true
        await w.post.send()
        #expect(w.trouble == .refused(.changed))
        #expect(w.bell.side(.low)?.quiet == nil)
    }

    /// Two of the watch's own in one parcel: the second isn't refused because of the first.
    @Test func theLaterOneOfTwoHolds() async {
        let w = await WristEvening()
        await w.low()
        w.air.isNear = false
        await w.press(.mute(.low, minutes: 30))
        await w.pass(1, reading: 64)
        await w.press(.unmute(.low))
        w.air.isNear = true
        await w.post.send()
        #expect(w.post.box.items.isEmpty)
        #expect(w.bell.side(.low)?.quiet == nil)
        // one that never left isn't sent at all
        let first = w.post.press(.mute(.low, minutes: 30), whose: w.whose)
        _ = w.post.press(.mute(.low, minutes: 60), whose: w.whose)
        #expect(!w.post.box.items.contains { $0.id == first })
    }

    @Test func iOSEndedSukraraInBetween() async {
        let w = await WristEvening()
        await w.low()
        w.air.losesAnswer = true
        await w.press(.mute(.low, minutes: 30))
        let copy = w.air.lies
        #expect(await w.model.unmute(.low) == nil)
        let again = WatchDesk(
            app: .init(w.evening.logic, w.model), clock: w.clock, paths: w.evening.paths, patience: 120)
        _ = await again.take(copy ?? Data(), atOnce: false)
        #expect(w.bell.side(.low)?.quiet == nil)
    }

    @Test func theAlertsOfAnotherPersonStayAsTheyAre() async {
        let w = await WristEvening()
        await w.low()
        let id = w.post.press(.mute(.low, minutes: 30), whose: "somebody else")
        await w.post.send()
        #expect(w.post.box[id ?? ""]?.trouble == .refused(.otherLog))
        #expect(w.bell.side(.low)?.quiet == nil)
        #expect(w.ios.ringing.count == 1)
    }

    @Test(arguments: [
        WatchAct.What.mute(.low, minutes: 0), .mute(.low, minutes: 721), .mute(.low, minutes: -5),
        .mute(.all, minutes: 1441),
        .repeatLess(.all), .repeatAsUsual(.all),
    ])
    func whatCantBeChangesNothing(what: WatchAct.What) async {
        let w = await WristEvening()
        await w.low()
        await w.press(what)
        #expect(w.trouble == .refused(.notPossible))
        #expect(w.ios.ringing.count == 1)
        #expect(w.bell.all == nil && w.bell.side(.low)?.quiet == nil)
    }

    // MARK: what the watch is told

    @Test func theBellSaysWhatHolds() async {
        let w = await WristEvening()
        await w.evening.read(110)
        #expect(w.bell.isOn && w.bell.sides.isEmpty && !w.bell.isAnyMuted(at: w.now))
        #expect(w.bell.lengths == AlertLimits.mutePresets && w.bell.allLengths == AlertLimits.muteAllPresets)
        await w.press(.mute(.all, minutes: 0))
        #expect(w.bell.all == .untilTurnedOff)
        await w.press(.unmute(.all))
        #expect(w.bell.all == nil)
        await w.low()
        #expect(w.bell.side(.low) == .init(side: .low, kind: "low", isUp: true, every: 5, canLess: true))
        await w.evening.log(.carbs, 15)
        guard case .afterCarbs? = w.bell.side(.low)?.quiet else {
            Issue.record("carbs mute lows")
            return
        }
        var rules = w.model.alerts.rules
        rules.on = false
        #expect(await w.model.set(alerts: rules) == nil)
        #expect(!w.bell.isOn && w.bell.sides.isEmpty && w.bell.isAnyMuted(at: w.now))
    }

    @Test func anOlderWordOnTheAlertsChangesNothing() {
        let post = WatchPost(file: WatchOutboxFile(folder: nil), line: nil)
        post.hear(WatchBell(at: 20, whose: "me", all: .untilTurnedOff))
        post.hear(WatchBell(at: 10, whose: "me"))
        #expect(post.bell?.all == .untilTurnedOff)
        // another person's only with their card
        post.hear(WatchBell(at: 25, whose: "you"))
        #expect(post.bell?.whose == "me")
        post.hear(WatchBell(at: 5, whose: "you"), isMessage: true)
        #expect(post.bell?.whose == "you")
    }

    // MARK: what the notification carries

    @Test func anAlertCarriesItsCardAndIsSmall() async throws {
        let w = await WristEvening()
        for i in 0..<200 {
            await w.evening.tell([.readings([Reading(t: w.clock.now, mgdl: 150 - i / 3, sensorRate: -0.4)])])
            w.clock.advance(by: 60)
        }
        await w.low()
        let content = try #require(w.ios.delivered.values.first { $0.title == "Low" })
        let note = WristNote(title: content.title, body: content.body, info: content.userInfo, at: w.clock.now)
        #expect(note.side == .low && note.kind == "low" && note.offersCarbs)
        let card = try #require(note.card)
        #expect(card.data.latest?.v == 64)
        #expect(card.name == nil && card.data.marks.isEmpty)
        #expect((30...40).contains(card.data.readings.count))
        #expect(note.alert?.whose == w.whose)
        let bytes = try #require(content.userInfo[WristAlert.key] as? Data)
        #expect(bytes.count < 3500, "\(bytes.count) bytes")
        #expect(PropertyListSerialization.propertyList(content.userInfo, isValidFor: .binary))
        // those to come have it too, each with its own kind
        #expect(!w.ios.toCome.isEmpty)
        for one in w.ios.toCome.values.map(\.request.content) where one.userInfo[Notifier.firingKey] != nil {
            let next = WristNote(title: one.title, body: one.body, info: one.userInfo, at: w.clock.now)
            #expect(next.alert != nil && next.kind != nil)
            #expect((next.card == nil) == (next.kind == "no_data"))
        }
    }

    /// Nobody here has a watch: an alert is what it was before there was one.
    @Test func withoutAWatchAnAlertCarriesNothing() async {
        let w = await WristEvening()
        w.hasWatch = false
        await w.pass(1, reading: 110)
        await w.low()
        let all = w.ios.delivered.values.map(\.userInfo) + w.ios.toCome.values.map(\.request.content.userInfo)
        #expect(all.count > 3)
        #expect(!all.contains { $0[WristAlert.key] != nil || $0[WristAlert.kindKey] != nil })
        w.hasWatch = true
        await w.pass(1, reading: 63)
        #expect(w.ios.delivered.values.contains { $0.userInfo[WristAlert.key] != nil })
    }

    /// Should iOS take nothing that carries so much: each ring is there all the same, now and later.
    @Test func whatIOSRefusesRingsWithoutIt() async {
        let (w, plain) = (await WristEvening(), await WristEvening())
        w.ios.refusesKey = WristAlert.key
        plain.hasWatch = false
        for one in [w, plain] {
            await one.pass(1, reading: 110)
            await one.low()
        }
        #expect(!w.ios.toCome.isEmpty && w.stands == plain.stands)
        for _ in 1...12 {
            await w.pass(1, reading: 63)
            await plain.pass(1, reading: 63)
        }
        #expect(w.stands == plain.stands)
    }

    @Test func withoutItTheWordsStand() {
        var note = WristNote(title: "Low", body: "64 mg/dL ↘", info: ["side": "low"], at: .now)
        #expect(note.card == nil && !note.offersCarbs && note.side == .low)
        note = WristNote(title: "Low", body: "", info: ["side": "low", WristAlert.key: Data([9, 1, 2])], at: .now)
        #expect(note.alert == nil)
    }

    /// The two apps name the same things: the watch has no part of the rules.
    @Test func theNamesAreTheIPhones() {
        #expect(Set(WatchAct.Side.allCases.map(\.rawValue)) == Set(AlertSide.allCases.map(\.rawValue) + ["all"]))
        typealias Name = WristNote.Name
        #expect(Name.side == Notifier.sideKey && Name.category == AlertNotificationIDs.alertCategory)
        #expect(Name.treatment == AlertNotificationIDs.treatmentAction && Name.typed == QuickLog.typedAction)
        #expect(
            Name.less == AlertNotificationIDs.remindLessAction && Name.usual == AlertNotificationIDs.remindAsUsualAction
        )
        #expect(Name.mute == AlertNotificationIDs.muteAction)
        // the wrist's own *Mute* and *Repeat*: should one come to the iPhone, it does nothing there
        for own in [WristNote.Answer.less, .usual, .mute] {
            let does = Notifier.action(actionID: own.id, side: "low", typed: nil, settings: AlertSettings())
            #expect(does == nil, "\(own)")
        }
        #expect(Set(WristNote.Answer.allCases.map(\.id)).count == 4)
        let all = QuickLog.categories(with: Notifier.categories(AlertText(language: .en)))
        let alerts = all.filter {
            $0.identifier == Name.category || $0.identifier.hasPrefix(Name.category + ".")
        }
        #expect(Set(alerts.map(\.identifier)) == Set(WristNote.categories))
        for one in alerts {
            let answers = WristNote.answers(one.actions.map(\.identifier))
            #expect(answers.last == .mute)
            #expect(one.identifier.contains(".treatment") == (answers.first == .treatment))
            #expect(answers.contains(.less) || answers.contains(.usual) || one.identifier.contains("muteOnly"))
        }
    }

    /// The watch, the widgets and the Live Activity are told once the alert is with iOS.
    @Test func anAlertIsPostedBeforeAnybodyElseHearsOfTheReading() async {
        let outside = ShownOutside()
        let world = LiveWorld(outside: outside)
        await world.start()
        await world.reading(110)
        var heard: [Bool] = []
        outside.told = { facts in
            if facts.newest?.mgdl == 62 { heard.append(world.notifier.rang.contains { $0.contains("low") }) }
        }
        await world.reading(62)
        #expect(!heard.isEmpty && heard.allSatisfy(\.self))
    }
}
