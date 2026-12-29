// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraShare

/// Another Juggluco on the network (#323, the owner 2026-12-23): one with none of the sensors this Mac has read is asked
/// about, once, and nothing of it is read meanwhile. The same phone, with a new sensor or a new address, never is.
@Suite struct JugglucoPeopleTests {
    static let mac = [LanInterface(address: LanAddress("192.168.1.10")!, netmask: LanAddress("255.255.255.0")!)]
    static let ana = "192.168.1.50"
    static let leo = "192.168.1.20"
    static let day = 86_400
    let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_030))
    let phones: JugglucoPhones
    let dir = FileManager.default.temporaryDirectory.appending(path: "juggluco-\(UUID().uuidString)")
    var kept: URL { dir.appending(path: "kept") }
    var first: String { KeptHistory.id(.lanJuggluco, LanPeople.first) }

    init() {
        phones = JugglucoPhones(clock)
        phones[Self.ana] = .init(sensors: [("ANA1", 1_800_000_000 - 9 * Self.day)], mgdl: 110)
    }

    static var leosPhone: JugglucoPhones.Phone {
        .init(sensors: [("LEO0", 1_800_000_000 - 20 * day), ("LEO1", 1_800_000_000 - 6 * day)], mgdl: 200, second: 20)
    }

    func open(_ http: (any LanHTTP)? = nil) -> JugglucoLanSource {
        let (kept, clock) = (kept, clock)
        return JugglucoLanSource(
            http: http ?? phones.http, open: { .files($0, in: kept, clock: clock) }, kept: kept,
            people: JSONFileStore(url: dir.appending(path: "reads.json"), clock: clock), clock: clock,
            interfaces: { Self.mac },
            // the first tries again come at once, so a phone that left is looked for anew
            sleep: { if $0 >= 30 { try await Task.sleep(for: .seconds(3600)) } }, pause: { _ in })
    }

    func wait(_ source: JugglucoLanSource, _ ok: @escaping @Sendable (LanSnapshot) -> Bool) async -> LanSnapshot? {
        await JugglucoLanSourceTests().wait(source, ok)
    }

    func reads(_ source: JugglucoLanSource, at host: String) async -> LanSnapshot? {
        let now = clock.now
        return await wait(source) {
            $0.state == .connected(host) && $0.readings.last.map { now.timeIntervalSince($0.t) < 120 } == true
        }
    }

    /// Everything on the disk is one person's: Ana's values are 110 to 116, Leo's 200 to 206.
    func only(_ values: ClosedRange<Int>, _ id: String) async -> Bool {
        let all = await KeptHistory.readings(id, in: kept)
        return !all.isEmpty && all.allSatisfy { values.contains($0.mgdl) }
    }

    @Test func theSamePhoneIsNeverAskedAbout() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        var source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        // another address
        let phone = phones[Self.ana]
        phones[Self.ana] = nil
        phones["192.168.1.77"] = phone
        await source.set(nil)
        source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: "192.168.1.77") != nil)
        await source.set(nil)
        // a new sensor put on while the Mac was away: the phone's newest readings are all from that one
        clock.advance(by: TimeInterval(12 * Self.day))
        phones["192.168.1.77"]?.sensors.append(("ANA2", 1_800_000_000 + 3 * Self.day))
        source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: "192.168.1.77") != nil)
        await source.set(nil)
        // and the next one, after a month away with several in between
        clock.advance(by: TimeInterval(40 * Self.day))
        for (i, name) in ["ANA3", "ANA4", "ANA5"].enumerated() {
            phones["192.168.1.77"]?.sensors.append((name, 1_800_000_000 + (18 + 14 * i) * Self.day))
        }
        source = open()
        await source.set(LanConfig())
        let s = await reads(source, at: "192.168.1.77")
        #expect(s?.person == LanPeople.first && s?.asks == false)
        await source.set(nil)
        #expect(await only(110...116, first))
    }

    /// Two on one network, and the other one answers first: Ana's is looked for before anyone is asked.
    @Test func theOtherPhoneIsPassedOverWhileTheirsIsThere() async {
        defer { try? FileManager.default.removeItem(at: dir) }
        var source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        await source.set(nil)
        phones[Self.leo] = Self.leosPhone
        for _ in 0..<5 {
            clock.advance(by: 300)
            source = open()
            await source.set(LanConfig())
            #expect(await reads(source, at: Self.ana) != nil)
            await source.set(nil)
        }
        #expect(await only(110...116, first))
    }

    /// Ana has a new phone, and the old one is still on the network with nothing new: the new one is read, or asked about
    /// when it has another sensor, whichever answers first.
    @Test(arguments: [true, false]) func aNewPhoneIsFoundWithTheOldOneStillOn(_ sameSensor: Bool) async {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        phones[Self.ana]?.until = Int(clock.now.timeIntervalSince1970)
        phones[Self.leo] = sameSensor ? phones[Self.ana] : Self.leosPhone
        phones[Self.leo]?.until = nil
        for _ in 0..<4 {
            clock.advance(by: 3600)
            await source.retry()
            if sameSensor {
                #expect(await reads(source, at: Self.leo) != nil)
            } else {
                #expect(await wait(source) { $0.state == .another(Self.leo) && $0.asks } != nil)
            }
        }
        guard !sameSensor else { return await source.set(nil) }
        // the old one answered while the question waits: its word on its sensor's end stands
        let now = clock.now
        #expect(await wait(source) { $0.state == .another(Self.leo) && $0.theirsAnswered == now } != nil)
        #expect(await only(110...116, first))
        // it is somebody else's: the old one stays the source, and nobody is asked again
        await source.answer(.cancel, host: Self.leo)
        await source.retry()
        #expect(await wait(source) { $0.state == .connected(Self.ana) && !$0.asks } != nil)
        #expect(await only(110...116, first))
        await source.set(nil)
    }

    /// The same while the old one is being read: its silence is noticed, and the network looked at again.
    @Test func aPhoneThatGoesQuietIsLookedPast() async {
        defer { try? FileManager.default.removeItem(at: dir) }
        let http = phones.http
        let source = open(http)
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        // alone on the network it stays the source, quiet or not
        phones[Self.ana]?.until = Int(clock.now.timeIntervalSince1970)
        clock.advance(by: 1200)
        func beats(_ ok: @escaping @Sendable (LanSnapshot) -> Bool) async -> Bool {
            for _ in 0..<20 {
                http.heartbeat()
                for await s in await source.snapshots() {
                    if ok(s) { return true }
                    break
                }
                try? await Task.sleep(for: .milliseconds(50))
            }
            return false
        }
        #expect(await !beats { $0.state != .connected(Self.ana) })
        phones[Self.leo] = phones[Self.ana]
        phones[Self.leo]?.until = nil
        clock.advance(by: 301)
        #expect(await beats { $0.state == .connected(Self.leo) })
        #expect(await reads(source, at: Self.leo) != nil)
        await source.set(nil)
    }

    /// Ana's phone has gone and Leo's answers.
    func leoAnswers(typed: Bool = false) async -> (JugglucoLanSource, LanSnapshot?) {
        let source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        phones[Self.leo] = Self.leosPhone
        phones[Self.ana] = nil
        clock.advance(by: 600)
        if typed { await source.set(LanConfig(address: Self.leo)) } else { await source.retry() }
        return (source, await wait(source) { $0.state == .another(Self.leo) })
    }

    @Test(arguments: [false, true]) func anotherPhoneIsAskedAboutAndNothingOfItIsRead(_ typed: Bool) async {
        defer { try? FileManager.default.removeItem(at: dir) }
        let (source, s) = await leoAnswers(typed: typed)
        #expect(s?.theirsAnswered == nil, "Ana's phone isn't there")
        #expect(s?.asks == true && s?.monitoring == true && s?.person == LanPeople.first)
        #expect(s?.readings.allSatisfy { $0.mgdl < 120 } == true)
        // Cancel: it stays so, and isn't asked by itself again, after a restart either
        await source.answer(.cancel, host: Self.leo)
        #expect(await wait(source) { $0.state == .another(Self.leo) && !$0.asks } != nil)
        await source.set(nil)
        let next = open()
        await next.set(LanConfig(address: typed ? Self.leo : ""))
        #expect(await wait(next) { $0.state == .another(Self.leo) && !$0.asks } != nil)
        #expect(await only(110...116, first))
        // Ana's phone is back: it is read on, with nobody asked
        phones[Self.ana] = .init(sensors: [("ANA1", 1_800_000_000 - 9 * Self.day)], mgdl: 110)
        await next.set(LanConfig())
        await next.retry()
        #expect(await reads(next, at: Self.ana) != nil)
        await next.set(nil)
        #expect(await only(110...116, first))
    }

    @Test func theSamePersonWithANewPhoneGoesOn() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let (source, _) = await leoAnswers()
        // an answer about another address than the one on screen changes nothing
        await source.answer(.samePerson, host: "192.168.1.99")
        #expect(await source.readings(since: .distantPast).allSatisfy { $0.mgdl < 120 })
        await source.answer(.samePerson, host: Self.leo)
        let s = await reads(source, at: Self.leo)
        #expect(s?.person == LanPeople.first && s?.asks == false)
        await source.set(nil)
        let all = await KeptHistory.readings(first, in: kept)
        #expect(all.contains { $0.mgdl < 120 } && all.contains { $0.mgdl >= 200 })
        // never again
        let next = open()
        await next.set(LanConfig())
        #expect(await reads(next, at: Self.leo) != nil)
        await next.set(nil)
    }

    // MARK: whom it reads can't be read for a while (#426)

    private var readsFile: URL { dir.appending(path: "reads.json") }

    private func lock(_ url: URL, _ on: Bool = true) throws {
        try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: url.path)
    }

    /// Carbs (`a` = the log's own order) logged on this Mac now.
    private func log(_ id: String, in source: JugglucoLanSource) async -> Bool {
        let t = Int64(clock.now.timeIntervalSince1970)
        return await source.write(Treatment(id: id, k: .carbs, a: 20, t: t, u: t * 1000, o: .mac))
    }

    /// Leo is read, the second person after Ana, with one entry of his own; then Sukrara ends. His key and his history's id.
    private func leoIsRead() async throws -> (person: String, id: String) {
        let before = open()
        await before.set(LanConfig())
        #expect(await reads(before, at: Self.ana) != nil)
        phones[Self.leo] = Self.leosPhone
        phones[Self.ana] = nil
        clock.advance(by: 600)
        await before.retry()
        #expect(await wait(before) { $0.asks } != nil)
        await before.answer(.someoneElse, host: Self.leo)
        let leo = try #require(await reads(before, at: Self.leo)).person
        #expect(await log("l", in: before))
        await before.set(nil)
        clock.advance(by: 600)
        return (leo, KeptHistory.id(.lanJuggluco, leo))
    }

    /// The folders say whom it read: he is read on at once, never into the first one's history nor asked about, what is logged is his,
    /// and the file's word is taken as soon as it can be read, in the same run (no more than a heartbeat of the stream that stays
    /// open for hours) or at the next start.
    @Test(arguments: [false, true]) func whomItReadsCantBeReadForAWhile(_ endsMeanwhile: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let (leo, leoID) = try await leoIsRead()
        let was = try Data(contentsOf: readsFile)
        try lock(readsFile)
        let http = phones.http
        var source = open(http)
        await source.set(LanConfig())
        let meanwhile = try #require(await reads(source, at: Self.leo))
        #expect(meanwhile.person == leo && !meanwhile.asks)
        #expect(await log("m", in: source))
        try lock(readsFile, false)
        #expect(try Data(contentsOf: readsFile) == was, "written over")
        if endsMeanwhile {
            await source.set(nil)
            source = open()
            await source.set(LanConfig())
        } else {
            clock.advance(by: 60)
            http.heartbeat()
        }
        #expect(await wait(source) { $0.person == leo && $0.treatments.map(\.id).sorted() == ["l", "m"] } != nil)
        #expect(await reads(source, at: Self.leo) != nil)
        await source.set(nil)
        #expect(await only(110...116, first))
        #expect(await only(200...206, leoID))
        #expect(KeptHistory.list(in: kept).allSatisfy { [first, leoID].contains($0.id) }, "nobody else's is left")
        #expect(!KeptHistory.notShown(with: leoID, in: kept).map(\.id).contains(leoID))
        let people = try JSONDecoder().decode(LanPeople.self, from: Data(contentsOf: readsFile))
        #expect(people.read == leo && people.sensors[leo] == ["LEO0", "LEO1"] && people.moved == nil)
        #expect(people.sensors[LanPeople.first] == ["ANA1"])
    }

    /// His log can't be read: once it can be it shows, while the stream is open.
    @Test func aLogThatCantBeReadShowsWithinAHeartbeat() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let (_, leoID) = try await leoIsRead()
        let file = KeptHistory.folder(leoID, in: kept).appending(path: TreatmentFileStore.fileName)
        try lock(file)
        let http = phones.http
        let source = open(http)
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.leo)?.treatments.isEmpty == true)
        #expect(await log("m", in: source))
        try lock(file, false)
        clock.advance(by: 60)
        http.heartbeat()
        #expect(await wait(source) { $0.treatments.map(\.id).sorted() == ["l", "m"] } != nil)
        await source.set(nil)
    }

    /// Another person's phone is never taken without a question, one they said *Cancel* to neither: with theirs beside it, alone, and
    /// also when what is on this Mac can't say whose it is.
    @Test(arguments: [false, true]) func anotherPersonsPhoneIsntTakenMeanwhile(_ readingsToo: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let anas = phones[Self.ana]
        let (before, _) = await leoAnswers()
        await before.answer(.cancel, host: Self.leo)
        await before.set(nil)
        let readings = KeptHistory.folder(first, in: kept).appending(path: "readings.csv")
        try lock(readsFile)
        if readingsToo { try lock(readings) } else { phones[Self.ana] = anas }
        clock.advance(by: 600)
        var source = open()
        await source.set(LanConfig())
        if !readingsToo {
            #expect(await reads(source, at: Self.ana)?.person == LanPeople.first)
            await source.set(nil)
            phones[Self.ana] = nil
            source = open()
            await source.set(LanConfig())
        }
        let s = await wait(source) { $0.state == .another(Self.leo) || $0.state == .connected(Self.leo) }
        #expect(s?.state == .another(Self.leo))
        #expect(await source.readings(since: .distantPast).allSatisfy { $0.mgdl < 120 })
        try lock(readsFile, false)
        if readingsToo { try lock(readings, false) }
        clock.advance(by: 60)
        await source.retry()
        #expect(await wait(source) { $0.state == .another(Self.leo) && !$0.asks } != nil, "asked once")
        await source.set(nil)
        #expect(await only(110...116, first))
        #expect(KeptHistory.list(in: kept).map(\.id) == [first])
    }

    /// Neither the file nor a folder says who it is: nobody's phone is taken for theirs, what is logged and what comes after an answer
    /// has a key of its own, and all of it is theirs once the file says who they are, also at the next start.
    @Test(arguments: [false, true]) func nobodyKnowsWhoItIs(_ endsMeanwhile: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        var people = LanPeople()
        people.read = "abcd1234"
        people.sensors = ["abcd1234": ["LEO1"], LanPeople.first: ["ANA1"]]
        try StoreFiles.write(try JSONEncoder().encode(people), to: readsFile)
        try lock(readsFile)
        phones[Self.leo] = Self.leosPhone
        phones[Self.ana] = nil
        var source = open()
        await source.set(LanConfig())
        #expect(await wait(source) { $0.state == .another(Self.leo) && $0.asks } != nil)
        #expect(await log("m", in: source))
        await source.answer(.samePerson, host: Self.leo)
        let meanwhile = try #require(await reads(source, at: Self.leo))
        #expect(![LanPeople.first, "abcd1234"].contains(meanwhile.person))
        // all of it, for the app that ends below writes no more
        let fill = KeptHistory.folder(KeptHistory.id(.lanJuggluco, meanwhile.person), in: kept)
            .appending(path: "history.json")
        #expect(
            await eventually {
                (try? JSONDecoder().decode(FillMemory.self, from: Data(contentsOf: fill)))?.whole == true
            })
        try lock(readsFile, false)
        if endsMeanwhile {
            await source.set(nil)
            startsAgain()
            source = open()
            await source.set(LanConfig())
        } else {
            clock.advance(by: 60)
            await source.retry()
        }
        #expect(await wait(source) { $0.person == "abcd1234" && $0.treatments.map(\.id) == ["m"] } != nil)
        #expect(await reads(source, at: Self.leo) != nil)
        await source.set(nil)
        let id = KeptHistory.id(.lanJuggluco, "abcd1234")
        #expect(await only(200...206, id))
        #expect(KeptHistory.list(in: kept).map(\.id) == [id], "nobody else's is left")
    }

    /// What Sukrara does at every start before any source opens.
    private func startsAgain() {
        // the source's files are in `juggluco` there, and the histories beside it
        let paths = SukraraPaths(home: dir)
        let (fm, folder) = (FileManager.default, paths.appSupport.appending(path: "juggluco"))
        try? fm.createDirectory(at: folder, withIntermediateDirectories: true)
        let mine = (try? fm.contentsOfDirectory(atPath: dir.path))?.filter { $0.hasPrefix("reads.json") } ?? []
        for name in mine { try? fm.moveItem(at: dir.appending(path: name), to: folder.appending(path: name)) }
        OldHistories(paths: paths, clock: clock).carryOverNow()
        for name in (try? fm.contentsOfDirectory(atPath: folder.path)) ?? [] {
            try? fm.moveItem(at: folder.appending(path: name), to: dir.appending(path: name))
        }
    }

    /// A new phone, answered *Same person* while the file can't be read: the next start knows it, and asks nothing.
    @Test func anAnswerGivenMeanwhileHoldsAtTheNextStart() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        var (source, _) = await leoAnswers()
        await source.set(nil)
        try lock(readsFile)
        source = open()
        await source.set(LanConfig())
        #expect(await wait(source) { $0.state == .another(Self.leo) } != nil)
        await source.answer(.samePerson, host: Self.leo)
        #expect(await reads(source, at: Self.leo)?.person == LanPeople.first)
        await source.set(nil)
        try lock(readsFile, false)
        startsAgain()
        source = open()
        await source.set(LanConfig())
        let s = await wait(source) { $0.state == .another(Self.leo) || $0.state == .connected(Self.leo) }
        #expect(s?.state == .connected(Self.leo) && s?.person == LanPeople.first)
        await source.set(nil)
    }

    /// While the file with the names can't be read, a phone that names none isn't taken for theirs either.
    @Test func aPhoneWithoutNamesWaitsForTheFile() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        var (source, _) = await leoAnswers()
        await source.set(nil)
        try lock(readsFile)
        phones[Self.leo]?.names = false
        source = open()
        await source.set(LanConfig())
        #expect(
            await wait(source) { $0.state == .another(Self.leo) || $0.state == .connected(Self.leo) }?.state
                == .another(Self.leo))
        #expect(await only(110...116, first))
        // they say so
        await source.answer(.samePerson, host: Self.leo)
        #expect(await reads(source, at: Self.leo)?.person == LanPeople.first)
        try lock(readsFile, false)
        clock.advance(by: 60)
        await source.retry()
        #expect(await reads(source, at: Self.leo)?.person == LanPeople.first)
        await source.set(nil)
    }

    /// The two files become one the same way however often it is done, and also when the app ended between writing the one and
    /// deleting the other.
    @Test func theFilesOfAWhileJoinOnce() {
        var kept = LanPeople()
        kept.read = "leo"
        kept.sensors = ["leo": ["LEO1"], LanPeople.first: ["ANA1"], "eva": ["EVA1"]]
        kept.declined = ["DAN1"]
        kept.turns = ["leo": JugglucoTurns([.init(serial: "LEO0", from: 5)])]
        var now = LanPeople()
        now.read = "x"
        now.unnamed = ["x"]
        #expect(LanPeople.joined(kept, now).read == "leo", "without a sensor: whoever was read")
        #expect(LanPeople.joined(kept, now).moved == ["x": "leo"])
        now.sensors = ["x": ["LEO1", "LEO2"]]
        now.turns = ["x": JugglucoTurns([.init(serial: "LEO2", from: 9)])]
        now.declined = ["LUZ1"]
        let one = LanPeople.joined(kept, now)
        #expect(one.read == "leo" && one.sensors["leo"] == ["LEO1", "LEO2"] && one.sensors["x"] == nil)
        #expect(one.turns?["leo"]?.turns.map(\.serial) == ["LEO0", "LEO2"] && one.declined == ["DAN1", "LUZ1"])
        #expect(LanPeople.joined(one, now) == one)
        let other = LanPeople.joined(now, one)
        #expect(other.read == "leo" && other.sensors == one.sensors && other.moved == one.moved)
        // the person said that it is somebody else, who turns out to be Eva
        now.sensors = ["x": [], "y": ["EVA1"]]
        now.read = "y"
        let eva = LanPeople.joined(kept, now)
        #expect(eva.read == "eva" && eva.moved == ["x": "leo", "y": "eva"])
        // or nobody known, whose phone was declined before
        now.sensors = ["y": ["DAN1"]]
        let dan = LanPeople.joined(kept, now)
        #expect(dan.read == "y" && dan.moved == ["x": "leo"] && dan.declined == ["LUZ1"])
    }

    @Test func someoneElseGetsAHistoryOfTheirOwnAndTheFirstOneComesBack() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        let t = Int64(clock.now.timeIntervalSince1970)
        #expect(await source.write(Treatment(id: "a", k: .carbs, a: 30, t: t, u: t * 1000, o: .mac)))
        phones[Self.leo] = Self.leosPhone
        let anas = phones[Self.ana]
        phones[Self.ana] = nil
        clock.advance(by: 600)
        await source.retry()
        #expect(await wait(source) { $0.asks } != nil)
        await source.answer(.someoneElse, host: Self.leo)
        let leo = try #require(await reads(source, at: Self.leo))
        #expect(leo.person != LanPeople.first && leo.treatments.isEmpty)
        #expect(leo.readings.allSatisfy { $0.mgdl >= 200 })
        #expect(await source.write(Treatment(id: "l", k: .rapid, a: 2, t: t, u: t * 1000, o: .mac)))
        let leoID = KeptHistory.id(.lanJuggluco, leo.person)
        // Ana's is where it was, listed
        #expect(await only(110...116, first))
        #expect(KeptHistory.notShown(with: leoID, in: kept).map(\.id) == [first])
        #expect(await KeptHistory.treatments(KeptHistory.Info(id: first, name: nil), in: kept).map(\.id) == ["a"])
        await source.set(nil)

        // Ana's phone answers again and Leo's doesn't: asked, as nobody changes person by themselves; then hers comes back
        phones[Self.ana] = anas
        phones[Self.leo] = nil
        let next = open()
        await next.set(LanConfig())
        #expect(await wait(next) { $0.state == .another(Self.ana) && $0.asks } != nil)
        await next.answer(.someoneElse, host: Self.ana)
        let ana = try #require(await reads(next, at: Self.ana))
        #expect(ana.person == LanPeople.first && ana.treatments.map(\.id) == ["a"])
        #expect(KeptHistory.notShown(with: first, in: kept).map(\.id) == [leoID])
        #expect(await KeptHistory.treatments(KeptHistory.Info(id: leoID, name: nil), in: kept).map(\.id) == ["l"])
        #expect(await only(110...116, first))
        #expect(await only(200...206, leoID))
        // *Delete* takes everything of Leo's, his sensors too: his phone is a new one's again
        KeptHistory.delete(leoID, in: kept)
        await next.deleted(leoID)
        await next.set(nil)
        phones[Self.leo] = Self.leosPhone
        phones[Self.ana] = nil
        let last = open()
        await last.set(LanConfig())
        #expect(await wait(last) { $0.asks } != nil)
        await last.answer(.someoneElse, host: Self.leo)
        let again = try #require(await reads(last, at: Self.leo))
        #expect(again.person != leo.person && again.treatments.isEmpty)
        await last.set(nil)
    }

    /// The connection has changed by the time the history request returns. The new phone's
    /// readings must not be stored in the old person's history, even on a typed address.
    @Test(arguments: [false, true]) func aHistoryPageFromAnotherPhoneStaysOut(retry: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let http = HeldHistory(phones.http)
        defer { http.page.open() }
        let source = open(http)
        await source.set(LanConfig(address: Self.ana))
        try #require(await reads(source, at: Self.ana) != nil)
        let checks = JugglucoLanSourceTests()
        try #require(await checks.until { http.asked.withLock { $0 } })
        let memory = try #require(LanHistory.files(LanPeople.first, in: kept, clock: clock).fill)
        let before = try #require(await memory.load())
        #expect(before.triedAt > 0)

        var other = Self.leosPhone
        // Retry with a named replacement, or receive an unnamed page before even noticing the swap.
        other.names = retry
        phones[Self.ana] = other
        if retry { await source.retry() }
        http.page.open()
        if retry { try #require(await wait(source) { $0.state == .another(Self.ana) } != nil) }
        // Each store caches its first read. Observe the persisted result with a fresh one.
        let url = await memory.url
        try #require(
            await checks.until {
                guard let m = await JSONFileStore<FillMemory>(url: url).load() else { return false }
                return retry ? m.triedAt == 0 : m.failures > 0
            })
        #expect(await JSONFileStore<FillMemory>(url: url).load()?.wholeTo == before.wholeTo)
        #expect(await only(110...116, first))
        await source.set(nil)
    }

    private final class HeldHistory: LanHTTP {
        let base: FakeLanHTTP
        let page = NightscoutSourceTests.Gate()
        let asked = Mutex(false)

        init(_ base: FakeLanHTTP) { self.base = base }

        func get(_ url: URL, headers: [String: String], timeout: TimeInterval) async throws -> (status: Int, body: Data)
        {
            if URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.contains(where: {
                $0.name == "find[date][$lt]"
            }) == true {
                asked.withLock { $0 = true }
                await page.wait()
            }
            return try await base.get(url, headers: headers, timeout: timeout)
        }

        func lines(_ url: URL, headers: [String: String]) async throws -> (
            status: Int, lines: AsyncThrowingStream<String, any Error>
        ) {
            try await base.lines(url, headers: headers)
        }
    }

    /// Theirs named its sensors; one that names none is somebody else's until they say so, and nobody is asked about it by itself.
    @Test(arguments: [false, true]) func onlyAPhoneThatNamesItsSensorsIsTakenForTheirs(_ typed: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig(address: typed ? Self.ana : ""))
        #expect(await reads(source, at: Self.ana) != nil)
        let host = typed ? Self.ana : Self.leo
        phones[Self.ana] = nil
        var other = Self.leosPhone
        other.names = false
        phones[host] = other
        clock.advance(by: 600)
        await source.retry()
        let s = try #require(await wait(source) { $0.state == .another(host) })
        #expect(!s.asks && s.readings.allSatisfy { $0.mgdl < 120 })
        #expect(await only(110...116, first))
        // they say that it is theirs: that holds until this is another network, or the next start
        await source.answer(.samePerson, host: host)
        #expect(await reads(source, at: host)?.person == LanPeople.first)
        await source.set(nil)
        let next = open()
        await next.set(LanConfig(address: typed ? host : ""))
        #expect(await wait(next) { $0.state == .another(host) } != nil)
        await next.answer(.someoneElse, host: host)
        #expect(await reads(next, at: host)?.person != LanPeople.first)
        await next.set(nil)
    }

    /// The same by the other door: its history is empty, and stays so once it has sent a reading.
    @Test func onePhoneThatListsNothingIsNotTakenForTheirs() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        await source.set(nil)
        let now = Int(clock.now.timeIntervalSince1970)
        let empty = FakeLanHTTP(
            answer: { url, _ in
                guard url.host() == Self.ana else { return nil }
                if url.path().hasSuffix("status.json") { return (200, Data(#"{"name": "Juggluco"}"#.utf8)) }
                return url.path().hasSuffix(".json") ? (200, Data("[]".utf8)) : (404, Data())
            },
            live: {
                guard $0.host() == Self.ana else { return nil }
                return (200, ["event: glucose", "data: {\"timestamp\": \(now), \"glucoseMgDl\": 250}", ""])
            })
        let next = open(empty)
        await next.set(LanConfig())
        #expect(await wait(next) { $0.state == .another(Self.ana) } != nil)
        #expect(await only(110...116, first))
        await next.set(nil)
    }

    /// Whoever chooses the source says whose it is: the one that answered then is read, in a history of its own.
    @Test func theOneThatWasChosenOpensItsOwnHistory() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        #expect(await source.sensors == ["ANA1"])
        // the same one: its history goes on
        await source.reads(another: ["ANA1"])
        #expect(await reads(source, at: Self.ana)?.person == LanPeople.first)
        phones[Self.leo] = Self.leosPhone
        await source.reads(another: ["LEO0", "LEO1"])
        let leo = try #require(await reads(source, at: Self.leo))
        #expect(leo.person != LanPeople.first && leo.readings.allSatisfy { $0.mgdl >= 200 })
        #expect(await only(110...116, first))
        await source.reads(another: ["ANA1"])
        #expect(await reads(source, at: Self.ana)?.person == LanPeople.first)
        // one that wasn't seen: nobody who was read before is taken for them
        await source.reads(another: [])
        let asked = await wait(source) { if case .another = $0.state { true } else { false } }
        #expect(asked != nil && asked?.person != LanPeople.first)
        await source.set(nil)
        #expect(await only(110...116, first))
        #expect(await only(200...206, KeptHistory.id(.lanJuggluco, leo.person)))
    }

    /// The update to this version: the history is there and no sensor's name is. The phone it came from is known by its
    /// readings, any other is asked about.
    @Test(arguments: [true, false]) func aHistoryWithoutNamesIsKnownByItsReadings(_ same: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        await source.set(nil)
        try FileManager.default.removeItem(at: dir.appending(path: "reads.json"))
        if !same {
            phones[Self.leo] = Self.leosPhone
            phones[Self.ana] = nil
        }
        clock.advance(by: 3600)
        let next = open()
        await next.set(LanConfig())
        if same {
            #expect(await reads(next, at: Self.ana) != nil)
        } else {
            #expect(await wait(next) { $0.asks } != nil)
        }
        await next.set(nil)
        #expect(await only(110...116, first))
    }

    /// What is deleted is said, also after a restart and while Juggluco is off: whoever has the entry hears it only from there. One that
    /// this log never had can go too: on an iPhone a pen's dose is in another log until somebody changes it.
    @Test func whatIsDeletedIsToldAsDeleted() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        var source = open()
        await source.set(LanConfig())
        #expect(await reads(source, at: Self.ana) != nil)
        let t: Int64 = 1_800_000_000
        var typed = Treatment(id: "typed", k: .rapid, a: 8, t: t, u: t * 1000, o: .here)
        var pens = Treatment(id: "pen", k: .rapid, a: 6, t: t, u: t * 1000, o: .here, pen: "P")
        #expect(await source.write(typed))
        #expect(await wait(source) { $0.treatments.map(\.id) == ["typed"] && $0.deleted.isEmpty } != nil)
        (typed.del, typed.u, pens.del, pens.u) = (true, typed.u + 1, true, pens.u + 1)
        #expect(await source.write(typed))
        #expect(await source.write(pens))
        let gone = [pens, typed]
        #expect(await wait(source) { $0.treatments.isEmpty && $0.deleted == gone } != nil)
        await source.set(nil)
        #expect(await wait(source) { $0.state == .off && $0.deleted == gone } != nil)
        source = open()
        #expect(await wait(source) { $0.deleted == gone } != nil)
    }

    @Test func theSensorsNamesAreReadFromTheEntries() {
        let json =
            ##"[{"_id":"3MH00ABCDE#12"},{"_id":"3MH00ABCDE#11"},{"_id":"X#1#2"},{"_id":"63f0b09d"},{"_id":"#3"},{}]"##
        #expect(JugglucoApi.sensors(Data(json.utf8)) == ["3MH00ABCDE", "X#1"])
        #expect(JugglucoApi.sensors(Data("[]".utf8)).isEmpty && JugglucoApi.sensors(Data("{".utf8)).isEmpty)
    }
}
