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

/// The way between the two: a test says whether they are near and what gets lost, and brings what lies with iOS.
private final class Air: WatchCarrying {
    var isNear = true
    var losesAnswer = false
    var lies: Data?
    private(set) var asked = 0
    /// While the iPhone answers.
    var during: () async -> Void = {}
    var phone: (Data, Bool) async -> Data? = { _, _ in nil }

    func ask(_ parcel: Data) async -> Data? {
        guard isNear else { return nil }
        asked += 1
        let answer = await phone(parcel, true)
        await during()
        return losesAnswer ? nil : answer
    }
    func leave(_ parcel: Data?) { lies = parcel }
}

/// A watch and the real hub, its log and its rules.
@MainActor private final class WristWorld {
    let world = LiveWorld()
    let air = Air()
    private(set) var model: AppModel
    private(set) var desk: WatchDesk
    private(set) var post: WatchPost
    private(set) var notes: [String: UNMutableNotificationContent] = [:]
    /// How the watch's clock goes otherwise (s).
    var skew: TimeInterval = 0

    init() {
        model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { [clock = world.clock] in clock.now }
        (desk, post) = (Self.none(world), WatchPost(file: WatchOutboxFile(folder: nil), line: nil))
        startPhone()
        startWatch()
    }

    private static func none(_ world: LiveWorld) -> WatchDesk {
        WatchDesk(
            app: .init(world.logic, AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone())), clock: world.clock,
            paths: SukraraPaths(home: world.home))
    }

    private func startPhone() {
        desk = WatchDesk(
            app: .init(world.logic, model), clock: world.clock, paths: SukraraPaths(home: world.home), patience: 120
        ) { [weak self] id, content in self?.notes[id] = content }
        air.phone = { [weak self] in await self?.desk.take($0, atOnce: $1) }
    }
    func startWatch() {
        try? FileManager.default.createDirectory(at: world.home, withIntermediateDirectories: true)
        post = WatchPost(file: WatchOutboxFile(folder: world.home), line: air) { [weak self] in
            guard let self else { return .now }
            return world.clock.now.addingTimeInterval(skew)
        }
    }

    func start(_ source: SourceFacts = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)) async {
        await world.logic.settled()
        await world.tell(.source(source))
        await world.tell(.history("me"))
    }

    /// iOS ended Sukrara and starts it again; `forgets`: before it had written down what it did.
    func endPhone(forgets: Bool = false) async {
        if forgets { try? FileManager.default.removeItem(at: ledger) }
        world.endAndMakeAgain()
        model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { [clock = world.clock] in clock.now }
        startPhone()
        await world.logic.settled()
    }
    private var ledger: URL { SukraraPaths(home: world.home).appSupport.appending(path: "watch-acts.json") }

    var whose: String? { WatchOffer.whose(model.glucose.history) }
    var log: [String] { model.treatments.map(Words.treatment) }

    @discardableResult func press(_ kind: Treatment.Kind, _ amount: Double, ago: TimeInterval = 0) async -> String {
        let id = post.log(kind, amount, ago: ago, whose: whose)
        await post.send()
        return id ?? ""
    }
    /// The iPhone's message, with these entries on its card.
    func message(_ ids: [String], whose: String? = nil) -> WatchMessage {
        let now = world.clock.now.timeIntervalSince1970
        let marks = ids.map { GraphMark(t: now, k: "rapid", a: 1, id: $0) }
        let card = WidgetSnapshot(
            writtenAt: now, data: CardData(readings: [], marks: marks, now: now), config: GraphConfig(), unit: .mgdl)
        return WatchMessage(count: 1, sent: now, card: card, log: WatchLogging(whose: whose ?? self.whose))
    }

    /// iOS brings what lies with it.
    func deliver(_ parcel: Data? = nil) async {
        guard let parcel = parcel ?? air.lies else { return }
        if let answer = await desk.take(parcel, atOnce: false) { post.hear(answer, asked: nil) }
    }
    func forgetNotes() { notes = [:] }
    func keepNote(_ id: String) { notes[WatchDesk.id + "." + id] = UNMutableNotificationContent() }
    func undo(_ id: String) async {
        #expect(post.undo(id, whose: whose))
        await post.send()
    }
}

@MainActor @Suite struct WatchLogTests {
    /// How the page after the press has it.
    private func after(_ id: String, _ w: WristWorld) -> WatchAfter {
        .of(id, box: w.post.box, said: w.post.said[id], isAsking: false, since: 9)
    }

