// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// The Medtrum pump in the model (docs/54 I5): EasyView's snapshots attach the `medtrum` source to the pump hub while a
/// follower account is signed in, feed each new update once, and detach it at sign-out. Offline: no service, a fake
/// clock, snapshots made here.
@Suite struct AppModelEasyViewTests {
    static let t: Int64 = 1_752_563_491

    static func update(_ t: Int64, code: Int) -> PumpUpdate? {
        EasyViewPumpMap.update(
            ["updateTime": t, "status": code, "iob": 0.5, "remainingDose": 67.8, "remainingTime": 930],
            memory: EasyViewPumpMemory()
        ).0
    }

    @MainActor @Test func signedInFeedsTheHubSignedOutLeavesIt() async {
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(Self.t + 60)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        var snap = EasyViewSnapshot(email: "me@example.com", picked: "70002", name: "Lucía", health: .connecting)
        model.apply(easyView: snap)
        #expect(model.pump.attached == [EasyViewPumpMap.info.id])
        snap.pump = Self.update(Self.t, code: 32)
        snap.pumpSeq = 1
        snap.health = .live
        model.apply(easyView: snap)
        for _ in 0..<500 where model.pump.status == nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.source?.id == "medtrum")
        #expect(model.pump.status?.iob?.units == 0.5)
        // the same snapshot again feeds nothing new; a stop by the pump does
        snap.pump = Self.update(Self.t + 120, code: 96)
        snap.pumpSeq = 2
        model.apply(easyView: snap)
        for _ in 0..<500 where model.pump.status?.alarm == nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.status?.alarm?.kind == .occlusion)
        model.apply(easyView: .off)
        #expect(model.pump == .none)
        await model.stop()
    }

    static func update(_ t: Int64, iob: Double) -> PumpUpdate? {
        EasyViewPumpMap.update(
            ["updateTime": t, "status": 32, "iob": iob, "remainingDose": 67.8, "remainingTime": 930],
            memory: EasyViewPumpMemory()
        ).0
    }

    /// The pump stores with a slow `take`: a replay that doesn't wait for it reads the one before's rows.
    actor SlowTake: PumpStoring {
        let base: PumpFileStore
        init(_ base: PumpFileStore) { self.base = base }
        func store(_ info: PumpSourceInfo, _ u: PumpUpdate) async throws { try await base.store(info, u) }
        func attach(_ info: PumpSourceInfo) async throws { try await base.attach(info) }
        func detach(_ id: String) async throws { try await base.detach(id) }
        func attached() async throws -> [PumpSourceInfo] { try await base.attached() }
        func replay(_ id: String, now: Int64) async throws -> PumpUpdate? { try await base.replay(id, now: now) }
        func rows(_ id: String) async throws -> PumpUpdate? { try await base.rows(id) }
        func removeAll() async throws { try await base.removeAll() }
        func take(_ id: String) async throws -> (info: PumpSourceInfo, rows: PumpUpdate)? {
            try? await Task.sleep(for: .milliseconds(300))
            return try await base.take(id)
        }
        func put(_ info: PumpSourceInfo, _ rows: PumpUpdate) async throws { try await base.put(info, rows) }
        var issue: StoreIssue? { get async { await base.issue } }
    }

    /// Ana's pump read, then the app quits signed out; the next run reads Marc's (the source says another person):
    /// none of Ana's rows replay or stay stored, even with the stores slow to take them out.
    @MainActor @Test func anotherPersonAfterARestartStartsClean() async throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: "sukrara-easyview-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(Self.t + 60)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let id = EasyViewPumpMap.info.id
        let first = PumpFileStore(directory: dir, clock: clock)
        let model = AppModel(plan: plan, clock: clock, pumpStore: first)
        var ana = EasyViewSnapshot(
            email: "me@example.com", picked: "70002", name: "Ana", health: .live,
            pump: Self.update(Self.t, iob: 0.5), pumpSeq: 1)
        model.apply(easyView: ana)
        for _ in 0..<500 where try await first.rows(id)?.status == nil { try? await Task.sleep(for: .milliseconds(10)) }
        ana.email = ""
        model.apply(easyView: ana)
        await model.stop()

        let second = SlowTake(PumpFileStore(directory: dir, clock: clock))
        let next = AppModel(plan: plan, clock: clock, pumpStore: second)
        await next.openPump()
        let marc = EasyViewSnapshot(
            email: "me@example.com", picked: "70003", name: "Marc", health: .live,
            pump: Self.update(Self.t + 30, iob: 1.25), pumpSeq: 1, personSeq: 1)
        next.apply(easyView: marc)
        for _ in 0..<500 where next.pump.status?.iob?.units != 1.25 { try? await Task.sleep(for: .milliseconds(10)) }
        try? await Task.sleep(for: .milliseconds(100))
        #expect(next.pump.status?.iob?.units == 1.25)
        #expect(!next.pump.iob.contains { $0.units == 0.5 })
        for _ in 0..<500 where try await second.rows(id)?.iob.count != 1 {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(try await second.rows(id)?.iob.map(\.units) == [1.25])
        await next.stop()
    }
}
