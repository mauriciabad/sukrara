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
            languages: { languages })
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

    var note: UNNotificationContent? { ios.delivered[QuickLog.id] }
    var log: [String] { model.treatments.map(Words.treatment) }
    var rings: Set<AlertKind> { Set(model.alerts.active.map(\.kind)) }

    /// Typed in the field of the alert of `side`.
    func type(_ text: String, at side: AlertSide) async {
        await take(QuickLog.typedAction, [Notifier.sideKey: side.rawValue], text)
    }
    /// The person's answer to the notification that is up.
    func answer(_ action: String, _ typed: String? = nil) async { await take(action, note?.userInfo ?? [:], typed) }

    private func take(_ action: String, _ info: [AnyHashable: Any], _ typed: String?) async {
        guard let answer = QuickLog.answer(action: action, info: info, typed: typed) else {
            Issue.record("no answer of its own")
            return
        }
        await quick.take(answer)
    }

    func save(_ dose: Dose...) async -> Result<LogChange, Problem.Error> { await quick.save(dose) }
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

    @Test func aSentenceIsAskedForAlsoAtALow() async {
        let w = QuickWorld()
        await w.start()
        await w.type("20 carbs and 3 rapid", at: .low)
        #expect(w.log.isEmpty)
        #expect(w.note?.title.contains("20g carbs") == true)
        #expect(w.note?.title.contains("3u rapid insulin") == true)
        await w.answer(QuickLog.saveAction)
        #expect(Set(w.log) == ["20g carbs", "3u rapid insulin"])
    }

    @Test func inThePersonsOtherLanguage() async {
        let w = QuickWorld(["en", "es"])
        await w.start()
        await w.type("18 de lenta y 4 de rápida", at: .high)
        #expect(w.log.isEmpty)
        await w.answer(QuickLog.saveAction)
        #expect(Set(w.log) == ["18u long-acting insulin", "4u rapid insulin"])
    }

    @Test(arguments: [
        "", "0", "-4", "600", "1e2", "maybe", "should I take 4 units of rapid?", "I didn't take 4 rapid",
        "100 g of pasta",
        "no, it was 9",
    ])
    func whatIsntCertainIsNeverSaved(_ text: String) async {
        let w = QuickWorld()
        await w.start()
        for side in [AlertSide.low, .high] {
            await w.type(text, at: side)
            #expect(w.log.isEmpty)
            #expect(w.note?.title == "Not Saved")
            #expect(w.note?.body.isEmpty == false)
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
        #expect(w.note?.body.hasPrefix("You usually take this amount of the other insulin") == true)
        #expect(w.log.count == 20)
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
