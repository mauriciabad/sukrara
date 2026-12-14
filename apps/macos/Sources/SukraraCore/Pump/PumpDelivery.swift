// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A temp basal record in Nightscout's `Temp Basal` shape: `percent` is Nightscout's change from the scheduled basal
/// (−30 = 70 %), `suspend` a record that says it is a suspend (Loop's).
public struct TempRecord: Hashable, Sendable {
    public var t: Int64
    public var durationMin: Double
    public var absolute: Double?
    public var percent: Double?
    public var suspend: Bool

    public init(t: Int64, durationMin: Double, absolute: Double? = nil, percent: Double? = nil, suspend: Bool = false) {
        self.t = t
        self.durationMin = durationMin
        self.absolute = absolute
        self.percent = percent
        self.suspend = suspend
    }
}

/// Temp basal records → delivery intervals, the reading traps (contracts/pump/README.md "Reading traps";
/// cases/delivery.json; Android's PumpDelivery the same).
public enum PumpDelivery {
    /// `scheduled`: the profile's basal (u/h, nil = unknown). Records in any order; the newest may still run at `now`.
    public static func fromTemps(_ records: [TempRecord], scheduled: Double?, now: Int64) -> [DeliveryInterval] {
        let sorted = records.sorted { $0.t < $1.t }
        var out: [DeliveryInterval] = []
        for (i, r) in sorted.enumerated() {
            let next = i + 1 < sorted.count ? sorted[i + 1].t : nil
            if r.durationMin <= 0 {
                // a cancel: back to scheduled, not 0 u/h
                out.append(DeliveryInterval(kind: .scheduled, start: r.t, end: next, rate: scheduled))
                continue
            }
            let expectedEnd = r.t + Int64((r.durationMin * 60).rounded())
            let end: Int64? =
                if let next, next <= expectedEnd { next } else if expectedEnd <= now { expectedEnd } else { nil }
            let rate = r.absolute ?? r.percent.flatMap { p in scheduled.map { $0 * (100 + p) / 100 } }
            if r.suspend {
                out.append(
                    DeliveryInterval(
                        kind: .suspended, start: r.t, end: end, expectedEnd: expectedEnd, rate: 0, why: .person))
            } else {
                out.append(
                    DeliveryInterval(
                        kind: .temp, start: r.t, end: end, expectedEnd: expectedEnd, rate: rate,
                        percent: r.percent.map { 100 + $0 }))
            }
            if end == expectedEnd && (next.map { $0 > expectedEnd } ?? true) {
                out.append(DeliveryInterval(kind: .scheduled, start: expectedEnd, end: next, rate: scheduled))
            }
        }
        return out
    }
}
