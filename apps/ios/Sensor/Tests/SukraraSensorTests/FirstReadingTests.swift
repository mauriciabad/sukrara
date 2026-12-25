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

    private func stage(_ p: Phone) -> String? {
        p.reader.firstReading.map { "\($0.stage)" + ($0.isLate ? ", late" : "") }
    }

    /// The other phone's Bluetooth has the sensor for ten minutes: nothing is heard of it, and that is late soon. Once it is
    /// let go the wait is over by itself.
    @Test func heldByAnotherPhone() {
        let p = Phone()
        p.sensor.isNear = false
        scan(p)
        #expect(stage(p) == "looking")
        #expect(p.reader.firstReading?.next == Date(timeIntervalSince1970: p.time.now + FirstReading.found))
        p.time.pass(44)
        #expect(stage(p) == "looking")
        p.time.pass(1)
        #expect(stage(p) == "looking, late")
        #expect(p.reader.firstReading?.next == nil && p.reader.firstReading?.tookOver == true)
        // iOS ends the app and starts it again: it doesn't begin to count anew
        p.time.pass(300)
        p.sensor.drop()
        p.launch()
        #expect(stage(p) == "looking, late")
        p.time.pass(300)
        p.sensor.letGo()
        p.sensor.run()
        #expect(stage(p) == "connected")
        p.live(1000...1000)
        #expect(p.states.last == .live)
        #expect(p.reader.firstReading == nil && p.reader.pairing?.wait == nil)
        // a link lost later is no first reading
        p.sensor.isNear = false
        p.sensor.leave()
        p.sensor.run()
        #expect(p.states.last == .searching(isFirst: false) && p.reader.firstReading == nil)
    }

    @Test func connectedAndNoValue() {
        let p = Phone()
        scan(p)
        #expect(stage(p) == "connected")
        // the link is dropped and made anew for want of glucose: it stays the same wait
        p.time.pass(FirstReading.value + 130)
        #expect(stage(p) == "connected, late")
        p.live(1000...1000)
        #expect(p.reader.firstReading == nil)
    }

    /// One started here: not found for a while is no reason to suspect another phone, and once it was found its hour goes by
    /// itself, near the iPhone or not.
    @Test func aNewSensor() {
        let p = Phone()
        p.sensor.isNear = false
        let start = p.time.now
        scan(p, tookOver: false, start: start)
        p.time.pass(299)
        #expect(stage(p) == "looking")
        p.time.pass(1)
        #expect(stage(p) == "looking, late")
        p.sensor.letGo()
        p.sensor.run()
        #expect(stage(p) == "warmingUp")
        #expect(p.reader.firstReading?.next == Date(timeIntervalSince1970: start + 3600))
        p.sensor.isNear = false
        p.sensor.leave()
        p.sensor.run()
        #expect(stage(p) == "warmingUp")
        // over, and still away
        p.time.pass(3300)
        #expect(stage(p) == "looking")
        p.time.pass(FirstReading.found)
        #expect(stage(p) == "looking, late")
    }

    /// Another phone started it a moment ago and still holds it: *warming up* alone would let its end pass without a value.
    @Test func takenOverInItsWarmUp() {
        let p = Phone()
        p.sensor.isNear = false
        scan(p, start: p.time.now - 600)
        p.time.pass(60)
        #expect(stage(p) == "looking, late")
        p.sensor.letGo()
        p.sensor.run()
        #expect(stage(p) == "warmingUp")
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

    /// The iPhone was locked before the sensor was found: iOS sees it and not its name. It is asked for it, and only then
    /// read.
    @Test func foundWithTheScreenDark() {
        let p = Phone()
        p.sensor.isDark = true
        scan(p)
        #expect(p.sensor.askedOnes.isEmpty && p.sensor.connects == 0)
        p.time.pass(LinkKeeper.nameFollows)
        #expect(p.sensor.askedOnes == [p.sensor.id])
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
        p.live(1000...1000)
        #expect(p.states.last == .live)
    }

    /// Another person's sensor without a name is let go as soon as it says who it is, with nothing written to it and nothing
    /// kept of it, and never asked again; ours beside it is found.
    @Test(arguments: ["E464476E2CFE", "Libre", nil] as [String?]) func anotherPersonsSensor(_ name: String?) {
        let p = Phone()
        let other = UUID()
        p.sensor.isDark = true
        p.sensor.isNear = false
        p.sensor.neighbour = (other, name)
        scan(p)
        p.time.pass(LinkKeeper.nameFollows + LinkKeeper.nameTakes)
        #expect(p.sensor.askedOnes == [other] && p.sensor.leftOnes == [other])
        #expect(p.sensor.connects == 0 && p.sensor.listening.isEmpty && p.sensor.fullPairings == 0)
        #expect(p.reader.pairing?.peripheral == nil && stage(p) == "looking")
        p.reader.look()
        p.sensor.letGo()
        p.sensor.run()
        p.time.pass(LinkKeeper.nameFollows)
        #expect(p.sensor.askedOnes == [other, p.sensor.id])
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// Should a Libre 3 not call itself by its address once connected, nothing is guessed: it is found by the name it
    /// advertises, with Sukrara open.
    @Test func oneThatDoesntSayWhoItIs() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        scan(p)
        p.time.pass(600)
        #expect(p.sensor.askedOnes == [p.sensor.id] && p.sensor.leftOnes == [p.sensor.id])
        #expect(p.sensor.connects == 0 && stage(p) == "looking, late")
        p.sensor.isDark = false
        p.reader.look()
        p.sensor.run()
        #expect(stage(p) == "connected")
    }

    /// With Sukrara on the screen the name comes a moment after the sensor was first seen: nobody is asked.
    @Test func theNameThatFollowsIsWaitedFor() {
        let p = Phone()
        p.sensor.isDark = true
        scan(p)
        p.time.pass(LinkKeeper.nameFollows / 2)
        p.sensor.isDark = false
        p.sensor.letGo()
        p.sensor.run()
        p.time.pass(LinkKeeper.nameFollows)
        #expect(p.sensor.askedOnes.isEmpty && stage(p) == "connected")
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
        let saved = try #require(p.store.values["pairing"])
        var json = try #require(try JSONSerialization.jsonObject(with: saved) as? [String: Any])
        json["wait"] = nil
        p.store.values["pairing"] = try JSONSerialization.data(withJSONObject: json)
        p.sensor.drop()
        p.launch()
        #expect(p.reader.pairing?.isProven == true && p.reader.firstReading == nil)
        p.live(1000...1000)
        #expect(p.states.last == .live)
    }
}
