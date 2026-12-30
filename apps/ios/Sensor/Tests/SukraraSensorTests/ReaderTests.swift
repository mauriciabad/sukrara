// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import RoundWhiteDiscKit
import SukraraCore
import Testing

@testable import SukraraSensor

/// The whole way from the scan's answer to readings, against a made-up sensor.
@Suite struct ReaderTests {
    /// One iPhone with its Keychain and disk; `launch` starts the app again on it.
    final class Phone {
        let folder = FileManager.default.temporaryDirectory.appending(path: "sensor-tests-\(UUID())")
        let sensor = FakeSensor()
        let time = HandClock()
        let store = MemoryStore()
        var reader: Libre3Reader!
        var states: [ReaderState] = []
        var readings: [Reading] = []
        var facts: SensorFacts?
        /// The sensor's own words, and from where on it was said that all of them came again.
        var said: [(live: MinuteValue?, fives: [MinuteValue])] = []
        var resent: [Int] = []
        /// What was told since the last scan, in short.
        var sinceTheScan: [String] = []
        /// Whoever hears the reader has it on the disk at once.
        var keeps = true
        var waiting: [() -> Void] = []

        init() {
            time.settle = { [sensor] in sensor.run() }
            sensor.clock = time
            launch()
        }
        deinit { try? FileManager.default.removeItem(at: folder) }

        func launch() {
            try! FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let credential = sensor.credential
            let log = SensorLog(folder: folder)
            reader = Libre3Reader(
                folder: folder, secrets: store,
                credential: AppCredential(folder: folder, log: log.add, known: credential),
                trusted: [sensor.signer.publicKey.x963Representation], log: log, clock: time.clock, later: time.later,
                makeRadio: { [sensor] _ in sensor }, attach: { [sensor] in sensor.delegate = $1 })
            reader.start { [unowned self] in
                switch $0 {
                case .scanned: sinceTheScan = ["scanned"]
                case .state(let s):
                    states.append(s)
                    sinceTheScan.append("state")
                case .facts(let f):
                    facts = f
                    sinceTheScan.append("facts")
                case .readings(let r): readings += r
                case .kept(let done): if keeps { done() } else { waiting.append(done) }
                case .said(let live, let fives): said.append((live, fives))
                case .resent(let from): resent.append(from)
                case .heard: break
                }
            }
            sensor.run()
        }

        func scan() {
            #expect(reader.take(sensor.pairing))
            sensor.run()
        }

        /// The sensor's next minutes, each at its time.
        func live(_ minutes: ClosedRange<Int>, _ mgdl: Int = 120) {
            for minute in minutes {
                time.pass(60)
                sensor.status(minute)
                sensor.glucose(minute, mgdl)
                sensor.run()
            }
        }

        var hasEnded: Bool { if case .ended = states.last { true } else { false } }

        /// Three digits of a time may be anything.
        var logWithoutTimes: String {
            reader.log.text.split(separator: "\n").map { $0.drop { $0 != " " } }.joined(separator: "\n")
        }

        /// The minutes of `readings`, by the sensor's start.
        var minutes: [Int] {
            readings.map { Int(($0.t.timeIntervalSince(facts!.start) / 60).rounded()) - 1 }
        }
    }

    @Test func aScanEndsInReadings() {
        let p = Phone()
        #expect(p.states.isEmpty)
        p.scan()
        #expect(p.sensor.fullPairings == 1)
        #expect(p.sensor.listening == [.command, .certificate, .challenge] + SensorChannel.data)
        #expect(p.reader.pairing?.isProven == true)
        #expect(p.reader.pairing?.key == p.sensor.kept)
        #expect(p.reader.pairing?.peripheral == p.sensor.id)
        p.sensor.status(1000)
        p.sensor.glucose(1000, 121)
        #expect(p.states.last == .live)
        #expect(p.readings == [Reading(t: Date(timeIntervalSince1970: p.time.now), mgdl: 121, sensorRate: 0.5)])
        #expect(p.facts?.start.timeIntervalSince1970 == p.time.now - 60 * 1001)
        let life: TimeInterval = 21_600 * 60
        #expect(p.facts?.end == p.facts?.start.addingTimeInterval(life))
        // the same minute again is no second reading
        p.sensor.glucose(1000, 121)
        #expect(p.readings.count == 1)
    }

