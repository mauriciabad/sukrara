// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import SukraraCore

/// Which metrics stand beside the glucose and in what order (contracts/graph/pump/slots.json; README "The metrics beside
/// the glucose"; MetricPlaces.kt the same): the one decision every card and VoiceOver take.
enum MetricPlaces {
    /// One thing shown: the metric at `i` of the metrics given, or the temporary one at `i` of those given.
    struct Place: Equatable {
        var i: Int
        var temporary: Bool
    }

    /// At most `n` things from the main end outwards, and the main metric's index in them (nil = no metric is left): the
    /// first `n` metrics by rank (`insulin`: is it active insulin?), then every temporary one by its priority
    /// (`treatments`: is it the last treatment?) in a free place, else in the place of the lowest-ranked metric still
    /// there. Active insulin never gives way, and a treatment never takes the first metric's place. The main metric is
    /// the first still there; the temporary ones follow it, or go before it (`before`), then the other metrics by rank.
    static func of(insulin: [Bool], treatments: [Bool], n: Int, before: Bool) -> (places: [Place], main: Int?) {
        let room = max(0, n)
        var there = Array(insulin.indices.prefix(room))
        var free = room - there.count
        var shown: [Place] = []
        for (i, treatment) in treatments.enumerated() {
            if free > 0 {
                free -= 1
            } else {
                guard let out = there.lastIndex(where: { !insulin[$0] && !(treatment && $0 == 0) }) else { continue }
                there.remove(at: out)
            }
            shown.append(Place(i: i, temporary: true))
        }
        let left = there.map { Place(i: $0, temporary: false) }
        if before { return (shown + left, left.isEmpty ? nil : shown.count) }
        return (left.prefix(1) + shown + left.dropFirst(), left.isEmpty ? nil : 0)
    }
}

/// How many metrics fit beside the glucose and at what share of their size (contracts/graph/layout/rules.json `smaller`;
/// MetricPlaces.kt `MetricRoom` the same).
enum MetricRoom {
    /// The metrics take at most this share of the row, the glucose the rest.
    static let share: CGFloat = 0.55
    /// *Make them smaller* never goes under this share of the glucose's size: one fewer instead.
    static let min: CGFloat = 0.72
    /// A metric is never smaller than this (pt).
    static let minSize: CGFloat = 30

    /// Room for at most `want` metrics of `size`, `gap` apart, in a row `w` × `h` (`d` = px per pt) with the glucose
    /// (`alone`: in a box of their own, without it), `share` of it theirs. `smaller` = *Make them smaller*; `extra` = the
    /// laurels' room with n metrics, at full size.
    static func of(
        w: CGFloat, h: CGFloat, size: CGFloat, gap: CGFloat, d: CGFloat, want: Int, alone: Bool, smaller: Bool,
        unit: GlucoseUnit = .mgdl, share: CGFloat = MetricRoom.share, extra: (Int) -> CGFloat = { _ in 0 }
    ) -> (count: Int, scale: CGFloat) {
        guard size >= minSize * d, want >= 1 else { return (0, 1) }
        func row(_ n: Int) -> CGFloat { n == 0 ? 0 : CGFloat(n) * size + CGFloat(n - 1) * gap + extra(n) }
        var fit = Swift.min(Swift.max(Int((w * (alone ? 1 : share) + gap) / (size + gap)), 0), want)
        // in a box of their own every one fits whole, the laurels' room included
        if alone { while fit > 0, row(fit) > w + 0.5 { fit -= 1 } }
        guard smaller, fit < want else { return (fit, 1) }
        // the glucose as wide as with fewer metrics, at most the widest number at the row's height
        let glucose = alone ? 0 : Swift.min(natural(h, unit), w - CGFloat(fit) * (size + gap) - extra(fit))
        for n in stride(from: want, to: fit, by: -1) {
            let s = Swift.min(1, w / (glucose + row(n) + (alone ? 0 : gap)))
            if s >= min - 1e-4, size * s >= minSize * d { return (n, s) }
        }
        return (fit, 1)
    }

    /// The widest number with its trend's mark at the height `h` (the value's text is 1.18 × its box, the mark
    /// 0.62 of the text: `drawValue`).
    private static func natural(_ h: CGFloat, _ unit: GlucoseUnit) -> CGFloat {
        h * 1.18 * (TextModel.width(unit == .mmol ? "88.8" : "888", 1) + 0.62 * 1.1)
    }
}
