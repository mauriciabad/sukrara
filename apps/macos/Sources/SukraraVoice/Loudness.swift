// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Synchronization

/// Whether the microphone still hears a voice. How loud one is differs from Mac to Mac and from room to room, so it is measured
/// against the quietest and the loudest of the same sentence, as Android does. Nothing of the sound is kept but these two numbers.
nonisolated final class Loudness: Sendable {
    private struct Heard {
        var low = Float.infinity, high = -Float.infinity
        var voiceAt: ContinuousClock.Instant?
    }
    /// Decibels: quieter than this is silence in any room, and between a silence and a voice there is at least `apart`.
    private static let floor: Float = -60, apart: Float = 12
    private static let now: Duration = .seconds(1)
    private let sentence = Mutex(Heard())

    func begin() { sentence.withLock { $0 = Heard() } }

    func heard(_ level: Float?, at time: ContinuousClock.Instant = .now) {
        guard let level = level.map({ max($0, Self.floor) }) else { return }
        sentence.withLock { s in
            s.low = min(s.low, level)
            s.high = max(s.high, level)
            if s.high - s.low >= Self.apart, level >= (s.low + s.high) / 2 { s.voiceAt = time }
        }
    }

    /// nil = silence and voice weren't told apart in this sentence.
    func hearsVoice(at time: ContinuousClock.Instant = .now) -> Bool? {
        sentence.withLock { s in s.voiceAt.map { time - $0 < Self.now } }
    }
}
