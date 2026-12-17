// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// *What the text shows* (schema `pump.iobBeside`, options `barText`; Android `BarText`): the glucose, or active insulin
/// too, after it or first. The menu bar's value goes first always: there `insulinFirst` is `withInsulin`.
public enum BarText: String, CaseIterable, Sendable {
    case glucose = "no"
    case withInsulin = "after"
    case insulinFirst = "first"

    /// A stored value; anything else is the default.
    public init(stored: String) { self = BarText(rawValue: stored) ?? .glucose }

    public var insulin: Bool { self != .glucose }
}
