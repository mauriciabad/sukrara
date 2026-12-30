// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraSensor

/// What the sensor says word for word, for LibreView: its own numbers under its own minutes, all of them, and once more when they
/// are missing there. What Sukrara shows is the same with and without it.
@Suite struct OwnWordsTests {
    private typealias Phone = ReaderTests.Phone

    /// The history that the sensor keeps, from its minute `first` to its newest whole one.
    private func sendHistory(_ p: Phone, from first: Int, at now: Int, _ mgdl: (Int) -> Int = { 100 + $0 % 50 }) {
        let minutes = Array(stride(from: first, through: (now - 16) / 5 * 5, by: 5))
        for at in stride(from: 0, to: minutes.count, by: 6) {
            let part = minutes[at..<min(at + 6, minutes.count)]
            p.sensor.history(part.first!, part.map(mgdl))
        }
    }

    /// Connected at its minute 3000, and every question about the last day is answered.
    private func settled() -> Phone {
        let p = Phone()
        p.scan()
        p.live(3000...3000)
        p.time.pass(4)
        sendHistory(p, from: 1540, at: 3000)
        p.time.pass(4)
        for minute in 2820..<3000 { p.sensor.minute(minute, 120) }
        p.time.pass(16)
        return p
    }

    private func start(_ p: Phone) -> TimeInterval { p.facts!.start.timeIntervalSince1970 }

