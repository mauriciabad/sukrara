// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// What is logged without the form, over the real hub and its rules: an alert's text field, the question after it, *Undo*, and what
/// Siri saves.
@MainActor private final class QuickWorld {
    let world = LiveWorld()
    let ios: MadeUpIOS
    private(set) var model: AppModel
    private(set) var quick: QuickLog
    private let languages: [String]

    init(_ languages: [String] = ["en"]) {
        self.languages = languages
        ios = MadeUpIOS(world.clock)
        model = Self.model(world)
        quick = Self.quick(world, model, ios, languages)
    }

    private static func model(_ world: LiveWorld) -> AppModel {
        AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
    }
    private static func quick(_ world: LiveWorld, _ model: AppModel, _ ios: MadeUpIOS, _ languages: [String])
        -> QuickLog
    {
        QuickLog(
            app: QuickLog.App(world.logic, model), system: ios, clock: world.clock,
            paths: SukraraPaths(home: world.home),
            languages: { languages }, patience: 120)
    }

    func start(_ source: SourceFacts = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)) async {
        await world.logic.settled()
        await world.tell(.source(source))
        await world.tell(.history("me"))
    }

    /// iOS ended Sukrara, and starts it for the answer to a notification.
    func endAndMakeAgain() {
        world.endAndMakeAgain()
        model = Self.model(world)
        quick = Self.quick(world, model, ios, languages)
    }

    /// The one that came last: each question has its own, beside what became of the others.
    var note: UNNotificationContent? {
        ios.shown.last { $0.hasPrefix(QuickLog.id) }.flatMap { ios.delivered[$0] }
    }
    var log: [String] { model.treatments.map(Words.treatment) }
    var rings: Set<AlertKind> { model.ringing }

    /// Typed in the field of the alert of `side`.
    func type(_ text: String, at side: AlertSide) async {
        await take(QuickLog.typedAction, [Notifier.sideKey: side.rawValue], text)
    }
    /// The person's answer to the notification that is up.
    func answer(_ action: String, _ typed: String? = nil) async { await take(action, note?.userInfo ?? [:], typed) }

    func answer(_ action: String, of info: [AnyHashable: Any]) async { await take(action, info, nil) }

    private func take(_ action: String, _ info: [AnyHashable: Any], _ typed: String?) async {
        guard let answer = QuickLog.answer(action: action, info: info, typed: typed) else {
            Issue.record("no answer of its own")
            return
        }
        await quick.take(answer)
    }

    func take(_ answer: QuickLog.Answer) async { await quick.take(answer) }
    func save(_ dose: Dose...) async -> Result<LogChange, QuickLog.NotSaved> {
        await quick.save(quick.question(dose))
    }
    /// A dose read from a pen.
    func pen(_ amount: Double, minutesAgo: Double) async -> Treatment {
        var entry = world.entry(.rapid, amount, minutesAgo: minutesAgo)
        entry.pen = "ABC123"
        entry.pd = [Treatment.PenDose(t: entry.t, a: amount)]
        _ = await world.logic.log([entry])
        return entry
    }
    func dose(_ kind: Treatment.Kind, _ amount: Double) -> Dose {
        Dose(kind: kind, amount: amount, at: Int64(world.clock.now.timeIntervalSince1970))
    }
}

@MainActor struct SiriQuickLogTests {
    // MARK: an alert's text field

    @Test func carbsTypedAtALowAreSavedAndQuietIt() async {
        let w = QuickWorld()
        await w.start()
        await w.world.reading(62)
        #expect(w.rings == [.low])
        await w.type("15", at: .low)
        #expect(w.log == ["15g carbs"])
        #expect(w.rings.isEmpty)
        #expect(w.note?.title == "Saved: 15g carbs")
        #expect(w.note?.body == "Mutes lows for 15 min")
        #expect(w.ios.sounded.isEmpty)
    }