    /// The iPhone's card says that it is there before its answer does, or in its place: whatever it said before is over.
    @Test(arguments: ["later", "pens", "refused"]) func aSavedDoseIsNeverSaidToBeGone(before: String) async {
        let w = WristWorld()
        await w.start()
        switch before {
        case "later": w.world.desk.takes = .failure(.offline)
        case "pens":
            var pen = w.world.entry(.rapid, 4, minutesAgo: 10)
            pen.pen = "ABC123"
            pen.pd = [Treatment.PenDose(t: pen.t, a: 4)]
            _ = await w.world.logic.log([pen])
        default: w.world.desk.takes = .failure(.notAllowed)
        }
        let id = await w.press(.rapid, 4)
        #expect(w.post.box[id] != nil)
        w.world.desk.takes = nil
        w.air.losesAnswer = true
        if before == "pens" { w.post.logAnyway(id) }
        if before == "refused" { w.post.again(id) }
        await w.post.send()
        #expect(w.model.treatments.contains { $0.id == id })
        w.post.hear(w.message([id]), asked: nil)
        #expect(w.post.box.items.isEmpty)
        #expect(after(id, w) == .saved(isSent: false, quiet: nil))
    }

    /// The wrist was lowered with the answer on its way, and the app woke five minutes later: that is no other clock.
    @Test func aLateAnswerDoesNotMoveTheClock() async {
        let w = WristWorld()
        await w.start()
        w.air.during = { [world = w.world] in world.clock.advance(by: 300) }
        await w.press(.carbs, 20)
        #expect(w.post.box.lead == 0)
        w.air.during = {}
        // nor a message that nobody asked for, or that waited
        let old = w.message([])
        w.world.clock.advance(by: 300)
        w.post.hear(old, asked: nil)
        w.post.hear(old, asked: w.world.clock.now.addingTimeInterval(-300))
        #expect(w.post.box.lead == 0)
        await w.press(.rapid, 2)
        #expect(w.model.treatments.first { $0.k == .rapid }?.t == Int64(w.world.clock.now.timeIntervalSince1970))
        // one that it asked for just now does
        w.skew = 60
        w.post.hear(w.message([]), asked: w.world.clock.now.addingTimeInterval(58))
        #expect(w.post.box.lead == -60)
    }

    /// iOS's copy overtakes the straight answer: nobody could tell that its clock goes otherwise.
    @Test(arguments: [-900.0, 900]) func iOSsCopyIsNeverSavedAtAWrongTime(skew: TimeInterval) async {
        let w = WristWorld()
        await w.start()
        w.skew = skew
        let straight = w.air.phone
        w.air.phone = { [weak w] data, atOnce in
            await w?.deliver()
            return await straight(data, atOnce)
        }
        await w.press(.rapid, 2)
        await w.deliver()
        #expect(w.model.treatments.map(\.t) == [Int64(w.world.clock.now.timeIntervalSince1970)])
        #expect(w.post.box.items.isEmpty && w.air.lies == nil)
    }

    /// Its log can't be reached, though the iPhone is near and answers.
    @Test func whatIsNotSavedSaysSoWithTheIPhoneNear() async {
        let w = WristWorld()
        await w.start()
        func late(isNear: Bool = true) -> [String] {
            w.post.box.late(now: w.world.clock.now, isNear: isNear).map(\.id)
        }
        w.world.desk.takes = .failure(.offline)
        let id = await w.press(.rapid, 3)
        #expect(late().isEmpty && late(isNear: false) == [id])
        w.world.clock.advance(by: 30)
        #expect(late() == [id])
        #expect(WatchOutbox.pending(w.post.box.late(now: w.world.clock.now)) == [id])
        // on the iPhone after a while, once, and without the watch asking again
        await w.desk.remind()
        #expect(w.notes.isEmpty)
        w.world.clock.advance(by: 600)
        await w.desk.remind()
        let note = w.notes[WatchDesk.id + "." + id]
        #expect(note?.title == "Not saved yet: 3u rapid insulin" && note?.sound == nil)
        // it still comes by itself: typed here too, it would be there twice
        #expect(note?.body.contains("Don't log it here too") == true)
        w.forgetNotes()
        await w.post.send()
        await w.desk.remind()
        #expect(w.notes.isEmpty)
        w.keepNote(id)
        w.world.desk.takes = nil
        await w.post.send()
        #expect(w.notes.isEmpty && late().isEmpty && late(isNear: false).isEmpty)
    }

