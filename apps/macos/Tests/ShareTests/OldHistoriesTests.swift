// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraShare

/// The one-time step that puts what 0.23.0 saved into each person's folder (#323, `OldHistories`; it goes with it): the
/// files here are written as that version wrote them. Nothing is lost, doubled or given to another person, wherever a full
/// disk or a crash cuts it short.
@Suite struct OldHistoriesTests {
    static let ana = "11111111-2222-4333-8444-555555555555"
    static let leo = "99999999-2222-4333-8444-555555555555"
    static let site = "https://ana.example.org"
    static let oldSite = "https://leo.example.org/ns"
    static let now = Date(timeIntervalSince1970: 1_800_000_000)
    let clock = FakeClock(now)

    /// A home as 0.23.0 left it.
    struct Home: Sendable {
        let paths: SukraraPaths
        var support: URL { paths.appSupport }
        var kept: URL { paths.kept }

        init() {
            paths = SukraraPaths(
                home: FileManager.default.temporaryDirectory.appending(path: "old-histories-\(UUID().uuidString)"))
        }

        func delete() {
            try? DiskFull.allow(paths.home)
            try? FileManager.default.removeItem(at: paths.home)
        }

        func write(_ value: some Encodable, _ path: String, extra: [String: Any] = [:]) throws {
            let data = try JSONEncoder().encode(value)
            guard var o = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
            o.merge(extra) { $1 }
            try StoreFiles.write(JSONSerialization.data(withJSONObject: o), to: support.appending(path: path))
        }

        func readings(_ list: [Reading], _ path: String) async throws {
            try await ReadingsFileStore(directory: support.appending(path: path), clock: FakeClock(now)).merge(list)
        }

        /// Every file, by its path under the app's folder.
        var files: Set<String> {
            let all =
                FileManager.default.enumerator(atPath: support.path)?.allObjects.compactMap { $0 as? String } ?? []
            return Set(
                all.filter {
                    var dir: ObjCBool = false
                    return FileManager.default.fileExists(
                        atPath: support.appending(path: $0).path, isDirectory: &dir) && !dir.boolValue
                })
        }
    }

    // MARK: what 0.23.0 wrote

    static func reading(_ minutesAgo: Int, _ mgdl: Int) -> Reading {
        Reading(t: now.addingTimeInterval(TimeInterval(-60 * minutesAgo)), mgdl: mgdl)
    }

    static func entry(_ id: String, _ kind: Treatment.Kind, _ amount: Double, _ minutesAgo: Int) -> Treatment {
        let t = Int64(now.timeIntervalSince1970) - Int64(60 * minutesAgo)
        return Treatment(id: id, k: kind, a: amount, t: t, u: t * 1000, o: .mac)
    }

    static func bolus(_ id: String, _ units: Double, _ minutesAgo: Int) -> CareLinkTreatment {
        CareLinkTreatment(
            id: id, t: Int(now.timeIntervalSince1970) - 60 * minutesAgo, kind: .rapid, amount: units)
    }

    static func pump(_ minutesAgo: [Int], units: Double = 0.1) -> PumpUpdate {
        let t = Int64(now.timeIntervalSince1970)
        return PumpUpdate(
            status: PumpStatus(t: t - Int64(60 * (minutesAgo.min() ?? 0))),
            iob: minutesAgo.map { IobPoint(t: t - Int64(60 * $0), units: units) },
            doses: minutesAgo.map { AutoDose(t: t - Int64(60 * $0), units: units, bolus: false) })
    }

    static func info(_ name: String?, _ id: String, _ daysAgo: Int = 20) -> KeptHistory.Info {
        KeptHistory.Info(id: id, name: name, keptAt: Int(now.timeIntervalSince1970) - daysAgo * 86_400)
    }

    static let anaDays = (0..<400).map { reading($0 * 720 + 1, 100 + $0 % 40) }.reversed() as [Reading]
    static let leoDays = (0..<60).map { reading(30 * 1440 + $0 * 5, 180) }.reversed() as [Reading]
    static let anaPump = Array(stride(from: 2, to: 60 * 24 * 20, by: 300))
    static let leoPump = Array(stride(from: 60 * 24 * 31, to: 60 * 24 * 34, by: 300))

