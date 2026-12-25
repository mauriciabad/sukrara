// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

nonisolated extension TreatmentForm.Fields {
    /// `entry` as it is typed in the form.
    init(_ entry: Treatment, locale: Locale) {
        self.init(note: entry.n)
        switch entry.k {
        case .rapid: rapid = AmountText.of(entry.a, locale: locale)
        case .long: long = AmountText.of(entry.a, locale: locale)
        case .carbs: carbs = AmountText.grams(entry.a)
        case .note, .site: break
        }
    }

    /// `old` as the form has it now, at `t` (epoch s); nil = something is missing. A dose needs its amount, for a note
    /// alone doesn't stand for it; a note needs its words; a *Set changed* needs only its time.
    func changed(_ old: Treatment, at t: Int64) -> Treatment? {
        guard let entries else { return nil }
        var new = old
        new.t = t
        new.n = Treatment.truncated(note.trimmingCharacters(in: .whitespacesAndNewlines))
        switch old.k {
        case .rapid, .long, .carbs:
            guard let amount = entries.first(where: { $0.kind == old.k })?.amount else { return nil }
            new.a = amount
        case .note: if new.n.isEmpty { return nil }
        case .site: break
        }
        return new
    }
}
