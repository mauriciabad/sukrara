// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraShare

/// #323: each person's history is in their own folder, so a change of person never copies, moves or empties one. Whatever
/// the disk does, the next person is read at once, two people's data never mix, and the earlier history is still there.
extension LibreLinkUpSourceTests {
    private static let anaID = KeptHistory.id(.libreLinkUp, ana)
    private static let leoID = KeptHistory.id(.libreLinkUp, leo)

    /// Every file under `folder` by its path, with what it holds.
    private static func files(_ folder: URL) -> [String: Data] {
        let names = FileManager.default.enumerator(atPath: folder.path)?.allObjects.compactMap { $0 as? String } ?? []
        return Dictionary(
            uniqueKeysWithValues: names.compactMap { name in
                (try? Data(contentsOf: folder.appending(path: name))).map { (name, $0) }
            })
    }

    /// A new run of the app over the same files.
    private func again(_ r: Rig) -> LibreLinkUpSource {
        LibreLinkUpSource(
            http: r.http, directory: r.dir, kept: r.kept, secrets: r.secrets, clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
    }

    /// Ana read with a treatment of this Mac's, Leo shared too.
    private func anaRead() async throws -> (Rig, Treatment) {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana"), (Self.leo, "Leo")] }
        let r = rig(s)
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.monitoring })
        let carbs = Treatment(
            id: UUID().uuidString.lowercased(), k: .carbs, a: 30, t: Int64(clock.now.timeIntervalSince1970), n: "",
            u: Int64(clock.now.timeIntervalSince1970 * 1000), o: .mac)
        #expect(await r.source.write(carbs))
        return (r, carbs)
    }

    @Test func aFullDiskNeverHoldsUpTheNextPersonNorLosesTheOneBefore() async throws {
        let (r, carbs) = try await anaRead()
        defer {
            try? DiskFull.allow(r.dir)
            try? FileManager.default.removeItem(at: r.dir)
        }
        let ana = await r.source.readings(since: .distantPast)
        let before = Self.files(KeptHistory.folder(Self.anaID, in: r.kept))
        try DiskFull.refuse(r.dir)
        await r.source.set(LibreLinkUpConfig(patient: Self.leo))
        let leo = try #require(await wait(r.source) { $0.patient == Self.leo && $0.monitoring })
        #expect(!leo.readings.isEmpty && leo.readings.allSatisfy { $0.mgdl >= 150 } && leo.treatments.isEmpty)
        #expect(await r.source.readings(since: .distantPast).allSatisfy { $0.mgdl >= 150 })
        // Ana's files are as they were, and she is listed
        #expect(Self.files(KeptHistory.folder(Self.anaID, in: r.kept)) == before)
        #expect(KeptHistory.notShown(with: Self.leoID, in: r.kept).map(\.name) == ["Ana Example"])
        // back to Ana and to Leo, still full: each finds their own
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        let back = try #require(await wait(r.source) { $0.patient == Self.ana && $0.monitoring })
        #expect(back.treatments.map(\.id) == [carbs.id])
        #expect(await r.source.readings(since: .distantPast) == ana)
        let first = leo.readings
        clock.advance(by: 120)
        await r.source.set(LibreLinkUpConfig(patient: Self.leo))
        _ = try #require(await wait(r.source) { $0.patient == Self.leo && $0.monitoring })
        #expect(Set(await r.source.readings(since: .distantPast)).isSuperset(of: first))
        // there is room again: the next answer puts what waited in memory on the disk too
        try DiskFull.allow(r.dir)
        clock.advance(by: 120)
        await r.source.retry()
        _ = try #require(await wait(r.source) { $0.lastAnswer == clock.now })
        let kept = await KeptHistory.readings(Self.leoID, in: r.kept)
        #expect(Set(kept.map(\.t)).isSuperset(of: first.map(\.t)) && kept.allSatisfy { $0.mgdl >= 150 })
        #expect(await KeptHistory.readings(Self.anaID, in: r.kept) == ana)
        await r.source.set(nil)
    }

    /// The app ends in the middle, with nothing of the change on the disk: the next run reads whoever is picked now.
    @Test(arguments: [true, false]) func aCrashAfterTheChangeKeepsBothApart(full: Bool) async throws {
        let (r, carbs) = try await anaRead()
        defer {
            try? DiskFull.allow(r.dir)
            try? FileManager.default.removeItem(at: r.dir)
        }
        let ana = await r.source.readings(since: .distantPast)
        if full { try DiskFull.refuse(r.dir) }
        await r.source.set(LibreLinkUpConfig(patient: Self.leo))
        if !full { _ = try #require(await wait(r.source) { $0.patient == Self.leo && $0.monitoring }) }
        await r.source.set(nil)
        try DiskFull.allow(r.dir)

        let next = again(r)
        await next.set(LibreLinkUpConfig(patient: Self.leo))
        let leo = try #require(await wait(next) { $0.patient == Self.leo && $0.monitoring })
        #expect(leo.readings.allSatisfy { $0.mgdl >= 150 } && leo.treatments.isEmpty)
        #expect(await next.readings(since: .distantPast).allSatisfy { $0.mgdl >= 150 })
        await next.set(nil)

        let last = again(r)
        await last.set(LibreLinkUpConfig(patient: Self.ana))
        let back = try #require(await wait(last) { $0.patient == Self.ana && $0.monitoring })
        #expect(back.treatments.map(\.id) == [carbs.id])
        #expect(await last.readings(since: .distantPast) == ana)
        await last.set(nil)
    }

    /// Back and forth faster than the answers come, from several places at once: each one's stay in their own folder.
    @Test func quickChangesNeverMixTwoPeople() async throws {
        let (r, carbs) = try await anaRead()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let source = r.source
        await withTaskGroup(of: Void.self) { group in
            for i in 0..<40 {
                group.addTask {
                    await source.set(LibreLinkUpConfig(patient: i.isMultiple(of: 2) ? Self.leo : Self.ana))
                    if i.isMultiple(of: 5) { await source.retry() }
                    if i.isMultiple(of: 7) { await source.network(online: false) }
                    if i.isMultiple(of: 7) { await source.network(online: true) }
                }
            }
        }
        for (who, id) in [(Self.leo, Self.leoID), (Self.ana, Self.anaID)] {
            clock.advance(by: 60)
            await source.set(LibreLinkUpConfig(patient: who))
            await source.retry()
            let now = clock.now
            let s = try #require(await wait(source) { $0.patient == who && $0.lastAnswer == now && $0.monitoring })
            let theirs: (Reading) -> Bool = { ($0.mgdl >= 150) == (who == Self.leo) }
            #expect(s.readings.allSatisfy(theirs) && s.treatments.map(\.id) == (who == Self.ana ? [carbs.id] : []))
            #expect(await source.readings(since: .distantPast).allSatisfy(theirs))
            let kept = await KeptHistory.readings(id, in: r.kept)
            #expect(!kept.isEmpty && kept.allSatisfy(theirs))
        }
        await source.set(nil)
    }

    /// Settings' *Delete*: nothing of it comes back from memory when the person is read again.
    @Test func aDeletedHistoryStartsWithNothing() async throws {
        let (r, _) = try await anaRead()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let old = await r.source.readings(since: .distantPast)
        await r.source.set(LibreLinkUpConfig(patient: Self.leo))
        _ = try #require(await wait(r.source) { $0.patient == Self.leo && $0.monitoring })
        KeptHistory.delete(Self.anaID, in: r.kept)
        await r.source.deleted(Self.anaID)
        clock.advance(by: 3600)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        let back = try #require(await wait(r.source) { $0.patient == Self.ana && $0.monitoring })
        #expect(back.treatments.isEmpty)
        #expect(Set(await r.source.readings(since: .distantPast)).isDisjoint(with: old))
        await r.source.set(nil)
    }

    /// The history of the person who is read goes all the same (the app doesn't offer it): they are read on at once, into a
    /// new one. The glucose never stops until a restart.
    @Test func theHistoryInUseDeletedIsReadAgainAtOnce() async throws {
        let (r, _) = try await anaRead()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        clock.advance(by: 60)
        KeptHistory.delete(Self.anaID, in: r.kept)
        await r.source.deleted(Self.anaID)
        let on = try #require(await wait(r.source) { $0.patient == Self.ana && $0.monitoring })
        #expect(!on.readings.isEmpty && on.treatments.isEmpty)
        // and goes on being read and kept
        clock.advance(by: 120)
        await r.source.retry()
        let now = clock.now
        _ = try #require(await wait(r.source) { $0.lastAnswer == now })
        let kept = await KeptHistory.readings(Self.anaID, in: r.kept)
        #expect(!kept.isEmpty)
        #expect(await r.source.readings(since: .distantPast).map(\.t) == kept.map(\.t))
        await r.source.set(nil)
    }
}

