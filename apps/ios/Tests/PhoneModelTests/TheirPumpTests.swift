// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// A followed person's pump alarms (SPEC §8): each rings here once, and *Their Pump* turns it off by its kind.
struct TheirPumpTests {
    private func world() async -> LiveWorld {
        let world = LiveWorld(at: Date(timeIntervalSince1970: 1_800_003_600))
        await world.start(SourceFacts(person: .theirs, kind: .sukrara), "ana")
        await world.tell(.link(LinkFacts(state: .following)))
        await world.reading(110)
        return world
    }

    private func alarms(_ kinds: [AlarmKind], _ world: LiveWorld) throws -> SourceNews {
        let now = Int64(world.clock.now.timeIntervalSince1970)
        var newest = PumpUpdate(status: PumpStatus(t: now))
        newest.alarms = kinds.map { PumpAlarm(kind: $0, code: $0.rawValue, t: 1_800_003_600) }
        return .pumpAlarms(try #require(PumpAlarmsNow.of(newest, info: CareLinkPumpMap.info)))
    }

    private func rang(_ world: LiveWorld) -> [String] { world.notifier.rang.filter { $0.hasPrefix("pump") } }

    @Test func anAlarmOfTheirPumpRingsOnceAndGoesWithItsSwitch() async throws {
        let world = await world()
        await world.tell(try alarms([.deliveryStopped], world))
        #expect(rang(world) == ["pump_stopped"])
        await world.pass(minutes: 1)
        await world.tell(try alarms([.deliveryStopped], world))
        #expect(rang(world) == ["pump_stopped"], "once, as long as it stays open")

        world.notifier.clearLines()
        var rules = world.logic.own
        rules.pump.remove(.stopped)
        _ = await world.logic.set(alerts: rules)
        #expect(world.notifier.lines.contains("-pump_stopped"))
        await world.pass(minutes: 1)
        await world.tell(try alarms([.deliveryStopped, .occlusion], world))
        #expect(rang(world) == ["pump_blocked"], "the other kinds stay on")
    }

    /// What stops no insulin is off until somebody turns it on, as on Android.
    @Test func onlyWhatStopsInsulinRingsByItself() async throws {
        let world = await world()
        await world.tell(try alarms([.insulinLow, .batteryLow, .automationExit, .bgRequired], world))
        #expect(rang(world).isEmpty)
        #expect(PumpText.alarms(world.logic.own) == "3 of 7")
        var none = world.logic.own
        none.pump = []
        #expect(PumpText.alarms(none) == "Off")
    }
}
