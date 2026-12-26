// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

private let night = (from: 23 * 60, to: 7 * 60)
private let utc: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = .gmt
    return c
}()

/// 26 December 2026 at `hour` o'clock.
private func at(_ hour: Double) -> Date { Date(timeIntervalSince1970: 1_798_243_200 + hour * 3600) }

@Suite struct WatchPaceTests {
    @Test func theDayIsSpreadAndEightStayForTheNight() {
        // 7 AM to 11 PM over 42
        #expect(WatchPace.every(left: 50, now: at(7), night: night, calendar: utc) == 57_600.0 / 42)
        #expect(WatchPace.every(left: 8, now: at(12), night: night, calendar: utc) == nil)
        // never closer than ten minutes
        #expect(WatchPace.every(left: 50, now: at(22), night: night, calendar: utc) == 600)
    }

    @Test func anAlertGoesWithTheLastOneAndNothingGoesWithNone() {
        let pace = WatchPace()
        #expect(pace.isDue(.alert, left: 1, now: at(12), night: night, calendar: utc))
        #expect(!pace.isDue(.change, left: 8, now: at(12), night: night, calendar: utc))
        #expect(pace.isDue(.change, left: 8, now: at(3), night: night, calendar: utc))
        #expect(!pace.isDue(.alert, left: 0, now: at(3), night: night, calendar: utc))
    }

    @Test func aClockSetBackHoldsNothingUp() {
        var pace = WatchPace()
        pace.sent(at: at(12))
        #expect(pace.isDue(.even, left: 40, now: at(9), night: night, calendar: utc))
    }

    /// A day of a reading a minute, with a crossing each hour: what is sent, how old the face gets, what is left at night.
    @Test func aWholeDay() {
        var feed = WatchFeed()
        var link = WatchFeed.Link(isInFront: false, isOnFace: true, left: 50)
        var stand = WatchFeed.Stand(range: 2)
        var last = at(7)
        var longest: TimeInterval = 0
        for minute in 0..<(16 * 60) {
            let now = at(7 + Double(minute) / 60)
            if minute % 120 == 119 { stand.range = stand.range == 2 ? 3 : 2 }
            let ways = feed.ways(
                stand, reading: now.timeIntervalSince1970, link, now: now, night: night, calendar: utc)
            if ways.contains(.face) {
                link.left -= 1
                longest = max(longest, now.timeIntervalSince(last))
                last = now
            }
        }
        #expect(link.left == 8)
        #expect(longest <= 40 * 60)
    }
}

@Suite struct WatchFeedTests {
    private func ways(
        _ feed: inout WatchFeed, _ stand: WatchFeed.Stand, _ reading: TimeInterval?, _ link: WatchFeed.Link,
        _ hour: Double
    ) -> Set<WatchFeed.Way> {
        feed.ways(stand, reading: reading, link, now: at(hour), night: night, calendar: utc)
    }

    @Test func theOpenAppHearsEachReadingOnce() {
        var feed = WatchFeed()
        let open = WatchFeed.Link(isInFront: true)
        #expect(ways(&feed, .init(), 1, open, 12).contains(.message))
        #expect(!ways(&feed, .init(), 1, open, 12.01).contains(.message))
        #expect(ways(&feed, .init(), 2, open, 12.02).contains(.message))
    }

    @Test func theQueueHasOneEachFiveMinutesButAChangeAtOnce() {
        var feed = WatchFeed()
        let away = WatchFeed.Link()
        #expect(ways(&feed, .init(), 1, away, 12) == [.queue])
        #expect(ways(&feed, .init(), 2, away, 12.02) == [])
        #expect(ways(&feed, .init(range: 0), 3, away, 12.03) == [.queue])
        #expect(ways(&feed, .init(range: 0), 4, away, 12.2) == [.queue])
    }