    /// Ana read through each of the three sources, Leo before her; each with something of everything.
    static func full(_ home: Home) async throws {
        // LibreLinkUp: Leo had nothing logged, so 0.23.0 kept no log of him
        try await home.readings(anaDays, "librelinkup")
        try await home.readings([reading(5, 111), reading(8, 112)], "librelinkup/graph")
        try home.write(
            LibreLinkUpState(
                patient: ana, name: "Ana", sensor: LluSensor(serial: "A1", start: 1_799_500_000),
                entries: ["a1": entry("a1", .carbs, 30, 50), "a2": entry("a2", .rapid, 4, 300)]),
            "librelinkup/state.json",
            extra: ["people": [["id": ana, "name": "Ana"], ["id": leo, "name": "Leo"]]])
        try Data("half a line".utf8).write(
            to: home.support.appending(path: "librelinkup/readings.csv.corrupt-1790000000"))
        let leoLlu = "libreLinkUp-" + leo.replacing("-", with: "_")
        try await home.readings(leoDays, "kept/\(leoLlu)")
        try await home.readings([reading(30 * 1440 + 900, 181)], "kept/\(leoLlu)/graph")
        try home.write(info("Leo", leoLlu), "kept/\(leoLlu)/kept.json")
        // Nightscout: the other site had no treatments
        try await home.readings(anaDays, "nightscout")
        try home.write(
            NightscoutState(
                site: site, device: "Sukrara-aaaaaa",
                entries: ["n1": entry("n1", .rapid, 2, 40), "n2": entry("n2", .carbs, 12, 45)],
                ledger: .init(pulled: ["n2"], pushed: ["n1": 5])), "nightscout/state.json")
        let leoSite = "nightscout-https___leo_example_org_ns"
        try await home.readings(leoDays, "kept/\(leoSite)")
        try home.write(info("leo.example.org/ns", leoSite), "kept/\(leoSite)/kept.json")
        // CareLink: a care partner who follows both
        try await home.readings(anaDays, "carelink")
        try home.write(
            CareLinkState(
                whose: "eva/ana_g", name: "Ana", sensor: CareLinkSensor(id: "s", end: 1_800_500_000),
                fromPump: ["b1": bolus("b1", 3, 90)], entries: ["c1": entry("c1", .carbs, 20, 95)]),
            "carelink/state.json",
            extra: ["patients": [["username": "ana_g", "name": "Ana"], ["username": "leo_g", "name": "Leo"]]])
        let leoCare = "miniMed-eva_leo_g"
        try await home.readings(leoDays, "kept/\(leoCare)")
        try home.write(info("Leo", leoCare), "kept/\(leoCare)/kept.json")
        try home.write(
            CareLinkState(whose: "eva/leo_g", name: "Leo", fromPump: ["b9": bolus("b9", 1, 31 * 1440)]),
            "kept/\(leoCare)/state.json")
        try home.write(
            OldHistories.KeptPump(info: CareLinkPumpMap.info, rows: pump(leoPump, units: 0.9)),
            "kept/\(leoCare)/pump.json")
        let shared = PumpFileStore(directory: home.support.appending(path: "pump"), clock: FakeClock(now))
        try await shared.attach(CareLinkPumpMap.info)
        try await shared.store(CareLinkPumpMap.info, pump(anaPump))
        try await shared.store(other, pump([1]))
        // Juggluco on the network: one history, of whoever answered
        try await home.readings(anaDays, "juggluco")
        try home.write(TreatmentLog(entries: [entry("j1", .carbs, 15, 60)]), "juggluco/treatments.json")
        try home.write(FillMemory(account: "juggluco"), "juggluco/history.json")
        // a follow left with *Keep it*, continued by Ana's LibreLinkUp
        var followed = info("Ana", "sukrara-abcdef")
        followed.continuedBy = "libreLinkUp-" + ana.replacing("-", with: "_")
        try await home.readings([reading(90 * 1440, 90)], "kept/sukrara-abcdef")
        try home.write(followed, "kept/sukrara-abcdef/kept.json")
    }

    static let other: PumpSourceInfo = {
        var info = CareLinkPumpMap.info
        info.id = "nightscout:1a2b3c4d"
        return info
    }()

    // MARK: what each person has after it

    func rows(_ home: Home, _ key: String) async throws -> PumpUpdate? {
        let folder = KeptHistory.folder(KeptHistory.id(.miniMed, key), in: home.kept).appending(path: "pump")
        return try await PumpFileStore(directory: folder, clock: clock).rows(CareLinkPumpMap.info.id)
    }

