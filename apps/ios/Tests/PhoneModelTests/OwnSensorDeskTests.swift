// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import PhoneModel

/// This iPhone's own sensor at the desk: its keys decide whether it is paired, whatever became of the scan's sheet.
// the limit is for one that hangs: all tests share the main thread, and in the whole set each waits minutes for the others
@Suite(.timeLimit(.minutes(15))) struct OwnSensorDeskTests {
    private let life = SensorInfo(start: 1_000_000, end: 2_200_000, warmupEnd: 1_003_600)

    /// Signed in nowhere, *Sukrara reads your sensor* chosen.
    private func chosen(_ servers: MadeUpServers, _ sensor: HandSensor) async -> (SourceDesk, Told) {
        let (desk, told) = (servers.desk(sensor: sensor), Told())
        desk.begin(told)
        #expect(await told.until { !$0.histories.isEmpty })
        #expect(await desk.choose(.yours, .sensor).isDone)
        #expect(await told.until { _ in sensor.isStarted })
        return (desk, told)
    }

    /// The file that says what is read can't be read as iOS starts the app (#426): it is tried again by itself, with nobody opening
    /// Sukrara, the person hears of it if it lasts, and nothing is written over it meanwhile.
    @Test func whatIsReadStartsOnceItsFileCanBeRead() async throws {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        sensor.isPaired = true
        let (before, _) = await chosen(servers, sensor)
        await before.end()
        let support = SukraraPaths(home: servers.home).appSupport
        let file = support.appending(path: "source.json", directoryHint: .notDirectory)
        let kept = try Data(contentsOf: file)
        func lock(_ on: Bool) throws {
            try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: file.path)
        }
        try lock(true)
        let (next, told, held) = (HandSensor(), Told(), Held())
        next.isPaired = true
        let desk = servers.desk(sensor: next, hold: { held.take(for: $0) })
        desk.begin(told)
        // the first look and the one a second later
        #expect(await told.until { _ in held.taken(for: "source") == 2 })
        #expect(!desk.isOpen && !next.isStarted && told.histories.isEmpty)
        #expect(
            UnreadFiles.shared.lasting(in: support, now: .now.addingTimeInterval(301)).map(\.file) == ["source.json"])
        #expect(!(await desk.choose(.yours, .sensor).isDone))
        try lock(false)
        #expect(try Data(contentsOf: file) == kept)
        #expect(await told.until { $0.history == "sensor-own" && next.isStarted })
        #expect(told.source.kind == .sensor && told.histories == ["sensor-own"])
        #expect(await told.until { _ in held.open(for: "source") == 0 })
        #expect(UnreadFiles.shared.lasting(in: support, now: .distantFuture).isEmpty)
        await desk.end()
    }

    /// A damaged one, or a later version's: nothing is chosen, and what it had isn't lost.
    @Test func aDamagedChoiceIsCopiedAside() async throws {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        let support = SukraraPaths(home: servers.home).appSupport
        let file = support.appending(path: "source.json", directoryHint: .notDirectory)
        let damaged = Data("{broken".utf8)
        try StoreFiles.write(damaged, to: file)
        let (desk, told) = (servers.desk(sensor: sensor), Told())
        desk.begin(told)
        #expect(await told.until { !$0.histories.isEmpty })
        let copies = try FileManager.default.contentsOfDirectory(at: support, includingPropertiesForKeys: nil)
            .filter { $0.lastPathComponent.hasPrefix("source.json.corrupt-") }
        #expect(try copies.map { try Data(contentsOf: $0) } == [damaged])
        #expect(await desk.choose(.yours, .sensor).isDone)
        await desk.end()
    }

    @Test func whatTheSensorSaysDuringItsFirstScanIsKept() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        let (desk, told) = await chosen(servers, sensor)
        #expect(told.source.pairing == .none && told.history == nil)
        sensor.during = { [life] in
            sensor.isPaired = true
            sensor.tell?(.sensor(life))
            sensor.tell?(.why(WhyFacts(state: .connecting(FirstLink()), isFirst: true)))
        }
        #expect(await desk.scanSensor() == .success(.paired))
        #expect(told.source.pairing == .paired && told.history == "sensor-own")
        #expect(told.sensor == life)
        #expect(told.why.state == .connecting(FirstLink()) && told.why.isFirst)
        await desk.end()
    }

    /// The sheet was closed, or its time was over, as the sensor answered.
    @Test func aScanSaidToBeCancelledCounts() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        let (desk, told) = await chosen(servers, sensor)
        sensor.answer = .failure(.cancelled)
        sensor.during = { sensor.isPaired = true }
        _ = await desk.scanSensor()
        #expect(told.source.pairing == .paired && told.history == "sensor-own")
        sensor.tell?(.readings([Reading(t: .now, mgdl: 62)]))
        #expect(told.readings.values.sorted() == [62])
        await desk.end()
    }

    /// *Scan Again*, or another sensor in its place: the desk has had it as paired all the time, and says so all the same. The first
    /// scan says first whose readings they are.
    @Test func everyScanIsTold() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        let (desk, told) = await chosen(servers, sensor)
        sensor.during = {
            sensor.isPaired = true
            sensor.tell?(.scanned)
        }
        for scans in 1...2 {
            #expect(await desk.scanSensor() == .success(.paired))
            #expect(told.scans == Array(repeating: "sensor-own", count: scans))
        }
        await desk.end()
    }

    /// The app ended between the sensor's keys and the desk's file.
    @Test func itsKeysCountAtTheStart() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        var (desk, told) = await chosen(servers, sensor)
        await desk.end()
        sensor.isPaired = true
        (desk, told) = (servers.desk(sensor: sensor), Told())
        desk.begin(told)
        #expect(await told.until { $0.history == "sensor-own" })
        #expect(told.source.pairing == .paired)
        await desk.end()
    }

    /// The old one said nothing yet since the app was started again: a sensor that only warms up isn't a reason to leave it.
    @Test func warmingUpItDoesNotTakeOver() {
        let now = Date.now
        #expect(!SourceDesk.takesOver(old: now, new: nil, now: now))
        #expect(SourceDesk.takesOver(old: now, new: now.addingTimeInterval(-60), now: now))
    }

    @Test func forgottenItIsNobodys() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        sensor.during = { sensor.isPaired = true }
        let (desk, told) = await chosen(servers, sensor)
        _ = await desk.scanSensor()
        #expect(await desk.forgetSensor().isDone)
        #expect(!sensor.isPaired)
        #expect(told.source.pairing == .none && told.source.kind == .sensor && told.history == nil)
        await desk.end()
    }

    /// *Forget This Sensor* on a notification, and iOS started the app for just that: what was chosen is read before.
    @Test func forgottenAsTheAppStarts() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        sensor.during = { sensor.isPaired = true }
        var (desk, told) = await chosen(servers, sensor)
        _ = await desk.scanSensor()
        await desk.end()
        (desk, told) = (servers.desk(sensor: sensor), Told())
        desk.begin(told)
        #expect(await desk.forgetSensor().isDone)
        #expect(!sensor.isPaired && told.source.kind == .sensor && told.source.pairing == .none)
        #expect(await told.until { $0.history == nil })
        await desk.end()
    }

    /// Once nobody reads it any more, what it left is listed like any other's, and can be deleted.
    @Test func whatItLeftCanBeDeleted() async {
        let (servers, sensor) = (MadeUpServers(), HandSensor())
        sensor.during = { sensor.isPaired = true }
        let (desk, told) = (servers.desk(sensor: sensor), Told())
        let newest = Date.now.addingTimeInterval(-600)
        desk.begin(told, newest: { $0 == "sensor-own" ? newest : nil })
        #expect(await told.until { !$0.histories.isEmpty })
        _ = await desk.choose(.yours, .sensor)
        _ = await desk.scanSensor()
        #expect(told.accounts.kept.isEmpty)
        #expect(await desk.forgetSensor().isDone)
        let left = KeptPerson(id: "sensor-own", kind: .sensor, name: nil, since: newest)
        #expect(await told.until { $0.accounts.kept == [left] })
        await desk.delete(left)
        #expect(told.accounts.kept.isEmpty && told.forgotten == ["sensor-own"])
        await desk.end()
    }
}

/// A sensor the test holds in its hand.
final class HandSensor: SensorSource {
    let kind = PhoneModel.SourceKind.sensor
    var isPaired = false
    var tell: ((SourceNews) -> Void)?
    var isStarted: Bool { tell != nil }
    /// What happens while iOS's sheet is open.
    var during: () -> Void = {}
    var answer: Result<ScanOutcome, Refusal> = .success(.paired)

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) { self.tell = tell }
    func stop() async { tell = nil }
    func look() {}
    func scan() async -> Result<ScanOutcome, Refusal> {
        during()
        return answer
    }
    func signInToLibreView(email: String, password: String) async -> Answer { .success(()) }
    func forget() async { isPaired = false }
    var resends: [Int] = []
    func resend(from minute: Int) { resends.append(minute) }
}
