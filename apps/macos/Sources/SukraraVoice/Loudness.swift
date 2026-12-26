// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization

/// Whether the microphone still hears a voice. How loud one is differs from Mac to Mac and from room to room, so it is measured
/// against the quietest and the loudest of the same sentence, as Android does. Nothing of the sound is kept but these numbers.
nonisolated final class Loudness: Sendable {
    private struct Heard {
        var low = Float.infinity, high = -Float.infinity
        var voiceAt: ContinuousClock.Instant?, soundAt: ContinuousClock.Instant?
        /// What came since the last look: the power, and for how long.
        var power: Float = 0, lasted = 0.0
        /// Seconds of nothing but zeros. `isGated`: sound came again after them, so the microphone takes the noise out: they are its silence.
        var zeros = 0.0, isGated = false
    }
    /// Decibels: `nothing` is a microphone that gives no sound yet, quieter than `floor` is silence in any room, and between a
    /// silence and a voice there is at least `apart`.
    private static let nothing: Float = -85, floor: Float = -60, apart: Float = 8
    /// Its words come up to a second after a voice. A microphone without a sound for `dead` (the battery of a headset) hears nothing.
    private static let now: Duration = .seconds(2), dead = 0.5
    /// Seconds looked at together: a room's noise goes up and down by some decibels from one buffer to the next, as a voice does.
    private static let piece = 0.1
    private let sentence = Mutex(Heard())

    func begin() { sentence.withLock { $0 = Heard() } }

    /// `lasting`: how long the buffer is, in seconds.
    func heard(_ level: Float?, lasting: Double, at time: ContinuousClock.Instant = .now) {
        guard let level else { return }
        sentence.withLock { s in
            if level <= Self.nothing {
                s.zeros += lasting
                guard s.isGated else { return }
            } else {
                if s.zeros >= Self.dead { s.isGated = true }
                s.zeros = 0
            }
            s.soundAt = time
            s.power += pow(10, level / 10) * Float(lasting)
            s.lasted += lasting
            guard s.lasted >= Self.piece else { return }
            let loud = max(10 * log10(s.power / Float(s.lasted)), Self.floor)
            (s.power, s.lasted) = (0, 0)
            s.low = min(s.low, loud)
            s.high = max(s.high, loud)
            guard s.high - s.low >= Self.apart else { return }
            // told apart by the first silence after it: the voice was there until now
            if loud >= s.low + (s.high - s.low) / 3 || s.voiceAt == nil { s.voiceAt = time }
        }
    }

    /// nil = silence and voice weren't told apart in this sentence, or nothing is heard any more.
    func hearsVoice(at time: ContinuousClock.Instant = .now) -> Bool? {
        sentence.withLock { s in
            guard let sound = s.soundAt, time - sound < .seconds(Self.dead) else { return nil }
            return s.voiceAt.map { time - $0 < Self.now }
        }
    }
}
