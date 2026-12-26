// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// #323 through the real sources, model and alert engine: a change of person on a full disk never silences the next one.
@MainActor @Suite struct PersonChangeTests {
    typealias World = NoDataAlarmTests.World

    /// The next person's readings show, a low one rings, and *No data* rings when the service stops.
    @Test(arguments: [World.Source.libreLinkUp, .nightscout, .dexcomShare])
    func aFullDiskNeverSilencesTheNextPerson(_ source: World.Source) async throws {
        let w = World(source)
        await w.working()
        try DiskFull.refuse(w.dir)
        defer { try? DiskFull.allow(w.dir) }
        w.now.set { $0.mgdl = 60 }
        await w.another()
        await w.until { w.model.readings.last?.mgdl == 60 }
        #expect(!w.model.readings.isEmpty && w.model.readings.allSatisfy { $0.mgdl == 60 })
        #expect(w.otherRings == 1, "a low one rings")
        w.now.set { $0.service = .down }
        w.ask()
        await w.unanswered()
        #expect(!w.pass(40).isEmpty, "and so does No data")
        await w.quit()
    }

    /// Whoever the settings say is read is never offered for *Delete* in *Also saved on this Mac*, whatever their source says:
    /// not at the opening, before it has spoken, nor while it is down, refuses the sign-in or the Keychain won't give the
    /// account. Asked for all the same (the question was open), nothing goes, and the glucose comes with the next answer.
    @Test(
        arguments: [World.Source.libreLinkUp, .nightscout, .careLink, .dexcomShare],
        [NoDataAlarmWorld.Service.down, .refuses, .answers])
    func theHistoryInUseIsNeverOffered(_ source: World.Source, _ service: World.Service) async throws {
        let w = World(source)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        await w.quit()
        #expect(KeptHistory.list(in: w.keptFolder).map(\.id) == [w.person])
        w.now.set { $0.service = service }
        // `answers`: here the Keychain is what fails (Nightscout's token isn't the source's to read)
        let locked = service == .answers && source != .nightscout
        if locked { secrets.refuse() }
        w.open()
        #expect(w.model.keptNotShown().isEmpty, "before it has said anything")
        w.model.deleteKept(w.person)
        if locked {
            await w.until { w.model.noDataReason != nil }
        } else if service != .answers {
            await w.unanswered()
        }
        #expect(w.model.keptNotShown().isEmpty)
        w.model.deleteKept(w.person)
        #expect(KeptHistory.info(w.person, in: w.keptFolder) != nil)
        secrets.lock(false)
        w.now.set { $0.service = .answers }
        if service == .refuses, source != .nightscout { await w.signIn() }
        w.ask()
        await w.reads()
        #expect(w.model.keptNotShown().isEmpty)
        // another source is read: now it can go
        w.leave()
        await w.until { !w.model.keptNotShown().isEmpty }
        #expect(w.model.keptNotShown().map(\.id) == [w.person])
        w.model.deleteKept(w.person)
        #expect(KeptHistory.list(in: w.keptFolder).isEmpty)
        // and its person can be read again at once
        w.pick()
        await w.reads()
        await w.quit()
    }

    /// The first start of this version, and macOS doesn't give the CareLink account: whose glucose it is isn't known, so
    /// none of MiniMed's histories is offered. Signed out, they are.
    @Test func withoutKnowingWhoseItIsNoMiniMedHistoryIsOffered() async throws {
        let w = World(.careLink)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        await w.quit()
        try FileManager.default.removeItem(at: w.dir.appending(path: "reads.json"))
        secrets.refuse()
        w.open()
        await w.until { w.model.careLinkSnapshot.keychainRefused }
        #expect(w.model.careLinkSnapshot.whose.isEmpty && w.model.keptNotShown().isEmpty)
        secrets.lock(false)
        w.ask()
        await w.reads()
        w.model.signOutCareLink()
        await w.until { w.model.careLinkSnapshot.nobody }
        #expect(w.model.keptNotShown().map(\.id) == [w.person])
        await w.quit()
    }