    /// One act that this version can't read takes no other with it, and it is said until somebody has seen it.
    @Test func anOutboxThatCantBeReadIsKeptAsideAndSaid() async throws {
        let w = WristWorld()
        await w.start()
        w.air.isNear = false
        let first = await w.press(.rapid, 4)
        let other = await w.press(.carbs, 30)
        #expect(!w.post.box.hasUnread)
        let file = w.world.home.appending(path: "watch.outbox")
        func aside() throws -> [URL] {
            try FileManager.default.contentsOfDirectory(at: w.world.home, includingPropertiesForKeys: nil)
                .filter { $0.lastPathComponent.hasPrefix("watch.outbox.") }
        }
        let good = try String(contentsOf: file, encoding: .utf8)
        try good.replacing("\"k\":\"rapid\"", with: "\"k\":\"nasal\"").write(
            to: file, atomically: true, encoding: .utf8)
        w.startWatch()
        #expect(w.post.box.items.map(\.id) == [other] && w.post.box.hasUnread)
        #expect(try aside().count == 1)
        #expect(try String(contentsOf: #require(aside().first), encoding: .utf8).contains(first))
        w.startWatch()
        #expect(w.post.box.items.map(\.id) == [other] && w.post.box.hasUnread)
        #expect(try aside().count == 1)
        w.post.sawUnread()
        w.startWatch()
        #expect(w.post.box.items.map(\.id) == [other] && !w.post.box.hasUnread)
        // nothing of it
        for one in try aside() { try FileManager.default.removeItem(at: one) }
        try Data("}".utf8).write(to: file)
        w.startWatch()
        #expect(w.post.box.items.isEmpty && w.post.box.hasUnread)
        #expect(try aside().count == 1)
    }

    @Test func aDoseIsInTheLogOnceAndQuietsItsAlert() async {
        let w = WristWorld()
        await w.start()
        await w.world.reading(62)
        #expect(w.model.ringing == [.low])
        let id = await w.press(.carbs, 15)
        #expect(w.log == ["15g carbs"])
        #expect(w.model.treatments.first?.id == id)
        #expect(w.model.ringing.isEmpty)
        #expect(w.post.box.items.isEmpty)
        #expect(w.air.lies == nil)
        let now = w.world.clock.now.timeIntervalSince1970
        guard case .saved(let entry, false, let quiet)? = w.post.said[id] else {
            Issue.record("not said")
            return
        }
        #expect(entry == .init(k: .carbs, a: 15, t: Int64(now)))
        #expect(quiet?.highs == nil && quiet.flatMap(\.lows) == TimeInterval(Int64(now)) + 15 * 60)
    }

    @Test func aLostAnswerAndBothWaysAtOnceSaveOneEntry() async {
        let w = WristWorld()
        await w.start()
        w.air.losesAnswer = true
        await w.press(.rapid, 3.5)
        let copy = w.air.lies
        #expect(w.log == ["3.5u rapid insulin"])
        #expect(w.post.box.waiting.count == 1)
        w.world.clock.advance(by: 40)
        async let one: Void = w.deliver(copy)
        async let two: Void = w.post.send()
        _ = await (one, two)
        w.air.losesAnswer = false
        await w.post.send()
        #expect(w.log == ["3.5u rapid insulin"])
        #expect(w.post.box.items.isEmpty)
    }

    @Test func theIPhonesOwnMessageSettlesWhatItsAnswerDidNot() async {
        let w = WristWorld()
        await w.start()
        w.air.losesAnswer = true
        let id = await w.press(.long, 18)
        w.post.hear(w.message(["another"]), asked: nil)
        #expect(w.post.box.waiting.count == 1)
        w.post.hear(w.message([id]), asked: nil)
        #expect(w.post.box.items.isEmpty)
    }

    @Test func aSavedDoseStaysOnTheWatchUntilTheIPhoneShowsIt() async {
        let w = WristWorld()
        await w.start()
        func shown() -> [String] { w.post.box.shown(on: [], whose: w.whose).map(\.id) }
        let id = await w.press(.rapid, 4)
        #expect(w.post.box.items.isEmpty)
        #expect(shown() == [id])
        // a card made before the dose, on its way for a while
        w.post.hear(w.message([]), asked: nil)
        #expect(shown() == [id])
        w.startWatch()
        #expect(shown() == [id])
        w.post.hear(w.message([id]), asked: nil)
        #expect(shown().isEmpty)
        // one that was deleted there meanwhile goes with the next card
        let other = await w.press(.rapid, 2)
        #expect(shown() == [other])
        w.world.clock.advance(by: 120)
        w.post.hear(w.message([id]), asked: nil)
        #expect(shown().isEmpty)
        // what was taken back is gone at once
        let third = await w.press(.rapid, 3)
        await w.undo(third)
        #expect(w.post.box.shown(on: w.message([third]).card!.data.marks, whose: w.whose).isEmpty)
    }