    @Test func insulinIsAskedForBeforeItIsSaved() async {
        let w = QuickWorld()
        await w.start()
        await w.world.reading(260)
        let typed = Int64(w.world.clock.now.timeIntervalSince1970)
        await w.type("4,5", at: .high)
        #expect(w.log.isEmpty)
        #expect(!w.rings.isEmpty)
        #expect(w.note?.title == "Save 4.5u rapid insulin?")
        // the yes comes later: it was taken when it was typed
        w.world.clock.advance(by: 180)
        await w.answer(QuickLog.saveAction)
        #expect(w.log == ["4.5u rapid insulin"])
        #expect(w.model.treatments.first?.t == typed)
        #expect(w.rings.isEmpty)
        #expect(w.note?.title == "Saved: 4.5u rapid insulin")
    }

    @Test(.enabled(if: QuickLog.readsSentences)) func aSentenceIsAskedForAlsoAtALow() async {
        let w = QuickWorld()
        await w.start()
        await w.type("20 carbs and 3 rapid", at: .low)
        #expect(w.log.isEmpty)
        #expect(w.note?.title.contains("20g carbs") == true)
        #expect(w.note?.title.contains("3u rapid insulin") == true)
        await w.answer(QuickLog.saveAction)
        #expect(Set(w.log) == ["20g carbs", "3u rapid insulin"])
    }

    @Test(.enabled(if: QuickLog.readsSentences)) func inThePersonsOtherLanguage() async {
        let w = QuickWorld(["en", "es"])
        await w.start()
        await w.type("18 de lenta y 4 de rápida", at: .high)
        #expect(w.log.isEmpty)
        await w.answer(QuickLog.saveAction)
        #expect(Set(w.log) == ["18u long-acting insulin", "4u rapid insulin"])
    }

    /// The review of the rules that read sentences found wrong ones called clear: no build reads words before new rules were reviewed.
    @Test func wordsAreNotReadInAnyBuild() {
        #expect(!QuickLog.readsSentences)
    }

    @Test(arguments: [
        "", " ", "0", "0,0", ",", "4.5.6", "-4", "600", "100000", "1e2", "0x10", "٤", "½", "15-20", "15 or 20", "4u",
        "15g",
        "maybe", "should I take 4 units of rapid?", "I didn't take 4 rapid", "100 g of pasta", "no, it was 9",
        "4 rapid", "15 grams of carbs", "18 long-acting and 4 rapid", "no, eran 20 unidades", "4 de rápida",
        "20 carbs and 3 rapid",
    ])
    func onlyANumberIsEverTaken(_ text: String) async {
        let w = QuickWorld()
        await w.start()
        for side in [AlertSide.low, .high] {
            await w.type(text, at: side)
            #expect(w.log.isEmpty)
            #expect(w.note?.title == "Not Saved")
            #expect(w.note?.body.isEmpty == false)
            #expect(w.note?.categoryIdentifier.contains(".asks") == false)
        }
        // typed again there, a number means the same as before
        await w.answer(QuickLog.typedAction, "4")
        #expect(w.note?.title == "Save 4u rapid insulin?")
        #expect(w.log.isEmpty)
    }

    @Test func anAmountOfTheOtherInsulinIsNamed() async {
        let w = QuickWorld()
        await w.start()
        for day in 1...10 {
            _ = await w.world.logic.log([
                w.world.entry(.long, 18, minutesAgo: Double(day) * 1440),
                w.world.entry(.rapid, 4, minutesAgo: Double(day) * 1440 - 60),
            ])
        }
        await w.type("18", at: .high)
        #expect(w.note?.title == "Save 18u rapid insulin?")
        #expect(w.note?.body.hasPrefix("18u of rapid? That's what you usually take of long-acting") == true)
        #expect(w.log.count == 20)
    }

