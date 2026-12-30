// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing
import UserNotifications

@testable import PhoneModel

struct PumpCareTests {
    /// Monday, 09:00 UTC.
    private static let monday = Date(
        timeIntervalSince1970: TimeInterval(1_800_003_600 - 1_800_003_600 % 86_400 + 9 * 3600))
    private static var set: MySet { MySet(id: "minimed-extended", days: 7) }
    private let day: Int64 = 86_400

    private func world(from source: PhoneModel.SourceKind = .sensor) async -> (LiveWorld, PumpCare, ShownOutside) {
        let outside = ShownOutside()
        let world = LiveWorld(at: Self.monday, outside: outside)
        await world.start(SourceFacts(person: .yours, kind: source, pairing: source == .sensor ? .paired : .none))
        await world.reading(110)
        return (world, world.logic.parts.pump.care, outside)
    }

    private func pump(site: Int64? = nil, units: Double? = nil, at t: Int64) -> PumpState {
        var pump = PumpState()
        pump.source = CareLinkPumpMap.info
        pump.status = PumpStatus(
            t: t, model: "minimed_780g", algorithm: .pump,
            insulin: units.map { PumpInsulin(units: $0, t: t) })
        pump.parts = site.map { [PumpPart(kind: .site, look: .set, start: $0, by: .pump)] } ?? []
        return pump
    }

    private var now: Int64 { Int64(Self.monday.timeIntervalSince1970) }

    private func told(_ outside: ShownOutside) -> PumpTelling? {
        if case .these(let telling) = outside.last?.pumpCare { telling } else { nil }
    }

    // MARK: the set

    @Test func aLoggedChangeCountsItsDaysAndPlansItsReminders() async throws {
        let (world, care, outside) = await world()
        #expect(try await care.put(Self.set).get() == ())
        await world.tell(.pump(pump(at: now)))
        #expect(told(outside)?.reminders.isEmpty == true)
        try await world.logic.parts.pump.answer(.changed).get()
        let worn = try #require(care.worn)
        #expect(worn.type == "minimed-extended" && worn.lifeDays == 7 && care.left(worn) == 7)
        let telling = try #require(told(outside))
        // the due day at 20:00, then each day until it is changed
        #expect(telling.reminders.first == .init(at: now + 7 * day + 11 * 3600, left: 0))
        #expect(telling.reminders.dropFirst().first?.left == -1)
        #expect(care.last?.st == "minimed-extended")
    }