    @Test func whatWaitsIsOnNobodyElsesCard() async {
        let w = WristWorld()
        await w.start()
        w.air.isNear = false
        await w.press(.rapid, 4)
        #expect(w.post.box.shown(on: [], whose: "somebody else").isEmpty)
        w.air.isNear = true
        await w.post.send()
        #expect(w.post.box.shown(on: [], whose: "somebody else").isEmpty)
        w.post.hear(w.message([], whose: "somebody else"), asked: nil)
        #expect(w.post.box.settled.isEmpty)
    }

    @Test func undoneBeforeItWentOutNothingGoes() async {
        let w = WristWorld()
        await w.start()
        let id = w.post.log(.rapid, 4, whose: w.whose)!
        #expect(w.post.undo(id, whose: w.whose))
        await w.post.send()
        #expect(w.air.asked == 0)
        #expect(w.post.box.items.isEmpty)
        #expect(w.log.isEmpty)
    }

    @Test func undoneOnItsWayItIsNeverSavedHoweverLateItComes() async {
        let w = WristWorld()
        await w.start()
        w.air.isNear = false
        let id = await w.press(.rapid, 4)
        let copy = w.air.lies
        w.air.isNear = true
        await w.undo(id)
        #expect(w.post.box.items.isEmpty)
        await w.deliver(copy)
        await w.endPhone()
        await w.deliver(copy)
        #expect(w.log.isEmpty)
    }

    @Test func undoneAfterItWasSavedAlsoWhenThatAnswerIsLost() async {
        let w = WristWorld()
        await w.start()
        let id = await w.press(.rapid, 4)
        #expect(w.log.count == 1)
        w.air.losesAnswer = true
        await w.undo(id)
        #expect(w.log.isEmpty)
        w.air.losesAnswer = false
        await w.post.send()
        #expect(w.post.box.items.isEmpty)
        #expect(w.log.isEmpty)
    }

    @Test func deletedOnTheIPhoneItDoesNotComeBack() async {
        let w = WristWorld()
        await w.start()
        w.air.losesAnswer = true
        await w.press(.carbs, 30)
        let copy = w.air.lies
        #expect(await w.model.delete(w.model.treatments[0]) == nil)
        await w.endPhone(forgets: true)
        await w.deliver(copy)
        #expect(w.log.isEmpty)
        #expect(w.post.box.items.isEmpty)
    }

    @Test func awayForHoursItKeepsItsTime() async {
        let w = WristWorld()
        await w.start()
        w.air.isNear = false
        let at = Int64(w.world.clock.now.timeIntervalSince1970)
        await w.press(.rapid, 3.5)
        #expect(w.post.box.shown(on: [], whose: w.whose).map(\.a) == [3.5])
        w.world.clock.advance(by: 5 * 3600)
        w.startWatch()
        #expect(w.post.box.waiting.count == 1)
        w.air.isNear = true
        await w.post.send()
        #expect(w.model.treatments.map(\.t) == [at])
        #expect(w.post.box.items.isEmpty)
    }

    @Test(arguments: [-900.0, 900]) func aWatchWhoseClockGoesOtherwise(skew: TimeInterval) async {
        let w = WristWorld()
        await w.start()
        w.skew = skew
        await w.press(.rapid, 2)
        #expect(w.model.treatments.map(\.t) == [Int64(w.world.clock.now.timeIntervalSince1970)])
        #expect(w.post.box.lead == -skew)
        #expect(w.post.box.items.isEmpty)
    }

    @Test func endedInTheMiddleOnBothSides() async {
        let w = WristWorld()
        await w.start()
        w.air.losesAnswer = true
        await w.press(.rapid, 3.5)
        await w.endPhone(forgets: true)
        w.startWatch()
        w.air.losesAnswer = false
        await w.post.send()
        #expect(w.log == ["3.5u rapid insulin"])
        #expect(w.post.box.items.isEmpty)
    }

    @Test func anotherVersionIsNotReadAndNothingIsLost() async {
        let w = WristWorld()
        await w.start()
        w.air.phone = { _, _ in Data([UInt8(WatchMessage.version + 1)]) }
        await w.press(.rapid, 3.5)
        #expect(w.post.other == WatchMessage.version + 1)
        #expect(w.post.box.waiting.count == 1)
        let answer = await w.desk.take(Data([UInt8(WatchMessage.version + 1), 1, 2]), atOnce: true)
        #expect(answer == WatchBytes.version)
        #expect(w.log.isEmpty)
    }