    /// Also of the sensor that is read already, and before anything else of it: No Readings counts from it.
    @Test func everyScanIsTold() {
        let p = Phone()
        p.scan()
        #expect(p.sinceTheScan.starts(with: ["scanned", "facts", "state"]))
        p.live(1000...1001)
        p.sinceTheScan = []
        p.sensor.leave()
        p.sensor.run()
        p.live(1002...1002)
        #expect(!p.sinceTheScan.contains("scanned"))
        p.scan()
        #expect(p.sinceTheScan.starts(with: ["scanned", "facts"]))
    }

    @Test func laterConnectionsUseTheKeptKey() {
        let p = Phone()
        p.scan()
        p.live(1000...1002)
        p.sensor.leave()
        p.sensor.run()
        #expect(p.sensor.connects == 2)
        #expect(p.sensor.fullPairings == 1)
        p.live(1003...1003)
        #expect(p.minutes == [1000, 1001, 1002, 1003])
    }

    @Test func iOSEndedTheApp() {
        let p = Phone()
        p.scan()
        p.live(1000...1001)
        p.sensor.drop()
        p.launch()
        #expect(p.sensor.fullPairings == 1)
        p.live(1002...1003)
        #expect(p.minutes == [1000, 1001, 1002, 1003])
    }

    /// The link breaks at every step of the first pairing, and it gets there all the same.
    @Test(arguments: [0x01, 0x02, 0x03, 0x09, 0x0d, 0x0e, 0x11, 0x08] as [UInt8])
    func aLinkLostInTheHandshake(at command: UInt8) {
        let p = Phone()
        p.sensor.dropsAt = command
        p.sensor.isNear = true
        #expect(p.reader.take(p.sensor.pairing))
        for _ in 0..<200 where p.sensor.connects < 3 { p.sensor.run(once: true) }
        p.sensor.dropsAt = nil
        p.sensor.run()
        #expect(p.reader.pairing?.isProven == true)
        p.live(500...500)
        #expect(p.readings.count == 1)
    }

    /// The sensor said yes and the link broke before we heard it: the key was kept before it was sent.
    @Test func aYesThatNeverArrived() {
        let p = Phone()
        p.sensor.dropsAfterYes = true
        p.scan()
        #expect(p.sensor.fullPairings == 1)
        #expect(p.reader.pairing?.isProven == true)
        p.live(500...500)
        #expect(p.readings.count == 1)
    }

    /// The app ended right there: the next one goes on with the same key.
    @Test func theAppEndedBeforeTheYes() {
        let p = Phone()
        p.sensor.dropsAfterYes = true
        #expect(p.reader.take(p.sensor.pairing))
        for _ in 0..<200 where p.sensor.kept == nil { p.sensor.run(once: true) }
        #expect(p.reader.pairing?.isProven == false)
        p.launch()
        #expect(p.sensor.fullPairings == 1)
        #expect(p.reader.pairing?.isProven == true)
    }