extension CareLinkSourceTests {
    /// A care partner goes from one person to another and back on a full disk.
    @Test func aCarePartnersPeopleStayApartOnAFullDisk() async throws {
        let r = rig()
        defer {
            try? DiskFull.allow(r.dir)
            try? FileManager.default.removeItem(at: r.dir)
        }
        r.server.role.withLock { $0 = "CARE_PARTNER_OUS" }
        r.server.patients.withLock { $0 = [("wearer_a", "Alex"), ("wearer_e", "Leo")] }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: "wearer_a"))
        let alex = try #require(await wait(r.source) { $0.patient == "wearer_a" && $0.monitoring })
        let his = await r.source.readings(since: .distantPast)
        try DiskFull.refuse(r.dir)
        await r.source.set(CareLinkConfig(patient: "wearer_e"))
        let leo = try #require(await wait(r.source) { $0.patient == "wearer_e" && $0.monitoring })
        #expect(leo.name == "Leo Example" && leo.readings.last?.mgdl == 161 && leo.readings.last != alex.readings.last)
        let leos = await r.source.readings(since: .distantPast)
        #expect(Set(leos).isDisjoint(with: his))
        let alexID = KeptHistory.id(.miniMed, "partner_c/wearer_a")
        #expect(await KeptHistory.readings(alexID, in: r.kept) == his)
        await r.source.set(CareLinkConfig(patient: "wearer_a"))
        _ = try #require(await wait(r.source) { $0.patient == "wearer_a" && $0.monitoring })
        #expect(await r.source.readings(since: .distantPast) == his)
        await r.source.set(nil)
    }
}

