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

/// iOS's service hangs (seen on 26 December 2026: its scheduler after a restart, for minutes): it takes nothing away, ends no alarm and
/// doesn't say which there are. Sukrara goes on as ever, and once iOS answers nothing newer is gone.
@MainActor @Suite struct HangingIOSTests {
    private static let nothingBack: Set<MadeUpIOS.Question> = [.end, .alarms, .waiting]

    private func pocket(byAlarm: Bool, lowToo: Bool = false) async -> Pocket {
        var settings = AlertSettings()
        settings[.veryLow].alarm = byAlarm
        settings[.low].alarm = lowToo
        settings[.noData].alarm = byAlarm
        return await Pocket(settings)
    }

    private func hang(_ p: Pocket) { (p.ios.silent, p.ios.isStuck) = (Self.nothingBack, true) }

    private func planned(_ p: Pocket) -> Set<String> { Set(p.ios.toCome.values.map(\.request.content.title)) }

    @Test(arguments: [true, false], [true, false])
    func aVeryLowRingsWhileALowIsNotTakenBack(byAlarm: Bool, restarted: Bool) async {
        let p = await pocket(byAlarm: byAlarm, lowToo: byAlarm)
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
    @Test(arguments: [true, false]) func aLowThatIsBackStays(byAlarm: Bool) async {
        let p = await pocket(byAlarm: byAlarm)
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

    /// Alarms forbidden in iOS's settings and allowed again: the end of the older alarm of a ring, heard late, doesn't take the newer one of the same ring.
    @Test func anEndThatComesLateTakesNoNewerAlarm() async {
        let p = await pocket(byAlarm: true)
        await p.read(110)
        let had = Set(p.ios.alarmsToCome.keys)
        #expect(!had.isEmpty)
        p.ios.silent = [.end]
        for allowed in [false, true] {
            p.ios.alarmsAllowed = allowed
            await p.wake { $0.tick() }
        }
        await p.ios.answers()
        await p.wake { _ in }
        #expect(Set(p.ios.alarmsToCome.keys).isDisjoint(with: had) && p.ios.alarmsToCome.count == had.count)
    }

    /// The same with somebody who is followed: their very low rings here.
    @Test(arguments: [true, false]) func aFollowedVeryLowRings(byAlarm: Bool) async throws {
        let p = await pocket(byAlarm: byAlarm, lowToo: byAlarm)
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
    /// The removals that never came back.
    private(set) var hanging: [[String]] = []
    private(set) var most = 0

    func add(_ request: UNNotificationRequest, _ done: @escaping @Sendable ((any Error)?) -> Void) {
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
            guard let i = toCome.firstIndex(where: { $0.content.userInfo[Seats.ringKey] as? String == id }) else {
                return
            }
            shown.insert(toCome.remove(at: i).identifier)
        }
    }
}

@MainActor @Suite struct SeatsTests {
    private let file = FileManager.default.temporaryDirectory.appending(path: "seats-\(UUID().uuidString).json")

    private func note(_ id: String) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        content.title = id
        return UNNotificationRequest(
            identifier: id, content: content,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: 600, repeats: false))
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
