// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// Every state of contracts/pump/synthetic.json through the hub's rules (Android's `SyntheticPumpTest` the same), and
/// the model's pump hub fed by it.
@Suite struct SyntheticPumpTests {
    typealias J = [String: Any]
    let doc: J = {
        let data = try! Data(contentsOf: Contracts.url("pump/synthetic.json"))
        return try! JSONSerialization.jsonObject(with: data) as! J
    }()
    var now: Int64 { (doc["now"] as! NSNumber).int64Value }
    var params: PumpParams {
        PumpParams(dayStartMin: doc["dayStartMin"] as! Int, zone: TimeZone(identifier: doc["zone"] as! String)!)
    }

    func check(_ name: String, _ kind: SyntheticPump.Kind, _ states: Set<String>, _ e: J) {
        let feed = PumpFeed(info: SyntheticPump.info(kind)).apply(
            SyntheticPump.day(now, kind: kind, states: states), now: now)
        let state = PumpState.of(now, feeds: [feed])
        guard let n = state.now(now, params: params) else {
            Issue.record("\(name): no PumpNow")
            return
        }
        let why = "\(name): " + SyntheticPump.describe(state, now: now, params: params)
        #expect(n.rate.flow.rawValue == e["flow"] as? String, "\(why)")
        #expect(n.overrides.first?.kind.rawValue == e["override"] as? String, "\(why)")
        #expect(n.link.rawValue == e["link"] as? String, "\(why)")
        switch e["rate"] {
        case is NSNull, nil: #expect(n.rate.uh == nil, "\(why)")
        case is String: #expect((n.rate.uh ?? 0) > 0, "\(why)")
        case let x as NSNumber: #expect(abs((n.rate.uh ?? -1) - x.doubleValue) < 1e-9, "\(why)")
        default: Issue.record("\(name): rate")
        }
        if let left = e["siteLeft"] as? Int {
            let site = state.parts.filter { $0.kind == .site }.max { $0.start < $1.start }!
            let got = PumpDays.left(
                start: site.start, lifeDays: site.lifeDays!, now: now, dayStartMin: params.dayStartMin,
                zone: params.zone)
            #expect(got == left, "\(why)")
        }
        if let alarm = e["alarm"] as? String { #expect(n.alarm?.kind.rawValue == alarm, "\(why)") }
        if let u = e["uncertain"] as? Bool { #expect(state.status?.uncertain == u, "\(why)") }
    }

    @Test func everyStateOfTheContractIsDrivenAndReadByTheHub() {
        let states = doc["states"] as! [J]
        #expect(states.map { $0["id"] as! String } == SyntheticPump.states)
        for s in states {
            let id = s["id"] as! String
            check(id, .pump, [id], s["expect"] as! J)
        }
        for c in doc["loop"] as! [J] {
            let ids = Set(c["states"] as! [String])
            check("loop \(ids.sorted())", .loop, ids, c["expect"] as! J)
        }
    }

    @Test func theMadeUpDayIsAHistoryForTheCharts() {
        let feed = PumpFeed(info: SyntheticPump.info(.pump)).apply(
            SyntheticPump.day(now, kind: .pump, states: []), now: now)
        let n = PumpState.of(now, feeds: [feed]).now(now, params: params)!
        #expect(feed.iob.count >= Int(SyntheticPump.days) * 288)
        #expect((0.3...1.0).contains(n.usual!))
        #expect(abs(n.full! - n.usual! * 2) < 1e-9)
        #expect(n.peak >= 2)
        #expect(feed.modes.contains { $0.kind == .less && $0.end != nil })
        #expect(feed.modes.contains { $0.kind == .pause && $0.end != nil })
        let starts = Set(feed.doses.filter { !$0.bolus }.map(\.t)).sorted()
        #expect(zip(starts, starts.dropFirst()).contains { $1 - $0 >= 20 * 60 })
        #expect(feed.doses.contains { $0.bolus })
        let loop = PumpFeed(info: SyntheticPump.info(.loop)).apply(
            SyntheticPump.day(now, kind: .loop, states: []), now: now)
        #expect(loop.iob.contains { $0.units < 0 })
        #expect(loop.intervals.contains { ($0.rate ?? 0) > 0 })
        #expect(loop.maxBasal == 3)
    }

    @Test func theEnvironmentSwitchNamesStatesAndAKind() {
        #expect(SyntheticPump(env: "bolus,set-late")?.states == ["bolus", "set-late"])
        #expect(SyntheticPump(env: "pause@loop")?.kind == .loop)
        #expect(SyntheticPump(env: "")?.states == [])
        #expect(SyntheticPump(env: "nonsense") == nil)
        #expect(SyntheticPump(env: "auto@watch") == nil)
    }

    /// The panel's one-time Alert sources tip (SPEC §2): only with a pump linked and no answer; closed = for good.
    @Test func theRingsTipAsksOnceWithAPumpLinked() {
        #expect(AppModel.ringsTip(offered: true, closed: false, linked: true, rings: []))
        #expect(!AppModel.ringsTip(offered: true, closed: false, linked: false, rings: []))
        #expect(!AppModel.ringsTip(offered: true, closed: true, linked: true, rings: []))
        #expect(!AppModel.ringsTip(offered: true, closed: false, linked: true, rings: [.sukrara]))
        #expect(!AppModel.ringsTip(offered: false, closed: false, linked: true, rings: []))
        #expect(!AppModel.ringsTip(offered: true, closed: false, linked: true, rings: nil))
    }

    /// The model's pump hub: a source attached feeds `pump`, the same id again replaces it, detached it goes. Offline:
    /// a plan with no service, a fake clock.
    @MainActor @Test func theModelsPumpHubFollowsItsSources() async {
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(now)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        #expect(model.pump == .none)
        let at = now
        model.attachPump(SyntheticPump(states: ["pause"], clock: { at }))
        for _ in 0..<500 where model.pump.status == nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.source?.id == SyntheticPump.id)
        #expect(model.pump.now(now, params: params)?.rate.flow == .paused)
        // the card's main slot takes the hub's pump (docs/54 G1)
        #expect(model.cardData.pump?.flow == .paused)
        model.attachPump(SyntheticPump(states: ["bolus"], clock: { at }))
        for _ in 0..<500 where model.pump.status?.bolus == nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.now(now, params: params)?.overrides.first?.kind == .bolus)
        #expect(model.cardData.pump?.bolus != nil)
        #expect(model.pump.attached == [SyntheticPump.id])
        model.detachPump(SyntheticPump.id)
        #expect(model.pump == .none)
        #expect(model.cardData.pump == nil)
        await model.stop()
    }

