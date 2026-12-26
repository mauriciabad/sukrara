// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

extension CardData {
    /// The card of this iPhone's glucose at `now`, on home and everywhere outside.
    static func of(
        readings: [GraphReading], treatments: [Treatment], sensor: SensorInfo?, alerts: CardAlerts, why: WhyFacts,
        pump: PumpState, now: Date
    ) -> CardData {
        CardData(
            readings: readings,
            marks: marks(treatments),
            sensor: sensor, alerts: alerts, now: now.timeIntervalSince1970,
            pause: why.state == .maintenance ? CardPause(until: why.until?.timeIntervalSince1970) : nil,
            pump: PumpCard.of(pump, now: Int64(now.timeIntervalSince1970)))
    }

    static func marks(_ treatments: [Treatment]) -> [GraphMark] {
        treatments.map { GraphMark(t: TimeInterval($0.t), k: $0.k.rawValue, a: $0.a, n: $0.n, id: $0.id) }
    }
}
