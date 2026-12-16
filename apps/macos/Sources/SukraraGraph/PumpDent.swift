// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

/// The dent (docs/50 "The chart", the owner 2026-12-13; contracts/graph/place/place.json `dent`; Android `PumpDent` the
/// same): the pump's badges stack on the sensor badge (bottom left) and take room only from the bottom part, the
/// active-insulin band, the marker lane and the hour row, each as far as the widest row beside it; the plot and its %
/// column keep their normal left edge. The rows are `sensorDp` + `gapDp` apart, bottom up from the sensor badge (or
/// from the hour row without one), as many as fit under the plot: three with the band, one without (the small widget,
/// the notification), the most urgent kept (`PumpBadges.pick`). Decided from the chart's geometry alone (a pump card
/// with badges keeps its marker lane), so the dent never jumps while data comes in. Widths are the `TextModel`'s (the
/// room the sensor badge keeps free, `GlucoseGraph.sensorWidth`), so both apps dent the same.
struct PumpDent: Equatable {
    struct Row: Equatable {
        var item: PumpBadges.Item
        /// The row's top (pt).
        var y: CGFloat
    }

    /// The rows drawn, bottom up.
    var rows: [Row]
    /// The rows the bottom part holds.
    var room: Int
    /// Where each dented layer starts again (nil = not dented): the band (with its floor line), the marker lane, the
    /// hour row (a treatment label there slides clear of it, an hour label under it is left out).
    var bandX: CGFloat?
    var laneX: CGFloat?
    var hourX: CGFloat?

    /// The space between two rows (dp).
    static let gapDp: CGFloat = 3
    /// How far past a row's room its layer starts again (dp), beyond the badge's erased outline.
    static let marginDp: CGFloat = 3
    /// How far the active-insulin area fades in from the band's dent edge (dp): it reads as going on behind the stack,
    /// not as insulin starting there.
    static let fadeDp: CGFloat = 10

    /// The dent of a chart whose area ends at `maxY` (its left edge `minX`), with `lane1` of second label lane, the
    /// pump's strip `under` the plot (nil = none), and the sensor badge's `sensor` label (nil = no badge in the hour row). `d` = pt per
    /// dp, `ts` = the chart's text scale.
    static func of(
        _ items: [PumpBadges.Item], minX: CGFloat, maxY: CGFloat, lane1: CGFloat, under: PumpArea.Strip?,
        sensor: String?,
        d: CGFloat, ts: CGFloat = 1
    ) -> PumpDent {
        let t = d * ts
        let h = GlucoseGraph.sensorDp * t, pitch = h + gapDp * d
        let sensorY = GlucoseGraph.sensorTop(maxY, lane1: lane1, d: d, textScale: ts)
        let bottom = maxY - GlucoseGraph.textRow * t - lane1
        let laneTop = bottom - 12 * d
        let strip = (under?.dp ?? 0) * d
        let plotBottom = laneTop - strip
        let above = max(0, Int(((sensorY - (plotBottom + 2 * d) + 0.5 * d) / pitch).rounded(.down)))
        let hasSensor = sensor != nil
        let room = min(hasSensor ? above : above + 1, PumpBadges.maxItems - (hasSensor ? 1 : 0))
        var dent = PumpDent(rows: [], room: room)
        // the sensor badge dents the hour row on a pump card: a treatment label keeps clear of it
        if let sensor { dent.hourX = minX + GlucoseGraph.sensorWidth(sensor, d: t) + GlucoseGraph.badgeCut * d }
        for (i, item) in PumpBadges.pick(items, room: room).enumerated() {
            let y = sensorY - CGFloat(hasSensor ? i + 1 : i) * pitch
            dent.rows.append(Row(item: item, y: y))
            let x = minX + PumpBadges.room(item, h: h) + GlucoseGraph.badgeCut * d + marginDp * d
            func beside(_ a: CGFloat, _ b: CGFloat) -> Bool { min(y + h, b) - max(y, a) > 1 * d }
            if strip > 0, beside(plotBottom, laneTop) { dent.bandX = max(dent.bandX ?? x, x) }
            if beside(laneTop, bottom) { dent.laneX = max(dent.laneX ?? x, x) }
            if beside(bottom, maxY) { dent.hourX = max(dent.hourX ?? x, x) }
        }
        return dent
    }

    /// Whether a marker at `px` stays clear of the marker lane's dent: one under it is left out with its label, never
    /// moved off its time.
    func clearOfLane(_ px: CGFloat, d: CGFloat) -> Bool { laneX.map { px - 5.5 * d >= $0 } ?? true }
}
