// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraKotlin
import SukraraTesting
import Synchronization
import Testing

@testable import PhoneModel

/// A Dexcom G7 beside the Dexcom app, all the way: packets laid out like the recorded ones (contracts/sensor/traces/g7-session.txt)
/// → Android's driver → this iPhone's hub, its files and its alert rules. The radio is made up: **no real sensor ever sent any of
/// this to an iPhone with Sukrara.**
@Suite(.timeLimit(.minutes(15))) struct OtherSensorSourceTests {
    private static let mine = "11111111-2222-3333-4444-555555555555"
    private static let theirs = "99999999-2222-3333-4444-555555555555"

    /// As every other test says it: a value that counts rings.
    @Test func aLowOfItRings() async {
        let world = await World(chosen: .dexcomG7)
        #expect(world.hub.seen.why.state == world.state(.searching) && world.hub.seen.why.isFirst)
        await world.link(Self.mine)
        await world.says(97)
        #expect(world.hub.seen.values == [97] && world.hub.seen.why == WhyFacts())
        #expect(world.hub.seen.glucose.history == "sensor-dexcom-g7" && world.rang.isEmpty)
        await world.next(minutes: 5)
        await world.says(65)
        #expect(world.hub.seen.values == [97, 65] && world.rang == ["low"])
        #expect(world.radio.did.allSatisfy { !$0.hasPrefix("WRITE") })
    }

    /// Nobody else's: neither a G7 that only calls nearby nor another device that some app holds. Not even a connection to it.
    @Test func onlyAnotherAppsG7IsTaken() async {
        let world = await World(chosen: .dexcomG7)
        #expect(world.radio.did == ["search held"])
        await world.sees(Self.theirs, isHeld: false)
        await world.sees("00000000-2222-3333-4444-555555555555", name: "ABBOTT3MH", isHeld: true)
        #expect(world.radio.did == ["search held"] && world.hub.seen.why.state == world.state(.searching))
        await world.sees(Self.mine, isHeld: true)
        #expect(world.radio.did == ["search held", "connect 1111"])
        #expect(world.hub.seen.why.state == world.state(.found))
    }

    /// A second G7 that an app of this iPhone is connected to (an old one, or somebody's who used it): asked about, and until the
    /// person says so nothing of it is shown and nothing rings. *No* holds.
    @Test func aSecondG7IsTakenOnlyWithThePersonsWord() async {
        let world = await World(chosen: .dexcomG7)
        let start = world.hub.clock.now.addingTimeInterval(-9 * 86_400)
        world.start = start
        await world.link(Self.theirs)
        await world.says(45)
        #expect(world.hub.seen.why.state == world.state(.isItYours(start)))
        #expect(world.hub.seen.values.isEmpty && world.rang.isEmpty)
        world.radio.did = []
        await world.isYours(false)
        await world.sees(Self.theirs, isHeld: true)
        #expect(world.radio.did == ["drop", "search held"])
        world.start = world.hub.clock.now.addingTimeInterval(-2000)
        await world.link(Self.mine)
        await world.says(97)
        #expect(world.hub.seen.values == [97])
        // while hers is read another one is nothing
        world.radio.did = []
        await world.sees(Self.theirs, isHeld: true)
        #expect(world.radio.did.isEmpty)

        let hers = await World(chosen: .dexcomG7)
        hers.start = start
        await hers.link(Self.mine)
        await hers.says(120)
        await hers.isYours(true)
        await hers.link(nil)
        await hers.says(121)
        #expect(hers.hub.seen.values == [121])
    }

    /// The G7 sends no check sum with its glucose (Bluetooth has its own): what is damaged is told by its shape and its range.
    @Test func whatIsDamagedOrHasNoNumberIsNoValue() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        await world.next(minutes: 5)
        let low = world.packet(45)
        for bad in [
            low.prefix(18), low.prefix(14), Data([0x4F]) + low.dropFirst(), Data([0x4E, 1]) + low.dropFirst(2), Data(),
            // no number, one of a code's, and a number with a state that has none: calibration, an error, a pause
            world.packet(0xFFFF), world.packet(0), world.packet(45, state: 0x0E), world.packet(45, state: 0x0D),
            world.packet(45, state: 0x12), world.packet(45, state: 0x7F),
        ] { await world.sends(bad) }
        #expect(world.hub.seen.values == [120] && world.rang.isEmpty)
        await world.says(97)
        #expect(world.hub.seen.values == [120, 97] && world.rang.isEmpty)
    }

    @Test func aWarmUpHasNoValue() async {
        let world = await World(chosen: .dexcomG7)
        world.start = world.hub.clock.now.addingTimeInterval(-249)
        await world.link(Self.mine)
        await world.says(45, state: 0x02)
        #expect(world.hub.seen.values.isEmpty && world.rang.isEmpty)
        #expect(world.hub.seen.why.state == .warmUp)
        // about half an hour from its start, as its maker says
        #expect(world.hub.seen.why.until == world.start.addingTimeInterval(30 * 60))
        await world.next(minutes: 30)
        await world.says(104)
        #expect(world.hub.seen.values == [104] && world.hub.seen.why == WhyFacts())
    }

    /// A low of twenty minutes ago is on the graph, and is no low of now. One and the same packet is one value, whenever it comes.
    @Test func anOldOrRepeatedPacketIsNotNow() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        await world.next(minutes: 5)
        await world.says(45, age: 1200)
        #expect(world.hub.seen.values == [45, 120] && world.rang.isEmpty)
        let last = world.packet(110)
        await world.sends(last)
        #expect(world.hub.seen.values == [45, 120, 110])
        let newest = world.hub.clock.now
        for _ in 1...3 {
            await world.next(minutes: 5)
            await world.sends(last)
        }
        #expect(world.hub.seen.values == [45, 120, 110])
        // and it doesn't keep *No Readings* away
        let due = AlertSettings()[.noData].threshold - world.hub.clock.now.timeIntervalSince(newest) / 60
        await world.hub.pass(minutes: due + 1)
        #expect(world.rang == ["no_data"])
    }

    /// The hours it was out of reach come with the Dexcom app's own question: they fill the graph and ring nothing.
    @Test func whatItKeptMeanwhileIsHistory() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        await world.next(minutes: 15)
        await world.says(118)
        var stored = Data()
        for minutes in [12, 8, 4] {
            let at = world.hub.clock.now.addingTimeInterval(-Double(minutes) * 60).timeIntervalSince(world.start)
            stored.append(contentsOf: [UInt8(Int(at) & 0xFF), UInt8(Int(at) >> 8 & 0xFF), UInt8(Int(at) >> 16), 0])
            stored.append(contentsOf: [50, 0, 0x06, 0x0F, 0xFC])
        }
        await world.sends(stored, on: World.backfill)
        #expect(world.hub.seen.values == [120, 118])
        await world.sends(Data([0x59, 0, 0]))
        #expect(world.hub.seen.values == [120, 50, 50, 50, 118] && world.rang.isEmpty)
    }

    /// Its last day reads as every other; its end is told once, holds over a restart, and nothing is connected to any more.
    @Test func itsLastDayAndItsEnd() async throws {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        #expect(world.hub.seen.sensorEnd == world.start.addingTimeInterval(10 * 86_400).timeIntervalSince1970)
        await world.hangsUp()
        world.hub.clock.advance(by: 9.9 * 86_400)
        await world.link(nil)
        await world.says(111)
        #expect(world.hub.seen.values.last == 111 && world.hub.seen.why == WhyFacts())
        await world.next(minutes: 5)
        let end = world.hub.clock.now
        await world.says(45, state: 0x18)
        #expect(world.hub.seen.values.last == 111 && !world.rang.contains("low"))
        #expect(world.hub.seen.why.state == .sensorEnded && world.hub.seen.why.since == end)
        world.radio.did = []
        world.source.heard.lost(why: "ended")
        world.source.look()
        await world.settle()
        #expect(world.radio.did.allSatisfy { $0 == "drop" })
        await world.restart()
        #expect(world.hub.seen.why.state == .sensorEnded && world.radio.did.allSatisfy { $0 == "drop" })
        // it ended hours before its time: after a restart no later than now
        #expect(try #require(world.hub.seen.why.since) <= world.hub.clock.now)
        #expect(try #require(world.sensor?.endedAt) <= world.hub.clock.now.timeIntervalSince1970)
    }

    /// The sensor calls and nobody opens it: said once readings are missing, and *No Readings* rings as with every source.
    @Test func withoutTheDexcomAppItSaysSoAndNoReadingsRings() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        for call in 1...3 {
            await world.next(minutes: 5, opens: false)
            await world.hangsUp()
            // one missed call is nothing yet
            #expect(world.hub.seen.why.state == (call < 3 ? .live : world.state(.waitsForApp)))
        }
        #expect(world.rang.isEmpty)
        await world.hub.pass(minutes: AlertSettings()[.noData].threshold - 14)
        #expect(world.rang == ["no_data"])
        await world.link(nil)
        await world.says(118)
        #expect(world.hub.seen.values == [120, 118] && world.hub.seen.why == WhyFacts())
    }

    @Test func bluetoothOffAndBack() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        world.source.heard.radio(state: .off)
        await world.settle()
        #expect(world.hub.seen.why.state == .bluetoothOff)
        world.radio.did = []
        world.hub.clock.advance(by: 300)
        world.source.heard.radio(state: .on)
        await world.settle()
        #expect(world.radio.did.last == "connect 1111" && !world.radio.did.contains("search held"))
        await world.link(nil)
        await world.says(118)
        #expect(world.hub.seen.values == [120, 118] && world.hub.seen.why == WhyFacts())
        world.source.heard.radio(state: .refused)
        await world.settle()
        #expect(world.hub.seen.why.state == .bluetoothRefused)
    }

    /// iOS ended the app and starts it again for the sensor's next call: the same one at once, without a search or a question.
    @Test func iosEndsAndRestoresTheApp() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        await world.restart()
        #expect(world.radio.did == ["connect 1111"])
        await world.next(minutes: 5)
        await world.says(65)
        #expect(world.hub.seen.values == [120, 65] && world.rang == ["low"])
        #expect(world.hub.seen.glucose.history == "sensor-dexcom-g7")
    }

    /// Started again far from the sensor: that nothing comes is told once it is overdue, though nobody says a word any more.
    @Test func startedAgainAndNothingComes() async throws {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        world.hub.clock.advance(by: 11 * 60 - 7)
        await world.restart()
        #expect(world.hub.seen.why == WhyFacts())
        world.hub.clock.advance(by: 10)
        try await until("the quiet sensor") { world.hub.seen.why.state == .sensorQuiet }
        #expect(!world.hub.seen.why.isFirst)
    }

    /// The person, or a flight, sets the clock back: the readings of before aren't of a time to come, so missing ones are told in time.
    @Test(arguments: [false, true]) func setBackTheClockHidesNoMissingReadings(isRestarted: Bool) async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        await world.hangsUp()
        world.hub.clock.set(forward: -1200)
        world.start -= 1200
        if isRestarted { await world.restart() }
        for _ in 1...3 { await world.next(minutes: 5, opens: false) }
        await world.hangsUp()
        #expect(world.hub.seen.why.state == world.state(.waitsForApp))
        await world.link(nil)
        await world.says(118)
        #expect(world.hub.seen.why == WhyFacts())
    }

    @Test func forgottenItIsNobodysAndStaysAway() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        await world.own.forget()
        #expect(world.radio.did.last == "drop" && !world.own.isPaired)
        #expect(!world.secrets.accounts.isEmpty)
        #expect(world.secrets.accounts.allSatisfy { (try? world.secrets.read(account: $0)) == nil })
        await world.sends(world.packet(45))
        await world.sees(Self.mine, isHeld: true)
        #expect(world.hub.seen.values == [120] && world.rang.isEmpty && world.sensor == nil)
        await world.restart()
        #expect(world.radio.did.isEmpty && !world.own.isPaired)
    }

    /// iOS gives a woken app a few seconds: they aren't given back before the value is on the disk and judged.
    @Test func theWakeLastsUntilItIsStored() async throws {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        var stored: [() -> Void] = []
        world.source.start(since: nil) { if case .stored(let done) = $0 { stored.append(done) } }
        await world.settle()
        await world.link(nil)
        await world.says(97)
        #expect(stored.count == 1 && world.hub.held.open(for: "reading") == 1)
        let isStored = try #require(stored.first)
        isStored()
        #expect(world.hub.held.open(for: "reading") == 0)
    }

    /// The keychain didn't answer as the app started: no reason to look for another sensor or to have it set up again.
    @Test func whatIsLockedIsReadAtTheNextLook() async {
        let world = await World(chosen: .dexcomG7)
        await world.link(Self.mine)
        await world.says(120)
        world.secrets.isLocked = true
        await world.restart()
        #expect(world.hub.seen.why.state == .sensorQuiet && world.radio.did.isEmpty)
        #expect(await !world.own.pair(.dexcomG7Long).isDone)
        #expect(world.own.family == .dexcomG7)
        world.secrets.isLocked = false
        world.own.look()
        await world.settle()
        #expect(world.radio.did == ["connect 1111"])
    }

    // MARK: the world

    /// This iPhone with *Dexcom G7* chosen, and the sensor in the test's hand.
    private final class World {
        static let control = "F8083534-849E-531C-C594-30F1F86A4EA5"
        static let authentication = "F8083535-849E-531C-C594-30F1F86A4EA5"
        static let backfill = "F8083536-849E-531C-C594-30F1F86A4EA5"

        let hub = LiveWorld()
        let secrets = LockableStore()
        let radio = MadeUpRadio()
        /// When the sensor was started: half an hour ago, so its warm-up is over.
        var start: Date
        private(set) var source: OtherSensorSource!
        private(set) var own: OwnSensor!
        private(set) var sensor: SensorInfo?
        private let family: OtherSensorFamily
        private var sequence: UInt16 = 9
        private var newest: Date?

        var rang: [String] { hub.notifier.rang }
        func state(_ state: OtherSensor.State) -> WhyFacts.State {
            .otherSensor(OtherSensor(state: state, family: family))
        }

        init(chosen family: OtherSensorFamily) async {
            self.family = family
            start = hub.clock.now.addingTimeInterval(-2000)
            open()
            await begin()
            source.heard.radio(state: .on)
            #expect(await own.pair(family).isDone)
            await settle()
            // a minute later: what it sends from here on was measured after it was chosen
            hub.clock.advance(by: 60)
        }

        private func open() {
            let held = hub.held
            source = OtherSensorSource(
                secrets: secrets, isThere: false, radio: radio, clock: hub.clock, log: { _ in },
                hold: { held.take(for: $0) })
            own = OwnSensor(libre: NoLibre(), other: source, folder: hub.home)
        }

        private func begin() async {
            await hub.start(
                SourceFacts(
                    person: .yours, kind: .sensor, pairing: own.isPaired ? .paired : .none, otherSensor: own.family),
                own.family.map(OwnSensors.history))
            own.start(since: newest) { [weak self] in self?.hear($0) }
        }

        private func hear(_ news: SourceNews) {
            switch news {
            case .sensor(let it): sensor = it
            case .readings(let new): newest = max(newest ?? .distantPast, new.map(\.t).max() ?? .distantPast)
            default: break
            }
            hub.desk.tell(news)
        }

        /// iOS ended the app and starts it again.
        func restart() async {
            await own.stop()
            await settle()
            radio.did = []
            sensor = nil
            hub.endAndMakeAgain()
            open()
            await begin()
            source.heard.radio(state: .on)
            await settle()
        }

        /// All that was said to the engine has been heard, told and judged.
        func settle() async {
            for _ in 1...3 {
                // no family of its: it answers and does nothing
                await withCheckedContinuation { done in
                    source.heard.pair(profile: "?", id: "") { @Sendable _ in done.resume() }
                }
            }
            await hub.logic.settled()
        }

        func sees(_ id: String, name: String = "DXCM3K", isHeld: Bool) async {
            source.heard.seen(id: id, name: name, services: ["FEBC"], held: isHeld)
            await settle()
        }

        func isYours(_ yes: Bool) async {
            own.isYours(yes)
            await settle()
        }

        /// It calls and the Dexcom app opens it; `id`: it is found first.
        func link(_ id: String?, opens: Bool = true) async {
            if let id { source.heard.seen(id: id, name: "DXCM3K", services: ["FEBC"], held: true) }
            source.heard.connected(characteristics: [Self.control, Self.authentication, Self.backfill])
            if opens { await sends(Data([0x05, 1, 1]), on: Self.authentication) } else { await settle() }
        }

        func hangsUp() async {
            source.heard.lost(why: "CBErrorDomain 7")
            await settle()
        }

        /// It hung up, and calls again so many minutes later.
        func next(minutes: Double, opens: Bool = true) async {
            await hangsUp()
            await hub.pass(minutes: minutes)
            await link(nil, opens: opens)
        }

        func sends(_ data: Data, on characteristic: String = World.control) async {
            source.heard.received(characteristic: characteristic, value: data.kotlin, wasRead: false)
            await settle()
        }

        func says(_ mgdl: UInt16, state: UInt8 = 0x06, age: UInt16 = 5) async {
            await sends(packet(mgdl, state: state, age: age))
        }

        /// `egv-97` of the recorded ones with other numbers in it.
        func packet(_ mgdl: UInt16, state: UInt8 = 0x06, age: UInt16 = 5) -> Data {
            sequence += 1
            func bytes(_ n: some FixedWidthInteger) -> [UInt8] { withUnsafeBytes(of: n.littleEndian) { Array($0) } }
            let runs = UInt32(hub.clock.now.timeIntervalSince(start))
            return Data(
                [0x4E, 0] + bytes(runs) + bytes(sequence) + [0, 1] + bytes(age) + bytes(mgdl)
                    + [state, 0x01, 0xFF, 0xFF, 0x0E])
        }
    }
}

