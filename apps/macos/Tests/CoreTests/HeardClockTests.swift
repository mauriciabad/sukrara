// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraCore

/// contracts/sources/clock.json: this device's clock, put right by the readings that come from elsewhere (#396).
struct HeardClockTests {
    private struct Contract: Decodable { let cases: [Case] }
    private struct Case: Decodable {
        let name: String
        let steps: [Step]
    }
    /// One reading, or all of an answer.
    private struct Answer: Decodable {
        let times: [Double]
        init(from decoder: any Decoder) throws {
            let one = try decoder.singleValueContainer()
            times = try (try? one.decode([Double].self)) ?? [one.decode(Double.self)]
        }
    }
    private struct Step: Decodable {
        let m: Double
        let clock, stored, served, live, behind: Double?
        let heard: Answer?
        let forget, own: Bool?
        let now: Double
    }

    /// Minutes: `m` = the clock that never jumps and the right time, `off` = this device's clock less that.
    private final class Device: TimeSource {
        let at = Mutex((m: 0.0, off: 0.0))
        var now: Date { at.withLock { HeardClockTests.date($0.m + $0.off) } }
        var monotonic: TimeInterval? { at.withLock { $0.m * 60 } }
    }

    private static func date(_ min: Double) -> Date { Date(timeIntervalSince1970: 1_798_286_400 + min * 60) }

    @Test func contract() throws {
        for c in try JSONDecoder().decode(Contract.self, from: Data(contentsOf: Contracts.url("sources/clock.json")))
            .cases
        {
            let device = Device()
            let clock = HeardClock(device)
            for s in c.steps {
                device.at.withLock {
                    $0.m = s.m
                    $0.off = s.clock ?? $0.off
                }
                if s.forget == true { clock.forget() }
                if let own = s.own { clock.stamps(own: own) }
                if let t = s.stored { clock.stored(Self.date(t)) }
                if let t = s.served { clock.served(Self.date(t)) }
                if let answer = s.heard { clock.heard(answer: answer.times.map(Self.date)) }
                if let t = s.live { clock.heard(Self.date(t), live: true) }
                let now = (clock.now.timeIntervalSince1970 - 1_798_286_400) / 60
                #expect(abs(now - s.now) < 0.001, "\(c.name), minute \(s.m): now \(now), not \(s.now)")
                let behind = clock.behind.map { ($0 / 60 * 1000).rounded() / 1000 }
                #expect(behind == s.behind, "\(c.name), minute \(s.m): behind")
            }
        }
    }
}
