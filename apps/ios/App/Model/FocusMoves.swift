// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// Whether it is a person who moves VoiceOver through Sukrara (contracts/alerts/SPEC.md §4, *The iPhone's exception*). iOS says
/// that its focus went elsewhere, not who moved it, and VoiceOver moves it by itself too: when Sukrara comes to the front, and when
/// what it was on goes, with a new reading or an alert that begins. Those moves come right after it and all at once. So somebody is
/// there once it moved twice, at least a second apart and not much more than some seconds, with nothing new on the screen
/// meanwhile or shortly before. In doubt nobody is, and the followers are told.
nonisolated struct FocusMoves: Equatable, Sendable {
    /// How long VoiceOver may still move by itself after something new.
    static let settles = 2.0
    /// What comes closer together has one cause.
    static let apart = 1.0
    static let together = 15.0

    private var from: Double?
    private var first: Double?

    /// Sukrara came to the front, or shows something new. Seconds of a clock that nobody sets; nil = it can't be told now.
    mutating func changed(at time: Double?) { (from, first) = (time.map { $0 + Self.settles }, nil) }

    /// VoiceOver is on something else now; true = a person moved it.
    mutating func moved(at time: Double?) -> Bool {
        guard let time, let from, time >= from else { return false }
        guard let first, time - first <= Self.together else {
            first = time
            return false
        }
        return time - first >= Self.apart
    }
}
