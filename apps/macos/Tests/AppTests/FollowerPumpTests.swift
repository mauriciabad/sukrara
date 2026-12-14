// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// The follow's pump in the model's hub (PROTOCOL-v2 "Pump"): the wearer's pump card on this Mac, its source gone
/// with the wearer's pump. Offline: a plan with no service, a fake clock.
@MainActor struct FollowerPumpTests {
    let now: Int64 = 1_797_249_600

    @Test func theWearersPumpCardComesThroughTheFollow() async {
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(now)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        let info = PumpSourceInfo(
            id: FollowerPumpFeed.sourceId, model: "minimed_780g", algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: false, sendsIob: true, sendsMinus: false, sendsMax: true,
                liveBolus: true),
            rank: .sukrara, everyS: 300, delayS: 90)
        let status = PumpStatus(
            t: now - 60, model: "minimed_780g", algorithm: .pump,
            automation: PumpAutomation(state: .automatic, t: now - 60),
            iob: PumpIob(units: 2.4, counts: .bolus, t: now - 60), usual: 0.8, peak: 4)
        model.apply(pump: .source(info, PumpUpdate(status: status)))
        for _ in 0..<500 where model.pump.status == nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.source?.id == FollowerPumpFeed.sourceId)
        #expect(model.pump.now(now)?.usual == 0.8)
        #expect(model.cardData.pump?.iob == 2.4)
        // a newer status through the same source
        var newer = status
        newer.t = now
        newer.iob = PumpIob(units: 3.1, counts: .bolus, t: now)
        model.apply(pump: .update(PumpUpdate(status: newer)))
        for _ in 0..<500 where model.pump.status?.t != now { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.cardData.pump?.iob == 3.1)
        // the wearer has no pump any more
        model.apply(pump: .detach)
        #expect(model.pump == .none)
        #expect(model.cardData.pump == nil)
        await model.stop()
    }
}
