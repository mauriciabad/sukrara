// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// The iPhone restarted, and nobody has unlocked it: nothing is read, and somebody has to know.
@Suite struct RunningLockedStartTests {
    private struct World {
        let clock = FakeClock(steady: true)
        let ios: MadeUpIOS
        let paths = SukraraPaths(
            home: .temporaryDirectory.appending(path: "locked-\(UUID().uuidString)", directoryHint: .isDirectory))

        init() { ios = MadeUpIOS(clock) }

        /// Another run of the app.
        var run: LockedStart { LockedStart(paths: paths, system: ios, clock: clock) }

        func facts(_ edit: (inout OutsideFacts) -> Void = { _ in }) -> OutsideFacts {
            var facts = OutsideFacts()
            let t = clock.now.timeIntervalSince1970
            facts.ownSensor = true
            facts.newest = Reading(t: clock.now, mgdl: 83)
            facts.glucose = GlucoseFacts(whose: .yours, name: "Alex", history: "sensor-own")
            facts.sensor = SensorInfo(start: t - 86_400, end: t + 86_400, warmupEnd: t - 80_000)
            edit(&facts)
            return facts
        }

        func pass(_ seconds: Double) {
            clock.advance(by: seconds)
            ios.pass()
        }
    }

    @Test func itIsSaidOncePerRestartWithoutASoundAndGoesWithTheUnlock() {
        let world = World()
        world.run.stands(world.facts())
        // iOS starts it for every call of the sensor
        for _ in 0..<3 {
            world.run.startedLocked()
            world.pass(60)
        }
        let note = world.ios.delivered[LockedStart.id]
        #expect(note?.title == "Unlock your iPhone to get readings again")
        #expect(note?.sound == nil && note?.interruptionLevel == .passive && world.ios.sounded.isEmpty)
        #expect(world.ios.asked.count { $0.contains(LockedStart.id) } == 1)

        let line = world.run.unlocked()
        #expect(line?.contains("3 ×") == true)
        #expect(world.ios.delivered.isEmpty)
        #expect(world.run.unlocked() == nil)
        // the next restart says it again
        world.run.startedLocked()
        world.pass(2)
        #expect(world.ios.delivered[LockedStart.id] != nil)
    }

    /// Nobody waits for readings that wouldn't come anyway. The start is written down all the same.
    @Test func onlyWhereASensorIsReadAndMayRing() {
        let edits: [(inout OutsideFacts) -> Void] = [
            { $0.ownSensor = false }, { $0.sensor = nil }, { $0.sensor?.endedAt = 1 }, { $0.alerts.rules.on = false },
        ]
        for edit in edits {
            let world = World()
            world.run.stands(world.facts())
            world.run.stands(world.facts(edit))
            world.run.startedLocked()
            world.pass(5)
            #expect(world.ios.delivered.isEmpty && world.ios.toCome.isEmpty)
            #expect(world.run.unlocked() != nil)
        }
        // never set up
        let world = World()
        world.run.startedLocked()
        world.pass(5)
        #expect(world.ios.delivered.isEmpty)
    }

    /// The one file anybody could read who has the iPhone: nothing of the person is in it.
    @Test func theReadableFileHasNoGlucoseAndNoName() throws {
        let world = World()
        world.run.stands(world.facts())
        world.run.startedLocked()
        let data = try Data(contentsOf: world.paths.appSupport.appending(path: "before-unlock.json"))
        let stored = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        #expect(Set(stored.keys) == ["isCountedOn", "isSaid", "starts"])
        #expect((stored["starts"] as? [Any])?.count == 1)
    }
}
