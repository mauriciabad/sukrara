// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// What goes into Apple Health, that nothing is there twice, and that nothing is lost however it refuses.
struct HealthTests {
    private let world = HealthWorld()

    @Test func onlyNumbersOneAMinuteAndNothingOfTheFuture() async {
        world.readings = [
            world.reading(100, 31 * 24 * 60), world.reading(101, 6), world.reading(39, 5), world.reading(401, 4),
            world.reading(120, 1.4), world.reading(121, 1.1), world.reading(130, -5),
        ]
        await world.turnOn()
        // 1.4 and 1.1 minutes ago are in the same minute: the newest stands for it
        #expect(world.store.glucose == [101, 121])
        #expect(world.store.saved.allSatisfy { $0.isOwnSensors })
        #expect(
            world.store.saved.last?.id == "sukrara-glucose-\(Int64(world.clock.now.timeIntervalSince1970 / 60) - 6)")
    }

    @Test func thirtyDaysOnceThenOnlyWhatIsNew() async {
        world.readings = (1...10).reversed().filter { $0 != 5 }.map { world.reading(100, Double($0)) }
        await world.turnOn()
        #expect(world.store.saved.count == 9)
        await world.look()
        #expect(world.store.saved.count == 9)
        // the sensor fills a gap, and says a new one
        await world.add(world.reading(105, 5), world.reading(110, 0))
        #expect(world.store.saved.suffix(2).map(\.amount) == [110, 105])
        #expect(world.writer.facts.state == .written(world.clock.now))
    }

    @Test func anotherValueReplacesTheOneThatIsThere() async {
        world.readings = [world.reading(100, 5), world.reading(72, 1)]
        await world.turnOn()
        await world.add(world.reading(52, 1))
        #expect(world.store.glucose == [100, 52])
        // corrected while the clock was an hour ahead, and again once it is right and Sukrara started again: Health takes only a
        // higher version
        world.clock.advance(by: 3600)
        await world.add(world.reading(55, 61))
        world.clock.advance(by: -3600)
        await world.startAgain()
        await world.add(world.reading(61, 1))
        #expect(world.store.glucose == [100, 61])
    }

    @Test func aValueThatBecomesLowGoesFromThere() async {
        world.readings = [world.reading(100, 5), world.reading(44, 1)]
        await world.turnOn()
        await world.add(world.reading(39, 1))
        #expect(world.store.glucose == [100])
        await world.add(world.reading(45, 1))
        #expect(world.store.glucose == [100, 45])
    }

    @Test func whatHealthRefusesGoesInLater() async {
        world.readings = [world.reading(90, 2), world.reading(72, 1)]
        await world.turnOn()
        world.store.refusal = .failed(99)
        await world.add(world.reading(52, 1), world.reading(60, 0))
        #expect(world.writer.facts.state == .failing(since: world.clock.now))
        #expect(world.store.glucose == [90, 72])
        world.store.refusal = nil
        // not before its time, and also over a restart
        await world.look()
        #expect(world.store.glucose == [90, 72])
        world.clock.advance(by: 2 * 86400)
        await world.startAgain()
        #expect(world.store.glucose == [90, 52, 60])
        #expect(world.writer.facts.failed == nil)
        #expect(world.store.saved.count == 4)
    }

    @Test func oneThatHealthDoesNotTakeHoldsUpNothingOfTheOther() async {
        world.readings = [world.reading(90, 2)]
        world.entries = [world.entry(.carbs, 15, 1)]
        world.store.refuses = .carbs
        await world.turnOn()
        #expect(world.store.held.values.map(\.kind) == [.glucose])
        #expect(world.writer.facts.failed != nil)
        world.store.refuses = nil
        world.clock.advance(by: 301)
        await world.add(world.reading(80, 0))
        #expect(world.store.held.count == 3)
        #expect(world.writer.facts.failed == nil)
    }

    @Test func correctedWhileItIsBeingWritten() async {
        world.readings = [world.reading(90, 2), world.reading(72, 1)]
        world.store.during = { [world] in
            world.store.during = nil
            world.put(world.reading(52, 1))
        }
        await world.turnOn()
        #expect(world.store.glucose == [90, 52])
    }

    @Test func aMonthGoesInWholeAndInTheBackgroundPieceByPiece() async {
        world.readings = (0..<1200).reversed().map { world.reading(100, Double($0)) }
        world.writer.isInFront = false
        await world.turnOn()
        #expect(world.store.glucose.count == HealthRules.batch)
        #expect(world.store.shows(world.clock.now) == 100)
        await world.look()
        #expect(world.store.glucose.count == 2 * HealthRules.batch)
        world.writer.isInFront = true
        await world.look()
        #expect(world.store.glucose.count == 1200)
        #expect(world.store.saved.count == 1200)
    }

    @Test func nothingOfAnybodyElse() async {
        world.isOwn = false
        world.readings = [world.reading(100, 1)]
        world.entries = [world.entry(.carbs, 15, 1)]
        await world.turnOn()
        #expect(world.store.saved.isEmpty)
        world.isOwn = true
        // the person changes while a piece is on its way: the next one stays here
        world.readings = (0..<1200).reversed().map { world.reading(100, Double($0)) }
        world.store.during = { [world] in world.isOwn = false }
        await world.look()
        #expect(world.store.glucose.count <= HealthRules.batch)
    }

    @Test func aNewInstallOrAnotherPhoneAddsNoCopies() async {
        world.readings = [world.reading(90, 2), world.reading(72, 1)]
        world.entries = [world.entry(.rapid, 2, 1), world.entry(.carbs, 15, 1)]
        await world.turnOn()
        world.forgetAll()
        await world.startAgain()
        #expect(!world.writer.facts.isOn)
        await world.turnOn()
        #expect(world.store.held.count == 4)
    }

    @Test func anotherSourceAddsNoCopies() async {
        world.readings = [world.reading(90, 12), world.reading(91, 11), world.reading(92, 10)]
        await world.turnOn()
        // an account has the same hours with times of its own, and one from later
        world.history = "account"
        world.kind = .libreLinkUp
        world.readings = [world.reading(90, 13), world.reading(92, 9), world.reading(99, 5)]
        await world.look()
        #expect(world.store.glucose == [90, 91, 92, 99])
        #expect(world.store.saved.last?.isOwnSensors == false)
    }

    @Test func insulinAndCarbsWithWhatTheyWereFor() async throws {
        var pen = world.entry(.rapid, 4, 30)
        pen.pen = "123"
        world.entries = [
            pen, world.entry(.long, 12, 20), world.entry(.carbs, 15, 10), world.entry(.note, 0, 5),
            world.entry(.site, 0, 5),
            world.entry(.carbs, 30, -20), world.entry(.carbs, 40, 31 * 24 * 60),
        ]
        await world.turnOn()
        let held = world.store.held.values.sorted { $0.at < $1.at }
        #expect(held.map(\.kind) == [.insulin, .insulin, .carbs])
        #expect(held.map(\.amount) == [4, 12, 15])
        #expect(held.map(\.isBasal) == [false, true, false])
        #expect(held.map(\.isTyped) == [false, true, true])
        // planned for later: in its time
        world.clock.advance(by: 21 * 60)
        await world.look()
        #expect(world.store.held.count == 4)
    }

    @Test func changedAndDeletedEntriesFollow() async {
        var meal = world.entry(.carbs, 15, 10), dose = world.entry(.rapid, 2, 10)
        world.entries = [meal, dose]
        await world.turnOn()
        meal.a = 20
        meal.u += 1
        dose.del = true
        dose.u += 1
        world.entries = [meal, dose]
        // locked: what is new goes in, nothing can be deleted
        world.store.isLocked = true
        await world.look()
        #expect(world.store.held.values.map(\.amount).sorted() == [2, 20])
        world.store.isLocked = false
        await world.startAgain()
        #expect(world.store.held.values.map(\.amount) == [20])
        // put back by an undo
        dose.del = false
        dose.u += 1
        world.entries = [meal, dose]
        await world.look()
        #expect(world.store.held.values.map(\.amount).sorted() == [2, 20])
        // carbs that were insulin after all
        meal.k = .rapid
        meal.a = 3
        meal.u += 1
        world.entries = [meal, dose]
        await world.look()
        #expect(world.store.held.values.map(\.kind) == [.insulin, .insulin])
    }

    @Test func deletedWhileItWasOff() async {
        var dose = world.entry(.rapid, 2, 10)
        world.entries = [dose]
        await world.turnOn()
        _ = await world.writer.set(on: false)
        dose.del = true
        dose.u += 1
        world.entries = [dose]
        await world.look()
        #expect(world.store.held.count == 1)
        await world.turnOn()
        #expect(world.store.held.isEmpty)
    }

    @Test func eachIsAllowedForItself() async {
        world.readings = [world.reading(90, 2)]
        world.entries = [world.entry(.rapid, 2, 1), world.entry(.carbs, 15, 1)]
        world.store.answer = [.carbs]
        await world.turnOn()
        #expect(world.store.held.values.map(\.kind) == [.carbs])
        #expect(world.writer.facts.missing == [.glucose, .insulin])
        // allowed in Health days later
        world.clock.advance(by: 3 * 86400)
        world.store.now = [.glucose, .insulin, .carbs]
        await world.look()
        #expect(world.store.held.count == 3)
        // and nothing at all any more
        world.store.now = []
        await world.add(world.reading(80, 0))
        #expect(world.writer.facts.state == .notAllowed)
        world.store.now = [.glucose]
        await world.look()
        #expect(world.store.glucose == [90, 80])
    }

    @Test func refusedItStaysOffAndSaysSo() async {
        world.store.answer = []
        let answer = await world.writer.set(on: true)
        #expect(throws: Refusal.notAllowed) { try answer.get() }
        #expect(world.writer.facts.state == .refused)
        // allowed in Health since: the note goes, and the switch is the person's
        world.store.now = [.glucose]
        world.writer.cameToFront()
        await world.writer.settled()
        #expect(world.writer.facts.state == .off)
    }

    @Test func offWritesNothingMoreAndDeletesNothing() async {
        world.readings = [world.reading(90, 2)]
        await world.turnOn()
        _ = await world.writer.set(on: false)
        await world.add(world.reading(80, 0))
        #expect(world.store.glucose == [90])
        // on again: also what the person deleted in Health comes back
        world.store.held = [:]
        await world.turnOn()
        #expect(world.store.glucose == [90, 80])
    }

    @Test func aFileThatCannotBeWrittenLeavesTheSwitch() async throws {
        world.readings = [world.reading(90, 2)]
        try FileManager.default.setAttributes([.posixPermissions: 0o500], ofItemAtPath: world.folder.path)
        defer { try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: world.folder.path) }
        let answer = await world.writer.set(on: true)
        #expect(throws: Refusal.notStored) { try answer.get() }
        #expect(!world.writer.facts.isOn)
        #expect(world.store.saved.isEmpty)
    }

    /// Until the Apple account has HealthKit a signed build goes without: the two files differ by that alone.
    @Test func theTwoEntitlementsAreTheSameButForHealth() throws {
        let config = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().appending(path: "Config")
        func read(_ name: String) throws -> NSDictionary {
            try #require(NSDictionary(contentsOf: config.appending(path: name)))
        }
        let with = try #require(try read("App-Health.entitlements").mutableCopy() as? NSMutableDictionary)
        #expect(with["com.apple.developer.healthkit"] as? Bool == true)
        with.removeObject(forKey: "com.apple.developer.healthkit")
        #expect(with == (try read("App.entitlements")))
    }

    @Test func runsJoinAndPart() throws {
        var runs = MinuteRuns()
        runs.add([1, 2, 3, 8, 7])
        #expect(runs.runs == [[1, 3], [7, 8]])
        #expect(runs.contains(2) && !runs.contains(5) && runs.contains(5, near: 2) && !runs.contains(11, near: 2))
        #expect(try JSONDecoder().decode(MinuteRuns.self, from: JSONEncoder().encode(runs)) == runs)
        runs.add([4, 5, 6])
        #expect(runs.runs == [[1, 8]])
        runs.remove([2, 7, 20])
        #expect(runs.runs == [[1, 1], [3, 6], [8, 8]])
        runs.forget(before: 5)
        #expect(runs.runs == [[5, 6], [8, 8]])
    }
}

