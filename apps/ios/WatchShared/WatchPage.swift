// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/// The watch app's pages, one turn of the crown apart.
nonisolated enum WatchPage: String, CaseIterable, Sendable {
    case overview, report, treatments

    /// A complication that is about treatments opens there.
    static let treatmentsLink = "sukrara://treatments"
}