    /// MiniMed's pump rows are in their person's folder: another person never sees them, and they come back with them.
    @Test func eachPersonsPumpRowsStayWithThem() async throws {
        let kept = FileManager.default.temporaryDirectory.appending(path: "pumps-\(UUID().uuidString)")
        defer {
            try? DiskFull.allow(kept)
            try? FileManager.default.removeItem(at: kept)
        }
        let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_000))
        let now = Int64(clock.now.timeIntervalSince1970)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        func open() -> AppModel {
            let model = AppModel(
                plan: plan, clock: clock, careLink: AppModelCareLinkTests.Silent(), kept: kept,
                pumpStore: PumpFileStore(directory: kept.appending(path: "shared"), clock: clock))
            model.sourceKind = .miniMed
            model.careLinkConfig = CareLinkConfig(patient: "")
            return model
        }
        func answer(_ who: String, seq: Int, iob: Double?) -> CareLinkSnapshot {
            var s = CareLinkSnapshot(username: who, role: .patient, running: true, monitoring: true)
            s.pump = iob.map { PumpUpdate(status: PumpStatus(t: now), iob: [IobPoint(t: now, units: $0)]) }
            s.pumpSeq = seq
            return s
        }
        let model = open()
        func shows(_ m: AppModel, _ units: Double?) async -> Bool {
            await until { m.pump.iob.last?.units == units }
            return m.pump.iob.last?.units == units
        }
        model.apply(careLink: answer("ana_g", seq: 1, iob: 2.5))
        #expect(await shows(model, 2.5))
        let ana = PumpFileStore(
            directory: KeptHistory.folder(KeptHistory.id(.miniMed, "ana_g/ana_g"), in: kept).appending(path: "pump"),
            clock: clock)
        try? await Task.sleep(for: .milliseconds(100))
        // Leo on a full disk, with Ana's last answer still in the snapshot: nothing of hers
        try DiskFull.refuse(kept)
        model.apply(careLink: answer("leo_g", seq: 1, iob: 2.5))
        #expect(await shows(model, nil))
        model.apply(careLink: answer("leo_g", seq: 2, iob: 1.25))
        #expect(await shows(model, 1.25))
        #expect(model.pump.iob.map(\.units) == [1.25])
        // Ana again, before any answer: her own
        model.apply(careLink: answer("ana_g", seq: 2, iob: nil))
        #expect(await shows(model, 2.5))
        #expect(model.pump.iob.map(\.units) == [2.5])
        // and in the next run
        try DiskFull.allow(kept)
        let next = open()
        await next.openPump()
        #expect(next.pump.iob.isEmpty, "whose isn't known yet")
        next.apply(careLink: answer("ana_g", seq: 0, iob: nil))
        #expect(await shows(next, 2.5))
        #expect(try await ana.rows("minimed")?.iob.map(\.units) == [2.5])
    }

    /// A care partner's Mac opened with the Keychain closed: the role isn't known, and the pump is still the person's they
    /// read, never one of the account's own. An account that has brought nothing yet leaves nothing on the disk either.
    @Test func noHistoryIsNobodys() async throws {
        let root = FileManager.default.temporaryDirectory.appending(path: "nobody-\(UUID().uuidString)")
        let kept = root.appending(path: "kept")
        defer { try? FileManager.default.removeItem(at: root) }
        let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_000))
        let now = Int64(clock.now.timeIntervalSince1970)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        func open() -> AppModel {
            let model = AppModel(
                plan: plan, clock: clock, careLink: AppModelCareLinkTests.Silent(), kept: kept,
                pumpStore: PumpFileStore(directory: root.appending(path: "shared"), clock: clock))
            model.sourceKind = .miniMed
            model.careLinkConfig = CareLinkConfig(patient: "wearer_a")
            return model
        }
        let first = open()
        var s = CareLinkSnapshot(
            username: "partner_c", role: .carepartner, patient: "wearer_a", running: true, monitoring: true)
        s.pump = PumpUpdate(status: PumpStatus(t: now), iob: [IobPoint(t: now, units: 2.5)])
        s.pumpSeq = 1
        first.apply(careLink: s)
        await until { !KeptHistory.list(in: kept).isEmpty }
        let alex = KeptHistory.id(.miniMed, "partner_c/wearer_a")
        #expect(KeptHistory.list(in: kept).map(\.id) == [alex])
        try? await Task.sleep(for: .milliseconds(100))
        // the next run, without the account: whose it is, the source knows from the last time
        let locked = open()
        var unread = CareLinkSnapshot(
            username: "partner_c", patient: "wearer_a", running: true, whose: "partner_c/wearer_a")
        unread.keychainUnreadable = true
        locked.apply(careLink: unread)
        await until { locked.pump.iob.last?.units == 2.5 }
        #expect(locked.pump.iob.map(\.units) == [2.5], "the real person's rows, before the account is read")
        // another account, with the pick of the one before, that shares nothing with it
        locked.apply(
            careLink: CareLinkSnapshot(username: "partner_d", role: .carepartner, patient: "wearer_a", running: true))
        await until { locked.pump.iob.isEmpty }
        try? await Task.sleep(for: .milliseconds(200))
        #expect(KeptHistory.list(in: kept).map(\.id) == [alex])
    }

    func until(_ ok: () -> Bool) async {
        for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
    }
}
