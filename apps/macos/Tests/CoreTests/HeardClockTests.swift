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
    fileprivate final class Device: TimeSource {
        let at = Mutex((m: 0.0, off: 0.0))
        var now: Date { at.withLock { HeardClockTests.date($0.m + $0.off) } }
        var monotonic: TimeInterval? { at.withLock { $0.m * 60 } }
    }

    fileprivate static func date(_ min: Double) -> Date { Date(timeIntervalSince1970: 1_798_286_400 + min * 60) }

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

    /// Bluetooth alone, the wearer's clock 12 min ahead for ten readings, then right: those ten are left out from the first right one on,
    /// what came before them and after stays, and nothing else moves.
    @Test func whatAClockAheadHadDatedIsLeftOut() {
        let d = Device(), clock = HeardClock(d)
        var ahead = TakenAhead(clock)
        let moved = (0..<14).map { m in d.hears(m, (3..<13).contains(m) ? 12 : 0, clock, &ahead) }
        #expect(moved == (0..<14).map { $0 == 13 })
        #expect(ahead.out == Set((3..<13).map { Self.date(Double($0 + 12)) }))
        let all = (0..<3).map { Double($0) } + (3..<13).map { Double($0 + 12) } + [13]
        #expect(ahead.shown(all.map { Reading(t: Self.date($0), mgdl: 100) }).map(\.t) == [0, 1, 2, 13].map(Self.date))
        // told again it stays out; another one at its time counts
        let again = ahead.took([Reading(t: Self.date(15), mgdl: 100)], clock)
        #expect(!again)
        d.at.withLock { $0.m = 15 }
        let another = ahead.took([Reading(t: Self.date(15), mgdl: 62)], clock)
        #expect(another)
        #expect(!ahead.out.contains(Self.date(15)))
    }

    /// This device's clock is behind and nobody but the wearer's phone says so. A message as late as that clock is behind passes for a
    /// right one of now (over 5 min), and what came before for wrong: the next one in time brings all back. A few minutes behind it
    /// changes nothing, and nothing is left out of a day of readings.
    @Test func aLateWordTakesNothingAwayForGood() {
        for behind in [3, 40] {
            let d = Device(), clock = HeardClock(d)
            var ahead = TakenAhead(clock)
            d.at.withLock { $0.off = Double(-behind) }
            for m in 0..<600 { _ = d.hears(m, 0, clock, &ahead) }
            #expect(ahead.out.isEmpty)
            _ = d.hears(600, -behind, clock, &ahead)
            if behind == 3 { #expect(ahead.out.isEmpty) }
            _ = d.hears(601, 0, clock, &ahead)
            #expect(ahead.out.isEmpty, "\(behind) min behind")
            // put right by hand: nothing goes either, a late one after it or not
            d.at.withLock { $0.off = 0 }
            _ = d.hears(605, -3, clock, &ahead)
            _ = d.hears(606, 0, clock, &ahead)
            #expect(ahead.out.isEmpty, "\(behind) min behind, then put right")
        }
    }

    /// Thousands of made-up days. **With this device's clock right** (the wearer's up to 5 min off, late and repeated messages, a server or
    /// none, a history, a clock moved ahead and back by hand) no reading is ever left out. With it behind by anything, only for as long
    /// as nobody has said the time since.
    @Test func noRightReadingIsLeftOut() {
        var dice = Dice(state: 396)
        for day in 0..<4000 {
            let d = Device(), clock = HeardClock(d)
            var ahead = TakenAhead(clock)
            let isRight = day.isMultiple(of: 2), hasServer = dice.roll(2) == 0
            let off = isRight ? Double(dice.roll(11) - 5) : 0
            if !isRight { d.at.withLock { $0.off = -Double(dice.roll(180)) } }
            _ = ahead.took((-300..<0).map { Reading(t: Self.date(Double($0 * 5)), mgdl: 100) }, clock)
            for m in 1...80 {
                d.at.withLock { $0.m = Double(m) }
                if hasServer, dice.roll(5) == 0 { clock.served(Self.date(Double(m))) }
                if !isRight, dice.roll(40) == 0 {
                    let by = dice.roll(2) == 0 ? 0 : -Double(dice.roll(180))
                    d.at.withLock { $0.off = by }
                }
                // set ahead by hand and back: right again before the next word
                if isRight, dice.roll(40) == 0 {
                    d.at.withLock { $0.off = 60 }
                    _ = ahead.took([], clock)
                    d.at.withLock { $0.off = 0 }
                }
                let late = dice.roll(4) == 0 ? dice.roll(60) : 0
                _ = d.hears(m, -late, clock, &ahead, dated: off)
                let isOut = !ahead.out.isEmpty
                if isRight { #expect(!isOut, "day \(day), minute \(m)") }
                if !isRight, late == 0 { #expect(!isOut, "day \(day), minute \(m): behind, and just told") }
            }
        }
    }

    private struct Dice {
        var state: UInt64
        mutating func roll(_ n: Int) -> Int {
            state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return Int(state >> 33) % n
        }
    }
}

extension HeardClockTests.Device {
    /// In minute `m` the wearer's phone sends a reading of `off` minutes from now by its clock (`dated`: how far that one is off).
    /// Whether others are left out than before.
    fileprivate func hears(
        _ m: Int, _ off: Int, _ clock: HeardClock, _ ahead: inout TakenAhead, dated: Double = 0
    ) -> Bool {
        at.withLock { $0.m = Double(m) }
        let t = HeardClockTests.date(Double(m + off) + dated)
        clock.heard(t, live: true)
        return ahead.took(t <= clock.now.addingTimeInterval(300) ? [Reading(t: t, mgdl: 100)] : [], clock)
    }
}
