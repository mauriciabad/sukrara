// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph

/// The ring order's edits, pure: a drag (`move`) and Move Up / Move Down (`step`). Every result keeps each band once.
enum RingOrder {
    /// The rows at `from` dropped before row `to` (SwiftUI `onMove` indices).
    static func move(_ order: [Band], from: IndexSet, to: Int) -> [Band] {
        guard from.allSatisfy(order.indices.contains), (0...order.count).contains(to) else { return order }
        let moving = from.map { order[$0] }
        var rest = order.enumerated().filter { !from.contains($0.offset) }.map(\.element)
        let at = to - from.filter { $0 < to }.count
        rest.insert(contentsOf: moving, at: at)
        return rest
    }

    /// Row `i` one place up (`by` -1) or down (+1); unchanged at either end.
    static func step(_ order: [Band], _ i: Int, by d: Int) -> [Band] {
        let j = i + d
        guard order.indices.contains(i), order.indices.contains(j) else { return order }
        var o = order
        o.swapAt(i, j)
        return o
    }

    /// A range's name in the list.
    static func name(_ b: Band) -> String {
        switch b {
        case .veryLow: L10n.t("Very low")
        case .low: L10n.t("Low")
        case .tight: L10n.t("Very good")
        case .target: L10n.t("In range")
        case .high: L10n.t("High")
        case .veryHigh: L10n.t("Very high")
        }
    }
}