    /// The pump stores (docs/54 A3): the made-up day survives a restart. The first run stores what the pump sent and
    /// stops (as a quit: nothing detaches); the next run has the same day before any source speaks.
    @MainActor @Test func theDaySurvivesARestart() async throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: "sukrara-pump-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(now)))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let first = PumpFileStore(directory: dir, clock: clock)
        let model = AppModel(plan: plan, clock: clock, pumpStore: first)
        let at = now
        model.attachPump(SyntheticPump(states: ["pause", "set-late"], clock: { at }))
        for _ in 0..<500 where try await first.rows(SyntheticPump.id)?.status == nil {
            try? await Task.sleep(for: .milliseconds(10))
        }
        let before = model.pump
        #expect(before.now(now, params: params)?.rate.flow == .paused)
        await model.stop()

        let second = PumpFileStore(directory: dir, clock: clock)
        let next = AppModel(plan: plan, clock: clock, pumpStore: second)
        #expect(next.pump == .none)
        await next.openPump()
        #expect(next.pump == before)
        #expect(next.pump.iob.count == before.iob.count && !before.iob.isEmpty)
        // removed while only replayed: it leaves and doesn't come back
        next.detachPump(SyntheticPump.id)
        #expect(next.pump == .none)
        await next.stop()
        for _ in 0..<500 where try await !second.attached().isEmpty {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(try await PumpFileStore(directory: dir, clock: clock).attached().isEmpty)
    }
}