    @Test func whoOnlyFollowsLogsNothingUntilTheyLetThem() async {
        let w = WristWorld()
        await w.start(SourceFacts(person: .theirs, kind: .sukrara))
        await w.world.tell(.link(LinkFacts(state: .following, name: "Ana", canWrite: false)))
        let id = await w.press(.rapid, 3)
        #expect(w.log.isEmpty)
        #expect(w.post.box[id]?.trouble == .refused(.notAllowed(name: "Ana")))
        #expect(WatchOffer.of(w.model).no == .notAllowed(name: "Ana"))
        #expect(!WatchOffer.of(w.model).inOneTap)
        await w.world.tell(.link(LinkFacts(state: .following, name: "Ana", canWrite: true)))
        w.post.again(id)
        await w.post.send()
        #expect(w.log == ["3u rapid insulin"])
        #expect(w.model.treatments.first?.o == .follower)
        guard case .saved(_, isSent: true, _)? = w.post.said[id] else {
            Issue.record("their phone has it first")
            return
        }
    }

    @Test func anotherPersonsLogTakesNothing() async {
        let w = WristWorld()
        await w.start()
        w.air.isNear = false
        let id = await w.press(.rapid, 3)
        await w.world.tell(.history("somebody else"))
        w.world.clock.advance(by: 3600)
        w.air.isNear = true
        await w.post.send()
        #expect(w.log.isEmpty)
        #expect(w.post.box[id]?.trouble == .refused(.otherLog))
        // whoever pressed it believes that it is saved
        #expect(w.notes[WatchDesk.id + "." + id]?.title == "Not saved: 3u rapid insulin")
        #expect(w.notes[WatchDesk.id + "." + id]?.sound == nil)
        await w.undo(id)
        #expect(w.notes[WatchDesk.id + "." + id] == nil)
    }

    @Test func aPensDoseIsAskedAboutFirst() async {
        let w = WristWorld()
        await w.start()
        var pen = w.world.entry(.rapid, 4, minutesAgo: 10)
        pen.pen = "ABC123"
        pen.pd = [Treatment.PenDose(t: pen.t, a: 4)]
        _ = await w.world.logic.log([pen])
        let id = await w.press(.rapid, 4)
        #expect(w.log.count == 1)
        #expect(w.post.box[id]?.trouble == .pens([.init(id: pen.id, a: 4, t: pen.t)]))
        await w.post.send()
        #expect(w.log.count == 1)
        w.post.logAnyway(id)
        await w.post.send()
        #expect(w.log.count == 2)
        #expect(w.post.box.items.isEmpty)
    }

    @Test func whatTheFormWouldNotTakeIsNotSaved() async {
        let w = WristWorld()
        await w.start()
        for (kind, amount) in [(Treatment.Kind.rapid, 100.5), (.rapid, 0), (.rapid, 1.25), (.carbs, 501), (.note, 1)] {
            let id = await w.press(kind, amount)
            #expect(w.post.box[id]?.trouble == .refused(.notPossible))
        }
        let old = await w.press(.rapid, 1, ago: 8 * 86_400)
        #expect(w.post.box[old]?.trouble == .refused(.notPossible))
        #expect(w.log.isEmpty)
    }

    @Test func aSiteThatIsAwayGetsItLaterAsTheSameEntry() async {
        let w = WristWorld()
        await w.start()
        w.world.desk.takes = .failure(.offline)
        let id = await w.press(.rapid, 3)
        #expect(w.post.box.waiting.map(\.id) == [id])
        w.world.desk.takes = nil
        await w.post.send()
        #expect(w.model.treatments.map(\.id) == [id])
        #expect(Set(w.world.desk.logged.flatMap { $0 }.map(\.id)) == [id])
    }

    @Test func correctedAndDeletedAndBothTakenBack() async {
        let w = WristWorld()
        await w.start()
        let entry = w.world.entry(.rapid, 4, minutesAgo: 30)
        _ = await w.world.logic.log([entry])
        let was = WatchAct.Entry(entry)
        var to = was
        to.a = 5
        let edit = w.post.press(.edit(entry.id, was: was, to: to), whose: w.whose)!
        await w.post.send()
        #expect(w.log == ["5u rapid insulin"])
        // as it was seen before that: another one by now
        let late = w.post.press(.delete(entry.id, was: was), whose: w.whose)!
        await w.post.send()
        #expect(w.post.box[late]?.trouble == .refused(.changed))
        #expect(w.log == ["5u rapid insulin"])
        await w.undo(edit)
        #expect(w.log == ["4u rapid insulin"])
        let gone = w.post.press(.delete(entry.id, was: was), whose: w.whose)!
        await w.post.send()
        #expect(w.log.isEmpty)
        await w.undo(gone)
        #expect(w.log == ["4u rapid insulin"])
    }

    @Test func undoLeavesWhatWasCorrectedSince() async {
        let w = WristWorld()
        await w.start()
        let id = await w.press(.rapid, 4)
        var other = w.model.treatments[0]
        other.a = 6
        #expect(await w.model.edit(w.model.treatments[0], to: other) == nil)
        await w.undo(id)
        #expect(w.log == ["6u rapid insulin"])
        #expect(w.post.box.troubles.map(\.trouble) == [.refused(.changed)])
    }

