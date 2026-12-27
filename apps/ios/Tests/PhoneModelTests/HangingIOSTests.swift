// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// iOS's scheduler of notifications hangs (seen on 26 December 2026 in a simulator, after a restart, for minutes): it plans nothing, takes
/// nothing away and doesn't say what waits. Sukrara goes on as ever, and once iOS answers nothing newer is gone. `seated`: with the real
/// `Seats` in between.
@MainActor @Suite struct HangingIOSTests {
    private func pocket(byAlarm: Bool, lowToo: Bool = false, seated: Bool) async -> Pocket {
        var settings = AlertSettings()
        settings[.veryLow].alarm = byAlarm
        settings[.low].alarm = lowToo
        settings[.noData].alarm = byAlarm
        return await Pocket(settings, seated: seated)
    }

    private func hang(_ p: Pocket) { (p.ios.silent, p.ios.isStuck) = ([.waiting], true) }

    private func planned(_ p: Pocket) -> Set<String> { Set(p.ios.toCome.values.map(\.request.content.title)) }

    @Test(arguments: [(true, true), (true, false), (false, true), (false, false)], [true, false])
    func aVeryLowRingsWhileALowIsNotTakenBack(_ how: (byAlarm: Bool, seated: Bool), restarted: Bool) async {
        let byAlarm = how.byAlarm
        let p = await pocket(byAlarm: byAlarm, lowToo: byAlarm, seated: how.seated)
        await p.read(110)
        await p.read(65)
        p.sleep(60)
        hang(p)
        if restarted { await p.launch() }
        let before = p.ios.given.count
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 45, sensorRate: 0))
        // in the very turn of the reading
        #expect(p.ios.given.dropFirst(before).first?.what == "Very low")
        await p.wake { _ in }
        p.sleep(4)
        #expect(p.ios.sounded.last == (byAlarm ? "alarm Very low" : "notification Very low"))
        // and the next ones, with iOS as it is
        p.sleep(56)
        await p.read(44)
        if restarted {
            // as every start does, it goes on from the last reading
            await p.launch()
            await p.read(44)
        }
        await p.ios.answers()
        await p.wake { $0.tick() }
        #expect(
            planned(p).isSuperset(of: ["Very low", "No data"]) && !planned(p).contains("Low"),
            "\(planned(p)) \(p.ios.sounded)")
        #expect(p.shown == ["Very low"])
        if byAlarm {
            #expect(p.ios.ringing.values.map(\.title) == ["Very low"])
            #expect(p.ios.alarmsToCome.values.contains { $0.title == "No data" })
            #expect(!p.ios.alarmsToCome.values.contains { $0.title == "Low" })
        }
        // the repeat, and No Readings when nothing comes any more
        p.ios.sounded = []
        p.sleep(25 * 60)
        #expect(
            p.ios.sounded.contains { $0.hasSuffix("Very low") } && p.ios.sounded.contains { $0.hasSuffix("No data") })
        #expect(!p.ios.sounded.contains { $0.hasSuffix(" Low") }, "\(p.ios.sounded)")
    }

    /// Over, and low again before iOS has heard of either: the second low is what stays.
    @Test(arguments: [true, false], [true, false]) func aLowThatIsBackStays(byAlarm: Bool, seated: Bool) async {
        let p = await pocket(byAlarm: byAlarm, seated: seated)
        await p.read(110)
        await p.read(45)
        p.sleep(60)
        hang(p)
        for mgdl in [110, 45, 110, 45] {
            await p.read(mgdl)
            p.sleep(60)
        }
        await p.ios.answers()
        // a repeat that rang in the hang goes with the removals from before it was given again: the next reading shows the low
        p.sleep(60)
        await p.read(44)
        // its repeat is due by now, and an alarm rings 2 s after it is given
        p.sleep(4)
        #expect(p.shown == ["Very low"], "\(p.ios.shown) \(p.ios.sounded)")
        #expect(planned(p).isSuperset(of: ["Very low", "No data"]))
        if byAlarm {
            #expect(
                p.ios.ringing.values.map(\.title) == ["Very low"],
                "\(p.ios.sounded) \(p.ios.alarmsToCome.values.map { $0.at.timeIntervalSince(p.clock.now) })")
        }
        p.sleep(60)
        await p.read(110)
        #expect(p.shown.isEmpty && p.ios.ringing.isEmpty && planned(p) == ["No data"], "\(p.shown) \(planned(p))")
    }

    /// Each reading moves *No Readings* on. Sukrara may be ended at any moment of that: iOS never has fewer of them than before, and at the
    /// end each once, as far from this reading as they were from the last.
    @Test(arguments: [true, false], [true, false]) func noRingIsMissingWhileThePlanMovesOn(
        byAlarm: Bool, seated: Bool
    ) async {
        let p = await pocket(byAlarm: byAlarm, seated: seated)
        func due() -> [TimeInterval] { p.ios.toCome.values.map { $0.at.timeIntervalSince(p.clock.now) }.sorted() }
        await p.read(110)
        let before = due()
        #expect(before.count > 1)
        for _ in 0..<5 {
            p.sleep(60)
            p.ios.fewest = p.ios.toCome.count
            await p.read(110)
            #expect(p.ios.fewest == before.count && due() == before && planned(p) == ["No data"], "\(due())")
        }
    }

    /// The same with somebody who is followed: their very low rings here.
    @Test(arguments: [true, false], [true, false]) func aFollowedVeryLowRings(byAlarm: Bool, seated: Bool) async throws
    {
        let p = await pocket(byAlarm: byAlarm, lowToo: byAlarm, seated: seated)
        await p.wake { $0.setMirroring(true) }
        func alert(_ kind: String, _ state: String, _ sgv: Int) throws -> AlertPayload {
            let now = Int(p.clock.now.timeIntervalSince1970)
            return try AlertPayload.decode(
                #"{"v":\#(Wire.version),"type":"alert","id":"\#(kind)-1","k":"\#(kind)","state":"\#(state)","at":\#(now),"t":\#(now),"sgv":\#(sgv),"th":65}"#
            )
        }
        await p.read(60)
        let low = try alert("low", "fire", 60)
        await p.wake { $0.wearerAlert(low) }
        p.sleep(60)
        hang(p)
        let before = p.ios.given.count
        let worse = try alert("very_low", "fire", 45)
        p.alerts.wearerAlert(worse)
        #expect(p.ios.given.dropFirst(before).map(\.what).contains { $0.localizedCaseInsensitiveContains("very low") })
        await p.wake { _ in }
        p.sleep(4)
        let up = p.shown
        await p.ios.answers()
        await p.wake { $0.tick() }
        #expect(p.shown == up && up.count == 1)
        if byAlarm { #expect(p.ios.ringing.count == 1) }
    }
}

