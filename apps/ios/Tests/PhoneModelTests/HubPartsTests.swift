// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// What the packages' parts are told by the hub, and when.
struct HubPartsTests {
    private final class Probe: HubPart {
        private(set) var told: [String] = []
        func begin() async { told.append("begin") }
        func heard(_ fact: Fact) {
            switch fact {
            case .ready: told.append("ready")
            case .readings(let all) where !all.isEmpty: told.append("readings")
            default: break
            }
        }
        func added(_ readings: [Reading]) { told.append("added \(readings.count)") }
        func cameToFront() { told.append("front") }
        func woken() async { told.append("woken") }
        func wentAway() async { told.append("away") }
    }

    @Test func aPartBeginsFirstAndHearsAllThatWasToldBefore() async {
        let (world, probe) = (LiveWorld(), Probe())
        world.logic.parts.all = [probe]
        await world.start()
        #expect(probe.told.first == "begin" && probe.told.contains("ready") && probe.told.contains("front"))
        await world.reading(100)
        #expect(probe.told.suffix(2) == ["readings", "added 1"])
        await world.logic.wake(atMost: 0)
        await world.logic.wentAway()
        #expect(probe.told.suffix(2) == ["woken", "away"])
    }

    /// Its file can't be read, or it asks somebody who doesn't answer: the sensor is read all the same, and a very low rings.
    @Test func aPartThatNeverBeginsDoesntKeepTheSensorWaiting() async {
        final class Stuck: HubPart { func begin() async { try? await Task.sleep(for: .seconds(600)) } }
        let world = LiveWorld()
        let probe = Probe()
        world.logic.parts.all = [Stuck(), probe]
        world.logic.partsPatience = 2
        await world.start()
        await world.reading(50)
        #expect(probe.told.first == "begin" && probe.told.last == "added 1", "\(probe.told)")
        #expect(world.seen.alerts.active.map(\.kind) == [.veryLow])
    }

    @Test func onlyOnesOwnGlucoseGoesOut() async {
        let own = LiveWorld()
        #expect(!own.logic.goesOut)
        await own.start()
        #expect(own.logic.goesOut)
        let followed = LiveWorld()
        await followed.start(SourceFacts(person: .theirs, kind: .sukrara), "ana")
        #expect(!followed.logic.goesOut)
    }
}
