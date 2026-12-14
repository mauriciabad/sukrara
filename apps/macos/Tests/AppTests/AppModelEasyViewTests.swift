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
}