extension CareLinkSourceTests {
    @Test func theHistoryInUseDeletedIsReadAgainAtOnce() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        let whose = try #require(await wait(r.source) { $0.monitoring }).whose
        #expect(await r.source.write(Treatment(k: .carbs, a: 20, t: 1, u: 1, o: .mac)))
        let id = KeptHistory.id(.miniMed, whose)
        #expect(KeptHistory.list(in: r.kept).map(\.id) == [id])
        clock.advance(by: 60)
        KeptHistory.delete(id, in: r.kept)
        await r.source.deleted(id)
        let on = try #require(await wait(r.source) { $0.monitoring })
        #expect(on.whose == whose && !on.readings.isEmpty && on.treatments.isEmpty)
        #expect(!(await KeptHistory.readings(id, in: r.kept)).isEmpty)
        await r.source.set(nil)
    }

    /// The Keychain won't give the account, and another of its people is picked: their own history opens, and what is logged
    /// goes to them.
    @Test func anotherPersonPickedWithoutTheAccountIsStillThem() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        r.server.role.withLock { $0 = "CARE_PARTNER_OUS" }
        r.server.patients.withLock { $0 = [("wearer_a", "Alex"), ("wearer_e", "Leo")] }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: "wearer_a"))
        _ = try #require(await wait(r.source) { $0.patient == "wearer_a" && $0.monitoring })
        let his = await r.source.readings(since: .distantPast)
        await r.source.set(nil)
        let locked = LockableSecretStore()
        locked.lock(true)
        let next = CareLinkSource(
            http: r.http, directory: r.dir, kept: r.kept, secrets: locked, clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        await next.set(CareLinkConfig(patient: "wearer_e"))
        let leo = try #require(await wait(next) { $0.keychainUnreadable })
        #expect(leo.patient == "wearer_e" && leo.readings.isEmpty)
        // never the account's own: the care partner has none
        #expect(leo.whose == "partner_c/wearer_e" && leo.role == nil && !leo.nobody)
        let carbs = Treatment(k: .carbs, a: 20, t: 1, u: 1, o: .mac)
        #expect(await next.write(carbs))
        await next.set(nil)
        await next.set(CareLinkConfig(patient: "wearer_a"))
        let alex = try #require(await wait(next) { $0.patient == "wearer_a" && $0.keychainUnreadable })
        #expect(!alex.treatments.map(\.id).contains(carbs.id))
        #expect(await next.readings(since: .distantPast) == his)
        await next.set(nil)
    }
}