    @Test func anAlertTakesASureOne() {
        var feed = WatchFeed()
        let link = WatchFeed.Link(isOnFace: true, left: 3)
        #expect(ways(&feed, .init(), 1, link, 12) == [.queue])
        #expect(ways(&feed, .init(alerts: [.low]), 2, link, 12.01) == [.face])
        // and its end
        #expect(ways(&feed, .init(), 3, link, 12.05) == [.face])
    }

    /// Without a reading in between, to a watch that is open and to one that is away.
    @Test func theFirstPageGoesAtOnce() {
        var feed = WatchFeed()
        _ = ways(&feed, .init(), 1, .init(), 12)
        #expect(ways(&feed, .init(opensOn: .number), 1, .init(), 12.01) == [.queue])
        #expect(ways(&feed, .init(opensOn: .number), 1, .init(), 12.02) == [])
        _ = ways(&feed, .init(opensOn: .number), 1, .init(isInFront: true), 12.03)
        #expect(ways(&feed, .init(opensOn: .overview), 1, .init(isInFront: true), 12.04).contains(.message))
    }

    @Test func nobodysGlucoseIsSaidToo() {
        var feed = WatchFeed()
        _ = ways(&feed, .init(range: 2), 1, .init(), 12)
        #expect(ways(&feed, .init(), nil, .init(), 12.01) == [.queue])
    }
}

@Suite struct WatchMessageTests {
    private static let now: TimeInterval = 1_798_293_000

    private func message(_ count: Int = 1, sent: TimeInterval = now, minutes: Int = 1440) -> WatchMessage {
        let readings = (0..<minutes).reversed().map {
            GraphReading(t: Self.now - Double($0) * 60, v: 90 + Double($0 % 97), rate: 0.3)
        }
        let config = GraphConfig()
        return WatchMessage(
            count: count, sent: sent,
            card: WidgetSnapshot(
                writtenAt: Self.now, data: CardData(readings: readings, now: Self.now), config: config, unit: .mgdl),
            report: WatchMessage.periods.map { GlucoseReport.count(readings, days: $0, now: Self.now, config: config) })
    }

