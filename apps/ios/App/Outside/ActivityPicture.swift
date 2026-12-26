// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What the Live Activity shows of the card, and until when that is right. nil = nothing worth a place on the Lock Screen.
///
/// iOS lets one start only with Sukrara on the screen: one that ended while a new sensor warms up, or has not said its first
/// value yet, would leave the Lock Screen without glucose until somebody opens Sukrara. So it goes on, and says when there
/// will be glucose.
nonisolated struct ActivityPicture: Equatable, Sendable {
    /// The reading's time; without one of this sensor, the card's.
    let at: Date
    /// iOS draws it once more then: the value is old, or the warm-up over.
    let stale: Date?
    /// Worth a new one. One that is there goes on in any case.
    let starts: Bool

    /// `isFirst`: a sensor was scanned and its first reading is on its way. One that starts now, with Sukrara on the screen,
    /// shows it by itself then.
    init?(_ card: CardData, isFirst: Bool = false) {
        let phase = card.sensor.map {
            SensorTiming.phase(
                start: $0.start, warmupEnd: $0.warmupEnd, end: $0.end, latest: card.latest?.t, now: card.now,
                endedAt: $0.endedAt, sourceStart: $0.sourceStart)
        }
        if phase == .warming, let ready = card.sensor?.warmupEnd {
            at = Date(timeIntervalSince1970: card.now)
            stale = card.now < ready ? Date(timeIntervalSince1970: ready) : nil
            starts = true
        } else if let latest = card.latest {
            at = Date(timeIntervalSince1970: latest.t)
            // from then on the value is no longer now's: the widget draws it struck through, with its time
            stale = at.addingTimeInterval(latest.stale ?? 300)
            starts = true
        } else if phase == .active || phase == nil && isFirst {
            (at, stale, starts) = (Date(timeIntervalSince1970: card.now), nil, isFirst)
        } else {
            return nil
        }
    }
}
