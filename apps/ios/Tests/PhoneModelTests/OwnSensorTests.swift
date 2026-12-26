// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import PhoneModel

/// A Libre 3 or a sensor of another brand, one at a time: nobody is left without both, and the Libre 3 notices nothing of the other
/// until that takes its place.
@Suite(.timeLimit(.minutes(15))) struct OwnSensorTests {
    private final class World {
        let folder = URL.temporaryDirectory.appending(path: "own-" + UUID().uuidString, directoryHint: .isDirectory)
        let libre = OneOfTwo(), other = OneOfTwo()
        private(set) var own: OwnSensor!
        /// Of every reading that was told, whose it was.
        private(set) var told: [String] = []
        private(set) var history: String? = OwnSensors.libre3

        init(isPaired: Bool) {
            libre.isPaired = isPaired
            open()
        }

        isolated deinit { try? FileManager.default.removeItem(at: folder) }

        /// The app starts.
        func open() {
            own = OwnSensor(libre: libre, other: other, folder: folder)
            own.start(since: nil) { [weak self] news in
                switch news {
                case .history(let id): self?.history = id
                case .readings(let new): self?.told += new.map { "\(self?.history ?? "nobody") \($0.mgdl)" }
                default: break
                }
            }
        }

        var file: URL { folder.appending(path: "other-sensor.json") }
    }

    @Test func aLibre3WearersOtherSensorIsNeverStarted() async {
        let world = World(isPaired: true)
        world.own.look()
        world.own.isYours(true)
        world.libre.reads(97)
        #expect(world.other.did.isEmpty)
        #expect(world.libre.did == ["start", "look"])
        #expect(world.told == ["sensor-own 97"])
        await world.own.stop()
    }

    /// The Dexcom G7 couldn't be kept (a full disk): the Libre 3 was never let go.
    @Test func theLibre3StaysUntilTheOtherIsKept() async throws {
        let world = World(isPaired: true)
        world.other.answer = .failure(.notStored)
        #expect(await isNotStored(world.own.pair(.dexcomG7)))
        #expect(world.libre.did == ["start"] && world.libre.isPaired && world.own.family == nil)
        // nor when the choice itself can't be written down
        world.other.answer = .success(())
        world.other.did = []
        try FileManager.default.createDirectory(at: world.file, withIntermediateDirectories: true)
        #expect(await isNotStored(world.own.pair(.dexcomG7)))
        #expect(world.other.did.isEmpty && world.libre.did == ["start"])
        world.libre.reads(97)
        #expect(world.told == ["sensor-own 97"])
    }

    private func isNotStored(_ answer: Answer) -> Bool {
        if case .failure(.notStored) = answer { true } else { false }
    }

    @Test func fromTheLibre3ToTheOtherAndBack() async {
        let world = World(isPaired: true)
        world.libre.reads(97)
        #expect(await world.own.pair(.dexcomG7).isDone)
        #expect(world.libre.did == ["start", "stop", "forget"] && world.other.did == ["pair dexcom-g7", "start"])
        world.other.reads(110)
        #expect(world.own.isPaired && world.own.family == .dexcomG7)

        // the sheet was closed: the other one goes on, and the Libre 3 is let go of again
        world.libre.answer = .failure(.cancelled)
        world.libre.did = []
        _ = await world.own.scan()
        #expect(world.libre.did == ["start", "scan", "stop"])
        #expect(world.other.did == ["pair dexcom-g7", "start"] && world.own.family == .dexcomG7)
        world.other.reads(111)

        // what the new Libre 3 says during its scan is a Libre 3's, not the other's
        world.libre.answer = .success(())
        world.libre.during = {
            world.libre.isPaired = true
            world.libre.reads(98)
            world.other.reads(112)
        }
        _ = await world.own.scan()
        #expect(world.other.did.suffix(2) == ["stop", "forget"] && world.own.family == nil)
        world.libre.reads(99)
        #expect(
            world.told == [
                "sensor-own 97", "sensor-dexcom-g7 110", "sensor-dexcom-g7 111", "sensor-dexcom-g7 112",
                "sensor-own 98", "sensor-own 99",
            ])
        world.open()
        #expect(world.own.family == nil)
    }

    @Test func iosEndedTheAppAndTheOtherGoesOn() async {
        let world = World(isPaired: false)
        #expect(await world.own.pair(.dexcomG7Long).isDone)
        world.other.did = []
        world.open()
        #expect(world.own.family == .dexcomG7Long && world.own.isPaired)
        #expect(world.other.did == ["start"] && OwnSensor.kept(in: world.folder) == .dexcomG7Long)
    }

    /// The app ended after the choice was written down and before the Libre 3 was let go: that one is read, and once it is forgotten
    /// nothing is.
    @Test func endedHalfwayTheLibre3IsRead() async {
        let world = World(isPaired: false)
        #expect(await world.own.pair(.dexcomG7).isDone)
        world.libre.isPaired = true
        world.open()
        #expect(world.own.family == nil && world.own.isPaired)
        await world.own.forget()
        world.open()
        #expect(world.own.family == nil && !world.own.isPaired)
    }

    @Test func forgottenItStaysForgotten() async {
        let world = World(isPaired: false)
        #expect(await world.own.pair(.dexcomG7).isDone)
        world.libre.did = []
        await world.own.forget()
        #expect(world.other.did.last == "forget" && world.libre.did.isEmpty)
        #expect(world.own.family == nil && !world.own.isPaired)
        world.open()
        #expect(world.own.family == nil && !world.own.isPaired && OwnSensor.kept(in: world.folder) == nil)
    }

    /// At the desk: who measured is told with the readings, and what the one before left is listed.
    @Test func theDeskSaysWhoseReadingsTheyAre() async {
        let servers = MadeUpServers()
        let (libre, other, told) = (OneOfTwo(), OneOfTwo(), Told())
        libre.during = { libre.isPaired = true }
        let folder = URL.temporaryDirectory.appending(path: "own-" + UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        let desk = servers.desk(sensor: OwnSensor(libre: libre, other: other, folder: folder))
        let newest = Date.now.addingTimeInterval(-600)
        desk.begin(told, newest: { $0 != "sensor-accu-chek-smartguide" ? newest : nil })
        #expect(await told.until { !$0.histories.isEmpty })
        #expect(await desk.choose(.yours, .sensor).isDone)
        _ = await desk.scanSensor()
        #expect(await told.until { $0.history == "sensor-own" && $0.source.otherSensor == nil })
        #expect(await desk.pair(.dexcomG7Long).isDone)
        #expect(await told.until { $0.history == "sensor-dexcom-g7" })
        #expect(told.source.otherSensor == .dexcomG7Long && told.source.pairing == .paired && told.readings.isEmpty)
        other.reads(104)
        #expect(told.readings.values.sorted() == [104])
        #expect(await told.until { $0.accounts.kept.map(\.id) == ["sensor-own"] })
        // and back: the hub's rules and the pages know at once that it is a Libre 3 again
        _ = await desk.scanSensor()
        #expect(told.source.otherSensor == nil && told.source.pairing == .paired)
        #expect(await told.until { $0.history == "sensor-own" && $0.accounts.kept.map(\.id) == ["sensor-dexcom-g7"] })
        #expect(await desk.forgetSensor().isDone)
        #expect(told.history == nil && told.source.otherSensor == nil && told.source.pairing == .none)
        await desk.end()
    }

    @Test func whoMeasuredIsToldByTheHistory() {
        #expect(OwnSensors.histories == ["sensor-own", "sensor-dexcom-g7", "sensor-accu-chek-smartguide"])
        #expect(OwnSensors.reader("sensor-own") == "libre3" && OwnSensors.reader(nil) == "libre3")
        for family in OtherSensorFamily.allCases {
            #expect(OwnSensors.reader(OwnSensors.history(family)) == family.reader)
        }
    }
}

/// Either of the two, in the test's hand. What was asked of it, in order.
private final class OneOfTwo: SensorSource, OtherSensorReading {
    let kind = PhoneModel.SourceKind.sensor
    var isPaired = false
    var did: [String] = []
    var answer: Answer = .success(())
    /// What happens while iOS's sheet is open.
    var during: () -> Void = {}
    private var tell: ((SourceNews) -> Void)?

    func reads(_ mgdl: Int) { tell?(.readings([Reading(t: .now, mgdl: mgdl)])) }

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
        did.append("start")
        self.tell = tell
    }
    func stop() async {
        did.append("stop")
        tell = nil
    }
    func look() { did.append("look") }
    func scan() async -> Result<ScanOutcome, Refusal> {
        did.append("scan")
        during()
        return answer.map { .paired }
    }
    func signInToLibreView(email: String, password: String) async -> Answer { .success(()) }
    func resend(from minute: Int) { did.append("resend") }
    func pair(_ family: OtherSensorFamily) async -> Answer {
        did.append("pair \(family.rawValue)")
        return answer
    }
    func isYours(_ yes: Bool) { did.append("isYours \(yes)") }
    func forget() async {
        did.append("forget")
        isPaired = false
    }
}