    @Test func itComesAsItWasSentAndSmall() throws {
        let sent = message(minutes: 3 * 1440)
        let bytes = try sent.packed()
        #expect(bytes.count < 20_000)
        guard case .message(let came) = WatchMessage.read(bytes) else { return #expect(Bool(false), "unreadable") }
        #expect(came.card?.data.latest == sent.card?.data.latest)
        #expect(came.report == sent.report)
        // a day and an hour at one each 5 minutes
        #expect((280...310).contains(came.card?.data.readings.count ?? 0))
    }

    @Test func theVersionAndTheKeyAreTheRegistrys() throws {
        let all = try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("apps/formats.json")))
        let formats = try #require((all as? [String: Any])?["formats"] as? [[String: Any]])
        let mine = try #require(formats.first { $0["format"] as? String == "apple-watch" })
        #expect(mine["version"] as? Int == WatchMessage.version)
        #expect((mine["frozen"] as? [String: Any])?["key"] as? String == WatchMessage.key)
        #expect((mine["frozen"] as? [String: Any])?["acts"] as? String == WatchParcel.key)
        #expect((mine["frozen"] as? [String: Any])?["said"] as? String == WatchSaid.key)
        #expect(try message().packed().first == UInt8(WatchMessage.version))
    }

    @Test func anotherVersionIsSaidAndRubbishIsNothing() throws {
        var bytes = try message().packed()
        bytes[0] = 2
        #expect(WatchMessage.read(bytes) == .other(version: 2))
        #expect(WatchMessage.read(Data([1, 2, 3])) == .unreadable)
        #expect(WatchMessage.read(Data()) == .unreadable)
    }

    @Test func onlyTheNewestIsKept() throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let box = WatchBox(folder: folder)
        #expect(box.keep(try message(5).packed()))
        // the queue brings an older one after it
        #expect(!box.keep(try message(4, sent: Self.now - 300).packed()))
        #expect(!box.keep(try message(5).packed()))
        #expect(box.keep(try message(6, sent: Self.now + 60).packed()))
        // the clock was set back: the number says it is newer
        #expect(box.keep(try message(7, sent: Self.now - 3600).packed()))
        // an iPhone set up anew counts from one
        #expect(box.keep(try message(1, sent: Self.now + 7200).packed()))
        #expect(box.message?.count == 1)
        // damaged on the way: what is here stays
        #expect(!box.keep(Data([UInt8(WatchMessage.version), 2, 3])))
        #expect(box.message?.count == 1)
    }

    /// What was chosen stays through a restart, an iPhone set up anew and the messages of one where nobody has chosen.
    @Test func theFirstPageStaysAsChosen() throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let box = WatchBox(folder: folder)
        func sent(_ count: Int, _ opensOn: WatchOpensOn?, after: TimeInterval = 0) throws -> Data {
            var m = message(count, sent: Self.now + after)
            m.opensOn = opensOn
            return try m.packed()
        }
        #expect(box.opensOn == nil)
        #expect(box.keep(try sent(5, .number)))
        #expect(WatchBox(folder: folder).opensOn == .number)
        // an older message that comes late changes nothing
        #expect(!box.keep(try sent(4, .overview, after: -300)))
        #expect(box.opensOn == .number)
        #expect(box.keep(try sent(1, nil, after: 7200)))
        #expect(box.message?.count == 1 && box.opensOn == .number)
        #expect(box.keep(try sent(2, .overview, after: 7300)))
        #expect(box.opensOn == .overview)
    }

    @Test func anIPhoneWhereNobodyChoseTakesTheWatchsOver() {
        #expect(LookFacts().takingOver(.number)?.watchOpensOn == .number)
        var chosen = LookFacts()
        chosen.watchOpensOn = .overview
        #expect(chosen.takingOver(.number) == nil)
        // while somebody is followed it is this iPhone's own all the same
        #expect(chosen.shown(as: GraphConfig()).watchOpensOn == .overview)
        #expect(LookFacts().with(chosen, while: GraphConfig()).watchOpensOn == .overview)
        // taken back or reset the watch hears of it: without a choice it would keep the last
        #expect(
            LookFacts().after(chosen).watchOpensOn == .overview && LookFacts().after(LookFacts()).watchOpensOn == nil)
    }

    @Test func theFirstPageIsInTheSettingsFile() throws {
        var own = OwnSettings()
        #expect(try !String(decoding: SettingsFile.write(own, app: ""), as: UTF8.self).contains("watchOpensOn"))
        own.look.watchOpensOn = .number
        let found = try SettingsFile.read(SettingsFile.write(own, app: ""), over: OwnSettings())
        #expect(
            found.settings.look.watchOpensOn == .number && found.used.contains("watch.opensOn") && found.unused == 0)
        #expect(FiledSettings(found, over: OwnSettings()).changed.map(\.id) == ["watch.opensOn"])
        let odd = Data(#"{"kind":"sukrara-settings","settings":{"iphone":{"watchOpensOn":"both"}}}"#.utf8)
        let broken = try SettingsFile.read(odd, over: own)
        #expect(broken.broken == ["watch.opensOn"] && broken.settings.look.watchOpensOn == .number)
    }

    @Test func theAgesStayHereAndNeverGrowForEver() throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let note = AgeNote.app(WatchBox(folder: folder))
        note.add(.queue, reading: Self.now - 90, at: Date(timeIntervalSince1970: Self.now))
        note.add(.opened, reading: nil)
        #expect(note.lines() == [.init(.queue, at: Self.now, reading: Self.now - 90)])
        #expect(note.lines().first?.age == 90)
        let line = Data((AgeNote.Line(.face, at: Self.now, reading: Self.now).text + "\n").utf8)
        let file = try #require(note.file)
        try Data(repeatElement(line, count: AgeNote.most / line.count + 2).joined()).write(to: file)
        note.add(.answer, reading: Self.now, at: Date(timeIntervalSince1970: Self.now + 1))
        #expect(try Data(contentsOf: file).count <= AgeNote.most / 2)
        #expect(note.lines().last?.what == .answer)
    }
}