    /// Insulin that waits for its yes is in no log: nothing that comes later takes its question away, and each yes is for its own.
    @Test func aQuestionStaysUntilItIsAnswered() async {
        let w = QuickWorld()
        await w.start()
        await w.type("4", at: .high)
        let question = w.note?.userInfo ?? [:]
        await w.type("15", at: .low)
        #expect(w.log == ["15g carbs"])
        await w.type("6", at: .high)
        await w.type("six", at: .high)
        #expect(
            Set(w.ios.delivered.values.map(\.title)) == [
                "Save 4u rapid insulin?", "Save 6u rapid insulin?", "Not Saved",
            ])
        await w.answer(QuickLog.saveAction, of: question)
        #expect(Set(w.log) == ["15g carbs", "4u rapid insulin"])
        // the same typed again is one question
        await w.type("6", at: .high)
        #expect(w.ios.delivered.values.filter { $0.title == "Save 6u rapid insulin?" }.count == 1)
    }

    @Test func aNoSavesNothing() async {
        let w = QuickWorld()
        await w.start()
        await w.type("4", at: .high)
        await w.answer(QuickLog.id + ".no")
        await w.answer(UNNotificationDismissActionIdentifier)
        #expect(w.log.isEmpty)
    }

    @Test func aTapOnTheQuestionOpensTheFormThere() async {
        let w = QuickWorld()
        await w.start()
        await w.type("4", at: .high)
        await w.answer(UNNotificationDefaultActionIdentifier)
        #expect(w.model.answersAlert == .rapidInsulin)
        #expect(w.log.isEmpty)
    }

    /// Every answer that iOS can bring, to every kind of question: only *Save* under a question and a number at *Log Carbs* write
    /// anything.
    @Test func nothingIsSavedWithoutAYes() async throws {
        let w = QuickWorld()
        await w.start()
        await w.world.reading(62)
        let doses = [w.dose(.rapid, 4), w.dose(.carbs, 30)]
        let notes: [QuickLog.Note?] = [
            nil, .asks(QuickLog.Question(doses: doses, owner: "me")), .again(.carbs), .again(.rapidInsulin),
            .saved([]), .saved([w.world.entry(.rapid, 4)]), .changed("x"), .said,
        ]
        let actions = [
            QuickLog.typedAction, QuickLog.saveAction, QuickLog.undoAction, QuickLog.id + ".no",
            UNNotificationDefaultActionIdentifier, UNNotificationDismissActionIdentifier,
            AlertNotificationIDs.treatmentAction, AlertNotificationIDs.muteAction, "",
        ]
        let sides: [AlertSide?] = [nil] + AlertSide.allCases
        for note in notes {
            for action in actions {
                for side in sides {
                    for typed in [nil, "15", "yes", "4 rapid"] {
                        let answer = QuickLog.Answer(action: action, typed: typed, side: side, note: note)
                        let isYes =
                            if case .asks? = note { action == QuickLog.saveAction } else { false }
                        let isCarbs =
                            action == QuickLog.typedAction && answer.kind == .carbs && typed == "15"
                        let before = w.log.count
                        await w.take(answer)
                        let said = "\(action) \(String(describing: note)) \(String(describing: side)) \(typed ?? "-")"
                        #expect(w.log.count - before == (isYes ? 2 : isCarbs ? 1 : 0), "\(said)")
                    }
                }
            }
        }
    }

    /// Siri's action is iOS's to run, so its source is looked at: it saves in one place, after the question, and reads no sentence.
    @Test func siriSavesOnlyAfterItsQuestion() throws {
        let app = URL(filePath: #filePath).appending(path: "../../../App").standardized
        let files = try #require(FileManager.default.enumerator(at: app, includingPropertiesForKeys: nil))
            .compactMap { $0 as? URL }.filter { $0.pathExtension == "swift" }
        var saving: [String] = []
        for file in files {
            let source = try String(contentsOf: file, encoding: .utf8)
            if source.contains("quick.save(") { saving.append(file.lastPathComponent) }
            if source.contains("TreatmentSentence.read(") { #expect(file.lastPathComponent == "QuickLog.swift") }
        }
        #expect(saving == ["LogIntents.swift"])
        let source = try String(contentsOf: app.appending(path: "Siri/LogIntents.swift"), encoding: .utf8)
        let parts = source.components(separatedBy: "quick.save(")
        #expect(parts.count == 2)
        // only the question that was asked can be saved
        #expect(parts[1].hasPrefix("question)"))
        let before = try #require(parts[0].components(separatedBy: "let question = quick.question(doses)").last)
        #expect(before.contains("try await requestConfirmation("))
        #expect(!before.contains("try? await requestConfirmation("))
        #expect(!source.contains("var sentence"))
    }

    @Test func aYesForAnotherPersonsLogSavesNothing() async {
        let w = QuickWorld()
        await w.start()
        await w.type("4", at: .high)
        #expect(w.note?.title == "Save 4u rapid insulin?")
        await w.world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await w.world.tell(.history("ana"))
        await w.world.tell(.name("Ana"))
        await w.answer(QuickLog.saveAction)
        #expect(w.log.isEmpty)
        #expect(w.note?.title == "Not Saved")
        #expect(w.note?.body == "Sukrara shows another log now than when you typed this. Log it again.")
    }

    @Test func anotherPersonsLogIsNamed() async {
        let w = QuickWorld()
        await w.start(SourceFacts(person: .theirs, kind: .libreLinkUp))
        await w.world.tell(.name("Ana"))
        await w.type("4", at: .high)
        #expect(w.note?.body.hasPrefix("Ana's log\n") == true)
        #expect(
            QuickWords.askAloud([w.dose(.rapid, 4)], whose: w.quick.whose, now: 0).hasPrefix("Ana's log. Save 4 units"))
        await w.answer(QuickLog.saveAction)
        #expect(w.log == ["4u rapid insulin"])
        #expect(w.note?.body.hasPrefix("Ana's log") == true)
    }

    /// Siri asks and saves without a notification between: the same check, for the glucose may have gone over to Ana's meanwhile.
    @Test func aYesToSiriForAnotherPersonsLogSavesNothing() async {
        let w = QuickWorld()
        await w.start()
        let question = w.quick.question([w.dose(.rapid, 4)])
        await w.world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await w.world.tell(.history("ana"))
        guard case .failure(.anotherLog) = await w.quick.save(question) else {
            Issue.record("saved into another log")
            return
        }
        #expect(w.log.isEmpty)
    }

    /// One's own low is answered with a number; at another person's the name is read first.
    @Test func carbsForAnotherPersonAreAskedFor() async {
        let w = QuickWorld()
        await w.start(SourceFacts(person: .theirs, kind: .libreLinkUp))
        await w.world.tell(.name("Ana"))
        await w.type("15", at: .low)
        #expect(w.log.isEmpty)
        #expect(w.note?.title == "Save 15g carbs?")
        #expect(w.note?.body.hasPrefix("Ana's log\n") == true)
        await w.answer(QuickLog.saveAction)
        #expect(w.log == ["15g carbs"])
    }

    @Test func whatGoesToAnotherPhoneIsSentAndNotSavedYet() async {
        let w = QuickWorld()
        await w.start(SourceFacts(person: .theirs, kind: .sukrara))
        await w.world.tell(.link(LinkFacts(state: .following, name: "Ana", canWrite: true)))
        await w.type("4", at: .high)
        await w.answer(QuickLog.saveAction)
        #expect(w.note?.title == "Sent: 4u rapid insulin")
        #expect(w.note?.body.contains("The wearer's phone doesn't have it yet. Don't repeat it.") == true)
    }

    /// Sukrara was ended while the question was up.
    @Test func aYesAfterSukraraWasEndedSavesIt() async {
        let w = QuickWorld()
        await w.start()
        await w.type("4", at: .high)
        w.endAndMakeAgain()
        await w.answer(QuickLog.saveAction)
        #expect(w.log == ["4u rapid insulin"])
    }

    // MARK: a pen's dose near it (#389)

    @Test func aPensDoseIsNamedBeforeTheSameIsSavedAgain() async {
        let w = QuickWorld()
        await w.start()
        _ = await w.pen(4, minutesAgo: 20)
        await w.type("4", at: .high)
        #expect(w.log.count == 1)
        #expect(w.note?.body.contains("The pen logged 4u rapid insulin at") == true)
        let aloud = QuickWords.askAloud(
            [w.dose(.rapid, 4)], whose: nil, pens: w.quick.pens([w.dose(.rapid, 4)], aloud: true), now: 0)
        #expect(aloud.contains("The pen logged 4 units of rapid insulin at"))
        await w.answer(QuickLog.saveAction)
        #expect(w.log.count == 2)
        // hours later it is another injection
        w.world.clock.advance(by: 3 * 3600)
        await w.type("4", at: .high)
        #expect(w.note?.body.contains("The pen logged") == false)
    }

    @Test func aPensDoseThatCameWhileItWasAskedIsAskedAboutAgain() async {
        let w = QuickWorld()
        await w.start()
        await w.type("4", at: .high)
        #expect(w.note?.body.contains("The pen logged") == false)
        _ = await w.pen(4, minutesAgo: 5)
        await w.answer(QuickLog.saveAction)
        #expect(w.log.count == 1)
        #expect(w.note?.title == "Save 4u rapid insulin?")
        #expect(w.note?.body.contains("The pen logged 4u rapid insulin at") == true)
        await w.answer(QuickLog.saveAction)
        #expect(w.log.count == 2)
    }

    // MARK: where it can't be saved

    @Test func withoutASensorItSaysWhy() async {
        let w = QuickWorld()
        await w.start(SourceFacts(person: .yours, kind: .sensor))
        await w.type("15", at: .low)
        #expect(w.log.isEmpty)
        #expect(w.note?.title == "Not Saved")
        #expect(w.note?.body == "Scan a sensor or choose another source first")
        #expect(await w.quick.refusal() == "Scan a sensor or choose another source first")
    }

    @Test func someoneWhoLetsNobodyAddIsntWrittenTo() async {
        let w = QuickWorld()
        await w.start(SourceFacts(person: .theirs, kind: .sukrara))
        await w.type("15", at: .low)
        #expect(w.log.isEmpty)
        #expect(w.note?.title == "Not Saved")
    }

    @Test func whatTheDiskRefusesIsAskedForAgain() async throws {
        let w = QuickWorld()
        await w.start()
        try w.world.refuseWrites(in: w.world.readingsFolder, true)
        await w.type("15", at: .low)
        #expect(w.log.isEmpty)
        #expect(w.note?.title == "Not Saved: 15g carbs")
        try w.world.refuseWrites(in: w.world.readingsFolder, false)
        await w.answer(QuickLog.saveAction)
        #expect(w.log == ["15g carbs"])
    }

    // MARK: undo

    @Test func undoneAlsoAfterSukraraWasEnded() async {
        let w = QuickWorld()
        await w.start()
        await w.world.reading(62)
        await w.type("15", at: .low)
        w.endAndMakeAgain()
        await w.answer(QuickLog.undoAction)
        #expect(w.log.isEmpty)
        #expect(w.note?.title == "Undone: 15g carbs")
    }

    @Test func undoTakesBackOnlyWhatWasLoggedHereAndOnce() async throws {
        let w = QuickWorld()
        await w.start()
        #expect(await w.quick.undoLast() == .nothing)
        _ = try await w.save(w.dose(.rapid, 4), w.dose(.carbs, 30)).get()
        w.world.clock.advance(by: 60)
        #expect(await w.model.add([(.long, 18, "")], at: Int64(w.world.clock.now.timeIntervalSince1970)) == nil)
        guard case .done(let entries) = await w.quick.undoLast() else {
            Issue.record("not undone")
            return
        }
        #expect(entries.count == 2)
        #expect(w.log == ["18u long-acting insulin"])
        #expect(await w.quick.undoLast() == .nothing)
        #expect(w.log == ["18u long-acting insulin"])
    }

    /// Corrected in Sukrara since: neither *Undo* takes the right dose away. It says so, and a tap opens it.
    @Test func undoLeavesWhatWasCorrectedSince() async throws {
        let w = QuickWorld()
        await w.start()
        _ = try await w.save(w.dose(.rapid, 4), w.dose(.carbs, 30)).get()
        let saved = try #require(w.model.treatments.first { $0.k == .rapid })
        var right = saved
        right.a = 6
        w.world.clock.advance(by: 60)
        #expect(await w.model.edit(saved, to: right) == nil)
        await w.answer(QuickLog.undoAction)
        #expect(Set(w.log) == ["6u rapid insulin", "30g carbs"])
        #expect(w.note?.title == "Not Undone")
        #expect(w.note?.body == "It was changed since, and is 6u rapid insulin now. Tap to open it.")
        guard case .changed(let now) = await w.quick.undoLast() else {
            Issue.record("taken back by voice")
            return
        }
        #expect(now.map(\.a) == [6])
        #expect(Set(w.log) == ["6u rapid insulin", "30g carbs"])
        await w.answer(UNNotificationDefaultActionIdentifier)
        #expect(w.model.doors.siri.opensEntry?.id == saved.id)
        #expect(w.model.doors.siri.opensEntry?.a == 6)
    }

    /// A pen's read took the typed entry over: it is a measured injection now, with the same amount.
    @Test func undoLeavesWhatIsAPensByNow() async throws {
        let w = QuickWorld()
        await w.start()
        let change = try await w.save(w.dose(.rapid, 4)).get()
        w.world.clock.advance(by: 60)
        var pens = change.entries[0]
        pens.pen = "ABC123"
        pens.pd = [Treatment.PenDose(t: pens.t, a: 4)]
        pens.u += 60_000
        _ = await w.world.logic.log([pens])
        await w.answer(QuickLog.undoAction)
        #expect(w.log == ["4u rapid insulin"])
        guard case .changed = await w.quick.undoLast() else {
            Issue.record("taken back by voice")
            return
        }
        #expect(w.log == ["4u rapid insulin"])
    }

    /// Under Siri's answer too: it shows what is so now, and only its own is undone there.
    @Test func siriAnswerShowsWhatIsSoNow() async throws {
        let w = QuickWorld()
        await w.start()
        let first = try await w.save(w.dose(.rapid, 4)).get().entries
        w.world.clock.advance(by: 60)
        let second = try await w.save(w.dose(.carbs, 30)).get().entries
        guard case .there(let there) = await w.quick.shown(first) else {
            Issue.record("not there")
            return
        }
        #expect(there.map(\.id) == first.map(\.id))
        #expect(await w.quick.undo(second) == .done(second))
        #expect(await w.quick.shown(second) == .undone)
        #expect(w.log == ["4u rapid insulin"])
        // another person's log: it isn't said to be undone
        await w.world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await w.world.tell(.history("ana"))
        #expect(await w.quick.shown(first) == .changed)
    }

    /// Whoever holds the locked iPhone may not take insulin out of the log.
    @Test func undoAsksForTheUnlock() throws {
        let all = QuickLog.categories(with: [])
        let undo = all.flatMap(\.actions).filter { $0.identifier == QuickLog.undoAction }
        #expect(!undo.isEmpty && undo.allSatisfy { $0.options.contains(.authenticationRequired) })
        let file = URL(filePath: #filePath).appending(path: "../../../App/Siri/LogIntents.swift").standardized
        let source = try String(contentsOf: file, encoding: .utf8)
        for name in ["UndoLastIntent", "UndoShownIntent"] {
            let body = try #require(source.components(separatedBy: "struct \(name): AppIntent {").last)
            let policy = try #require(body.components(separatedBy: "authenticationPolicy = ").dropFirst().first)
            #expect(policy.hasPrefix("IntentAuthenticationPolicy.requiresAuthentication"), "\(name)")
        }
    }

    @Test func halfADayLaterTheLastOneIsNoLongerMeant() async throws {
        let w = QuickWorld()
        await w.start()
        _ = try await w.save(w.dose(.rapid, 4)).get()
        w.world.clock.advance(by: 12 * 3600 + 60)
        #expect(await w.quick.undoLast() == .nothing)
        #expect(w.log == ["4u rapid insulin"])
    }

    /// In the app it is offered under the log's title too.
    @Test func homeOffersTheUndoToo() async throws {
        let w = QuickWorld()
        await w.start()
        let change = try await w.save(w.dose(.carbs, 30)).get()
        #expect(w.model.change == change)
    }

    // MARK: Shortcuts' fields

    @Test func amountsKeepTheFormsLimits() async {
        let w = QuickWorld()
        await w.start()
        func doses(_ rapid: Double? = nil, long: Double? = nil, carbs: Double? = nil, ago: Int = 0) -> [Dose]? {
            w.quick.doses(rapid: rapid, long: long, carbs: carbs, minutesAgo: ago)
        }
        #expect(doses() == nil)
        #expect(doses(100.1) == nil)
        #expect(doses(-1) == nil)
        #expect(doses(4, carbs: 501) == nil)
        #expect(doses(4.26)?.map(\.amount) == [4.3])
        let now = Int64(w.world.clock.now.timeIntervalSince1970)
        #expect(doses(4, long: 18, carbs: 45, ago: 20)?.map(\.at) == [now - 1200, now - 1200, now - 1200])
        #expect(doses(4, long: 18, carbs: 45)?.map(\.kind) == [.rapid, .long, .carbs])
        #expect(doses(4, long: 18, carbs: 45)?.map(\.amount) == [4, 18, 45])
        #expect(doses(80)?.map(\.odd) == [OddAmount.far.rawValue])
    }

    // MARK: the notifications

    @Test func everyAlertThatATreatmentAnswersHasItsField() throws {
        let all = QuickLog.categories(with: Notifier.categories(AlertText(language: .en)))
        let byID = Dictionary(uniqueKeysWithValues: all.map { ($0.identifier, $0) })
        for side in AlertSide.allCases {
            for base in [
                AlertNotificationIDs.alertCategory, AlertNotificationIDs.alertRelaxedCategory,
                AlertNotificationIDs.alertMuteOnlyCategory, AlertNotificationIDs.mutedCategory,
            ] {
                let content = UNMutableNotificationContent()
                content.userInfo = [Notifier.sideKey: side.rawValue]
                content.categoryIdentifier = base + (side == .noData ? "" : AlertNotificationIDs.treatmentSuffix)
                let shown = QuickLog.withField(UNNotificationRequest(identifier: "a", content: content, trigger: nil))
                let category = try #require(byID[shown.content.categoryIdentifier])
                let field = category.actions.first { $0.identifier == QuickLog.typedAction }
                #expect((field != nil) == (side != .noData))
                #expect(!category.actions.contains { $0.identifier == AlertNotificationIDs.treatmentAction })
                if let field {
                    #expect(field.title == (side.mainKind.treatment == .carbs ? "Log Carbs" : "Log Rapid Insulin"))
                }
                // typed with the iPhone locked: it doesn't ask for the unlock
                #expect(field?.options.contains(.authenticationRequired) != true)
                #expect(field?.options.contains(.foreground) != true)
            }
        }
    }

    @Test func anAnswerToAnAlertIsntTaken() {
        #expect(
            QuickLog.answer(action: AlertNotificationIDs.muteAction, info: [Notifier.sideKey: "low"], typed: "30")
                == nil)
        #expect(
            QuickLog.answer(action: UNNotificationDefaultActionIdentifier, info: [Notifier.sideKey: "low"], typed: nil)
                == nil)
    }
}
