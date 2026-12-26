// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Synchronization

/// Whether the microphone still hears a voice. How loud one is differs from Mac to Mac and from room to room, so it is measured
/// against the quietest and the loudest of the same sentence, as Android does. Nothing of the sound is kept but these two numbers.
nonisolated final class Loudness: Sendable {
    private struct Heard {
        var low = Float.infinity, high = -Float.infinity
        var voiceAt: ContinuousClock.Instant?, soundAt: ContinuousClock.Instant?
    }
    /// Decibels: `nothing` is a microphone that gives no sound yet, quieter than `floor` is silence in any room, and between a
    /// silence and a voice there is at least `apart`.
    private static let nothing: Float = -85, floor: Float = -60, apart: Float = 8
    /// Its words come up to a second after a voice. A microphone without a sound for `dead` (the battery of a headset) hears nothing.
    private static let now: Duration = .seconds(2), dead: Duration = .milliseconds(500)
    private let sentence = Mutex(Heard())

    func begin() { sentence.withLock { $0 = Heard() } }

    func heard(_ level: Float?, at time: ContinuousClock.Instant = .now) {
        guard let level, level > Self.nothing else { return }
        let loud = max(level, Self.floor)
        sentence.withLock { s in
            s.low = min(s.low, loud)
            s.high = max(s.high, loud)
            s.soundAt = time
            if s.high - s.low >= Self.apart, loud >= s.low + (s.high - s.low) / 3 { s.voiceAt = time }
        }
    }

    /// nil = silence and voice weren't told apart in this sentence, or nothing is heard any more.
    func hearsVoice(at time: ContinuousClock.Instant = .now) -> Bool? {
        sentence.withLock { s in
            guard let sound = s.soundAt, time - sound < Self.dead else { return nil }
            return s.voiceAt.map { time - $0 < Self.now }
        }
    }
}
