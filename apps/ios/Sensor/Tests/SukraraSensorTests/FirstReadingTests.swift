// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraSensor

/// From the scan to the first value: what is known when, and from when on it is late.
@Suite struct FirstReadingTests {
    typealias Phone = ReaderTests.Phone

    private func scan(_ p: Phone, tookOver: Bool = true, start: TimeInterval = 0) {
        var pairing = p.sensor.pairing
        pairing.start = start
        pairing.wait = FirstWait(since: p.time.now, tookOver: tookOver)
        #expect(p.reader.take(pairing))
        p.sensor.run()
    }

    private func stage(_ p: Phone) -> (FirstReading.Stage, isLate: Bool)? {
        p.reader.firstReading.map { ($0.stage, $0.isLate) }
    }

    /// The other phone's Bluetooth has the sensor for ten minutes: nothing is heard of it, and that is late soon. Once it is
    /// let go the wait is over by itself.
    @Test func heldByAnotherPhone() throws {
        let p = Phone()
        p.sensor.isNear = false
        scan(p)
        #expect(try #require(stage(p)) == (.looking, isLate: false))
        #expect(p.reader.firstReading?.next == Date(timeIntervalSince1970: p.time.now + FirstReading.found))
        p.time.pass(44)
        #expect(try #require(stage(p)) == (.looking, isLate: false))
        p.time.pass(1)
        #expect(try #require(stage(p)) == (.looking, isLate: true))
        #expect(p.reader.firstReading?.next == nil && p.reader.firstReading?.tookOver == true)
        // iOS ends the app and starts it again: it doesn't begin to count anew
        p.time.pass(300)
        p.sensor.drop()
        p.launch()
        #expect(try #require(stage(p)) == (.looking, isLate: true))
        p.time.pass(300)
        p.sensor.letGo()
        p.sensor.run()
        #expect(try #require(stage(p)) == (.connected, isLate: false))
        p.live(1000...1000)
        #expect(p.states.last == .live)
        #expect(p.reader.firstReading == nil && p.reader.pairing?.wait == nil)
        // a link lost later is no first reading
        p.sensor.isNear = false
        p.sensor.leave()
        p.sensor.run()
        #expect(p.states.last == .searching(isFirst: false) && p.reader.firstReading == nil)
    }

    @Test func connectedAndNoValue() throws {
        let p = Phone()
        scan(p)
        #expect(try #require(stage(p)) == (.connected, isLate: false))
        // the link is dropped and made anew for want of glucose: it stays the same wait
        p.time.pass(FirstReading.value + 130)
        #expect(try #require(stage(p)).isLate)
        p.live(1000...1000)
        #expect(p.reader.firstReading == nil)
    }

    /// One started here: not found for a while is no reason to suspect another phone, and once it was found its hour goes by
    /// itself, near the iPhone or not.
    @Test func aNewSensor() throws {
        let p = Phone()
        p.sensor.isNear = false
        let start = p.time.now
        scan(p, tookOver: false, start: start)
        p.time.pass(299)
        #expect(try #require(stage(p)) == (.looking, isLate: false))
        p.time.pass(1)
        #expect(try #require(stage(p)) == (.looking, isLate: true))
        p.sensor.letGo()
        p.sensor.run()
        #expect(try #require(stage(p)) == (.warmingUp, isLate: false))
        #expect(p.reader.firstReading?.next == Date(timeIntervalSince1970: start + 3600))
        p.sensor.isNear = false
        p.sensor.leave()
        p.sensor.run()
        #expect(try #require(stage(p)) == (.warmingUp, isLate: false))
        // over, and still away
        p.time.pass(3300)
        #expect(try #require(stage(p)) == (.looking, isLate: false))
        p.time.pass(FirstReading.found)
        #expect(try #require(stage(p)) == (.looking, isLate: true))
    }

    /// Another phone started it a moment ago and still holds it: *warming up* alone would let its end pass without a value.
    @Test func takenOverInItsWarmUp() throws {
        let p = Phone()
        p.sensor.isNear = false
        scan(p, start: p.time.now - 600)
        p.time.pass(60)
        #expect(try #require(stage(p)) == (.looking, isLate: true))
        p.sensor.letGo()
        p.sensor.run()
        #expect(try #require(stage(p)) == (.warmingUp, isLate: false))
    }

    /// Sukrara opened again looks anew: iOS tells of a sensor once a search, and unseen without its name.
    @Test func openedAgainItLooksAnew() {
        let p = Phone()
        p.sensor.isNear = false
        scan(p)
        #expect(p.sensor.searches == 1)
        p.reader.look()
        #expect(p.sensor.searches == 2)
        p.live(1000...1000)
        #expect(p.states.last == .searching(isFirst: true))
    }

    /// A link that breaks again and again: with somebody waiting for the first value the pause stays short.
    @Test func breaksInARowWaitLessBeforeTheFirstValue() {
        let p = Phone()
        p.sensor.dropsAt = 0x09
        var pairing = p.sensor.pairing
        pairing.wait = FirstWait(since: p.time.now, tookOver: true)
        _ = p.reader.take(pairing)
        while p.sensor.delays.count < 7 { p.sensor.run(once: true) }
        #expect(p.sensor.delays == [0, 0, 0, 0, 0, 5, 5])
        p.sensor.dropsAt = nil
        p.sensor.run()
        p.live(1000...1000)
        // later the battery counts more
        p.sensor.dropsAt = 0x11
        p.sensor.leave()
        let before = p.sensor.delays.count
        while p.sensor.delays.count < before + 6 { p.sensor.run(once: true) }
        #expect(p.sensor.delays.suffix(6) == [0, 0, 0, 0, 30, 30])
    }

    /// The sensor an earlier version paired is still read: its keys have no wait in them.
    @Test func oneOfAnEarlierVersion() throws {
        let p = Phone()
        scan(p)
        var json = try #require(
            JSONSerialization.jsonObject(with: try #require(p.store.values["pairing"])) as? [String: Any])
        json["wait"] = nil
        p.store.values["pairing"] = try JSONSerialization.data(withJSONObject: json)
        p.sensor.drop()
        p.launch()
        #expect(p.reader.pairing?.isProven == true && p.reader.firstReading == nil)
        p.live(1000...1000)
        #expect(p.states.last == .live)
    }
}
