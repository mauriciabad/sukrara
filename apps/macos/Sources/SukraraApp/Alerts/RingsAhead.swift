// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// A ring that comes at `at` if nothing new does.
struct RingAhead: Equatable {
    enum What: Equatable {
        case alert(AlertFiring, category: String)
        case sensorEnded(sure: Bool)
    }
    var at: Date
    var what: What
}

/// The alert rules played forward on a copy, as if no input ever came again. The iPhone needs it: iOS runs nothing of
/// Sukrara's at a time, it only rings what it was given before. No rule is here: the engine's own timer says when it
/// wants to look, and is given that moment.
enum RingsAhead {
    /// How far: a whole night with a dead app doesn't fall silent.
    static let horizon: TimeInterval = 12 * 3600
    /// iOS keeps 64 notifications to come; the rest is for whatever else waits there.
    static let most = 48
    /// The first ones as the rules have them; later ones at least `sparse` apart.
    static let dense = 20
    static let sparse: TimeInterval = 30 * 60

    /// The rules as they stand after one of those moments, and what they asked for.
    struct Step {
        var at: Date
        var engine: AlertEngine
        var effects: [AlertEffect]
        var ended: SensorEndedNotice
        var endedEffect: SensorEndedNotice.Effect?

        var rings: Bool {
            endedEffect == .ring || effects.contains { if case .fire = $0 { true } else { false } }
        }
    }

    /// What *Sensor ended* is judged by: `now` = that moment, `muteAllUntil` = Mute All's end then.
    struct Ended {
        var evaluate: (inout SensorEndedNotice, _ now: Date, _ muteAllUntil: Date?) -> SensorEndedNotice.Effect?
        var next: (SensorEndedNotice, _ now: Date, _ muteAllUntil: Date?) -> Date?
    }

    /// The moments from `now` on at which something shows, rings or goes, until `horizon`.
    static func steps(
        _ engine: AlertEngine, _ notice: SensorEndedNotice, ended: Ended, now: Date, monotonic: TimeInterval?
    ) -> [Step] {
        var engine = engine
        var notice = notice
        var t = now
        var steps: [Step] = []
        var rings = 0
        // the bound only guards against a rule that would ask for ever
        for _ in 0..<2_000 {
            let next = [engine.nextCheck(after: t), ended.next(notice, t, engine.muteAllEnd(at: t))]
                .compactMap { $0 }.filter { $0 > t }.min()
            guard let next, next <= now.addingTimeInterval(horizon) else { break }
            t = next
            // the same ring planned again has the same firing id
            var numbers = SeededNumbers(t)
            let effects = engine.handle(
                .tick, at: t, monotonic: monotonic.map { $0 + t.timeIntervalSince(now) }, using: &numbers
            ).filter { if case .schedule = $0 { false } else { true } }
            let effect = ended.evaluate(&notice, t, engine.muteAllEnd(at: t))
            guard !effects.isEmpty || effect != nil else { continue }
            let step = Step(at: t, engine: engine, effects: effects, ended: notice, endedEffect: effect)
            steps.append(step)
            if step.rings { rings += 1 }
            if rings >= 200 { break }
        }
        return steps
    }

    /// Those iOS is given: every one at first, then thinner, never more than `most`.
    static func thinned(_ rings: [RingAhead]) -> [RingAhead] {
        var kept: [RingAhead] = []
        for (i, ring) in rings.enumerated() where kept.count < most {
            let close = kept.last.map { ring.at.timeIntervalSince($0.at) < sparse } ?? false
            if i < dense || !close || ring.what.isSensorEnded { kept.append(ring) }
        }
        return kept
    }
}

extension RingAhead.What {
    fileprivate var isSensorEnded: Bool { if case .sensorEnded = self { true } else { false } }
}

extension AlertEffect {
    /// The alert it shows, rings or ends (nil = none).
    var group: AlertGroup? {
        switch self {
        case .fire(let f), .clear(let f), .resume(let f), .show(let f): f.kind.group
        case .back, .schedule: nil
        }
    }
}

/// Numbers that are the same for the same moment (SplitMix64).
struct SeededNumbers: RandomNumberGenerator {
    private var state: UInt64

    init(_ t: Date) { state = UInt64(bitPattern: Int64(t.timeIntervalSince1970)) }

    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
}