/// iOS's row of notifications, by what its frameworks do: one that is to come takes the place of the one with its id, above 64 those
/// given the longest ago go, and a removal of what waits holds everything behind it until iOS answers.
private nonisolated final class MadeUpNotes: NoteCenter, @unchecked Sendable {
    private let lock = NSRecursiveLock()
    var toCome: [UNNotificationRequest] = []
    var shown: Set<String> = []
    var isAllowed = true
    /// It has what it is given, and says so, only at `catchesUp`; until then it answers by what it had.
    var isBehind = false
    private var late: [() -> Void] = []
    func catchesUp() {
        lock.withLock {
            isBehind = false
            late.forEach { $0() }
            late = []
        }
    }
    /// The removals that never came back.
    private(set) var hanging: [[String]] = []
    private(set) var most = 0

    func add(_ request: UNNotificationRequest, _ done: @escaping @Sendable ((any Error)?) -> Void) {
        nonisolated(unsafe) let request = request
        let isLate = lock.withLock {
            if isBehind { late.append { [self] in add(request, done) } }
            return isBehind
        }
        guard !isLate else { return }
        let error: (any Error)? = lock.withLock {
            guard isAllowed else { return MadeUpIOS.Refused() }
            guard request.trigger != nil else {
                shown.insert(request.identifier)
                return nil
            }
            toCome.removeAll { $0.identifier == request.identifier }
            toCome.append(request)
            most = max(most, toCome.count)
            toCome.removeFirst(max(0, toCome.count - 64))
            return nil
        }
        DispatchQueue.global().async { done(error) }
    }
    func removeDelivered(_ ids: [String]) { lock.withLock { shown.subtract(ids) } }
    func pending() async -> [UNNotificationRequest] { lock.withLock { toCome } }
    func removeWaiting(_ ids: [String]) { lock.withLock { hanging.append(ids) } }
    /// Those that say something, by whose they are.
    var rings: Set<String> {
        lock.withLock {
            Set(toCome.compactMap { $0.content.userInfo[Seats.ringKey] as? String }.filter { !$0.isEmpty })
        }
    }
    /// Its time has come.
    func fire(_ id: String) {
        lock.withLock {
            guard
                let i = toCome.firstIndex(where: {
                    $0.content.userInfo[Seats.ringKey] as? String ?? $0.identifier == id
                })
            else { return }
            shown.insert(toCome.remove(at: i).identifier)
        }
    }
}