    @Test func aLiveValueWithItsOwnNumber() {
        let p = settled()
        p.said = []
        p.time.pass(36)
        p.sensor.status(3001)
        p.sensor.glucose(3001, 452, rate: -230, old: (2985, 447))
        p.sensor.run()
        #expect(p.readings.last?.mgdl == 401)
        #expect(p.said.count == 1)
        #expect(
            p.said.last?.live
                == MinuteValue(
                    minute: 3001, mgdl: 452, at: Date(timeIntervalSince1970: p.time.now), rate: -2.3))
        #expect(
            p.said.last?.fives
                == [MinuteValue(minute: 2985, mgdl: 447, at: Date(timeIntervalSince1970: start(p) + 60 * 2986))])
    }

    /// A Low has no number that could go into anybody's record; what comes along with it has one.
    @Test func aLowHasNoNumber() {
        let p = settled()
        p.said = []
        p.time.pass(36)
        p.sensor.glucose(3001, 39, old: (2985, 71))
        p.sensor.run()
        #expect(p.readings.last?.mgdl == 39)
        #expect(p.said.count == 1)
        #expect(p.said.last?.live == nil)
        #expect(p.said.last?.fives.map(\.mgdl) == [71])
    }

    /// All 5-minute values, also those that Sukrara had already, each once in what is said of one answer.
    @Test func everyFiveMinuteValueIsSaid() {
        let p = settled()
        let all = p.said.flatMap(\.fives)
        #expect(all.map(\.minute) == Array(stride(from: 1540, through: 2980, by: 5)))
        #expect(all.allSatisfy { $0.mgdl == 100 + $0.minute % 50 && $0.rate == nil })
        #expect(all.allSatisfy { abs($0.at.timeIntervalSince1970 - start(p) - Double(60 * ($0.minute + 1))) < 1 })
        // in one piece: each costs the disk a write
        #expect(p.said.count <= 3)
        // the next connection brings some again, which Sukrara doesn't show twice
        let shown = p.readings.count
        p.sensor.leave()
        p.sensor.run()
        p.live(3001...3001)
        p.said = []
        sendHistory(p, from: 2900, at: 3001)
        p.time.pass(20)
        #expect(p.said.flatMap(\.fives).map(\.minute) == Array(stride(from: 2900, through: 2985, by: 5)))
        #expect(p.readings.count == shown + 1)
    }

    @Test func nothingOfTheWarmUp() {
        let p = Phone()
        p.scan()
        p.live(62...62)
        p.time.pass(4)
        p.sensor.history(40, [100, 101, 102, 103, 104])
        p.sensor.glucose(63, 110, old: (45, 104))
        p.time.pass(20)
        #expect(p.said.flatMap(\.fives).map(\.minute) == [60])
    }

    /// Days that LibreView lacks: asked for once more. They are too old for the graph, which has them, or never will.
    @Test func whatIsMissingIsSentAgain() {
        let p = settled()
        p.said = []
        let shown = p.readings.count
        p.reader.resend(from: 300)
        #expect(p.sensor.asked.last == Data([1, 0, 1, 0x2c, 0x01, 0, 0]))
        sendHistory(p, from: 300, at: 3000)
        #expect(p.resent.isEmpty, "more may come")
        p.time.pass(4)
        #expect(p.resent == [300])
        #expect(p.said.flatMap(\.fives).map(\.minute) == Array(stride(from: 300, through: 2980, by: 5)))
        #expect(p.readings.count == shown)
        #expect(p.sensor.connects == 1)
        // and the readings go on
        p.live(3001...3003)
        #expect(p.minutes.suffix(3) == [3001, 3002, 3003])
    }

    /// The gap that a person sees comes first: the sensor refuses a question while it answers one.
    @Test func theGapComesFirst() {
        let p = Phone()
        p.scan()
        p.reader.resend(from: 100)
        p.live(3000...3000)
        p.reader.resend(from: 100)
        p.time.pass(4)
        sendHistory(p, from: 1540, at: 3000)
        p.time.pass(4)
        #expect(p.sensor.asked.map { $0.prefix(2) } == [Data([1, 0]), Data([1, 1])], "its history, its minutes")
        for minute in 2820..<3000 { p.sensor.minute(minute, 120) }
        p.reader.resend(from: 100)
        p.time.pass(4)
        #expect(p.sensor.asked.count == 3)
        #expect(p.sensor.asked.last == Data([1, 0, 1, 100, 0, 0, 0]))
        // asked once, however often it is wanted meanwhile
        p.reader.resend(from: 100)
        p.time.pass(1)
        #expect(p.sensor.asked.count == 3)
        #expect(Set(p.minutes).isSuperset(of: 2820...3000))
    }

    /// The link breaks in the middle of it: nobody may think that the sensor hasn't got the rest.
    @Test func anAnswerCutOffIsNoAnswer() {
        let p = settled()
        p.said = []
        p.reader.resend(from: 300)
        p.sensor.history(300, [100, 101, 102])
        p.sensor.leave()
        p.sensor.run()
        #expect(p.said.flatMap(\.fives).map(\.minute) == [300, 305, 310], "what came isn't lost")
        p.live(3001...3001)
        p.time.pass(50)
        #expect(p.resent.isEmpty)
        p.reader.resend(from: 315)
        #expect(p.sensor.asked.last == Data([1, 0, 1, 0x3b, 0x01, 0, 0]))
        // it stops long before now: not all of it either
        p.sensor.history(315, [103, 104])
        p.time.pass(4)
        #expect(p.resent.isEmpty)
    }

    /// A sensor that doesn't send it, or refuses the question: once in a connection, and the readings notice nothing.
    @Test(arguments: [false, true]) func unansweredItIsLeftAlone(refuses: Bool) {
        let p = settled()
        let asked = p.sensor.asked.count
        p.sensor.controlFails = refuses
        for minute in 3001...3010 {
            p.reader.resend(from: 300)
            p.live(minute...minute)
        }
        #expect(p.sensor.asked.count == asked + 1)
        #expect(p.resent.isEmpty)
        #expect(p.sensor.connects == 1)
        #expect(p.minutes.suffix(10) == Array(3001...3010)[...])
        #expect(p.states.last == .live)
        p.sensor.leave()
        p.sensor.run()
        p.live(3011...3011)
        p.time.pass(50)
        p.reader.resend(from: 300)
        #expect(p.sensor.asked.last == Data([1, 0, 1, 0x2c, 0x01, 0, 0]))
    }

    /// A gap that the sensor hasn't answered yet stays open, whatever it sends for LibreView meanwhile.
    @Test func itClosesNoGap() {
        let p = Phone()
        p.scan()
        p.live(3000...3000)
        // no answer to any of the questions about the gap
        p.time.pass(58)
        p.reader.resend(from: 2800)
        sendHistory(p, from: 2800, at: 3000)
        p.time.pass(4)
        #expect(p.resent == [2800])
        p.sensor.leave()
        p.sensor.run()
        p.live(3001...3001)
        #expect(p.sensor.asked.last?.prefix(5) == Data([1, 0, 1, 0x09, 0x06]), "the whole day, from its minute 1545")
    }

    /// Older than a day, a value is for LibreView alone, also while the graph's own gap is still open.
    @Test func daysAgoIsNotForTheGraph() {
        let p = Phone()
        p.scan()
        p.live(3000...3000)
        p.time.pass(58)
        p.reader.resend(from: 300)
        sendHistory(p, from: 300, at: 3000)
        p.time.pass(4)
        #expect(p.said.flatMap(\.fives).map(\.minute).min() == 300)
        #expect(p.minutes.min().map { $0 >= 3000 - 1440 - 25 } == true)
        #expect(p.minutes.count > 200, "the last day is")
    }

    /// Whoever sends the glucose on has to know which sensor it is of and since when this iPhone reads it.
    @Test func whichSensorSinceWhen() throws {
        let p = Phone()
        var scanned = p.sensor.pairing
        scanned.scanned = p.time.now
        #expect(p.reader.take(scanned))
        p.sensor.run()
        p.live(3000...3000)
        #expect(p.facts?.serial == "0A1B2C3D4")
        #expect(p.facts?.scanned?.timeIntervalSince1970 == scanned.scanned)
        // it is still known after a start, and one that was scanned with an older version has none
        p.sensor.drop()
        p.launch()
        #expect(p.facts?.scanned?.timeIntervalSince1970 == scanned.scanned)
        var old = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(scanned)) as? [String: Any])
        old["scanned"] = nil
        let read = try JSONDecoder().decode(SensorPairing.self, from: JSONSerialization.data(withJSONObject: old))
        #expect(read.scanned == nil)
    }

    /// The log is sent by people: it says that values came again, and no value.
    @Test func theLogHasNoValue() {
        let p = settled()
        p.reader.resend(from: 300)
        sendHistory(p, from: 300, at: 3000) { _ in 273 }
        p.time.pass(4)
        #expect(!p.logWithoutTimes.contains("273"))
        #expect(!p.logWithoutTimes.contains("0A1B2C3D4"))
    }
}
