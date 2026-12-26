// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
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

    func open(_ http: FakeLanHTTP? = nil) -> JugglucoLanSource {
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

    /// #426: whom it reads can't be read when Sukrara starts, and it was the second person. What comes is read on at once, never
    /// into the first one's history nor asked about, and joins theirs once the file can be read.
    @Test func whomItReadsCantBeReadForAWhile() async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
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
        let leoID = KeptHistory.id(.lanJuggluco, leo)
        let t = Int64(clock.now.timeIntervalSince1970)
        #expect(await before.write(Treatment(id: "l", k: .rapid, a: 2, t: t, u: t * 1000, o: .mac)))
        await before.set(nil)

        let file = dir.appending(path: "reads.json")
        let was = try Data(contentsOf: file)
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: file.path)
        clock.advance(by: 600)
        let source = open()
        await source.set(LanConfig())
        let meanwhile = try #require(await reads(source, at: Self.leo))
        #expect(meanwhile.person != leo && meanwhile.person != LanPeople.first && !meanwhile.asks)
        #expect(await source.write(Treatment(id: "m", k: .carbs, a: 20, t: t + 600, u: (t + 600) * 1000, o: .mac)))
        try FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: file.path)
        #expect(try Data(contentsOf: file) == was, "written over")

        clock.advance(by: 60)
        await source.retry()
        #expect(await wait(source) { $0.person == leo && $0.treatments.map(\.id).sorted() == ["l", "m"] } != nil)
        #expect(await reads(source, at: Self.leo) != nil)
        await source.set(nil)
        #expect(await only(110...116, first))
        #expect(await only(200...206, leoID))
        #expect(KeptHistory.list(in: kept).allSatisfy { [first, leoID].contains($0.id) }, "nobody else's is left")
        #expect(!KeptHistory.notShown(with: leoID, in: kept).map(\.id).contains(leoID))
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

    @Test func theSensorsNamesAreReadFromTheEntries() {
        let json =
            ##"[{"_id":"3MH00ABCDE#12"},{"_id":"3MH00ABCDE#11"},{"_id":"X#1#2"},{"_id":"63f0b09d"},{"_id":"#3"},{}]"##
        #expect(JugglucoApi.sensors(Data(json.utf8)) == ["3MH00ABCDE", "X#1"])
        #expect(JugglucoApi.sensors(Data("[]".utf8)).isEmpty && JugglucoApi.sensors(Data("{".utf8)).isEmpty)
    }
}
