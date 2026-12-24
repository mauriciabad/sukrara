// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

@testable import SukraraGraph

/// Made-up moments: the readings, the pump or none, the unit. Nobody's data.
struct Scene {
    var name: String
    /// (minutes ago, mg/dL), newest last.
    var knots: [(Double, Double)]
    /// The newest reading's trend, mg/dL a minute; nil = none.
    var rate: Double?
    /// How old the newest reading is, minutes.
    var age = 0.5
    var pump = true
    var unit = GlucoseUnit.mgdl
    var state: PumpCard.State? = nil
    /// Minutes between readings: 1 (Libre 3) or 5 (Dexcom, a pump).
    var every = 1.0
    /// A sensor that is warming up / has ended.
    var sensor: SensorInfo? = nil
    var empty = false
    /// The pump's rate under its active insulin.
    var showRate = false

    /// 22 December 2026, 6:47 PM.
    static let now: TimeInterval = {
        var c = DateComponents()
        (c.year, c.month, c.day, c.hour, c.minute, c.second) = (2026, 12, 22, 18, 47, 0)
        return Calendar.current.date(from: c)!.timeIntervalSince1970
    }()

    /// Monotone cubic through the knots, with a sensor's small noise.
    private func value(_ ago: Double) -> Double {
        let k = knots.sorted { $0.0 > $1.0 }
        guard ago < k[0].0 else { return k[0].1 }
        guard ago > k[k.count - 1].0 else { return k[k.count - 1].1 }
        let i = k.indices.dropLast().first { k[$0].0 >= ago && k[$0 + 1].0 <= ago }!
        func slope(_ j: Int) -> Double {
            if j == k.count - 1 { return rate ?? 0 }
            guard j > 0 else { return 0 }
            let a = (k[j].1 - k[j - 1].1) / (k[j - 1].0 - k[j].0), b = (k[j + 1].1 - k[j].1) / (k[j].0 - k[j + 1].0)
            return a * b <= 0 ? 0 : 2 * a * b / (a + b)
        }
        let h = k[i].0 - k[i + 1].0, t = (k[i].0 - ago) / h
        let (y0, y1, m0, m1) = (k[i].1, k[i + 1].1, slope(i) * h, slope(i + 1) * h)
        let (t2, t3) = (t * t, t * t * t)
        let v = (2 * t3 - 3 * t2 + 1) * y0 + (t3 - 2 * t2 + t) * m0 + (3 * t2 - 2 * t3) * y1 + (t3 - t2) * m1
        return v + (ago > 1 ? 1.1 * sin(ago / 5.3) + 0.7 * sin(ago / 2.1) : 0)
    }

    var data: CardData {
        var out: [GraphReading] = []
        var ago = 13 * 60.0
        while ago >= 0 {
            out.append(
                GraphReading(
                    t: Self.now - (ago + age) * 60, v: value(ago).rounded(), rate: ago == 0 ? rate : nil,
                    band: ago == 0 ? rate.map(TrendRate.plainBand) : nil))
            ago -= every
        }
        let t = Int64(Self.now)
        var card = PumpCard(t: t - 60, iob: 1.2, rate: 0.85, usual: 0.8, peak: 6)
        if let state { card.states = [state]; if state.kind == .stopped { (card.rate, card.flow) = (0, .stopped) } }
        return CardData(readings: empty ? [] : out, sensor: sensor, now: Self.now, pump: pump ? card : nil)
    }

    /// Time in range over the metric's window (made up; the real app counts it from its history).
    static func metrics(_ spec: RingSpec, _ b: Bands) -> GlucoseMetrics {
        let week = TimeInRange(
            veryLow: 0.004, low: 0.026, tight: 0.52, target: 0.22, high: 0.18, veryHigh: 0.05, coverage: 0.97)
        let month = TimeInRange(
            veryLow: 0.006, low: 0.034, tight: 0.48, target: 0.20, high: 0.21, veryHigh: 0.07, coverage: 0.95)
        return GlucoseMetrics(tir: spec.window > 10 * 86400 ? month : week, mean: 141, sd: 45, readings: 9000)
    }

    static let day: [(Double, Double)] = [
        (780, 118), (700, 96), (640, 104), (590, 168), (545, 190), (480, 142), (400, 108), (350, 88), (300, 102),
    ]
    static let meal = Scene(
        name: "in-range",
        knots: day + [(240, 112), (190, 106), (160, 118), (120, 172), (92, 186), (60, 158), (32, 126), (16, 115), (0, 124)],
        rate: 0.9)
    static let low = Scene(
        name: "low", knots: day + [(240, 122), (180, 150), (140, 168), (95, 142), (55, 105), (28, 82), (0, 62)], rate: -0.8)
    static let veryLow = Scene(
        name: "very-low", knots: day + [(240, 122), (180, 134), (130, 128), (80, 104), (40, 78), (15, 58), (0, 48)],
        rate: -0.7)
    static let high = Scene(
        name: "high", knots: day + [(240, 110), (180, 104), (130, 112), (85, 142), (45, 182), (18, 204), (0, 214)],
        rate: 0.5)
    static let veryHigh = Scene(
        name: "very-high", knots: day + [(240, 112), (180, 108), (110, 118), (65, 160), (35, 222), (14, 263), (0, 288)],
        rate: 3.2)
    static var old: Scene { var s = meal; s.name = "old"; s.age = 11; return s }
    static var late: Scene { var s = meal; s.name = "late"; s.age = 3; return s }
    static var gone: Scene { var s = meal; s.name = "gone"; s.age = 34; return s }
    static var none: Scene { var s = meal; s.name = "none"; s.empty = true; return s }
    static var mmol: Scene {
        var s = high
        (s.name, s.unit) = ("mmol", .mmol)
        s.knots[s.knots.count - 1] = (0, 187)
        s.knots[s.knots.count - 2] = (18, 180)
        s.knots[s.knots.count - 3] = (45, 160)
        return s
    }
    static var noPump: Scene { var s = meal; s.name = "no-pump"; s.pump = false; return s }
    static var fast: Scene {
        var s = veryHigh
        s.name = "three-digits-double-down"
        s.knots = day + [(240, 122), (180, 160), (130, 232), (85, 262), (50, 240), (25, 192), (0, 118)]
        s.rate = -3.3
        return s
    }
    static var stopped: Scene {
        var s = high
        s.name = "pump-stopped"
        s.state = PumpCard.State(.stopped, since: Int64(now) - 900)
        return s
    }
    static var warmup: Scene {
        var s = meal
        s.name = "warm-up"
        s.age = 95
        s.sensor = SensorInfo(start: now - 1200, end: now + 14 * 86400, warmupEnd: now + 2400)
        return s
    }
    static var withRate: Scene { var s = meal; s.name = "rate"; s.showRate = true; return s }
    static let states = [
        veryLow, low, meal, high, veryHigh, late, old, gone, mmol, fast, noPump, withRate, stopped, warmup, none,
    ]
}