    @Test func whatTheDiskDoesNotTakeWasNotPressed() {
        let post = WatchPost(file: WatchOutboxFile(folder: nil), line: Air())
        #expect(post.log(.rapid, 4, whose: "me") == nil)
        #expect(post.box.items.isEmpty)
    }

    @Test func theOfferIsTheLastAndTheUsualOnes() {
        let now: Int64 = 1_800_000_000
        func entry(_ k: Treatment.Kind, _ a: Double, _ hours: Int64) -> Treatment {
            Treatment(id: "\(k) \(hours)", k: k, a: a, t: now - hours * 3600, u: 0, o: .phone)
        }
        let log = [
            entry(.rapid, 3, 1), entry(.rapid, 4, 2), entry(.rapid, 4, 3), entry(.rapid, 5, 4), entry(.rapid, 2, 5),
            entry(.rapid, 9, 31 * 24),
        ]
        let offer = WatchOffer.of(
            log, history: "me", lock: nil, inOneTap: true, locked: ["rapid 2", "rapid 744"],
            facts: KindFacts(reading: 60, lowBelow: 70, ringing: []), now: now)
        #expect(offer.kinds.map(\.k) == [.carbs, .rapid, .long])
        #expect(offer.kinds[1].last?.a == 3)
        #expect(offer.kinds[1].usual == [3, 4, 5])
        #expect(offer.kinds[0].last == nil)
        #expect(offer.fixed == ["rapid 2"])
        #expect(offer.whose == WatchOffer.whose("me") && offer.whose?.contains("me") == false)
    }
}

/// What the watch's pages decide.
@MainActor @Suite struct WatchFormTests {
    /// All of what its button saves stands on the last page before that.
    @Test func theLastQuestionSaysAmountKindAndTime() {
        let now: TimeInterval = 1_800_000_000
        let near = GraphMark(t: now - 360, k: "long", a: 3.5, id: "1")
        let new = WatchAct.Entry(k: .long, a: 18, t: Int64(now) - 1800)
        let sure = WatchWords.sure(new, isNow: false, near: near, name: "Ana", now: now)
        #expect(sure.before == "Already logged: 3.5u, 6m ago")
        #expect(sure.what == "18u long-acting insulin")
        #expect(sure.when == GlucoseCard.spokenTime(now - 1800, now: now) && sure.when != "Now")
        #expect(sure.log == "Ana's log")
        #expect(sure.button == "Log Another 18u")
        // under an alert, with nothing before it, in one's own log
        let carbs = WatchWords.sure(.init(k: .carbs, a: 15, t: Int64(now)), isNow: true, near: nil, name: nil, now: now)
        #expect(carbs == .init(before: nil, what: "15g carbs", when: "Now", log: nil, button: "Log 15g"))
    }

    /// The wrist's own texts, for they are in no other test: each in Spanish too.
    @Test func whatIsNewIsInSpanishToo() throws {
        let file = URL(filePath: #filePath).appending(path: "../../../WatchShared/Localizable.xcstrings").standardized
        let all = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [String: Any])
        let strings = try #require(all["strings"] as? [String: [String: Any]])
        for (key, it) in strings where it["shouldTranslate"] as? Bool != false {
            #expect((it["localizations"] as? [String: Any])?["es"] != nil, "\(key)")
        }
        #expect(strings["%@'s log"] != nil && strings["Not saved on your iPhone yet"] != nil)
    }

    /// The iPhone's question comes up under a finger on its way to *Undo*.
    @Test func whatJustCameUpWasNotMeant() {
        let shown = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(
            !WatchForm.isMeant(shown, shown: shown) && !WatchForm.isMeant(shown.addingTimeInterval(0.7), shown: shown))
        #expect(WatchForm.isMeant(shown.addingTimeInterval(0.9), shown: shown))
    }

    /// Under an alert one touch may be a sleeve's: it only asks. On the app's own page it logs, but not on top of other carbs.
    @Test func underAnAlertCarbsAskFirst() {
        let now: TimeInterval = 1_800_000_000
        let carbs = [GraphMark(t: now - 300, k: "carbs", a: 15, id: "1")]
        #expect(WatchOneTap.asks(inAlert: true, marks: [], now: now))
        #expect(!WatchOneTap.asks(inAlert: false, marks: [], now: now))
        #expect(WatchOneTap.asks(inAlert: false, marks: carbs, now: now))
    }

