// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraGraph

/// The card's badge decides the warm-up with THE rule (contracts/sensor/life.json), as the alerts do.
@Suite struct GraphSensorTimingTests {
    @Test func badgeWarmsUpLikeTheAlerts() throws {
        let now: TimeInterval = 1_800_000_000
        let f = try SensorTimingFixture.load(now: now)
        for c in f.cases {
            let info = SensorInfo(start: c.start, end: c.start + SensorTiming.defaultWear, warmupEnd: c.warmupEnd)
            #expect(SensorLife.warming(info, latest: c.latest, now: now) == c.warming, "\(c.name)")
        }
    }

    /// Past its end while its readings come, ended once they stopped (`phases`), whatever the sensor's source.
    @Test func badgeEndsWhenTheReadingsStop() throws {
        let now: TimeInterval = 1_800_000_000
        for c in try SensorTimingFixture.load(now: now).phases {
            let info = SensorInfo(
                start: c.start, end: c.end, warmupEnd: c.warmupEnd, endedAt: c.said, sourceStart: c.sourceStart,
                shownUntil: c.shown)
            let look = try #require(SensorBadge.look(info, now: now, latest: c.latest, words: .en))
            #expect(look.pastEnd == (c.phase == "past_end"), "\(c.name)")
            #expect(look.ended == (c.phase == "ended"), "\(c.name)")
            #expect((look.warmup != nil) == (c.phase == "warming"), "\(c.name)")
        }
    }
}