    func checkFull(_ home: Home, _ note: Comment? = nil) async throws {
        let kept = home.kept
        func ids(_ kind: SourceKind, _ key: String) async -> [String] {
            let id = KeptHistory.id(kind, key)
            return await KeptHistory.treatments(KeptHistory.Info(id: id, name: nil, keptAt: 0), in: kept).map(\.id)
        }
        let llu = (KeptHistory.id(.libreLinkUp, Self.ana), KeptHistory.id(.libreLinkUp, Self.leo))
        #expect(
            await KeptHistory.readings(llu.0, in: kept)
                == LibreLinkUp.merge(live: Self.anaDays, graph: [Self.reading(8, 112), Self.reading(5, 111)]), note)
        #expect(await ids(.libreLinkUp, Self.ana) == ["a2", "a1"], note)
        #expect(await KeptHistory.readings(llu.1, in: kept).count == Self.leoDays.count + 1, note)
        #expect(await KeptHistory.readings(KeptHistory.id(.nightscout, Self.site), in: kept) == Self.anaDays, note)
        #expect(await ids(.nightscout, Self.site) == ["n2", "n1"], note)
        #expect(await KeptHistory.readings(KeptHistory.id(.nightscout, Self.oldSite), in: kept) == Self.leoDays, note)
        #expect(await KeptHistory.readings(KeptHistory.id(.miniMed, "eva/ana_g"), in: kept) == Self.anaDays, note)
        #expect(await ids(.miniMed, "eva/ana_g") == ["c1", "b1"], note)
        #expect(await KeptHistory.readings(KeptHistory.id(.miniMed, "eva/leo_g"), in: kept) == Self.leoDays, note)
        #expect(await ids(.miniMed, "eva/leo_g") == ["b9"], note)
        let (ana, leo) = try await (rows(home, "eva/ana_g"), rows(home, "eva/leo_g"))
        #expect(ana?.doses.count == Self.anaPump.count && ana?.doses.allSatisfy { $0.units == 0.1 } == true, note)
        #expect(leo?.doses.count == Self.leoPump.count && leo?.doses.allSatisfy { $0.units == 0.9 } == true, note)
        let juggluco = KeptHistory.id(.lanJuggluco, LanPeople.first)
        #expect(await KeptHistory.readings(juggluco, in: kept) == Self.anaDays, note)
        #expect(await ids(.lanJuggluco, LanPeople.first) == ["j1"], note)
        #expect(home.files.contains("kept/\(juggluco)/history.json"), note)
        // the other pump stays where it was
        let shared = PumpFileStore(directory: home.support.appending(path: "pump"), clock: clock)
        #expect(try await shared.rows(CareLinkPumpMap.info.id) == nil, note)
        #expect(try await shared.rows(Self.other.id)?.doses.count == 1, note)
        // who isn't read keeps their name and date
        let list = KeptHistory.list(in: kept)
        for id in [llu.1, KeptHistory.id(.miniMed, "eva/leo_g")] {
            #expect(list.first { $0.id == id }?.name == "Leo", note)
            #expect(list.first { $0.id == id }?.keptAt == Int(Self.now.timeIntervalSince1970) - 20 * 86_400, note)
        }
        #expect(KeptHistory.continuing(llu.0, in: kept).map(\.id) == ["sukrara-abcdef"], note)
        // and no old file is left
        let old = OldHistories(paths: home.paths, clock: clock)
        #expect(!old.isThere, note)
        let left = home.files.filter { !$0.hasPrefix("kept/") && !$0.hasPrefix("pump/") }
        #expect(left == ["librelinkup/reads.json", "carelink/reads.json"], note)
        #expect(
            !home.files.contains {
                $0.contains("pump.new") || $0.hasPrefix("kept/") && $0.hasSuffix("/pump.json") && !$0.contains("/pump/")
            },
            note)
        #expect(list.count == 8, note)
        #expect(home.files.contains { $0.hasPrefix("kept/\(llu.0)/") && $0.hasSuffix("corrupt-1790000000") }, note)
    }

    // MARK: the step

    /// What a source keeps beside its own file while that can't be read is no leftover of 0.23.0 (#426).
    @Test(arguments: ["librelinkup", "carelink", "juggluco"]) func aStandInStaysWithItsFile(_ folder: String)
        async throws
    {
        let home = Home()
        defer { home.delete() }
        let names = ["reads.json", "reads.json.meanwhile-1800000000", "reads.json.corrupt-1800000000"]
        for name in names {
            try StoreFiles.write(Data("{}".utf8), to: home.support.appending(path: folder + "/" + name))
        }
        let old = OldHistories(paths: home.paths, clock: clock)
        #expect(!old.isThere)
        await old.carryOver()
        #expect(home.files == Set(names.map { folder + "/" + $0 }))
    }

    @Test func everythingGoesToItsPerson() async throws {
        let home = Home()
        defer { home.delete() }
        try await Self.full(home)
        let step = OldHistories(paths: home.paths, clock: clock)
        #expect(step.isThere)
        step.carryOverNow()
        try await checkFull(home)
        // and never again
        let files = home.files
        await step.carryOver()
        #expect(home.files == files)
        // the sources open what is theirs, as at the next start with no account to ask
        let secrets = InMemorySecretStore()
        let llu = LibreLinkUpSource(
            http: FakeLibreLinkUpHTTP { _ in nil }, directory: home.support.appending(path: "librelinkup"),
            kept: home.kept, secrets: secrets, clock: clock, sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        for await s in await llu.snapshots() {
            #expect(s.patient == Self.ana && s.name == "Ana" && s.people.map(\.name) == ["Ana", "Leo"])
            #expect(s.treatments.map(\.id) == ["a2", "a1"] && s.sensor?.serial == "A1")
            break
        }
        let care = CareLinkSource(
            http: FakeCareLinkHTTP { _ in nil }, directory: home.support.appending(path: "carelink"), kept: home.kept,
            secrets: secrets, clock: clock, sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        for await s in await care.snapshots() {
            #expect(s.whose == "eva/ana_g" && s.patients.map(\.name) == ["Ana", "Leo"])
            #expect(s.fromPump.map(\.id) == ["b1"] && s.treatments.map(\.id) == ["c1"])
            break
        }
    }

    struct Ended: Error {}

    /// It ends before any one of its changes to the disk (the process is gone: nothing after it happens), and the next
    /// start does the rest.
    @Test func whereverItIsCutShortTheNextStartGoesOn() async throws {
        let steps = Mutex(0)
        do {
            let home = Home()
            defer { home.delete() }
            try await Self.full(home)
            await OldHistories(paths: home.paths, clock: clock) { steps.withLock { $0 += 1 } }.carryOver()
        }
        let all = steps.withLock { $0 }
        #expect(all > 30)
        try await withThrowingTaskGroup(of: Void.self) { group in
            for cut in 0..<all {
                group.addTask {
                    let home = Home()
                    defer { home.delete() }
                    try await Self.full(home)
                    let done = Mutex(0)
                    await OldHistories(paths: home.paths, clock: clock) {
                        if done.withLock({
                            $0 += 1; return $0
                        }) > cut {
                            throw Ended()
                        }
                    }.carryOver()
                    await OldHistories(paths: home.paths, clock: clock).carryOver()
                    try await checkFull(home, "cut before change \(cut)")
                }
                if cut >= 4 { try await group.next() }
            }
            try await group.waitForAll()
        }
    }

    /// A disk with no room: nothing changes, and it is done once there is some.
    @Test func aFullDiskLosesNothing() async throws {
        let home = Home()
        defer { home.delete() }
        try await Self.full(home)
        let files = home.files
        try DiskFull.refuse(home.paths.home)
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        try DiskFull.allow(home.paths.home)
        #expect(home.files == files)
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        try await checkFull(home)
    }

    /// The first start couldn't do it, so Sukrara went on with a new history of the same person: the two become one, with
    /// nothing twice.
    @Test func aHistoryAlreadyStartedIsJoined() async throws {
        let home = Home()
        defer { home.delete() }
        try await Self.full(home)
        let kept = home.kept
        let day = [Self.reading(3, 120), Self.reading(1, 101), Self.reading(0, 122)]
        // LibreLinkUp: a reading both have, a newer version of an entry, one more
        let llu = "kept/" + KeptHistory.id(.libreLinkUp, Self.ana)
        try await home.readings(day, llu)
        var a1 = Self.entry("a1", .carbs, 45, 50)
        a1.u += 1
        try home.write(
            LibreLinkUpState(
                patient: Self.ana, sensor: LluSensor(serial: "A2", start: 1_799_900_000),
                entries: ["a1": a1, "a3": Self.entry("a3", .carbs, 10, 2)]), llu + "/state.json")
        // Nightscout: this Mac under another name took its own dose back from the site
        let ns = "kept/" + KeptHistory.id(.nightscout, Self.site)
        try await home.readings(day, ns)
        let copy = NightscoutTreatments.id("n1", "insulin")
        try home.write(
            NightscoutState(
                site: Self.site, device: "Sukrara-bbbbbb",
                entries: [
                    copy: Self.entry(copy, .rapid, 2, 40), "n2": Self.entry("n2", .carbs, 12, 45),
                    "n3": Self.entry("n3", .rapid, 1, 2),
                ], ledger: .init(pulled: [copy, "n2"], pushed: ["n3": 9])), ns + "/state.json")
        // CareLink: its first answer had the last day again, the bolus placed a minute off
        let care = "kept/" + KeptHistory.id(.miniMed, "eva/ana_g")
        try await home.readings([Self.reading(720, 101), Self.reading(0, 100)], care)
        try home.write(
            CareLinkState(
                whose: "eva/ana_g", fromPump: ["b1x": Self.bolus("b1x", 3, 91), "b2": Self.bolus("b2", 1, 5)]),
            care + "/state.json")
        let newer = PumpFileStore(directory: home.support.appending(path: care + "/pump"), clock: clock)
        try await newer.store(CareLinkPumpMap.info, Self.pump(Array(stride(from: 0, to: 1440, by: 300)), units: 0.2))

        let juggluco = "kept/" + KeptHistory.id(.lanJuggluco, LanPeople.first)
        try await home.readings(day, juggluco)
        try home.write(TreatmentLog(entries: [Self.entry("j2", .carbs, 5, 1)]), juggluco + "/treatments.json")

        await OldHistories(paths: home.paths, clock: clock).carryOver()

        let lan = KeptHistory.id(.lanJuggluco, LanPeople.first)
        #expect(await KeptHistory.treatments(Self.info(nil, lan), in: kept).map(\.id) == ["j1", "j2"])
        #expect(await KeptHistory.readings(lan, in: kept).count == Self.anaDays.count + 2)

        let lluID = KeptHistory.id(.libreLinkUp, Self.ana)
        let readings = await KeptHistory.readings(lluID, in: kept)
        #expect(Set(readings.map(\.t)).count == readings.count)
        #expect(readings.filter { $0.t >= Self.reading(3, 0).t }.map(\.mgdl) == [120, 101, 122])
        #expect(Set(readings.map(\.t)).isSuperset(of: Self.anaDays.map(\.t)))
        let entries = await KeptHistory.treatments(Self.info(nil, lluID), in: kept)
        #expect(entries.map(\.id) == ["a2", "a1", "a3"] && entries[1].a == 45)
        let state = try JSONDecoder().decode(
            LibreLinkUpState.self, from: Data(contentsOf: home.support.appending(path: llu + "/state.json")))
        #expect(state.sensor?.serial == "A2" && state.name == "Ana")

        // its own dose once, still this Mac's; nothing goes up again
        let log = try JSONDecoder().decode(
            NightscoutState.self, from: Data(contentsOf: home.support.appending(path: ns + "/state.json")))
        #expect(Set(log.entries.keys) == ["n1", "n2", "n3"])
        #expect(log.ledger.pulled == ["n2"] && log.ledger.pushed == ["n1": 5, "n3": 9])

        let careID = KeptHistory.id(.miniMed, "eva/ana_g")
        #expect(await KeptHistory.treatments(Self.info(nil, careID), in: kept).map(\.id) == ["c1", "b1x", "b2"])
        #expect(await KeptHistory.readings(careID, in: kept).count == Self.anaDays.count)
        let pump = try #require(try await rows(home, "eva/ana_g"))
        #expect(pump.doses.count == Set(pump.doses.map(\.t)).count)
        // the day both have is the newer one's alone
        let first = Int64(Self.now.timeIntervalSince1970) - 1200 * 60
        #expect(pump.doses.allSatisfy { ($0.t >= first) == ($0.units == 0.2) })
        #expect(pump.doses.count == 5 + Self.anaPump.filter { $0 > 1200 }.count)
        #expect(!OldHistories(paths: home.paths, clock: clock).isThere)
    }

    // MARK: there and back

    /// Some days of one version, in minutes ago. A bolus or meal every 250 minutes, some with the amount of the one before
    /// last, an automatic dose and the active insulin every half hour, a glucose reading every hour.
    struct Days {
        /// It ran from here to there, the first being the older.
        var from: Int
        var to: Int
        /// Its first answer lists a day from before it ran.
        var fresh = true
        /// It placed what it lists from before it ran this many seconds earlier than the version before did.
        var off = 0

        static func at(_ minutesAgo: Int) -> Int { Int(now.timeIntervalSince1970) - 60 * minutesAgo }
        static func every(_ step: Int, _ from: Int, _ to: Int) -> [Int] {
            stride(from: from / step * step, through: to + 1, by: -step).map { $0 }
        }
        private var listed: Int { fresh ? from + 1440 : from }
        private func placed(_ m: Int) -> Int { Self.at(m) - (m > from ? off : 0) }

        var fromPump: [String: CareLinkTreatment] {
            var out: [String: CareLinkTreatment] = [:]
            for m in Self.every(250, listed, to) {
                let t = placed(m), k = m / 250
                out["b\(t)"] = CareLinkTreatment(
                    id: "b\(t)", t: t, kind: k % 4 == 0 ? .carbs : .rapid, amount: [3, 1, 3, 5, 2][k % 5])
            }
            return out
        }
        var pump: PumpUpdate {
            let ran = Self.every(30, from, to), start = Int64(Self.at(from))
            return PumpUpdate(
                status: PumpStatus(t: Int64(Self.at(ran.last ?? to))),
                iob: ran.map { IobPoint(t: Int64(Self.at($0)), units: 1) },
                doses: Self.every(30, listed, to).map { AutoDose(t: Int64(placed($0)), units: 0.1, bolus: false) },
                // the pump is on manual the whole time, and each version saw it begin as it started
                modes: [PumpMode(id: "minimed-manual-\(start)", kind: .manual, start: start, by: .person)],
                parts: [PumpPart(kind: .battery, start: start + 3600, by: .pump)])
        }
        var readings: [Reading] {
            Self.every(60, listed, to).map {
                Reading(t: Date(timeIntervalSince1970: TimeInterval(placed($0))), mgdl: 80 + $0 / 60 % 97)
            }
        }
        /// One more treatment logged here.
        var entry: Treatment { OldHistoriesTests.entry("e\(from)", .carbs, 12, (from + to) / 2) }
        var clocks: CareLinkClocks { CareLinkClocks(anchors: [CareLinkAnchor(offset: from, last: Self.at(to))]) }
    }

    /// Adds `days` to the histories: where 0.23.0 had them (`old`), or in each person's folder.
    func ran(_ days: Days, old: Bool, _ home: Home) async throws {
        func folder(_ name: String, _ kind: SourceKind, _ key: String) -> String {
            old ? name : "kept/" + KeptHistory.id(kind, key)
        }
        func log<Log: Codable>(_ path: String, _ new: Log, _ change: (inout Log) -> Void) throws {
            let data = try? Data(contentsOf: home.support.appending(path: path))
            var log = try data.map { try JSONDecoder().decode(Log.self, from: $0) } ?? new
            change(&log)
            try home.write(log, path)
        }
        let end = Days.at(days.to)
        let care = folder("carelink", .miniMed, "eva/ana_g")
        try await home.readings(days.readings, care)
        try log(care + "/state.json", CareLinkState(whose: "eva/ana_g", name: "Ana")) {
            $0.fromPump.merge(days.fromPump) { $1 }
            $0.entries[days.entry.id] = days.entry
            $0.sensor = CareLinkSensor(id: "s\(days.from)", end: end + 86_400)
            $0.clocks = days.clocks
            $0.pumpMemory = CareLinkPumpMemory(battery: Double(days.from))
        }
        let pump = old ? "pump" : care + "/pump"
        try await PumpFileStore(directory: home.support.appending(path: pump), clock: clock)
            .store(CareLinkPumpMap.info, days.pump)
        let llu = folder("librelinkup", .libreLinkUp, Self.ana)
        try await home.readings(days.readings, llu)
        try log(llu + "/state.json", LibreLinkUpState(patient: Self.ana, name: "Ana")) {
            $0.entries[days.entry.id] = days.entry
            $0.sensor = LluSensor(serial: "S\(days.from)", start: Days.at(days.from))
        }
        let site = folder("nightscout", .nightscout, Self.site)
        try await home.readings(days.readings, site)
        try log(site + "/state.json", NightscoutState(site: Self.site)) { $0.entries[days.entry.id] = days.entry }
        let lan = folder("juggluco", .lanJuggluco, LanPeople.first)
        try await home.readings(days.readings, lan)
        try log(lan + "/treatments.json", TreatmentLog(entries: [])) { $0.merge([days.entry]) }
    }

    /// 0.23.0, the update, back to 0.23.0 for some days (which starts anew in the old places, with the day before again),
    /// and the update once more: everything of all of it is there, once.
    @Test(arguments: [0, 60]) func whoGoesBackForSomeDaysAndUpdatesAgainLosesNothing(_ off: Int) async throws {
        let home = Home()
        defer { home.delete() }
        let day = 1440
        let step = OldHistories(paths: home.paths, clock: clock)
        try await ran(Days(from: 20 * day, to: 10 * day), old: true, home)
        await step.carryOver()
        try await ran(Days(from: 10 * day, to: 6 * day, fresh: false), old: false, home)
        try await ran(Days(from: 6 * day, to: day, off: off), old: true, home)
        // Leo was read for an hour too, and his earlier history is in his folder
        let leo = KeptHistory.id(.libreLinkUp, Self.leo)
        let leoOld = "libreLinkUp-" + Self.leo.replacing("-", with: "_")
        try await home.readings(Self.leoDays, "kept/\(leo)")
        try await home.readings([Self.reading(3000, 170)], "kept/\(leoOld)")
        try home.write(Self.info("Leo", leoOld, 2), "kept/\(leoOld)/kept.json")
        await step.carryOver()
        #expect(!step.isThere)
        try await ran(Days(from: day, to: 0, fresh: false), old: false, home)
        await step.carryOver()

        let kept = home.kept, whole = Days(from: 20 * day, to: 0)
        let logged = [20 * day, 10 * day, 6 * day, day].map { "e\($0)" }
        for (kind, key) in [
            (SourceKind.miniMed, "eva/ana_g"), (.libreLinkUp, Self.ana), (.nightscout, Self.site),
            (.lanJuggluco, LanPeople.first),
        ] {
            let id = KeptHistory.id(kind, key)
            let entries = await KeptHistory.treatments(Self.info(nil, id), in: kept).map(\.id)
            #expect(entries.filter { $0.hasPrefix("e") } == logged, "\(kind)")
            // a minute off, CareLink's are still one reading; the others' readings say their own time
            guard off == 0 || kind == .miniMed else { continue }
            let readings = await KeptHistory.readings(id, in: kept)
            #expect(readings.map(\.mgdl) == whole.readings.map(\.mgdl), "\(kind)")
        }
        #expect(await KeptHistory.readings(leo, in: kept).count == Self.leoDays.count + 1)
        let state = try JSONDecoder().decode(
            CareLinkState.self,
            from: Data(
                contentsOf: KeptHistory.folder(KeptHistory.id(.miniMed, "eva/ana_g"), in: kept)
                    .appending(path: "state.json")))
        #expect(state.pumpEntries.map(\.amount) == whole.fromPump.values.sorted { $0.t < $1.t }.map(\.amount))
        let pump = try #require(try await rows(home, "eva/ana_g"))
        #expect(pump.doses.count == whole.pump.doses.count)
        #expect(pump.iob.count == Days.every(30, 20 * day, 0).count)
        #expect(pump.parts.count == 4 && pump.modes.count == 4)
        // what an earlier version saw running ends where the next one goes on
        #expect(pump.modes[1].end == pump.modes[2].start)
    }

    /// What is read next goes on from the version that ran last.
    @Test func theLaterVersionsSensorAndClockCount() async throws {
        let home = Home()
        defer { home.delete() }
        try await ran(Days(from: 9000, to: 5000), old: false, home)
        try await ran(Days(from: 5000, to: 10), old: true, home)
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        func state<Log: Decodable>(_: Log.Type, _ kind: SourceKind, _ key: String) throws -> Log {
            try JSONDecoder().decode(
                Log.self,
                from: Data(
                    contentsOf: KeptHistory.folder(KeptHistory.id(kind, key), in: home.kept)
                        .appending(path: "state.json")))
        }
        let care = try state(CareLinkState.self, .miniMed, "eva/ana_g")
        #expect(care.sensor?.id == "s5000" && care.pumpMemory?.battery == 5000)
        #expect(care.clocks?.anchors.last?.offset == 5000)
        #expect(try state(LibreLinkUpState.self, .libreLinkUp, Self.ana).sensor?.serial == "S5000")
        #expect(try await rows(home, "eva/ana_g")?.status?.t == Days(from: 5000, to: 10).pump.status?.t)
    }

    // MARK: whose it is

    nonisolated enum Doubt: CaseIterable, Sendable {
        /// Leo was left with no pump rows of his own while these were there: a restart came before Ana was picked.
        case twoPeople
        /// The rows start long before Ana's first reading: whoever they were was deleted.
        case deleted
        /// Nobody is read, and nobody was left who could have them.
        case nobody
    }

    /// Whose the pump's rows are can't be known: nobody gets them, and they are listed with their *Delete*.
    @Test(arguments: Doubt.allCases) func aPumpThatCouldBeAnothersIsNobodys(_ doubt: Doubt) async throws {
        let home = Home()
        defer { home.delete() }
        let shared = PumpFileStore(directory: home.support.appending(path: "pump"), clock: clock)
        try await shared.store(CareLinkPumpMap.info, Self.pump(Self.anaPump))
        if doubt != .nobody {
            try await home.readings(doubt == .deleted ? [Self.reading(1440, 100)] : Self.anaDays, "carelink")
            try home.write(CareLinkState(whose: "eva/ana_g", name: "Ana"), "carelink/state.json")
        }
        if doubt == .twoPeople {
            try await home.readings(Self.leoDays, "kept/miniMed-eva_leo_g")
            try home.write(Self.info("Leo", "miniMed-eva_leo_g", 10), "kept/miniMed-eva_leo_g/kept.json")
            try home.write(CareLinkState(whose: "eva/leo_g", name: "Leo"), "kept/miniMed-eva_leo_g/state.json")
        }
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        #expect(try await rows(home, "eva/ana_g") == nil)
        #expect(try await rows(home, "eva/leo_g") == nil)
        #expect(try await rows(home, OldHistories.unknown)?.doses.count == Self.anaPump.count)
        let listed = KeptHistory.list(in: home.kept).first { $0.id == KeptHistory.id(.miniMed, OldHistories.unknown) }
        #expect(listed != nil && listed?.name == nil && listed?.kind == .miniMed)
        #expect(!OldHistories(paths: home.paths, clock: clock).isThere)
        KeptHistory.delete(KeptHistory.id(.miniMed, OldHistories.unknown), in: home.kept)
        #expect(try await rows(home, OldHistories.unknown) == nil)
    }

    /// The account was signed out while another source was read: 0.23.0 kept the person's history aside and left the pump's
    /// rows where they were. They are theirs.
    @Test func thePumpOfSomeoneSignedOutIsTheirs() async throws {
        let home = Home()
        defer { home.delete() }
        let shared = PumpFileStore(directory: home.support.appending(path: "pump"), clock: clock)
        try await shared.store(CareLinkPumpMap.info, Self.pump(Self.anaPump))
        try home.write(CareLinkState(), "carelink/state.json", extra: ["patients": []])
        try await home.readings(Self.anaDays, "kept/miniMed-ana_g_ana_g")
        try home.write(Self.info(nil, "miniMed-ana_g_ana_g", 0), "kept/miniMed-ana_g_ana_g/kept.json")
        try home.write(
            CareLinkState(whose: "ana_g/ana_g", fromPump: ["b": Self.bolus("b", 1, 30)]),
            "kept/miniMed-ana_g_ana_g/state.json")
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        #expect(try await rows(home, "ana_g/ana_g")?.doses.count == Self.anaPump.count)
        #expect(KeptHistory.list(in: home.kept).count == 1)
    }

    /// Files that say nobody: damaged, or a kept history whose name two people could have. They stay on the Mac, listed.
    @Test func whatNobodyIsNamedForIsListed() async throws {
        let home = Home()
        defer { home.delete() }
        try await home.readings(Self.anaDays, "librelinkup")
        try Data("{".utf8).write(to: home.support.appending(path: "librelinkup/state.json"))
        // ana.b and ana-b had one name between them, and nothing in the folder says which
        try home.write(
            CareLinkState(whose: "eva/ana.b"), "carelink/state.json",
            extra: ["patients": [["username": "ana.b", "name": "Ana"], ["username": "ana-b", "name": "Bea"]]])
        try await home.readings(Self.leoDays, "kept/miniMed-eva_ana_b")
        try home.write(Self.info("Ana", "miniMed-eva_ana_b"), "kept/miniMed-eva_ana_b/kept.json")
        try home.write(
            OldHistories.KeptPump(info: CareLinkPumpMap.info, rows: Self.pump([50_000])),
            "kept/miniMed-eva_ana_b/pump.json")
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        let nobodys = KeptHistory.id(.libreLinkUp, OldHistories.unknown)
        #expect(Set(KeptHistory.list(in: home.kept).map(\.id)) == [nobodys, "miniMed-eva_ana_b"])
        #expect(await KeptHistory.readings(nobodys, in: home.kept) == Self.anaDays)
        #expect(await KeptHistory.readings("miniMed-eva_ana_b", in: home.kept) == Self.leoDays)
        #expect(!home.files.contains("librelinkup/state.json") && !home.files.contains("librelinkup/readings.csv"))
        #expect(!home.files.contains("kept/miniMed-eva_ana_b/pump.json"))
        // a second start changes nothing
        let files = home.files
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        #expect(home.files == files)
    }

    /// The disk refuses some files while two histories are joined: they are set aside, still whole, on whichever side, and
    /// what can be read is joined.
    @Test(arguments: [true, false]) func aFileThatCannotBeReadIsNeverDeleted(_ old: Bool) async throws {
        let home = Home()
        defer { home.delete() }
        try await ran(Days(from: 130 * 1440, to: 6000), old: false, home)
        try await ran(Days(from: 6000, to: 10), old: true, home)
        let folder = "kept/" + KeptHistory.id(.miniMed, "eva/ana_g")
        let (readings, pump) = old ? ("carelink", "pump") : (folder, folder + "/pump")
        // MiniMed's rows are named in both of the shared store's files
        try await PumpFileStore(directory: home.support.appending(path: pump), clock: clock).attach(
            CareLinkPumpMap.info)
        var refused = [readings + "/readings.csv", pump + "/pump.json"]
        if !old { refused.append(try #require(home.files.first { $0.hasPrefix(folder + "/readings-months/") })) }
        let bytes = try refused.map { try Data(contentsOf: home.support.appending(path: $0)) }
        for path in refused {
            try FileManager.default.setAttributes(
                [.posixPermissions: 0], ofItemAtPath: home.support.appending(path: path).path)
        }
        // said in *Recent activity*, never which
        #expect(OldHistories(paths: home.paths, clock: clock).carryOverNow() >= refused.count)
        #expect(!home.files.contains { $0.hasPrefix("carelink/") && $0 != "carelink/reads.json" })
        for (path, was) in zip(refused, bytes) {
            let name = path.split(separator: "/").last.map(String.init) ?? ""
            let aside = home.files.filter { $0.contains("/\(name).corrupt-") || $0.contains("/\(name).meanwhile-") }
                .map { home.support.appending(path: $0) }
            for url in aside {
                try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
            }
            #expect(try aside.contains { try Data(contentsOf: $0) == was }, "\(path)")
        }
        // the other side's are there, and once they can be read those of the refused files too
        let all = Set(await KeptHistory.readings(KeptHistory.id(.miniMed, "eva/ana_g"), in: home.kept).map(\.t))
        for days in [Days(from: 130 * 1440, to: 6000), Days(from: 6000, to: 10)] {
            #expect(all.isSuperset(of: days.readings.map(\.t)))
        }
        #expect(!home.files.contains { $0.contains(".csv.meanwhile-") })
        if !old { #expect((try await rows(home, "eva/ana_g"))?.doses.isEmpty == false) }
    }

    /// The Mac read a second Juggluco person when it went back to 0.23.0, which saved what it read in one place: that is theirs,
    /// never the first person's.
    @Test func whatJugglucoSavedAfterGoingBackIsThePersonReadThen() async throws {
        let home = Home()
        defer { home.delete() }
        var people = LanPeople()
        people.read = "second"
        try home.write(people, "juggluco/reads.json")
        try await home.readings(Self.leoDays, "juggluco")
        try home.write(TreatmentLog(entries: [Self.entry("j1", .rapid, 2, 60)]), "juggluco/treatments.json")
        #expect(OldHistories(paths: home.paths, clock: clock).carryOverNow() == 0)
        let theirs = KeptHistory.id(.lanJuggluco, "second")
        #expect(await KeptHistory.readings(theirs, in: home.kept) == Self.leoDays)
        #expect(await KeptHistory.treatments(Self.info(nil, theirs), in: home.kept).map(\.id) == ["j1"])
        #expect(await KeptHistory.readings(KeptHistory.id(.lanJuggluco, LanPeople.first), in: home.kept).isEmpty)
    }

    /// The lines of a sealed month that can't be made out go along too.
    @Test func theCopyOfADamagedMonthIsKept() async throws {
        let home = Home()
        defer { home.delete() }
        try await ran(Days(from: 200 * 1440, to: 6000), old: true, home)
        try await ran(Days(from: 6000, to: 10), old: false, home)
        let month = try #require(home.files.first { $0.hasPrefix("carelink/readings-months/") })
        let url = home.support.appending(path: month)
        let damaged = try Data("t_ms,mgdl,rate\nhalf a line\n".utf8) + Data(contentsOf: url)
        try damaged.write(to: url)
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        let copies = home.files.filter { $0.hasPrefix("kept/") && $0.contains(".csv.corrupt-") }
        #expect(try copies.contains { try Data(contentsOf: home.support.appending(path: $0)) == damaged })
    }

    /// A care partner entered a treatment before picking anyone, and signed out from the others: the log that names nobody
    /// is kept for its treatments, an empty one goes.
    @Test func aLogThatNamesNobodyKeepsItsTreatments() async throws {
        let home = Home()
        defer { home.delete() }
        try home.write(
            CareLinkState(entries: ["c1": Self.entry("c1", .rapid, 3, 60)]), "carelink/state.json",
            extra: ["patients": [["username": "ana_g", "name": "Ana"]]])
        try home.write(
            LibreLinkUpState(patient: "", entries: ["a1": Self.entry("a1", .carbs, 30, 50)]), "librelinkup/state.json",
            extra: ["people": []])
        try home.write(NightscoutState(site: ""), "nightscout/state.json")
        await OldHistories(paths: home.paths, clock: clock).carryOver()
        let (care, llu) = (
            KeptHistory.id(.miniMed, OldHistories.unknown), KeptHistory.id(.libreLinkUp, OldHistories.unknown)
        )
        let list = KeptHistory.list(in: home.kept)
        #expect(Set(list.map(\.id)) == [care, llu])
        #expect(await KeptHistory.treatments(Self.info(nil, care), in: home.kept).map(\.id) == ["c1"])
        #expect(await KeptHistory.treatments(Self.info(nil, llu), in: home.kept).map(\.id) == ["a1"])
        #expect(!OldHistories(paths: home.paths, clock: clock).isThere)
    }

    /// A Mac with nothing of before, or that never read these sources: no folder is made.
    @Test func aNewMacGetsNothing() async {
        let home = Home()
        defer { home.delete() }
        let step = OldHistories(paths: home.paths, clock: clock)
        #expect(!step.isThere)
        await step.carryOver()
        #expect(!FileManager.default.fileExists(atPath: home.paths.home.path))
    }
}
