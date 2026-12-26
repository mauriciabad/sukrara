// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// *Already Logged by Your Pen?*: every injection of a pen that insulin typed now could be. Which one it is only the person knows.
struct PenDoubles: Equatable {
    /// The oldest first.
    let doses: [Treatment]
    /// One of them came while the question was open.
    let isMore: Bool

    /// nil = nothing to ask. `minutes`: *Logged by Hand, the Same if Within*. `knows`: asked about already; a dose that came or grew
    /// since then is asked about with all of them.
    init?(of kinds: [Treatment.Kind], at t: Int64, in log: [Treatment], within minutes: Double, knows: [Treatment] = [])
    {
        let near = Treatment.penDuplicates(of: kinds.map { ($0, t) }, in: log, within: Int64(minutes * 60))
        let isKnown = near.allSatisfy { dose in knows.contains { $0.id == dose.id && $0.a >= dose.a } }
        guard !near.isEmpty, knows.isEmpty || !isKnown else { return nil }
        (doses, isMore) = (near, !knows.isEmpty)
    }
}