extension NightscoutSourceTests {
    @Test func theHistoryInUseDeletedIsReadAgainAtOnce() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = try #require(await wait(r.source) { $0.readings.count == 1 })
        #expect(await r.source.write(Treatment(k: .carbs, a: 20, t: 1, u: 1, o: .mac)))
        let id = KeptHistory.id(.nightscout, Self.site)
        site.entries = [entry(0, 130)]
        KeptHistory.delete(id, in: r.kept)
        await r.source.deleted(id)
        let on = try #require(await wait(r.source) { $0.monitoring && $0.readings.map(\.mgdl) == [130] })
        #expect(on.treatments.isEmpty)
        #expect(await KeptHistory.readings(id, in: r.kept).map(\.mgdl) == [130])
        await r.source.set(nil)
    }

    /// Another site on a full disk: read at once, and the first one's history is there again with it.
    @Test func anotherSiteIsReadOnAFullDisk() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        defer {
            try? DiskFull.allow(r.dir)
            try? FileManager.default.removeItem(at: r.dir)
        }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = try #require(await wait(r.source) { $0.readings.count == 1 })
        try DiskFull.refuse(r.dir)
        let other = Self.site + "/leo"
        site.entries = [entry(30, 200)]
        await r.source.set(NightscoutConfig(site: other, secret: Self.token, treatments: false))
        let leo = try #require(await wait(r.source) { $0.host == "ns.example.org/leo" && !$0.readings.isEmpty })
        #expect(leo.readings.map(\.mgdl) == [200])
        #expect(await KeptHistory.readings(KeptHistory.id(.nightscout, Self.site), in: r.kept).map(\.mgdl) == [120])
        // not back at the first one's answers yet: its own history
        site.entries = []
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let back = try #require(await wait(r.source) { $0.host == "ns.example.org" && $0.outcome == .ok })
        #expect(back.readings.map(\.mgdl) == [120])
        await r.source.set(nil)
    }

    /// Every way of three changes of address, each answered *Same Person* or *Someone Else*, between a site, another address
    /// of the same site and someone else's site: no insulin or carbs are ever on a site twice, one site's own never reach the
    /// other, and this Mac counts each once too. Something is logged at every stop, so every log has entries to send.
    @Test(arguments: 0..<64) func noTreatmentIsEverOnASiteTwice(_ way: Int) async throws {
        let mine = Site(), leos = Site()
        let since = clock.now.timeIntervalSince1970 - 7200
        mine.entries = [entry(60, 120)]
        mine.treatments = [
            [
                "_id": "a1", "eventType": "Meal Bolus", "insulin": 40.5, "carbs": 400,
                "created_at": NightscoutTime.iso(since),
            ]
        ]
        leos.entries = [entry(60, 140)]
        leos.treatments = [
            [
                "_id": "b1", "eventType": "Correction Bolus", "insulin": 20.25,
                "created_at": NightscoutTime.iso(since + 60),
            ]
        ]
        let dir = FileManager.default.temporaryDirectory.appending(path: "ns-twice-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = NightscoutSource(
            http: FakeNightscoutHTTP { $0.path.hasPrefix("/leo/") ? leos.answer($0) : mine.answer($0) },
            kept: dir, clock: clock, sleep: { _ in try await Task.sleep(for: .seconds(3600)) }, pause: { _ in })
        let addresses = [Self.site, Self.site + "/new", Self.site + "/leo"]
        var at = 0
        var said = "mine"
        var logged = 0
        for step in 0...3 {
            if step > 0 {
                let bits = way >> ((step - 1) * 2)
                let next = (at + 1 + bits & 1) % 3
                let same = bits & 2 != 0
                said += " > \(same ? "same" : "else") \(["mine", "new", "leo"][next])"
                if same { await source.move(from: addresses[at], to: addresses[next]) }
                at = next
            }
            await source.set(NightscoutConfig(site: addresses[at], secret: Self.token))
            // two rounds at least at every stop: the second must leave everything as it is
            for _ in 0..<2 {
                logged += 1
                let dose = Treatment(
                    k: .rapid, a: Double(logged), t: Int64(since) + 600 + Int64(logged) * 60, u: Int64(logged), o: .mac)
                #expect(await source.write(dose), "\(said)")
                let host = NightscoutSite.parse(addresses[at]).host
                let s = try #require(
                    await wait(source) {
                        $0.host == host && $0.unsent == 0 && $0.treatments.contains { $0.id == dose.id }
                    }, "\(said)")
                let here = s.treatments.filter { $0.k == .rapid }.map(\.a).sorted()
                #expect(Set(here).count == here.count, "on this Mac, \(said): \(here)")
            }
            for (name, site) in [("mine", mine), ("leo's", leos)] {
                for field in ["insulin", "carbs"] {
                    let there = site.treatments.compactMap { ($0[field] as? NSNumber)?.doubleValue }.sorted()
                    #expect(Set(there).count == there.count, "\(field) on \(name), \(said): \(there)")
                }
            }
            #expect(!leos.treatments.contains { $0["_id"] as? String != "b1" && $0["insulin"] as? Double == 20.25 })
            #expect(!leos.treatments.contains { $0["insulin"] as? Double == 40.5 || $0["carbs"] != nil }, "\(said)")
            #expect(!mine.treatments.contains { $0["insulin"] as? Double == 20.25 }, "\(said)")
        }
        await source.set(nil)
    }

    /// A site that moved, on a disk that refuses it: the earlier history stays whole, under its old address.
    @Test func aMoveTheDiskRefusesLosesNothing() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        defer {
            try? DiskFull.allow(r.dir)
            try? FileManager.default.removeItem(at: r.dir)
        }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = try #require(await wait(r.source) { $0.readings.count == 1 })
        try DiskFull.refuse(r.dir)
        let moved = Self.site + "/new"
        await r.source.move(from: Self.site, to: moved)
        site.entries = [entry(30, 130)]
        await r.source.set(NightscoutConfig(site: moved, secret: Self.token, treatments: false))
        let now = try #require(await wait(r.source) { $0.host == "ns.example.org/new" && !$0.readings.isEmpty })
        #expect(now.readings.map(\.mgdl) == [130])
        let first = KeptHistory.id(.nightscout, Self.site)
        #expect(KeptHistory.notShown(with: KeptHistory.id(.nightscout, moved), in: r.kept).map(\.id) == [first])
        #expect(await KeptHistory.readings(first, in: r.kept).map(\.mgdl) == [120])
        await r.source.set(nil)
    }
}