/// Core Bluetooth as the engine sees it. What was asked of it, in order.
nonisolated private final class MadeUpRadio: NSObject, CoreBrandRadio, @unchecked Sendable {
    private let asked = Mutex<[String]>([])
    var did: [String] {
        get { asked.withLock { $0 } }
        set { asked.withLock { $0 = newValue } }
    }
    private func add(_ what: String) { asked.withLock { $0.append(what) } }

    func search(services: [String], held: Bool) { add(held ? "search held" : "search") }
    func stopSearch() {}
    func connect(id: String, services: [String], after: Int32) -> Bool {
        add("connect \(id.prefix(4))")
        return true
    }
    func drop() { add("drop") }
    func listen(characteristic: String) {}
    func write(characteristic: String, value: KotlinByteArray, answered: Bool) { add("WRITE") }
    func read(characteristic: String) { add("read") }
}

/// No Libre 3 was ever scanned here.
private final class NoLibre: SensorSource {
    let kind = PhoneModel.SourceKind.sensor
    let isPaired = false
    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {}
    func stop() async {}
    func look() {}
    func scan() async -> Result<ScanOutcome, Refusal> { .failure(.cancelled) }
    func signInToLibreView(email: String, password: String) async -> Answer { .success(()) }
    func forget() async {}
    func resend(from minute: Int) {}
}