    @Test func anotherPhoneTookTheSensor() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        #expect(p.states.last == .taken)
        #expect(p.sensor.delays.last == LinkKeeper.longRest)
        #expect(p.sensor.connects == 1 + Libre3Driver.refusalsToStop)
        // it isn't tried again and again
        p.reader.look()
        p.sensor.run()
        #expect(p.sensor.connects == 1 + Libre3Driver.refusalsToStop)
        // a new scan here takes it back, with its new PIN
        p.sensor.isTaken = false
        p.sensor.pin = Data([1, 2, 3, 4])
        p.scan()
        p.live(1001...1001)
        #expect(p.states.last == .live)
    }

    /// Six goodbyes in a row may be a bad quarter of an hour at the edge of reach: it is asked once an hour, for with the iPhone
    /// locked nobody else would ever ask again. What home and No Readings say stays until it says yes.
    @Test func takenIsNotForEver() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(600)
        #expect(p.states.last == .taken)
        let (tries, said) = (p.sensor.connects, p.states.count)
        p.time.pass(LinkKeeper.longRest / 2)
        #expect(p.sensor.connects == tries)
        p.time.pass(LinkKeeper.longRest * 2)
        #expect(p.sensor.connects == tries + 2 && p.states.count == said && p.states.last == .taken)
        p.sensor.isTaken = false
        for _ in 0..<61 where p.states.last == .taken { p.time.pass(60) }
        #expect(p.states.last == .connecting(isFirst: false) && p.reader.refusedSince == nil)
        let minute = Int((p.time.now - p.facts!.start.timeIntervalSince1970) / 60)
        p.live(minute...minute)
        #expect(p.states.last == .live)
    }

    /// Six goodbyes of one's own sensor, and the person turns Bluetooth off and on, the first thing people try: it doesn't wait
    /// for the end of the hour. If another phone does have it, one refusal starts the hour again.
    @Test(arguments: [false, true]) func bluetoothOffAndOnEndsTheRest(isStillTaken: Bool) {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(600)
        #expect(p.states.last == .taken)
        let tries = p.sensor.connects
        p.sensor.isTaken = isStillTaken
        p.sensor.bluetooth(.off)
        p.time.pass(10)
        #expect(p.states.last == .bluetoothOff)
        p.sensor.bluetooth(.on)
        p.time.pass(60)
        #expect(p.sensor.connects == tries + 1)
        #expect(p.states.last == (isStillTaken ? .taken : .connecting(isFirst: false)))
        p.time.pass(LinkKeeper.longRest / 2)
        if isStillTaken { #expect(p.sensor.connects == tries + 1) }
    }

    /// Opened again and again while another phone has the sensor: one more try every ten minutes, and no glance drops the link
    /// of the one that goes on.
    @Test func everyGlanceIsNoNewTry() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(600)
        #expect(p.states.last == .taken)
        // the other phone lets it go, and it is slow to answer
        (p.sensor.isTaken, p.sensor.isMute) = (false, true)
        p.time.pass(601)
        p.reader.look()
        p.time.pass(61)
        let (tries, drops) = (p.sensor.connects, p.sensor.drops)
        #expect(p.sensor.isConnected)
        p.reader.look()
        p.sensor.run()
        #expect(p.sensor.isConnected && p.sensor.connects == tries && p.sensor.drops == drops)
    }

    /// Should iOS take no delay at all: every pause is as long as the sensor needs for its next call, and none of them lasts.
    @Test func iOSTakesNoDelay() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.sensor.refusesDelays = true
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(3600)
        #expect(p.states.last == .taken)
        #expect(p.sensor.refusedByIOS == 1 && p.sensor.connects <= 62)
        p.sensor.isTaken = false
        p.time.pass(120)
        #expect(p.states.last == .connecting(isFirst: false))
    }

    /// The sensor hangs up in the second in which its link is let go of and iOS is asked to wait: its goodbye comes for the connect that
    /// waits. That isn't iOS refusing the pause: the hour goes on.
    @Test func aGoodbyeIsNoRefusedPause() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(600)
        #expect(p.states.last == .taken)
        // an hour later it is tried once more, turned away again, and that goodbye comes twice
        let tries = p.sensor.connects
        while p.sensor.connects == tries { p.time.pass(1) }
        p.sensor.delegate?.lost("CBErrorDomain 7", bySensor: true)
        p.sensor.run()
        let after = p.sensor.connects
        p.time.pass(1800)
        #expect(p.sensor.connects == after && !p.reader.log.text.contains("iOS doesn't take a pause"))
    }

    /// Nor any connect: it isn't asked over and over, only when the sensor calls, and reads on once iOS takes one again.
    @Test(arguments: [false, true]) func iOSTakesNoConnect(isDark: Bool) {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        (p.sensor.isDark, p.sensor.refusesConnects) = (isDark, true)
        p.sensor.leave(itself: false)
        p.sensor.run()
        p.time.pass(3600)
        #expect(p.states.last == .searching(isFirst: false) && p.sensor.refusedByIOS < 80)
        p.sensor.refusesConnects = false
        p.time.pass(180)
        #expect(p.states.last == .connecting(isFirst: false))
    }

    /// What iOS gets is a whole number, and a number without a fraction in it: *30.0* may be one too many.
    @Test func whatIOSIsAskedToWait() throws {
        #expect(BluetoothRadio.after(0) == nil)
        for (delay, whole) in [(539.27, 540), (3599.99998, 3600), (30, 30), (0.001, 1)] as [(TimeInterval, Int)] {
            let said = try #require(BluetoothRadio.after(delay)?.values.first as? NSNumber)
            #expect(said == NSNumber(value: whole) && !CFNumberIsFloatType(said))
        }
    }

    /// The evening of 2026-12-25: the owner scanned the sensor back with their Android phone. It called twice more, turned the
    /// iPhone away each time, and was linked there from then on: silent. No six refusals ever come.
    @Test func anotherPhoneTookItAndItFellSilent() {
        let p = Phone()
        p.sensor.callsEvery = 60
        p.scan()
        p.time.pass(60)
        p.live(1000...1000)
        #expect(p.reader.refusedSince == nil)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(60)
        let first = p.reader.refusedSince
        #expect(first != nil)
        p.time.pass(60)
        p.sensor.isNear = false
        p.time.pass(3600)
        #expect(p.states.last == .searching(isFirst: false) && !p.states.contains(.taken))
        #expect(p.sensor.connects == 3 && p.sensor.isPending)
        #expect(p.reader.refusedSince == first)
        // also after iOS ended the app
        p.sensor.appEnded()
        p.launch()
        #expect(p.reader.refusedSince == first)
        // it was a glitch and out of reach after all, or it was scanned here again: its yes ends that
        p.sensor.isTaken = false
        p.sensor.letGo()
        p.time.pass(60)
        p.live(1070...1070)
        #expect(p.states.last == .live && p.reader.refusedSince == nil)
    }

    /// A weak signal breaks links in the middle of the handshake too, and that says nothing of another phone.
    @Test func aWeakSignalTurnsNobodyAway() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.sensor.isWeak = true
        p.sensor.dropsAt = 0x08
        p.sensor.leave(itself: false)
        for _ in 0..<500 where p.sensor.connects < 5 { p.sensor.run(once: true) }
        #expect(p.reader.refusedSince == nil)
    }

    @Test func aWeakSignalIsNoRefusal() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.sensor.isWeak = true
        p.sensor.dropsAt = 0x08
        p.sensor.leave(itself: false)
        for _ in 0..<2_000 where p.sensor.connects < 30 { p.sensor.run(once: true) }
        #expect(p.sensor.connects >= 30)
        #expect(!p.states.contains(.taken))
        p.sensor.dropsAt = nil
        p.sensor.run()
        p.live(1001...1001)
        #expect(p.states.last == .live)
    }

    /// It neither answers nor leaves: that is told too, not tried for ever.
    @Test func aSensorThatOnlyFallsSilent() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.sensor.isMute = true
        p.sensor.leave()
        p.sensor.run()
        p.time.pass(600)
        #expect(p.states.last == .taken)
    }

    @Test func theLibreAppHoldsTheLink() {
        let p = Phone()
        p.sensor.isHeld = true
        p.scan()
        p.live(500...500)
        #expect(p.states.last == .live)
    }

    /// The sensor dropped a key of a pairing that broke off: the full pairing is done again.
    @Test func aHalfPairingThatTheSensorForgot() {
        let p = Phone()
        var half = p.sensor.pairing
        half.unproven = [p.sensor.id: [Data(count: 16)]]
        #expect(p.reader.take(half))
        p.sensor.dropsAt = 0x11
        for _ in 0..<100 where p.sensor.connects < 2 { p.sensor.run(once: true) }
        p.sensor.dropsAt = nil
        p.sensor.run()
        #expect(p.sensor.fullPairings == 1)
        #expect(p.reader.pairing?.isProven == true)
    }

    /// Unanswered, a request is made again at the next connection; a value told before a restart isn't told again.
    @Test func anUnansweredGapStaysOpen() {
        let p = Phone()
        p.scan()
        p.sensor.status(1000)
        p.sensor.glucose(1000, 120)
        p.time.pass(3)
        p.sensor.history(900, [100, 101, 102])
        p.time.pass(50)
        #expect(Set(p.minutes) == [900, 905, 910, 1000])
        p.sensor.drop()
        p.launch()
        p.sensor.status(1001)
        p.sensor.glucose(1001, 120)
        p.sensor.run()
        #expect(p.sensor.asked.last?.prefix(2) == Data([1, 0]))
        p.sensor.history(900, [100, 101, 102, 103])
        p.time.pass(3)
        for m in 990...1000 { p.sensor.minute(m, 119) }
        p.time.pass(10)
        #expect(p.minutes.sorted() == [900, 905, 910, 915] + Array(990...1001))
        #expect(Set(p.readings.map(\.t)).count == p.readings.count)
    }

    /// iOS ends the app before the live value of a minute is on the disk: the next start asks for it again. One that is on
    /// the disk isn't asked for.
    @Test func aMinuteThatWasNotKeptIsAskedForAgain() {
        let p = Phone()
        p.scan()
        p.live(1000...1000, 100)
        p.time.pass(10)
        p.sensor.minute(999, 99)
        p.time.pass(10)
        p.live(1001...1001, 101)
        p.live(1002...1002, 102)
        #expect(p.waiting.isEmpty)
        p.keeps = false
        p.live(1003...1003, 103)
        #expect(!p.waiting.isEmpty)
        // the hub has 1002, and 1003 went with the app
        p.readings.removeLast()
        p.sensor.drop()
        p.keeps = true
        p.launch()
        p.live(1004...1004, 104)
        // its history first, unanswered here, then its minutes
        p.time.pass(30)
        #expect(p.sensor.asked.last?.prefix(2) == Data([1, 1]), "its minutes are asked for")
        p.sensor.minute(1003, 103)
        p.time.pass(4)
        #expect(p.readings.map(\.mgdl).sorted() == Array(99...104))
        // now it is kept: the start after this one asks for no more than what it missed itself
        p.sensor.drop()
        p.launch()
        p.live(1005...1005, 105)
        p.time.pass(20)
        #expect(p.readings.map(\.mgdl).sorted() == Array(99...105))
    }

    /// The filling of a gap was told and not kept, while the newest value was: the whole gap is asked for again.
    @Test func aGapThatWasNotKeptIsAskedForAgain() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.time.pass(20)
        p.sensor.leave()
        p.time.sleep(20 * 60 - 20)
        p.sensor.run()
        p.sensor.status(1020)
        p.sensor.glucose(1020, 130)
        p.sensor.run()
        p.time.pass(3)
        p.keeps = false
        for m in 1001...1019 { p.sensor.minute(m, 140) }
        p.time.pass(4)
        #expect(Set(p.minutes).isSuperset(of: 1001...1020))
        p.readings.removeAll { $0.mgdl == 140 }
        p.sensor.drop()
        p.keeps = true
        p.launch()
        p.sensor.status(1020)
        p.time.pass(4)
        for m in 1001...1019 { p.sensor.minute(m, 140) }
        p.time.pass(4)
        #expect(p.minutes.sorted() == Array(1000...1020))
    }

    /// What was told of the sensor before says nothing of the next one, however late it is kept.
    @Test func keptTooLateForAnotherSensor() throws {
        let p = Phone()
        p.scan()
        p.keeps = false
        p.live(1000...1002)
        p.reader.forget()
        var next = p.sensor.pairing
        next.serial = "0Z9Y8X7W6"
        #expect(p.reader.take(next))
        p.waiting.forEach { $0() }
        let file = try Data(contentsOf: p.folder.appending(path: "sensor-progress.json"))
        #expect(try JSONDecoder().decode(SensorProgress.self, from: file) == SensorProgress(sensor: next.mark))
    }

    @Test func aClearNoStopsSoonerThanALostLink() {
        let p = Phone()
        p.sensor.refusesWith = 0x07
        p.scan()
        #expect(p.states.last == .taken)
        #expect(p.sensor.connects == 3)
    }

    @Test func outOfRangeAndBack() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        // what the sensor had of before is asked for and told: nothing is missing up to here
        p.time.pass(3)
        p.sensor.history(900, [100])
        p.time.pass(3)
        p.sensor.minute(999, 119)
        p.time.pass(4)
        let before = Set(p.minutes)
        #expect(before == [900, 999, 1000])
        p.sensor.isNear = false
        p.sensor.leave()
        p.sensor.run()
        #expect(p.states.last == .searching(isFirst: false))
        #expect(p.sensor.isPending, "iOS must have a connect to wake the app for")
        p.time.sleep(40 * 60 - 10)
        p.sensor.isNear = true
        p.sensor.near()
        p.sensor.run()
        p.sensor.status(1040)
        p.sensor.glucose(1040, 130)
        p.sensor.run()
        // from the first missing minute on
        #expect(p.sensor.asked.last == Data([1, 0, 1, 0xe9, 0x03, 0, 0]))
        p.sensor.history(1005, [101, 102, 103, 104])
        p.time.pass(3)
        #expect(p.sensor.asked.last?.prefix(2) == Data([1, 1]))
        for m in 1010...1039 { p.sensor.minute(m, 200) }
        p.time.pass(4)
        // 1010 to 1020 came as 5-minute values before the minutes did
        #expect(p.minutes.sorted().last == 1040)
        #expect(Set(p.minutes) == before.union([1005]).union(1010...1040))
        #expect(p.minutes.count == Set(p.minutes).count)
        #expect(p.readings.allSatisfy { $0.t.timeIntervalSince1970 <= p.time.now })
    }

    /// A gap whose filling was cut off is filled at the next connection.
    @Test func aGapCutOffTwice() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.time.pass(10)
        p.sensor.leave()
        p.time.sleep(1190)
        p.sensor.run()
        p.sensor.status(1020)
        p.sensor.glucose(1020, 130)
        p.sensor.leave()
        p.sensor.run()
        p.sensor.status(1020)
        p.time.pass(3)
        for m in 1001...1019 { p.sensor.minute(m, 140) }
        p.time.pass(10)
        #expect(Set(p.minutes) == Set(1000...1020))
    }

    @Test func bluetoothOffAndOn() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.sensor.bluetooth(.off)
        #expect(p.states.last == .bluetoothOff)
        p.sensor.bluetooth(.on)
        p.sensor.run()
        p.live(1001...1001)
        #expect(p.states.last == .live)
        p.sensor.bluetooth(.refused)
        #expect(p.states.last == .bluetoothRefused)
    }

    @Test func silenceIsALostLink() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        let before = p.sensor.connects
        p.time.pass(125)
        p.sensor.run()
        #expect(p.sensor.connects == before + 1)
        // iOS slept through the wait
        p.live(1003...1003)
        p.time.sleep(300)
        p.reader.look()
        p.sensor.run()
        #expect(p.sensor.connects == before + 2)
    }

    @Test func aRefusedRequestCostsNoLink() {
        let p = Phone()
        p.sensor.controlFails = true
        p.scan()
        p.live(1000...1001)
        #expect(p.sensor.connects == 1)
        #expect(p.states.last == .live)
    }

    // MARK: its life

    @Test func warmUp() {
        let p = Phone()
        p.scan()
        p.sensor.status(10)
        #expect(p.states.last == .warmingUp(until: Date(timeIntervalSince1970: p.time.now + 49 * 60)))
        p.sensor.glucose(10, 90)
        #expect(p.readings.isEmpty)
        // nothing for 49 minutes is no lost link
        p.time.pass(45 * 60)
        #expect(p.sensor.connects == 1)
        p.time.pass(5 * 60)
        p.sensor.status(60)
        p.sensor.glucose(60, 90)
        #expect(p.states.last == .live)
        #expect(p.readings.count == 1)
    }

    @Test func anExpiredSensorGetsOneMoreWait() {
        let p = Phone()
        p.scan()
        p.live(21_610...21_610)
        #expect(p.states.last == .live, "past its wear length it goes on until it says that it ended")
        p.sensor.status(21_635, state: 5)
        #expect(p.facts?.ended != nil)
        #expect(p.hasEnded)
        p.time.pass(125)
        p.sensor.run()
        #expect(!p.sensor.isConnected && !p.sensor.isPending)
        #expect(p.hasEnded)
    }

    @Test(arguments: [6, 7, 8] as [UInt8]) func aTerminatedSensorStopsAtOnce(state: UInt8) {
        let p = Phone()
        p.scan()
        p.sensor.status(3000, state: state)
        p.sensor.run()
        #expect(!p.sensor.isConnected && !p.sensor.isPending)
        #expect(p.hasEnded)
    }

    @Test func forgetting() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.reader.forget()
        #expect(!p.sensor.isConnected && !p.sensor.isPending)
        #expect(p.states.last == ReaderState.none)
        #expect(p.store.values.isEmpty)
        #expect(p.facts == nil)
    }

    /// Hours away: the sensor has its 5-minute values of a day, and its minutes of the last hours only.
    @Test func hoursAway() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.time.pass(3)
        p.sensor.history(980, [100])
        p.time.pass(3)
        p.sensor.minute(999, 119)
        p.time.pass(7)
        p.sensor.isNear = false
        p.sensor.leave()
        p.sensor.run()
        p.time.sleep(8 * 3600 - 13)
        p.sensor.isNear = true
        p.sensor.near()
        p.sensor.run()
        p.sensor.status(1480)
        p.sensor.glucose(1480, 130)
        p.sensor.run()
        #expect(p.sensor.asked.last == Data([1, 0, 1, 0xe9, 0x03, 0, 0]), "from the first missing minute")
        for first in stride(from: 1005, through: 1455, by: 30) {
            p.sensor.history(first, Array(repeating: 110, count: 6).enumerated().map { $0.element + $0.offset })
        }
        p.time.pass(3)
        #expect(p.sensor.asked.last?.prefix(2) == Data([1, 1]))
        for m in 1300...1479 { p.sensor.minute(m, 120) }
        p.time.pass(10)
        let away = p.minutes.filter { $0 > 1000 }.sorted()
        #expect(away.count == Set(away).count)
        #expect(Set(away).isSuperset(of: stride(from: 1005, through: 1295, by: 5)))
        #expect(Set(away).isSuperset(of: 1300...1480))
        #expect(p.readings.allSatisfy { $0.t.timeIntervalSince1970 <= p.time.now })
        // each at its own time, as if it had been there
        #expect(Set(p.readings.map(\.t)).count == p.readings.count)
        // and nothing of it again after a restart
        let told = p.readings.count
        p.sensor.drop()
        p.launch()
        p.sensor.status(1481)
        p.sensor.glucose(1481, 130)
        p.sensor.run()
        for first in stride(from: 1005, through: 1455, by: 30) {
            p.sensor.history(first, Array(repeating: 110, count: 6))
        }
        for m in 1300...1480 { p.sensor.minute(m, 120) }
        p.time.pass(20)
        #expect(p.readings.count == told + 1)
    }

    /// Started by this iPhone: its warm-up has an end at once, it has nothing from before, and its life is its own.
    @Test(arguments: [14, 15]) func aSensorFromItsFirstMinute(days: Int) {
        let p = Phone()
        var new = p.sensor.pairing
        new.start = p.time.now
        new.wear = days * 1440
        let start = Date(timeIntervalSince1970: p.time.now)
        #expect(p.reader.take(new))
        #expect(
            p.facts
                == SensorFacts(
                    start: start, warmupEnd: start + 3600, end: start + TimeInterval(days * 86_400), serial: new.serial)
        )
        p.sensor.run()
        for minute in 0...59 {
            p.time.pass(60)
            p.sensor.status(minute)
            p.sensor.glucose(minute, 55)
            p.sensor.run()
        }
        #expect(p.states.last == .warmingUp(until: start + 3600))
        #expect(p.readings.isEmpty && p.sensor.connects == 1)
        p.live(60...62)
        #expect(p.states.last == .live)
        #expect(p.minutes == [60, 61, 62])
        #expect(p.facts?.end == start + TimeInterval(days * 86_400))
        // past its end it is heard until it says that it ended
        p.time.sleep(TimeInterval((days * 1440 - 63) * 60))
        p.sensor.status(days * 1440, state: 5)
        #expect(p.hasEnded && p.facts?.ended != nil)
    }

    /// The minutes just past came with the link: the last reading is of now, and nothing is said to be missing.
    @Test func whatItKeptIsAsGoodAsLive() {
        let p = Phone()
        p.scan()
        p.sensor.status(1000)
        p.time.pass(3)
        p.sensor.history(900, [100])
        p.time.pass(4)
        #expect(p.states.last == .connecting(isFirst: false), "the last hours only")
        p.sensor.minute(999, 104)
        p.time.pass(4)
        #expect(p.states.last == .live)
    }

    /// Given to the other phone and taken back: what was told before isn't told again.
    @Test(arguments: [false, true]) func forgottenAndScannedAgain(restarts: Bool) {
        let p = Phone()
        p.scan()
        p.live(1000...1005)
        p.time.pass(3)
        p.sensor.history(980, [100])
        p.time.pass(10)
        p.reader.forget()
        if restarts {
            p.launch()
            p.reader.start(fromNothing: true) { if case .readings(let r) = $0 { p.readings += r } }
        }
        let told = p.readings.count
        p.time.pass(600)
        p.scan()
        p.sensor.status(1016)
        p.sensor.glucose(1016, 120)
        p.sensor.run()
        p.time.pass(3)
        for m in 990...1015 { p.sensor.minute(m, 119) }
        p.time.pass(10)
        // 1006 to 1016
        #expect(p.readings.count == told + 11)
    }

    // MARK: its times

    /// iOS held values back and gives them all at once: each keeps its own time.
    @Test func valuesThatComeLate() {
        let p = Phone()
        p.scan()
        p.live(1000...1002)
        let start = p.facts?.start
        p.time.sleep(600)
        for m in 1003...1012 { p.sensor.glucose(m, 120) }
        #expect(p.facts?.start == start)
        #expect(p.minutes == Array(1000...1012))
    }

    @Test func thePhonesClockWasSetBack() {
        let p = Phone()
        p.scan()
        p.live(1000...1001)
        p.time.now -= 3600
        p.live(1002...1003)
        #expect(p.readings.last?.t.timeIntervalSince1970 == p.time.now)
        #expect(p.facts?.start.timeIntervalSince1970 == p.time.now - 60 * 1004)
    }

    /// Before the first unlock after a restart the Keychain is closed: there is a sensor all the same.
    @Test func aLockedKeychain() {
        let p = Phone()
        p.scan()
        p.live(1000...1000)
        p.sensor.drop()
        p.store.isLocked = true
        p.launch()
        #expect(!p.sensor.isConnected)
        p.store.isLocked = false
        p.reader.look()
        p.sensor.run()
        p.live(1001...1001)
        #expect(p.states.last == .live)
    }

    // MARK: the log

    /// The sensors of others near: that there is one, and nothing of whose.
    @Test func theLogNamesNobodyNear() {
        let p = Phone()
        p.sensor.isDark = true
        p.sensor.isNear = false
        let near = [(id: UUID(), name: "E464476E2CFE"), (id: UUID(), name: "Maria's sensor")]
        p.sensor.neighbours = near.map { ($0.id, $0.name) }
        p.sensor.neighboursSayYes = true
        p.sensor.neighboursStarted = p.time.now - 6000 * 60
        var pairing = p.sensor.pairing
        pairing.start = p.time.now - 1000 * 60
        pairing.tag = Data([0xe0, 7, 1, 2, 3, 4, 5, 6])
        #expect(p.reader.take(pairing))
        p.sensor.run()
        p.time.pass(600)
        let log = p.logWithoutTimes.lowercased()
        for told in ["another one", "minutes don't fit", "names the scanned sensor: no"] {
            #expect(log.contains(told), "\(told)")
        }
        for secret in near.flatMap({ [$0.name, $0.id.uuidString] }) + ["e00701", "5999", "6000", "6001"] {
            #expect(!log.contains(secret.lowercased()), "\(secret.prefix(4))")
        }
    }

    /// What DiaBLE prints of the certificate: the sensor's NFC id in its bytes 1 to 8, whichever way round iOS gives it.
    @Test func theCertificateMayNameTheSensor() {
        let id = Data([0xe0, 7, 0xa1, 0xb2, 0xc3, 4, 5, 6])
        let certificate = Data([3]) + id + Data(count: 131)
        #expect(Libre3Driver.names(certificate, id) == "yes, byte 1")
        #expect(Libre3Driver.names(certificate, Data(id.reversed())) == "yes, byte 1, the other way round")
        #expect(Libre3Driver.names(certificate, Data([1, 2, 3, 4, 5, 6, 7, 8])) == "no")
        #expect(Libre3Driver.names(certificate, Data()) == "no")
    }

    @Test func theLogTellsNoSecret() {
        let p = Phone()
        p.scan()
        p.live(1000...1003, 147)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        let log = p.logWithoutTimes
        #expect(log.contains("authorized") && log.contains("not recognised"))
        let key = p.sensor.kept!.hex
        for secret in [
            key, p.sensor.pin.hex, p.sensor.address, "0A1B2C3D4", "147", p.sensor.cipher?.kEnc.hex ?? key,
            p.sensor.own.publicKey.x963Representation.hex,
        ] {
            #expect(!log.lowercased().contains(secret.lowercased()), "\(secret.prefix(4))")
        }
    }
}