    @Test func theCardCountsTheSameDays() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(at: now)))
        _ = await world.logic.parts.pump.answer(.changed)
        let part = try #require(outside.last?.card?.pump?.parts.first { $0.kind == .site })
        #expect(part.days == 7)
    }

    @Test func anotherLengthOfTheWornSetMovesItsDueDay() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(at: now)))
        _ = await world.logic.parts.pump.answer(.changed)
        _ = await care.put(MySet(id: "minimed-extended", days: 5))
        #expect(care.last?.sd == 5 && care.worn.flatMap(care.left) == 5)
        #expect(told(outside)?.reminders.first?.at == now + 5 * day + 11 * 3600)
        // off the list, the one worn keeps its days
        _ = await care.remove("minimed-extended")
        #expect(care.sets.isEmpty && care.worn?.lifeDays == 5)
    }

    @Test func whatWasSetIsThereAfterARestart() async throws {
        let (world, care, _) = await world()
        _ = await care.put(Self.set)
        var reminders = SetReminders()
        reminders.set([
            .init(days: 1, minute: 540), .init(days: 0, minute: 1200), .init(days: 1, minute: 540),
        ])
        _ = await care.set(reminders: reminders)
        await world.logic.settled()
        world.endAndMakeAgain()
        await world.start()
        let again = world.logic.parts.pump.care
        #expect(
            again.kept.sets == [Self.set]
                && again.kept.reminders.reminders == [
                    .init(days: 1, minute: 540), .init(days: 0, minute: 1200),
                ])
    }

    @Test func aPumpThatIsLateAtAStartKeepsThePlan() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(site: now - day, at: now)))
        let planned = try #require(told(outside)?.reminders)
        #expect(!planned.isEmpty)
        await world.logic.settled()
        world.endAndMakeAgain()
        await world.start()
        world.logic.parts.pump.take(.init(isUsed: true, system: .miniMed))
        await world.reading(112)
        #expect(told(outside)?.reminders == planned)
    }

    @Test func somebodyElsesSetIsNeverRemindedOf() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(site: now - day, at: now)))
        await world.tell([.source(SourceFacts(person: .theirs, kind: .nightscout)), .history("ana")])
        await world.tell(.pump(pump(site: now - 2 * day, at: now)))
        #expect(outside.last?.pumpCare == .nothing)
        #expect(care.sets.isEmpty && care.kept.sets == [Self.set])
    }

    @Test func aSetWithoutDaysSaysOnceThatNothingReminds() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(site: now - day, at: now)))
        _ = await care.set(sets: [])
        await world.tell(.pump(pump(site: now, at: now)))
        #expect(told(outside)?.asksForSet == true && told(outside)?.reminders.isEmpty == true)
        _ = await care.put(Self.set)
        #expect(told(outside)?.asksForSet == false && told(outside)?.reminders.isEmpty == false)
    }

    @Test func snoozeAndTurnOff() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(site: now - 7 * day, at: now)))
        _ = await world.logic.parts.pump.answer(.snooze)
        #expect(told(outside)?.reminders.first == .init(at: now + 3600, left: 0))
        _ = await world.logic.parts.pump.answer(.remindersOff)
        #expect(told(outside)?.reminders.isEmpty == true && !care.kept.reminders.on)
    }

    // MARK: the reservoir

    @Test func aNewReservoirAsksOnceAndYesLogsTheSetAtItsTime() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(site: now - 3 * day, units: 40, at: now - 600)))
        #expect(told(outside)?.refill == nil)
        await world.tell(.pump(pump(site: now - 3 * day, units: 280, at: now - 300)))
        // a set of seven days with four left: likelier only the insulin
        #expect(told(outside)?.refill == .init(at: now - 300, first: .reservoir))
        #expect(care.refill == now - 300)
        _ = await world.logic.parts.pump.answer(.refill(isSetToo: true))
        #expect(care.last?.t == now - 300 && told(outside)?.refill == nil && care.refill == nil)
        // a late second answer logs nothing more
        _ = await world.logic.parts.pump.answer(.refill(isSetToo: true))
        #expect(care.entries.count == 1)
    }

    @Test func onlyInsulinLeavesTheSetsDays() async throws {
        let (world, care, outside) = await world()
        _ = await care.put(Self.set)
        await world.tell(.pump(pump(site: now - 3 * day, units: 40, at: now - 600)))
        await world.tell(.pump(pump(site: now - 3 * day, units: 280, at: now - 300)))
        _ = await world.logic.parts.pump.answer(.refill(isSetToo: false))
        #expect(
            told(outside)?.refill == nil && care.entries.isEmpty && care.worn.flatMap(care.left) == 4)
    }

    // MARK: the pump's clock

    @Test func thePumpsClockIsToldOncePerPairOfClocks() async throws {
        let (world, care, outside) = await world()
        await world.tell(.pump(pump(at: now)))
        world.logic.parts.pump.take(
            .init(isUsed: true, system: .miniMed, clock: PumpClock(offsetS: -21_600, t: now)))
        await world.reading(112)
        #expect(told(outside)?.clockApartS == 21_600 && care.clockApartS == 21_600)
        _ = await world.logic.parts.pump.answer(.clockSeen)
        #expect(told(outside)?.clockApartS == nil && care.clockApartS == 21_600)
        _ = await world.logic.parts.pump.answer(.clockOff)
        #expect(care.clockApartS == nil && !care.kept.clockPrompt)
    }

    // MARK: what iOS is given

    @Test func iOSGetsTheRemindersAheadAndTheyGoWithTheSet() async throws {
        let home = URL.temporaryDirectory.appending(
            path: "pump-" + UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: home) }
        let clock = FakeClock(Self.monday, steady: true)
        let iOS = MadeUpIOS(clock)
        let notices = PumpNotices(system: iOS, clock: clock, paths: SukraraPaths(home: home))
        var telling = PumpTelling()
        telling.start = now - 7 * day
        telling.name = "Extended"
        telling.reminders = [.init(at: now + 3600, left: 0), .init(at: now + day, left: -1)]
        telling.refill = .init(at: now - 60, first: .site)
        notices.look(.these(telling))
        await notices.settled()
        #expect(await iOS.waiting().filter { $0.trigger != nil }.count == 2)
        let all = await iOS.waiting()
        // the same again asks iOS for nothing
        notices.look(.these(telling))
        notices.look(.unchanged)
        await notices.settled()
        #expect(await iOS.waiting().map(\.identifier) == all.map(\.identifier))
        notices.look(.nothing)
        await notices.settled()
        #expect(await iOS.waiting().filter { $0.trigger != nil }.isEmpty)
    }

    /// What iOS was given is in a file that can't be read for a while (#426), and the set is changed: once it can be, the reminders of the
    /// set before go, and those of the new one stay, over a restart too.
    @Test func remindersOfBeforeGoOnceTheirFileCanBeRead() async throws {
        let home = URL.temporaryDirectory.appending(path: "pump-" + UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: home) }
        let paths = SukraraPaths(home: home)
        let file = paths.appSupport.appending(path: "pump-notices.json", directoryHint: .notDirectory)
        func lock(_ on: Bool) throws {
            try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: file.path)
        }
        let clock = FakeClock(Self.monday, steady: true)
        let iOS = MadeUpIOS(clock)
        func look(_ notices: PumpNotices, _ told: PumpToTell) async -> [String] {
            notices.look(told)
            await notices.settled()
            return await iOS.waiting().filter { $0.trigger != nil }.map(\.identifier).sorted()
        }
        func set(_ start: Int64, dueIn s: Int64) -> PumpToTell {
            var telling = PumpTelling()
            (telling.start, telling.reminders) = (start, [.init(at: now + s, left: 0)])
            return .these(telling)
        }
        let (before, after) = (set(now - 7 * day, dueIn: day), set(now - 60, dueIn: 7 * day))
        let old = await look(PumpNotices(system: iOS, clock: clock, paths: paths), before)
        #expect(old.count == 1)
        try lock(true)
        let notices = PumpNotices(system: iOS, clock: clock, paths: paths)
        #expect(await look(notices, after).count == 2, "nobody knows of the first yet")
        try lock(false)
        clock.advance(by: 11)
        let new = await look(notices, after)
        #expect(new.count == 1 && new != old)
        #expect(await look(PumpNotices(system: iOS, clock: clock, paths: paths), .nothing).isEmpty)
    }

    /// *Log Change* on the Lock Screen with a full disk: it says that nothing was logged, with the same buttons, and once it is kept
    /// the note is gone.
    @Test func anAnswerThatCouldNotBeKeptIsSaid() async throws {
        let home = URL.temporaryDirectory.appending(path: "pump-" + UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: home) }
        let clock = FakeClock(Self.monday, steady: true)
        let iOS = MadeUpIOS(clock)
        let notices = PumpNotices(system: iOS, clock: clock, paths: SukraraPaths(home: home))
        await notices.take(.changed) { _ in .failure(.notStored) }
        let note = try #require(iOS.delivered.values.first)
        #expect(iOS.delivered.count == 1 && note.sound == nil)
        #expect(note.title == "Not Saved: Set Change" && !note.body.isEmpty)
        #expect(note.categoryIdentifier == "pumpCare.set" && note.userInfo[PumpNotices.key] as? String == "set")
        await notices.take(.refill(isSetToo: true)) { _ in .failure(.notStored) }
        #expect(iOS.delivered.values.map(\.categoryIdentifier) == ["pumpCare.refill"])
        await notices.take(.changed) { _ in .success(()) }
        #expect(iOS.delivered.isEmpty)
    }

    @Test func whatAnActionSays() {
        #expect(PumpNotices.answer("changed", .set) == .changed)
        #expect(PumpNotices.answer("refillOnly", .refill) == .refill(isSetToo: false))
        #expect(PumpNotices.answer(UNNotificationDismissActionIdentifier, .clock) == .clockSeen)
        #expect(PumpNotices.answer(UNNotificationDismissActionIdentifier, .set) == nil)
    }

    // MARK: where alarms ring

    @Test func theAnswerHoldsOnlyWhileItsPumpIsHeard() async throws {
        let (world, care, _) = await world(from: .careLink)
        await world.tell(.pump(pump(at: now)))
        var rules = world.logic.alerts.settings
        (rules.rings, rules.ringsPump) = ([.pump], PumpSystem.miniMed.rawValue)
        _ = await world.logic.set(alerts: rules)
        #expect(world.logic.alerts.ringSettings.rings == [.pump])
        // its data stops: every alert rings as set
        await world.pass(minutes: 30)
        #expect(care.holds(rules, at: world.clock.now) == false && world.logic.alerts.ringSettings.rings.isEmpty)
        #expect(world.logic.alerts.settings.rings == [.pump])
    }

    @Test func anotherPumpTakesTheAnswerAway() async throws {
        let (world, _, _) = await world(from: .careLink)
        await world.tell(.pump(pump(at: now)))
        var rules = world.logic.alerts.settings
        (rules.rings, rules.ringsPump) = ([.pump], PumpSystem.miniMed.rawValue)
        _ = await world.logic.set(alerts: rules)
        world.logic.parts.pump.take(.init(isUsed: true, system: .tandem))
        await world.logic.settled()
        #expect(
            world.logic.alerts.settings.rings.isEmpty && world.logic.alerts.settings.ringsPump.isEmpty)
    }

    @Test func turnOffOnTheChecklistKeepsEverythingElse() async throws {
        let (world, _, _) = await world()
        let before = world.logic.alerts.settings
        await world.logic.parts.pump.turnHighCheckOff()
        var expected = before
        expected.highCheck = false
        #expect(world.logic.alerts.settings == expected)
    }
}
