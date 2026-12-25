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
        /// Whoever hears the reader has it on the disk at once.
        var keeps = true
        var waiting: [() -> Void] = []

        init() {
            time.settle = { [sensor] in sensor.run() }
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
                case .state(let s): states.append(s)
                case .facts(let f): facts = f
                case .readings(let r): readings += r
                case .kept(let done): if keeps { done() } else { waiting.append(done) }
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
        #expect(!p.sensor.isPending)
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
        half.key = Data(count: 16)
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

    /// What was told of a sensor that is forgotten, or of the one before, says nothing of the next.
    @Test func keptTooLateForAnotherSensor() {
        let p = Phone()
        p.scan()
        p.keeps = false
        p.live(1000...1002)
        p.reader.forget()
        p.waiting.forEach { $0() }
        #expect(!FileManager.default.fileExists(atPath: p.folder.appending(path: "sensor-progress.json").path))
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

    @Test func theLogTellsNoSecret() {
        let p = Phone()
        p.scan()
        p.live(1000...1003, 147)
        p.sensor.isTaken = true
        p.sensor.leave()
        p.sensor.run()
        // without the times: three digits of one may be anything
        let log = p.reader.log.text.split(separator: "\n").map { $0.drop { $0 != " " } }.joined(separator: "\n")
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
