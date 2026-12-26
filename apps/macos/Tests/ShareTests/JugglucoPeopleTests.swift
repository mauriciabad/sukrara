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
            people: JSONFileStore(url: dir.appending(path: "reads.json")), clock: clock, interfaces: { Self.mac },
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

    /// Theirs named its sensors; one that names none is somebody else's until they say so, and nobody is asked about it by itself.
    @Test(arguments: [false, true]) func onlyAPhoneThatNamesItsSensorsIsTakenForTheirs(_ typed: Bool) async throws {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig(address: typed ? Self.ana : ""))
        #expect(await reads(source, at: Self.ana) != nil)
        let host = typed ? Self.ana : Self.leo
        phones[Self.ana] = nil
        phones[host] = Self.leosPhone
        phones[host]?.names = false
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
            live: { $0.host() == Self.ana ? (200, ["data: {\"timestamp\": \(now), \"glucoseMgDl\": 250}", ""]) : nil })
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

    /// Who sends the log on has to hear what was deleted, after a restart too.
    @Test func aDeletedEntryIsTold() async {
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = open()
        await source.set(LanConfig())
        let t = Int64(clock.now.timeIntervalSince1970)
        var dose = Treatment(id: "a", k: .rapid, a: 8, t: t, u: t * 1000, o: .mac)
        #expect(await source.write(dose))
        (dose.del, dose.u) = (true, dose.u + 1)
        #expect(await source.write(dose))
        #expect(await wait(source) { $0.treatments.isEmpty && $0.deleted.map(\.id) == ["a"] } != nil)
        await source.set(nil)
        let next = open()
        await next.set(LanConfig())
        #expect(await wait(next) { $0.treatments.isEmpty && $0.deleted.map(\.id) == ["a"] } != nil)
        await next.set(nil)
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