    /// As long as a value has a number: then a newer dose may be on the iPhone.
    @Test func anOldCardKnowsNoLastDose() {
        let now: TimeInterval = 1_800_000_000
        #expect(!WatchForm.isOld(written: now - 1199, now: now) && !WatchForm.isOld(written: now + 60, now: now))
        #expect(WatchForm.isOld(written: now - 1200, now: now) && WatchForm.isOld(written: now - 6 * 3600, now: now))
    }

    @Test func beginsAtTheLastOneOrAtNothing() {
        #expect(WatchForm(.rapid, last: 3.5).amount == 3.5)
        // a pen's exact dose, as the form keeps it
        #expect(WatchForm(.rapid, last: 1.725, usual: [1.725, 1.7, 4]).usual == [1.7, 4])
        let none = WatchForm(.rapid, last: nil)
        #expect(none.amount == 0 && !none.canLog)
    }

    @Test func theCrownStopsAtWhatCanBeLogged() {
        func turned(_ kind: Treatment.Kind, _ from: Double, _ steps: Int, _ isQuick: Bool = false) -> Double {
            var form = WatchForm(kind, last: from)
            form.turn(steps, isQuick: isQuick)
            #expect(form.amount == 0 || form.canLog)
            return form.amount
        }
        #expect(turned(.rapid, 3.5, 1) == 4 && turned(.rapid, 3.5, -1) == 3 && turned(.rapid, 3.5, 3, true) == 5)
        #expect(turned(.rapid, 1.7, 1) == 2 && turned(.rapid, 1.7, -1) == 1.5)
        #expect(turned(.carbs, 40, 1) == 41 && turned(.carbs, 40, 1, true) == 45 && turned(.carbs, 42, -1, true) == 40)
        #expect(turned(.rapid, 1, -9) == 0 && turned(.rapid, 99.5, 9) == 100 && turned(.carbs, 498, 9, true) == 500)
    }

    @Test func theLastOneIsTheNewestThatIsStillThere() {
        let now: TimeInterval = 1_800_000_000
        func kind(_ hours: Double) -> WatchLogging.Kind {
            .init(k: .rapid, last: .init(k: .rapid, a: 4, t: Int64(now - hours * 3600)))
        }
        let waits = GraphMark(t: now - 60, k: "rapid", a: 2, id: "waits")
        #expect(WatchForm.last(kind(3), marks: [waits], now: now)?.a == 2)
        #expect(WatchForm.last(kind(30), marks: [], now: now)?.a == 4)
        // deleted since
        #expect(WatchForm.last(kind(3), marks: [], now: now) == nil)
    }

    @Test func theSameKindWithinAQuarterOfAnHourIsAskedAbout() {
        let now: TimeInterval = 1_800_000_000
        let marks = [
            GraphMark(t: now - 899, k: "rapid", a: 3, id: "1"), GraphMark(t: now - 60, k: "carbs", a: 3, id: "2"),
        ]
        #expect(WatchForm.near(.rapid, at: now, marks: marks)?.id == "1")
        #expect(WatchForm.near(.rapid, at: now + 2, marks: marks) == nil)
        // by when it was, not by when it is pressed
        #expect(WatchForm.near(.rapid, at: now - 1700, marks: marks)?.id == "1")
        #expect(WatchForm.near(.long, at: now, marks: marks) == nil)
    }

    @Test func theTimeGoesBackAndNeverAhead() {
        let now: Int64 = 1_800_000_000
        var when = WatchWhen()
        #expect(when.isNow && when.time(now) == now)
        when.turn(-1, isQuick: false, now: now)
        #expect(when.time(now) == now - 300 && !when.isNow)
        // what stands there is what is saved, also a while later
        #expect(when.time(now + 90) == now - 300)
        when.turn(-1, isQuick: true, now: now)
        #expect(when.time(now) == now - 900)
        when.turn(5, isQuick: true, now: now)
        #expect(when.isNow)
        when.turn(-500, isQuick: true, now: now)
        #expect(when.time(now) == now - Int64(WatchWhen.most) * 60)
        var entry = WatchWhen(entry: now - 420)
        #expect(entry.time(now) == now - 420 && entry.at == nil)
        entry.turn(1, isQuick: false, now: now)
        #expect(entry.time(now) == now - 300)
        entry.turn(9, isQuick: false, now: now)
        #expect(entry.time(now) == now)
    }

