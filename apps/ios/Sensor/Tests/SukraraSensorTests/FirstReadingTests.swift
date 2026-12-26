// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraSensor

/// From the scan to the first value: what is known when, and from when on it is late.
@Suite struct FirstReadingTests {
    typealias Phone = ReaderTests.Phone

    /// `start`: nil = it is in minute 1000.
    /// `really`: when it isn't what the scan says.
    private func scan(_ p: Phone, tookOver: Bool = true, start: TimeInterval? = nil, really: TimeInterval? = nil) {
        var pairing = p.sensor.pairing
        pairing.start = start ?? p.time.now - 60_000
        p.sensor.started = really ?? (pairing.start > 0 ? pairing.start : nil)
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
        p.time.pass(FirstReading.found - 1)
        #expect(stage(p) == "looking")
        p.time.pass(1)
        #expect(stage(p) == "looking, late")
        #expect(p.reader.firstReading?.next == nil && p.reader.firstReading?.tookOver == true)
        // iOS ends the app and starts it again: it doesn't begin to count anew
        p.time.pass(300)
        p.sensor.appEnded()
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
        p.time.pass(FirstReading.found)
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
        #expect(p.sensor.askedOnes == [p.sensor.id])
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
        p.live(1000...1000)
        #expect(p.states.last == .live)
    }

    /// The owner's log of 2026-12-25: scanned at 3:54:13 PM and put away; found 76 s later without its name, and read only
    /// once Sukrara was opened, at 5:15. The sensor calls once a minute. Now it is read two calls after the first one.
    @Test(arguments: [true, false]) func theLogOfTheFirstDay(saysItsName: Bool) {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.sensor.isDark = true
        p.sensor.isNear = false
        if !saysItsName { p.sensor.saysItIs = nil }
        scan(p)
        p.time.pass(76)
        p.sensor.letGo()
        p.time.pass(120 + LinkKeeper.nameTakes)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
        p.live(1003...1003)
        #expect(p.states.last == .live && p.readings.count == 1)
        // and later it is the one that iOS waits for
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(60)
        #expect(p.sensor.askedOnes.count == 1 && p.states.last == .connecting(isFirst: false))
    }

    /// One that says another address is let go at once: nothing is written to it, and it is never asked again.
    @Test func anotherPersonsSensorThatSaysItsName() {
        let p = Phone()
        let other = UUID()
        p.sensor.isDark = true
        p.sensor.isNear = false
        p.sensor.neighbours = [(other, "E464476E2CFE")]
        scan(p)
        p.time.pass(600)
        #expect(p.sensor.askedOnes == [other] && p.sensor.leftOnes == [other])
        #expect(p.sensor.connects == 0 && p.sensor.listening.isEmpty)
        #expect(p.reader.pairing?.peripheral == nil && p.reader.pairing?.others == [other])
        p.reader.look()
        p.time.pass(600)
        #expect(p.sensor.askedOnes == [other] && stage(p) == "looking, late")
    }

    /// With Sukrara on the screen iOS says a name a moment after it first told of a sensor: another person's isn't even
    /// connected to.
    @Test func anotherPersonsSensorBesideTheOpenApp() {
        let p = Phone()
        let other = UUID()
        p.sensor.isNear = false
        p.sensor.neighbours = [(other, "E464476E2CFE")]
        scan(p)
        p.time.pass(600)
        #expect(p.sensor.askedOnes.isEmpty && p.sensor.connects == 0)
        #expect(p.reader.pairing?.others == [other])
    }

    @Test func whoseANameIs() {
        #expect(LinkKeeper.whose(nil, ours: "183219B71D11") == .unsaid)
        #expect(LinkKeeper.whose("183219b71d11", ours: "183219B71D11") == .ours)
        #expect(LinkKeeper.whose("E464476E2CFE", ours: "183219B71D11") == .another)
        #expect(LinkKeeper.whose("Libre3", ours: "183219B71D11") == .unsaid)
    }