/// A Health that behaves as Apple says: one record an id, the one with the highest version; locked it takes and deletes nothing.
final class HandHealth: HealthStoring {
    var isThere = true
    var isLocked = false
    /// What the person answers on iOS's sheet, and what holds now.
    var answer = Set(HealthKind.allCases)
    var now: Set<HealthKind> = []
    private var wasAsked = false
    var refusal: HealthRefusal?
    /// It fails with these alone.
    var refuses: HealthKind?
    /// Once, while records are on their way.
    var during: (() -> Void)?

    private(set) var saved: [HealthRecord] = []
    var held: [String: HealthRecord] = [:]

    var glucose: [Int] { held.values.filter { $0.kind == .glucose }.sorted { $0.at < $1.at }.map { Int($0.amount) } }
    func shows(_ t: Date) -> Int? {
        held["sukrara-glucose-\(Int64((t.timeIntervalSince1970 / 60).rounded(.down)))"].map { Int($0.amount) }
    }

    func allowed() async -> Set<HealthKind> { now }
    func ask() async {
        guard !wasAsked else { return }
        (wasAsked, now) = (true, answer)
    }

    func save(_ records: [HealthRecord]) async throws(HealthRefusal) {
        during?()
        await Task.yield()
        if let refusal { throw refusal }
        if records.contains(where: { $0.kind == refuses }) { throw .failed(3) }
        guard records.allSatisfy({ now.contains($0.kind) }) else { throw .notAllowed }
        saved += records
        for one in records where one.version > held[one.id]?.version ?? -1 { held[one.id] = one }
    }

