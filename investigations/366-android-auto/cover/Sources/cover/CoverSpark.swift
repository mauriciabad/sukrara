// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

@testable import SukraraGraph

/// The mini graph at a cover's size. `Spark` (Sparkline.swift, the menu bar's) has its box fixed at 32 × 14 pt, so the
/// drawing is repeated here with the box as a parameter: the one thing the renderer lacks. The series, the window that
/// pans, the squeeze past the edges and the logarithmic axis are `Spark`'s own functions and constants; the dotted
/// limits are Sukrara Aura's (contracts/watchface/aura/SPEC.md §6.5). New here: the labels.
enum CoverSpark {
    static func draw(
        _ g: CGContext, _ area: CGRect, readings: [GraphReading], now: TimeInterval, bands: Bands, stale: Bool,
        trend: Bool, ink: CGColor, soft: CGColor, dot: CGColor, band: CGColor, labels: Bool, text: CGFloat,
        format: (Int) -> String
    ) {
        let series = Spark.series(readings, now: now)
        let b = bands.sane()
        guard let first = series.first, let last = first.v,
            let mid = Spark.mid(series, low: Double(b.low), high: Double(b.high))
        else { return }
        let font = Ink.font(text, .medium)
        let limits = [b.high, b.low]
        let labelW = labels ? limits.map { Ink.width(format($0), font) }.max()! + text * 0.35 : 0
        // the box's own scale: how many times the menu bar's it is, by height; its fade band above and below
        let rowH = labels ? text * 1.15 : 0
        let k = (area.height - rowH) / (Spark.h + 2 * Spark.band * 0.6)
        let dotR = max(2.7, Spark.dot * k * 0.62)
        let w = area.width - labelW - dotR
        let sx = w / Spark.w
        func px(_ age: Double) -> CGFloat { area.minX + Spark.x(age) * sx }
        func py(_ v: Double) -> CGFloat {
            area.minY + (Spark.squeeze(Spark.y0(v, mid: mid)).y - Spark.top + Spark.band * 0.6) * k
        }
        let top = area.minY + Spark.band * 0.6 * k, bottom = top + Spark.h * k
        let dim: CGFloat = stale ? 0.5 : 1

        // the range
        let yHigh = max(top, py(Double(b.high))), yLow = min(bottom, py(Double(b.low)))
        if yLow > yHigh {
            g.setFillColor(band)
            g.fill(CGRect(x: area.minX, y: yHigh, width: w, height: yLow - yHigh))
        }
        g.saveGState()
        g.setStrokeColor(soft)
        g.setLineWidth(0.35 * k)
        g.setLineCap(.round)
        g.setLineDash(phase: 0, lengths: [0.4 * k, 1.1 * k])
        for v in limits {
            let y = py(Double(v))
            g.setAlpha(Spark.squeeze(Spark.y0(Double(v), mid: mid)).alpha)
            g.strokeLineSegments(between: [CGPoint(x: area.minX, y: y), CGPoint(x: area.minX + w, y: y)])
        }
        g.restoreGState()

        // the line, broken at a missed reading, fading where it runs past the box
        let pts: [(CGPoint, CGFloat)?] = series.reversed().map { s in
            s.v.map { (CGPoint(x: px(s.age), y: py($0)), Spark.squeeze(Spark.y0($0, mid: mid)).alpha) }
        }
        let path = CGMutablePath()
        for i in pts.indices {
            guard let a = pts[i] else { continue }
            if i == 0 || pts[i - 1] == nil { path.move(to: a.0) } else { path.addLine(to: a.0) }
        }
        g.saveGState()
        g.setAlpha(dim)
        g.group {
            g.setLineWidth(max(1.9, Spark.line * k * 0.66))
            g.setLineCap(.round)
            g.setLineJoin(.round)
            g.setStrokeColor(ink)
            g.addPath(path)
            g.strokePath()
            let H = Spark.size.height * k
            g.setBlendMode(.destinationIn)
            g.drawLinearGradient(
                Spark.fade(), start: CGPoint(x: 0, y: top - Spark.top * k), end: CGPoint(x: 0, y: top - Spark.top * k + H),
                options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        }
        g.restoreGState()

        // the end dot, cut out of the line: hollow once old or without a trend
        let end = CGPoint(x: px(first.age), y: py(last))
        func circle(_ r: CGFloat) -> CGRect { CGRect(x: end.x - r, y: end.y - r, width: 2 * r, height: 2 * r) }
        if trend && !stale {
            g.setFillColor(dot)
            g.fillEllipse(in: circle(dotR))
        } else {
            g.setStrokeColor(dot)
            g.setLineWidth(dotR * 0.5)
            g.strokeEllipse(in: circle(dotR * 0.75))
        }

        guard labels else { return }
        for v in limits {
            let raw = Spark.y0(Double(v), mid: mid)
            guard raw >= Spark.top - 0.5, raw <= Spark.top + Spark.h + 0.5 else { continue }
            Ink.draw(g, format(v), x: area.maxX, y: py(Double(v)) + text * 0.34, font, soft, align: 1)
        }
        // the axis ends at now and never moves, so its labels say how long ago
        let base = area.maxY - text * 0.08
        for (m, s, align) in [(180.0, "3h", CGFloat(0)), (60, "1h", 0.15), (10, "10m", 0.15)] {
            let x = px(m)
            if m > 0 && m < 180 {
                g.setStrokeColor(soft.copy(alpha: 0.35)!)
                g.setLineWidth(0.3 * k)
                g.strokeLineSegments(between: [CGPoint(x: x, y: top), CGPoint(x: x, y: bottom)])
            }
            Ink.draw(g, s, x: x, y: base, font, soft, align: align)
        }
    }
}
