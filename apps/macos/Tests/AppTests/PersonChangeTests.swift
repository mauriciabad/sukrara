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
    @Test(arguments: [World.Source.libreLinkUp, .nightscout])
    func aFullDiskNeverSilencesTheNextPerson(_ source: World.Source) async throws {
        let w = World(source)
        await w.working()
        try DiskFull.refuse(w.dir)
        defer { try? DiskFull.allow(w.dir) }
        w.now.set { $0.mgdl = 60 }
        w.configure(leo: true)
        await w.until { w.model.readings.last?.mgdl == 60 }
        #expect(!w.model.readings.isEmpty && w.model.readings.allSatisfy { $0.mgdl == 60 })
        #expect(w.otherRings == 1, "a low one rings")
        w.now.set { $0.service = .down }
        w.ask()
        await w.unanswered()
        #expect(!w.pass(40).isEmpty, "and so does No data")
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
                plan: plan, clock: clock, kept: kept,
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

    func until(_ ok: () -> Bool) async {
        for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
    }
}