    func delete(_ ids: [String], of kind: HealthKind) async throws(HealthRefusal) {
        if isLocked { throw .locked }
        if let refusal { throw refusal }
        guard now.contains(kind) else { throw .notAllowed }
        for id in ids where held[id]?.kind == kind { held[id] = nil }
    }
}

private final class HealthWorld {
    let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_030))
    let store = HandHealth()
    let folder = URL.temporaryDirectory.appending(path: "health-" + UUID().uuidString, directoryHint: .isDirectory)
    var history = "me"
    var kind = PhoneModel.SourceKind.sensor
    var isOwn = true
    var readings: [Reading] = []
    var entries: [Treatment] = []
    private(set) var writer: HealthWriter!

    init() {
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        make()
    }

    isolated deinit { try? FileManager.default.removeItem(at: folder) }

    private func make() {
        writer = HealthWriter(
            store: store, files: (JSONFileStore(url: file("health")), JSONFileStore(url: file("health-log"))),
            clock: clock,
            own: { [unowned self] in
                isOwn
                    ? HealthOwn(history: history, kind: kind, readings: readings, log: LogFacts(entries: entries)) : nil
            }, telling: { _ in })
        writer.isInFront = true
    }

    func turnOn() async {
        _ = await writer.set(on: true)
        await writer.settled()
    }

    func look() async {
        writer.look()
        await writer.settled()
    }

    func startAgain() async {
        make()
        await writer.begin()
        await writer.settled()
    }

    private func file(_ name: String) -> URL { folder.appending(path: "\(name).json", directoryHint: .notDirectory) }

    func forgetAll() {
        for name in ["health", "health-log"] { try? FileManager.default.removeItem(at: file(name)) }
    }

    func put(_ new: Reading...) {
        for one in new {
            readings.removeAll { $0.t == one.t }
            readings.append(one)
        }
        readings.sort { $0.t < $1.t }
        writer.added(new)
    }

    func add(_ new: Reading...) async {
        for one in new { put(one) }
        await writer.settled()
    }

    func reading(_ mgdl: Int, _ minutesAgo: Double) -> Reading {
        Reading(t: clock.now.addingTimeInterval(-minutesAgo * 60), mgdl: mgdl)
    }

    func entry(_ kind: Treatment.Kind, _ amount: Double, _ minutesAgo: Double) -> Treatment {
        let now = clock.now.timeIntervalSince1970
        return Treatment(k: kind, a: amount, t: Int64(now - minutesAgo * 60), u: Int64(now * 1000), o: .phone)
    }
}
