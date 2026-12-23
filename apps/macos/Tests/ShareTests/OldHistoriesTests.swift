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