@MainActor @Suite struct SeatsTests {
    private let file = FileManager.default.temporaryDirectory.appending(path: "seats-\(UUID().uuidString).json")

    private func note(_ id: String) -> UNNotificationRequest { note(id, in: 600) }

    private func note(_ id: String, in seconds: TimeInterval) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        content.title = id
        return UNNotificationRequest(
            identifier: id, content: content,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: seconds, repeats: false))
    }

    /// 48 rings move on with each reading for a day, and a reminder given at its start is still there: iOS never has more than it keeps,
    /// and is never asked for what would hold the next alert.
    @Test func whatMovesOnTakesTheSeatsOfWhatWas() async {
        let ios = MadeUpNotes()
        let seats = Seats(center: ios, file: nil)
        _ = await seats.add([note("sensor ends")], inPlaceOf: [])
        var old: [String] = []
        for reading in 0..<200 {
            let new = (0..<48).map { "\(reading).\($0)" }
            _ = await seats.add(new.map(note), inPlaceOf: old)
            old = new
        }
        #expect(ios.rings == Set(old + ["sensor ends"]))
        // a low between them, over and back
        for _ in 0..<20 {
            _ = await seats.add((0..<12).map { note("low.\($0)") }, inPlaceOf: [])
            seats.takeAway((0..<12).map { "low.\($0)" })
        }
        #expect(ios.rings == Set(old + ["sensor ends"]) && ios.most <= 64 && ios.hanging.isEmpty, "\(ios.most)")
    }

    /// Taken away and wanted again before iOS has said anything: it stays.
    @Test func whatIsWantedAgainStays() async {
        let ios = MadeUpNotes()
        let seats = Seats(center: ios, file: nil)
        _ = await seats.add([note("a"), note("b"), note("c")], inPlaceOf: [])
        let moves = Task.immediate { await seats.add([note("d")], inPlaceOf: ["a", "b", "c"]) }
        let again = Task.immediate { await seats.add([note("b"), note("c")], inPlaceOf: []) }
        _ = await (moves.value, again.value)
        #expect(ios.rings == ["b", "c", "d"])
    }

    /// Started again, also without its file: a ring is known by what iOS has, shown or to come.
    @Test(arguments: [true, false]) func afterARestart(hasFile: Bool) async {
        let ios = MadeUpNotes()
        defer { try? FileManager.default.removeItem(at: file) }
        _ = await Seats(center: ios, file: file).add(["a", "b", "c"].map(note), inPlaceOf: [])
        ios.fire("a")
        if !hasFile { try? FileManager.default.removeItem(at: file) }
        let seats = Seats(center: ios, file: file)
        #expect(Set(await seats.waiting().map(\.identifier)) == ["b", "c"])
        seats.takeAway(["a", "b"])
        #expect(ios.rings == ["c"] && (!hasFile || ios.shown.isEmpty))
        #expect(await seats.waiting().map(\.identifier) == ["c"])
    }

    /// iOS starts Sukrara before the iPhone was unlocked after a restart: the file can't be read. Every ring iOS has from before stays, also
    /// when something new comes.
    @Test func whatIsGivenWithoutTheFileReplacesNothing() async {
        let ios = MadeUpNotes()
        defer { try? FileManager.default.removeItem(at: file) }
        _ = await Seats(center: ios, file: file).add([note("a")], inPlaceOf: [])
        _ = await Seats(center: ios, file: nil).add([note("b")], inPlaceOf: [])
        #expect(ios.rings == ["a", "b"])
    }

    /// The file is behind (the storage was full, the iPhone lost power just after a reading): the seat is of the ring that iOS has there. The
    /// one the file says takes its place then, and doesn't go with it.
    @Test func whatIOSHasInASeatCounts() async throws {
        let ios = MadeUpNotes()
        defer { try? FileManager.default.removeItem(at: file) }
        let before = Seats(center: ios, file: file)
        _ = await before.add([note("a"), note("b")], inPlaceOf: [])
        let behind = try Data(contentsOf: file)
        _ = await before.add([note("c"), note("d")], inPlaceOf: ["a", "b"])
        #expect(ios.rings == ["c", "d"])
        try behind.write(to: file)
        let after = Seats(center: ios, file: file)
        #expect(Set(await after.waiting().map(\.identifier)) == ["c", "d"])
        // as the plan's check does it: those of the file are missing, those of iOS nobody knows
        _ = await after.add([note("a"), note("b")], inPlaceOf: ["c", "d"])
        #expect(ios.rings == ["a", "b"])
        #expect(Set(await after.waiting().map(\.identifier)) == ["a", "b"])
    }

    /// The same, and iOS has both rings of the file, each in the other's seat: both stay.
    @Test func ringsInEachOthersSeatsStay() async throws {
        let ios = MadeUpNotes()
        defer { try? FileManager.default.removeItem(at: file) }
        let before = Seats(center: ios, file: file)
        _ = await before.add([note("a"), note("b")], inPlaceOf: [])
        let behind = try Data(contentsOf: file)
        let seats = ios.toCome.map(\.identifier)
        before.takeAway(["a", "b"])
        _ = await before.add([note("a"), note("b")], inPlaceOf: [])
        #expect(ios.toCome.map(\.identifier) == seats.reversed() && ios.toCome.map(\.content.title) == ["a", "b"])
        try behind.write(to: file)
        let after = Seats(center: ios, file: file)
        #expect(Set(await after.waiting().map(\.identifier)) == ["a", "b"])
        #expect(ios.rings == ["a", "b"])
        after.takeAway(["a"])
        #expect(ios.rings == ["b"])
    }

    /// iOS says what waits by a state from before the last one it was given: that one keeps its seat, where another ring or none was. The other
    /// takes nothing with it, and it can be taken away itself.
    @Test(arguments: [true, false]) func anAnswerFromBeforeChangesNothing(isInPlace: Bool) async throws {
        let ios = MadeUpNotes()
        let seats = Seats(center: ios, file: nil)
        _ = await seats.add([note("a")], inPlaceOf: [])
        if !isInPlace {
            seats.takeAway(["a"])
            // iOS has said that it has the empty one
            try await Task.sleep(for: .milliseconds(100))
        }
        ios.isBehind = true
        let given = Task.immediate { await seats.add([note("b")], inPlaceOf: isInPlace ? ["a"] : []) }
        #expect(await seats.waiting().map(\.identifier) == (isInPlace ? ["a"] : []))
        seats.takeAway(["a"])
        ios.catchesUp()
        _ = await given.value
        #expect(ios.rings == ["b"])
        #expect(await seats.waiting().map(\.identifier) == ["b"])
        ios.isBehind = true
        let again = Task.immediate { await seats.add([note("c")], inPlaceOf: ["b"]) }
        _ = await seats.waiting()
        seats.takeAway(["c"])
        ios.catchesUp()
        _ = await again.value
        #expect(ios.rings.isEmpty)
    }

    /// One rings while iOS is still to take it away, and its seat is the next one's already: it doesn't stay on the Lock Screen. But what is
    /// there once the next one's time has come may be that one: it stays.
    @Test(arguments: [true, false]) func whatRangBeforeItWentGoes(isNextDue: Bool) async throws {
        let ios = MadeUpNotes()
        let seats = Seats(center: ios, file: nil)
        _ = await seats.add([note("a")], inPlaceOf: [])
        try await Task.sleep(for: .milliseconds(100))
        ios.isBehind = true
        seats.takeAway(["a"])
        ios.fire("a")
        #expect(ios.shown.count == 1)
        let next = Task.immediate { await seats.add([note("b", in: isNextDue ? 0.01 : 600)], inPlaceOf: []) }
        try await Task.sleep(for: .milliseconds(100))
        ios.catchesUp()
        _ = await next.value
        #expect(ios.rings == ["b"] && ios.shown.count == (isNextDue ? 1 : 0))
    }

    /// *Unlock your iPhone* comes then, as the app ends: it stands in no ring's place, none stands in its later, and after the unlock it
    /// goes, shown or not yet.
    @Test(arguments: [true, false]) func whatIsGivenAtTheEndTakesNoSeat(isShown: Bool) async {
        let ios = MadeUpNotes()
        defer { try? FileManager.default.removeItem(at: file) }
        func seats(_ file: URL?) -> Seats { Seats(center: ios, file: file, ends: ["unlock"]) }
        let before = seats(file)
        _ = await before.add([note("a"), note("b"), note("c")], inPlaceOf: [])
        before.takeAway(["b"])
        for ring in ["d", "e"] {
            let rings = ios.rings
            seats(nil).addAtTheEnd(note("unlock")) {}
            #expect(ios.rings == rings && ios.toCome.contains { $0.content.title == "unlock" })
            if isShown { ios.fire("unlock") }
            #expect(ios.shown.count == (isShown ? 1 : 0))
            let after = seats(file)
            after.takeAway(["unlock"])
            #expect(ios.shown.isEmpty && !ios.toCome.contains { $0.content.title == "unlock" } && ios.rings == rings)
            _ = await after.waiting()
            _ = await after.add([note(ring)], inPlaceOf: [])
        }
        #expect(ios.rings == ["a", "c", "d", "e"])
    }

    /// Notifications are off: only then is iOS asked to remove, elsewhere. It never answers, and what comes later isn't what it removes.
    @Test func whileNotificationsAreOff() async {
        let ios = MadeUpNotes()
        let seats = Seats(center: ios, file: nil)
        _ = await seats.add([note("low")], inPlaceOf: [])
        ios.isAllowed = false
        seats.takeAway(["low"])
        for _ in 0..<200 where ios.hanging.isEmpty { try? await Task.sleep(for: .milliseconds(10)) }
        let removed = ios.hanging.flatMap(\.self)
        #expect(removed.count == 1)
        let refused = await seats.add([note("x")], inPlaceOf: [])
        #expect(refused.allSatisfy { $0 != nil })
        ios.isAllowed = true
        #expect(await seats.add(note("low")) == nil)
        #expect(ios.toCome.filter { !removed.contains($0.identifier) }.map(\.content.title) == ["low"])
    }
}

extension Seats {
    fileprivate func add(_ request: UNNotificationRequest) async -> (any Error)? {
        await add([request], inPlaceOf: [])[0]
    }
}