    /// iOS may learn the name only while the sensor is tried: it counts then too.
    @Test(arguments: [true, false]) func aNameThatComesInTheMiddleOfATry(isOurs: Bool) {
        let p = Phone()
        let other = UUID()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isNear = isOurs
        if !isOurs { p.sensor.neighbours = [(other, nil)] }
        p.sensor.isMute = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes + 1)
        #expect(p.sensor.isConnected && p.reader.pairing?.peripheral == nil)
        p.sensor.saysItsName(isOurs ? p.sensor.address : "E464476E2CFE", at: isOurs ? p.sensor.id : other)
        p.sensor.run()
        if isOurs {
            #expect(p.sensor.isConnected && p.reader.pairing?.peripheral == p.sensor.id)
        } else {
            #expect(!p.sensor.isConnected && p.reader.pairing?.others == [other])
        }
        p.time.pass(600)
        #expect(p.sensor.askedOnes.count == 1 && p.readings.isEmpty)
    }

    /// A room with other people's sensors, none of which says its name: each is tried until it has refused three full pairings,
    /// one after the other, and then once an hour at most, also after iOS ended the app; none is kept, shown or taken for ours,
    /// and ours is found among them.
    @Test func aRoomFullOfSensors() {
        let p = Phone()
        let others = [UUID(), UUID(), UUID()]
        p.sensor.isDark = true
        p.sensor.isNear = false
        p.sensor.saysItIs = nil
        p.sensor.neighbours = others.map { ($0, nil) }
        scan(p)
        p.time.pass(120)
        #expect(p.sensor.connects == 18 && p.sensor.fullPairings == 9 && p.sensor.connectsToOurs == 0)
        #expect(Set(p.reader.pairing?.doubted?.keys.map { $0 } ?? []) == Set(others))
        #expect(p.reader.pairing?.peripheral == nil && p.reader.pairing?.key == nil)
        p.time.pass(120)
        #expect(stage(p) == "looking, late" && p.readings.isEmpty)
        #expect(!p.states.contains(.taken) && !p.states.contains(.live))
        p.sensor.appEnded()
        p.launch()
        p.time.pass(120)
        #expect(p.sensor.connects == 18)
        p.sensor.letGo()
        p.sensor.run()
        p.time.pass(LinkKeeper.nameTakes)
        #expect(p.sensor.connects == 19 && stage(p) == "connected")
        #expect(p.reader.pairing?.peripheral == p.sensor.id && p.reader.pairing?.doubted == nil)
        #expect(p.reader.pairing?.unproven == nil)
    }

    /// A stranger's sensor beside ours costs ours no turn: it stays asked while the other one is tried.
    @Test func aStrangerBesideOurs() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.neighbours = [(UUID(), nil)]
        scan(p)
        // seen, asked at the next call
        p.time.pass(120 + LinkKeeper.nameTakes)
        #expect(p.sensor.connects == 2 && p.sensor.connectsToOurs == 1)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// A trial that a weak signal breaks proves nothing: after three a rest, and once the signal is back it is read, the
    /// screen still dark.
    @Test func aTrialThatBreaks() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isWeak = true
        p.sensor.dropsAt = 0x09
        scan(p)
        p.time.pass(LinkKeeper.nameTakes)
        #expect(p.sensor.connects == 1 && p.reader.pairing?.peripheral == nil)
        p.time.pass(300)
        #expect(p.sensor.connects == LinkKeeper.breaksToRest && p.reader.pairing?.others == nil)
        p.sensor.dropsAt = nil
        p.time.pass(1800)
        #expect(p.sensor.askedOnes.count == LinkKeeper.breaksToRest + 1)
        #expect(stage(p)?.hasPrefix("connected") == true && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// The link breaks just after ours said yes in a trial: it says that once, so the key of then is tried next.
    @Test func aTrialThatBreaksAfterItsYes() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isWeak = true
        p.sensor.dropsAfterYes = true
        scan(p)
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.sensor.fullPairings == 1)
    }

    /// The key it may have taken is given up only once the sensor itself refuses it: what the radio breaks says nothing.
    @Test func aKeyOutlivesBrokenLinks() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isWeak = true
        p.sensor.dropsAfterYes = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes)
        p.sensor.dropsAt = 0x11
        p.time.pass(60)
        #expect(p.sensor.connects == 3 && p.sensor.fullPairings == 1)
        p.sensor.dropsAt = nil
        p.time.pass(1200)
        #expect(stage(p)?.hasPrefix("connected") == true && p.sensor.fullPairings == 1)
    }

    /// The scan told no start: nothing but its name could show that a sensor is ours, so nothing is written to one without.
    @Test func withoutAStartOnlyTheNameCounts() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        scan(p, start: 0)
        p.time.pass(3000)
        #expect(p.sensor.connects == 0 && p.sensor.listening.isEmpty && p.reader.pairing?.peripheral == nil)
        #expect(p.sensor.askedOnes.count > 1 && p.sensor.askedOnes.count < 8)
        p.sensor.isDark = false
        p.reader.look()
        p.sensor.run()
        #expect(p.reader.pairing?.peripheral == p.sensor.id && p.reader.pairing?.isProven == true)
    }

    /// iOS ends the app in the middle of a try: nothing says yet that it is ours, and the next start finds it.
    @Test func theAppEndsInTheMiddleOfATry() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isMute = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes + 1)
        #expect(p.sensor.isConnected && p.reader.pairing?.peripheral == nil && p.reader.pairing?.key == nil)
        p.sensor.isMute = false
        p.sensor.appEnded()
        p.launch()
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    @Test func bluetoothGoesOffInTheMiddleOfATry() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isMute = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes + 1)
        p.sensor.bluetooth(.off)
        #expect(p.states.last == .bluetoothOff && p.reader.pairing?.peripheral == nil)
        p.sensor.isMute = false
        p.time.pass(60)
        p.sensor.bluetooth(.on)
        p.sensor.run()
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// Scanned again: the new PIN counts, and what was tried with the old one is forgotten.
    @Test func scannedAgainInTheMiddleOfATry() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isMute = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes + 1)
        #expect(p.reader.pairing?.unproven?.count == 1)
        p.sensor.isMute = false
        p.sensor.pin = Data([1, 2, 3, 4])
        scan(p)
        #expect(p.reader.pairing?.unproven == nil)
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// Sukrara opened while a sensor is tried: the try goes on, and what comes after it has the names.
    @Test func openedInTheMiddleOfATry() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isMute = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes + 1)
        p.sensor.isDark = false
        p.reader.look()
        p.sensor.run()
        #expect(p.sensor.isConnected && p.sensor.connects == 1)
        p.sensor.isMute = false
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// With Sukrara on the screen the name comes a moment after the sensor was first seen: nobody is asked.
    @Test func theNameThatFollowsIsWaitedFor() {
        let p = Phone()
        p.sensor.secondPacket = LinkKeeper.nameFollows / 2
        scan(p)
        p.time.pass(LinkKeeper.nameFollows * 2)
        #expect(p.sensor.askedOnes.isEmpty && stage(p) == "connected")
    }

    /// Heard, and before its name could follow Sukrara looks anew: the wait for that name must not end in asking one that iOS has
    /// let go of meanwhile, or the sensor would be passed by at each later call.
    @Test func heardJustBeforeANewLook() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.sensor.secondPacket = 5000
        scan(p)
        p.time.pass(41)  // it called a second ago
        p.reader.look()
        p.time.pass(180)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// Locked just after the sensor was first heard: no name follows any more, so it is asked before iOS lets the app sleep.
    @Test func lockedBeforeTheNameFollowed() {
        let p = Phone()
        p.sensor.secondPacket = 1000
        scan(p)
        #expect(p.sensor.askedOnes.isEmpty)
        p.sensor.isDark = true
        p.reader.leftTheScreen()
        p.sensor.run()
        #expect(p.sensor.askedOnes == [p.sensor.id] && stage(p) == "connected")
        p.time.pass(60)
        #expect(p.sensor.askedOnes.count == 1)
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
        p.sensor.appEnded()
        p.launch()
        #expect(p.reader.pairing?.isProven == true && p.reader.firstReading == nil)
        p.live(1000...1000)
        #expect(p.states.last == .live)
    }

    /// One goodbye at the PIN is a glitch, as on Android.
    @Test func oursSaysGoodbyeOnce() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.goodbyes = 1
        scan(p)
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.reader.pairing?.peripheral == p.sensor.id)
        #expect(p.sensor.connects == 3 && p.sensor.fullPairings == 2)
    }

    /// Two goodbyes too: the short way with a key that it never took is refused in between, and says nothing of whose it is.
    @Test func twoGoodbyesAreStillGlitches() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.goodbyes = 2
        scan(p)
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.sensor.fullPairings == 3)
        #expect(p.reader.pairing?.others == nil && p.reader.pairing?.doubted == nil)
    }

    /// Ours after a bad quarter of an hour: by all signs another person's, and still asked again, with the iPhone never
    /// unlocked meanwhile. Only a name that says so writes a sensor off for good.
    @Test(arguments: [false, true]) func oursIsNeverPassedByForGood(restarts: Bool) {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.goodbyes = LinkKeeper.refusalsToLeave
        scan(p)
        p.time.pass(120)
        let tries = p.sensor.connects
        #expect(p.reader.pairing?.doubted?.keys.first == p.sensor.id && p.reader.pairing?.isProven == false)
        p.time.pass(LinkKeeper.longRest / 2)
        #expect(p.sensor.connects == tries)
        // iOS ends the app and starts it: what is left of the hour stays
        if restarts {
            p.sensor.appEnded()
            p.launch()
        }
        p.time.pass(LinkKeeper.longRest / 2)
        #expect(stage(p) == "connected, late" || stage(p) == "connected")
        #expect(p.reader.pairing?.peripheral == p.sensor.id && p.reader.pairing?.doubted == nil)
    }

    /// Its yes got lost, and then the key it took is refused once by a glitch: it may take no second full pairing, so that key
    /// has its turn again, and isn't lost for the one of a pairing that failed.
    @Test(arguments: [FakeSensor.Once.hangsUpAtTheStart, .refusesThePIN], [1, 2])
    func aGoodKeyOutlivesGoodbyes(once: FakeSensor.Once, goodbyes: Int) {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        (p.sensor.dropsAfterYes, p.sensor.isWeak) = (true, true)
        (p.sensor.pairsOnce, p.sensor.shortGoodbyes) = (once, goodbyes)
        scan(p)
        p.time.pass(1800)
        #expect(stage(p)?.hasPrefix("connected") == true && p.reader.pairing?.key == p.sensor.kept)
        #expect(p.reader.pairing?.unproven == nil)
    }

    /// The same with the screen on, where its name says that it is ours.
    @Test(arguments: [FakeSensor.Once.hangsUpAtTheStart, .refusesThePIN])
    func aGoodKeyOutlivesGoodbyesInTheOpenApp(once: FakeSensor.Once) {
        let p = Phone()
        (p.sensor.dropsAfterYes, p.sensor.isWeak) = (true, true)
        (p.sensor.pairsOnce, p.sensor.shortGoodbyes) = (once, 2)
        scan(p)
        p.time.pass(1800)
        #expect(!p.states.contains(.taken) && p.reader.pairing?.key == p.sensor.kept && p.sensor.kept != nil)
    }

    /// The app ends before the right key had its turn: it is in the Keychain beside the later one.
    @Test func bothKeysOutliveTheApp() throws {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        (p.sensor.dropsAfterYes, p.sensor.isWeak) = (true, true)
        (p.sensor.pairsOnce, p.sensor.shortGoodbyes) = (.refusesThePIN, 1)
        scan(p)
        for _ in 0..<60 where p.reader.pairing?.unproven?[p.sensor.id]?.count != 2 { p.time.pass(1) }
        let key = try #require(p.sensor.kept)
        #expect(p.reader.pairing?.unproven?[p.sensor.id]?.first == key)
        p.sensor.appEnded()
        p.launch()
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.reader.pairing?.key == key)
    }

    /// The phone that started it was an hour wrong. In the dark it isn't believed, and nothing of it is told; its name still
    /// finds it, with the key it took: a second full pairing it may refuse.
    @Test func startedByAPhoneWithAWrongClock() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.pairsOnce = .hangsUpAtTheStart
        scan(p, start: p.time.now - 60_000 + 3600, really: p.time.now - 60_000)
        p.time.pass(60)
        #expect(p.readings.isEmpty && p.reader.pairing?.others == nil && p.reader.pairing?.peripheral == nil)
        #expect(p.sensor.connects == 1)
        p.sensor.appEnded()
        p.launch()
        p.sensor.isDark = false
        p.reader.look()
        p.sensor.run()
        p.time.pass(60)
        #expect(p.reader.pairing?.isProven == true && p.sensor.fullPairings == 1)
        // and from then on its own minutes say when it started
        p.live(1002...1002)
        #expect(p.states.last == .live && abs(p.reader.pairing!.start - (p.time.now - 60 * 1003)) < 120)
    }

    /// The rest after tries that broke is a wish that iOS may forget: whoever wakes Sukrara asks anew.
    @Test func aRestThatIOSForgot() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        (p.sensor.isWeak, p.sensor.dropsAt, p.sensor.losesDelays) = (true, 0x09, true)
        scan(p)
        p.time.pass(300)
        #expect(p.sensor.connects == LinkKeeper.breaksToRest)
        p.sensor.dropsAt = nil
        // iOS wakes it too early: the rest goes on
        p.reader.look()
        p.sensor.run()
        p.time.pass(60)
        #expect(p.sensor.connects == LinkKeeper.breaksToRest)
        p.time.pass(LinkKeeper.rest)
        p.reader.look()
        p.sensor.run()
        p.time.pass(60)
        #expect(stage(p)?.hasPrefix("connected") == true)
    }

    /// Should iOS take no delay at all: the rest is asked for at each of the sensor's calls, doesn't begin anew each time, and ends.
    @Test func aRestThatIOSRefuses() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        (p.sensor.isWeak, p.sensor.dropsAt, p.sensor.refusesDelays) = (true, 0x09, true)
        scan(p)
        while p.sensor.connects < LinkKeeper.breaksToRest { p.time.pass(1) }
        p.sensor.dropsAt = nil
        p.time.pass(LinkKeeper.rest / 2)
        #expect(p.sensor.connects == LinkKeeper.breaksToRest && p.sensor.refusedByIOS < 8)
        p.time.pass(LinkKeeper.rest / 2 + 180)
        #expect(stage(p)?.hasPrefix("connected") == true && p.reader.pairing?.peripheral == p.sensor.id)
    }

    /// The same of the sensor that was read for days: the pause after links that broke. iOS tells of it without its name, and its
    /// id is enough.
    @Test func aPauseThatIOSForgot() {
        let p = Phone()
        scan(p)
        p.live(1000...1001)
        (p.sensor.isDark, p.sensor.isWeak, p.sensor.losesDelays) = (true, true, true)
        p.sensor.dropsAt = 0x11
        p.sensor.leave(itself: false)
        p.sensor.run()
        p.time.pass(100)
        p.sensor.dropsAt = nil
        let before = p.sensor.connects
        #expect(p.states.last == .searching(isFirst: false))
        p.reader.look()
        p.sensor.run()
        #expect(p.sensor.connects == before + 1 && p.states.last == .connecting(isFirst: false))
    }

    /// iOS doesn't know our sensor any more, and it is away: another person's is tried with our key, and left in peace too.
    @Test func aStrangerWhileOursIsKnownAndAway() {
        let p = Phone()
        scan(p)
        p.live(1000...1001)
        p.sensor.appEnded()
        (p.sensor.isDark, p.sensor.isNear, p.sensor.isKnown) = (true, false, false)
        p.sensor.neighbours = [(UUID(), nil)]
        let before = p.sensor.connects
        p.launch()
        p.time.pass(LinkKeeper.longRest / 2)
        #expect(p.sensor.connects == before + LinkKeeper.refusalsToLeave)
        #expect(p.reader.pairing?.isProven == true && p.reader.pairing?.refused == nil)
    }

    /// Its yes was lost with a goodbye: the key of then is still the one it takes.
    @Test func oursSaysYesAndLeaves() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.dropsAfterYes = true  // and not weak: it hangs up itself
        scan(p)
        p.time.pass(60)
        #expect(stage(p) == "connected" && p.sensor.fullPairings == 1)
    }

    /// Another person's sensor that says yes all the same: its minutes don't fit the scan.
    @Test func aStrangersYesIsNotBelieved() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.isNear = false
        p.sensor.saysItIs = nil
        p.sensor.neighbours = [(UUID(), nil)]
        p.sensor.neighboursSayYes = true
        scan(p)
        let start = p.reader.pairing?.start
        p.time.pass(LinkKeeper.nameTakes)
        #expect(p.sensor.isConnected && p.reader.pairing?.peripheral == nil && p.reader.pairing?.key == nil)
        p.sensor.glucose(7000, 45)
        p.sensor.status(7000)
        p.sensor.run()
        #expect(p.readings.isEmpty && !p.states.contains(.live) && !p.states.contains(.connecting(isFirst: false)))
        #expect(p.reader.pairing?.peripheral == nil && p.reader.pairing?.key == nil)
        #expect(p.reader.pairing?.start == start && !p.sensor.isConnected)
        p.time.pass(3600)
        #expect(p.sensor.connects == 1 && p.readings.isEmpty)
    }

    /// One that falls silent at the PIN is let go after 15 s, and nothing of it is kept.
    @Test func aStrangerThatFallsSilent() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.isNear = false
        p.sensor.saysItIs = nil
        p.sensor.neighbours = [(UUID(), nil)]
        p.sensor.isMute = true
        scan(p)
        p.time.pass(LinkKeeper.nameTakes)
        #expect(p.sensor.isConnected && p.sensor.drops == 0)
        p.time.pass(Libre3Driver.trialWait)
        #expect(p.sensor.drops == 1 && p.reader.pairing?.key == nil && p.reader.pairing?.peripheral == nil)
    }

    /// The key ours said yes to outlives a stranger's try that the radio breaks at the PIN.
    @Test func aStrangerDoesntCostOurKey() throws {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.saysItIs = nil
        p.sensor.isWeak = true
        p.sensor.dropsAfterYes = true
        p.sensor.callsEvery = 60
        scan(p)
        while p.sensor.kept == nil { p.time.pass(1) }
        let key = try #require(p.sensor.kept)
        p.sensor.isNear = false  // out of reach now
        p.sensor.neighbours = [(UUID(), nil)]
        p.sensor.dropsAt = 0x08
        p.reader.look()
        p.time.pass(300)
        #expect(p.sensor.connects > 2 && p.reader.pairing?.unproven?[p.sensor.id] == [key])
        p.sensor.dropsAt = nil
        p.sensor.letGo()
        p.time.pass(1200)
        #expect(p.reader.pairing?.key == key && p.sensor.kept == key)
    }

    /// The trial of 2026-12-25: nothing holds the sensor, and 76 s pass before it is found.
    @Test func aFreeSensorThatTakesAMinuteAndAHalf() {
        let p = Phone()
        p.sensor.isNear = false
        scan(p)
        p.time.pass(76)
        #expect(stage(p) == "looking")
    }

    /// The link breaks after its yes and before the first value: no other phone holds a sensor that has just let us in.
    @Test func lostAfterItsYesBlamesNobody() {
        let p = Phone()
        scan(p)
        p.sensor.isNear = false
        p.sensor.leave(itself: false)
        p.sensor.run()
        p.time.pass(300)
        #expect(stage(p) == "looking, late" && p.reader.firstReading?.tookOver == false)
    }

    /// Found long after the scan: the time for its first value begins then.
    @Test func foundLateIsNotLateItself() {
        let p = Phone()
        p.sensor.isNear = false
        scan(p)
        p.time.pass(900)
        p.sensor.letGo()
        p.sensor.run()
        #expect(stage(p) == "connected")
        p.time.pass(FirstReading.value + 1)
        #expect(stage(p) == "connected, late")
    }
}
