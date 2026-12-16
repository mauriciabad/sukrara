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

    nonisolated static func info(_ model: String = "minimed_780g") -> PumpSourceInfo {
        PumpSourceInfo(
            id: FollowerPumpFeed.sourceId, model: model, algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: false, sendsIob: true, sendsMinus: false, sendsMax: true,
                liveBolus: true),
            rank: .sukrara, everyS: 300, delayS: 90)
    }

    nonisolated static func update(_ t: Int64, iob: Double, model: String = "minimed_780g") -> PumpUpdate {
        PumpUpdate(
            status: PumpStatus(t: t, model: model, iob: PumpIob(units: iob, counts: .bolus, t: t)),
            iob: [IobPoint(t: t, units: iob)])
    }

    /// Another wearer followed next, and a wearer whose older version shared a pump that wasn't theirs: neither's rows
    /// are in the pump that shows, or in the stores, with another source's rows around.
    @Test func theNextPumpStartsClean() async throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: "sukrara-follow-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(now)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let store = PumpFileStore(directory: dir, clock: clock)
        let id = FollowerPumpFeed.sourceId
        try await store.attach(EasyViewPumpMap.info)
        let model = AppModel(plan: plan, clock: clock, pumpStore: store)
        await model.openPump()

        func shows(_ units: Double) async {
            for _ in 0..<500 where model.pump.status?.iob?.units != units {
                try? await Task.sleep(for: .milliseconds(10))
            }
            #expect(model.pump.status?.iob?.units == units)
            #expect(model.pump.iob.map(\.units) == [units])
        }
        model.apply(pump: .source(Self.info(), Self.update(now - 600, iob: 2.4)))
        await shows(2.4)
        model.apply(pump: .forget)
        #expect(model.pump == .none)
        model.apply(pump: .source(Self.info(), Self.update(now - 300, iob: 0.4)))
        await shows(0.4)
        // the same wearer, another pump
        model.apply(pump: .detach)
        model.apply(pump: .source(Self.info("omnipod_dash"), Self.update(now - 60, iob: 1.1, model: "omnipod_dash")))
        await shows(1.1)
        for _ in 0..<500 where try await store.rows(id)?.iob.count != 1 {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(try await store.rows(id)?.iob.map(\.units) == [1.1])
        await model.stop()
    }

    /// The follow's pump leaves with the follow as the source, at once.
    @Test func anotherSourceTakesTheFollowedPumpOff() async {
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(now)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        model.apply(pump: .source(Self.info(), Self.update(now - 60, iob: 2.4)))
        for _ in 0..<500 where model.pump.status == nil { try? await Task.sleep(for: .milliseconds(10)) }
        model.sourceKind = .libreLinkUp
        #expect(model.pump == .none)
        #expect(model.cardData.pump == nil)
        await model.stop()
    }
}