extension DexcomShareSourceTests {
    private static let anaID = KeptHistory.id(.dexcomShare, ana)
    private static let leoID = KeptHistory.id(.dexcomShare, leo)

    /// Leo signs in while Ana is read, and the person says whose he is.
    private func leo(_ r: Rig, _ source: DexcomShareSource, same: Bool) async {
        r.http.change { $0.value = 200 }
        #expect(
            await source.connect(region: .ous, name: "leo_example", password: Self.password)
                == .connected(identity: Self.leo, glucose: true, other: true))
        await source.adopt(same: same)
        await source.set(DexcomShareConfig(account: Self.leo))
    }

    @Test func anotherAccountIsReadOnAFullDisk() async throws {
        let r = Rig(clock)
        let source = await Self.reading(r)
        let carbs = Self.carbs(clock)
        #expect(await source.write(carbs))
        let ana = await source.readings(since: .distantPast)
        try DiskFull.refuse(r.dir)
        defer { try? DiskFull.allow(r.dir) }
        await leo(r, source, same: false)
        let s = await Self.until(source) { $0.monitoring && $0.held == Self.leo }
        #expect(!s.readings.isEmpty && s.readings.allSatisfy { $0.mgdl == 200 } && s.treatments.isEmpty)
        #expect(await KeptHistory.readings(Self.anaID, in: r.kept) == ana)
        #expect(KeptHistory.notShown(with: Self.leoID, in: r.kept).map(\.name) == ["ana_example"])
        // Ana again, still full: her own
        r.http.change { $0.value = 120 }
        _ = await source.connect(region: .ous, name: "ana_example", password: Self.password)
        await source.adopt(same: false)
        await source.set(DexcomShareConfig(account: Self.ana))
        let back = await Self.until(source) { $0.monitoring && $0.held == Self.ana }
        #expect(back.treatments.map(\.id) == [carbs.id] && back.readings.allSatisfy { $0.mgdl == 120 })
        await source.set(nil)
    }

    /// *Same Person* on a disk that refuses it: nothing is lost, the earlier history is listed.
    @Test func aMoveTheDiskRefusesLosesNothing() async throws {
        let r = Rig(clock)
        let source = await Self.reading(r)
        #expect(await source.write(Self.carbs(clock)))
        let ana = await source.readings(since: .distantPast)
        try DiskFull.refuse(r.dir)
        await leo(r, source, same: true)
        _ = await Self.until(source) { $0.monitoring && $0.held == Self.leo }
        try DiskFull.allow(r.dir)
        #expect(await KeptHistory.readings(Self.anaID, in: r.kept) == ana)
        let kept = try #require(KeptHistory.notShown(with: Self.leoID, in: r.kept).first)
        #expect(await KeptHistory.treatments(kept, in: r.kept).count == 1)
        await source.set(nil)
    }

    @Test func theHistoryInUseDeletedIsReadAgainAtOnce() async throws {
        let r = Rig(clock)
        let source = await Self.reading(r)
        #expect(await source.write(Self.carbs(clock)))
        let asked = r.http.calls.count
        KeptHistory.delete(Self.anaID, in: r.kept)
        await source.deleted(Self.anaID)
        let s = await Self.until(source) { $0.monitoring }
        #expect(s.treatments.isEmpty && s.readings.count == 12 && r.http.calls.count == asked + 1)
        #expect(await KeptHistory.readings(Self.anaID, in: r.kept).count == 12)
        await source.set(nil)
    }

    /// The Keychain won't give the account at a start: Dexcom isn't asked, it is no refused password, and it is read again
    /// by itself, once a round.
    @Test func aKeychainThatCannotBeReadIsReadAgainByItself() async {
        let r = Rig(clock)
        let secrets = LockableSecretStore()
        func source() -> DexcomShareSource {
            DexcomShareSource(
                http: r.http, directory: r.dir, kept: r.kept, secrets: secrets, clock: clock,
                sleep: { [waits = r.waits] in try await waits.sleep($0) })
        }
        let first = source()
        _ = await first.connect(region: .ous, name: "ana_example", password: Self.password)
        await first.set(nil)
        secrets.lock(true)
        let (reads, asked, waited) = (secrets.reads, r.http.calls.count, r.waits.asked.count)
        let next = source()
        await next.set(DexcomShareConfig(account: Self.ana))
        await Self.until { r.waits.asked.count == waited + 1 }
        var s = await Self.now(next)
        #expect(s.keychainUnreadable && !s.keychainRefused && !s.signInAgain && !s.accountLost && s.outcome == nil)
        r.waits.wake()
        await Self.until { r.waits.asked.count == waited + 2 }
        #expect(Array(r.waits.asked.suffix(2)) == [5, 10] && secrets.reads - reads == 2)
        #expect(r.http.calls.count == asked)
        secrets.lock(false)
        r.waits.wake()
        s = await Self.until(next) { $0.monitoring }
        #expect(!s.keychainUnreadable && s.name == "ana_example" && r.http.signIns == 1)
        await next.set(nil)
    }
}