    @Test func undoStandsWhereTheOneTapWasUntilItWorks() {
        let now: TimeInterval = 1_800_000_000
        var log = WatchLogging(whose: "me", inOneTap: true)
        let tap = WatchOneTap(id: "a", a: 15, at: now - 60)
        let there = [GraphMark(t: now - 60, k: "carbs", a: 15, id: "a")]
        func offer(_ marks: [GraphMark], at: TimeInterval, isLow: Bool = true) -> WatchOneTap.Offer {
            WatchOneTap.offer(tap, log: log, isLow: isLow, marks: marks, now: at)
        }
        #expect(offer(there, at: now) == .undo(tap) && offer(there, at: now, isLow: false) == .undo(tap))
        #expect(offer([], at: now) == .amounts)
        #expect(offer(there, at: now + 840) == .amounts && offer(there, at: now + 840, isLow: false) == .none)
        log.oneTapMin = 5
        #expect(offer(there, at: now + 300) == .amounts)
        log.inOneTap = false
        #expect(offer(there, at: now) == .none)
        log = WatchLogging(whose: "me", no: .noSource, inOneTap: true)
        #expect(offer(there, at: now) == .none)
    }

    @Test func afterThePressItSaysOnlyWhatIsSure() async {
        let w = WristWorld()
        await w.start()
        func after(_ id: String, _ since: TimeInterval = 9) -> WatchAfter {
            .of(id, box: w.post.box, said: w.post.said[id], isAsking: w.post.isAsking, since: since)
        }
        w.air.isNear = false
        let away = await w.press(.rapid, 4)
        #expect(after(away, 0) == .sending && after(away, 2) == .kept)
        w.air.isNear = true
        var meanwhile: WatchAfter?
        w.air.during = { meanwhile = after(away, 2) }
        await w.post.send()
        #expect(meanwhile == .sending)
        guard case .saved(isSent: false, let quiet) = after(away) else {
            Issue.record("not saved")
            return
        }
        #expect(quiet?.highs != nil)
        let wrong = await w.press(.rapid, 100.5)
        #expect(after(wrong) == .refused(.notPossible) && !after(wrong).isOver)
        w.air.losesAnswer = true
        let lost = await w.press(.carbs, 20)
        #expect(await w.model.delete(w.model.treatments.first { $0.id == lost }!) == nil)
        w.air.losesAnswer = false
        await w.post.send()
        #expect(after(lost) == .gone)
    }

    /// A dose that waits here is corrected and deleted without the iPhone ever seeing the first one, and *Undo* brings it back.
    @Test(arguments: [false, true]) func aDoseThatWaitsIsChangedHere(isTried: Bool) async {
        let w = WristWorld()
        await w.start()
        w.air.isNear = false
        let id = isTried ? await w.press(.rapid, 4) : w.post.log(.rapid, 4, whose: w.whose)!
        let old = w.air.lies
        func shown() -> [GraphMark] { w.post.box.shown(on: [], whose: w.whose) }
        let was = WatchAct.Entry(k: .rapid, a: 4, t: Int64(shown()[0].t))
        var to = was
        to.a = 5
        let edit = w.post.edit(id, was: was, to: to, whose: w.whose)!
        #expect(shown().map(\.a) == [5])
        #expect(w.post.takeBack(edit.back, whose: w.whose))
        #expect(shown().map(\.a) == [4])
        let gone = w.post.delete(shown()[0].id, was: was, whose: w.whose)!
        #expect(shown().isEmpty)
        #expect(w.post.takeBack(gone.back, whose: w.whose))
        #expect(shown().map(\.a) == [4])
        w.air.isNear = true
        await w.post.send()
        await w.deliver(old)
        #expect(w.log == ["4u rapid insulin"])
        #expect(w.post.box.items.isEmpty)
    }

    /// It was saved between the correction and its *Undo*.
    @Test func undoOfACorrectionThatWentOutMeanwhile() async {
        let w = WristWorld()
        await w.start()
        let id = w.post.log(.rapid, 4, whose: w.whose)!
        let was = WatchAct.Entry(k: .rapid, a: 4, t: Int64(w.world.clock.now.timeIntervalSince1970))
        var to = was
        to.a = 5
        let edit = w.post.edit(id, was: was, to: to, whose: w.whose)!
        await w.post.send()
        #expect(w.log == ["5u rapid insulin"])
        #expect(w.post.takeBack(edit.back, whose: w.whose))
        await w.post.send()
        #expect(w.log == ["4u rapid insulin"])
    }

    /// *Undo* while the iPhone's answer is on its way.
    @Test func undoneWhileItIsAnswered() async {
        let w = WristWorld()
        await w.start()
        let id = w.post.log(.rapid, 4, whose: w.whose)!
        w.air.during = {
            w.air.during = {}
            #expect(w.post.undo(id, whose: w.whose))
        }
        await w.post.send()
        await w.post.send()
        #expect(w.log.isEmpty)
        #expect(w.post.box.items.isEmpty)
        #expect(w.post.box.shown(on: [], whose: w.whose).isEmpty)
    }
}
