// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

/// The sparkline of the last hours for text places that can show a picture (the menu bar, #219): Sukrara Aura's
/// (contracts/watchface/aura/SPEC.md §6.5) at the menu bar's size. A logarithmic time axis that ends at now (the last
/// hour takes two thirds of the box, at most 3 hours), a fixed height scale (a slope always means the same speed),
/// the window framed on the person's range or panned on the last hour, what runs past the box squeezed into a fading
/// band instead of cut, a missed reading breaks the line, the range as a quiet band, a short ray at the trend's
/// angle and the end dot. Unlike the watch the box has one width: a menu bar item that changes width moves its
/// neighbours.
enum Spark {
    /// The box (points): `w` wide from x 0, `h` tall from `top`; the picture adds `pad` on the right for the ray and
    /// the dot, `band` above and below for the overflow.
    static let w: CGFloat = 32, h: CGFloat = 14, top: CGFloat = 4, band: CGFloat = 4, pad: CGFloat = 6
    static let size = CGSize(width: w + pad, height: top + h + band)
    /// Points per mg/dL: the window is `h / perMgdl` = 140 mg/dL (70–180 fits with room).
    static let perMgdl: CGFloat = 0.1
    static var span: Double { Double(h / perMgdl) }
    /// The oldest age shown (minutes) and the axis's constant: x(age) = w − k·ln(1 + age/10), 0 at 3 h.
    static let maxAge = 180.0
    static let k = Double(w) / log(1 + maxAge / 10)
    /// The series' step (minutes) and how far a reading may be from its point.
    static let step = 5.0
    static let tolerance = 2.5
    static let line: CGFloat = 1.5, ray: CGFloat = 4.5, rayWidth: CGFloat = 1.2, dot: CGFloat = 2.2

    /// x of a reading `age` minutes old.
    static func x(_ age: Double) -> CGFloat { CGFloat(Double(w) - k * log(1 + age / 10)) }

    /// One point every 5 min back from the newest reading, newest first (age in minutes, value or nil = missed), as
    /// far back as the box reaches.
    static func series(_ readings: [GraphReading], now: TimeInterval) -> [(age: Double, v: Double?)] {
        guard let latest = readings.max(by: { $0.t < $1.t }) else { return [] }
        let a0 = max(0, (now - latest.t) / 60)
        let near = readings.filter { latest.t - $0.t <= (maxAge + step) * 60 && $0.t <= latest.t }
        var out: [(age: Double, v: Double?)] = []
        var j = 0.0
        while a0 + j * step <= maxAge {
            let t = latest.t - j * step * 60
            let best = near.min { abs($0.t - t) < abs($1.t - t) }
            out.append((a0 + j * step, best.flatMap { abs($0.t - t) <= tolerance * 60 ? $0.v : nil }))
            j += 1
        }
        return out
    }

    /// The window's middle (mg/dL): framed on the last hour and the range `low`–`high` when both fit, else the hour's
    /// middle kept within 0.4 of the window from the newest value.
    static func mid(_ series: [(age: Double, v: Double?)], low: Double, high: Double) -> Double? {
        guard let first = series.first, let last = first.v else { return nil }
        let hour = series.filter { $0.age - first.age <= 60 }.compactMap(\.v)
        let hLo = hour.min() ?? last, hHi = hour.max() ?? last
        let top = max(hHi, high), bottom = min(hLo, low)
        if top - bottom <= span { return (top + bottom) / 2 }
        return min(max((hLo + hHi) / 2, last - 0.4 * span), last + 0.4 * span)
    }

    /// y of `v` unsqueezed (y-down).
    static func y0(_ v: Double, mid: Double) -> CGFloat { top + h / 2 - CGFloat(v - mid) * perMgdl }

    /// The squeeze's opacity (`squeeze`) by height, top to bottom of the picture: a mask for the line
    /// (`.destinationIn`), so the line fades as one layer.
    static func fade() -> CGGradient {
        let bottom = top + h, H = size.height
        let stops: [(CGFloat, CGFloat)] = [
            (top - band, 0.15), (top - band / 2, 0.45), (top, 1), (bottom, 1), (bottom + band / 2, 0.45),
            (bottom + band, 0.15),
        ]
        return CGGradient(
            colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!,
            colorComponents: stops.flatMap { [0, 0, 0, $0.1] }, locations: stops.map { $0.0 / H }, count: stops.count)!
    }

    /// `y0` squeezed into the band past the edge it crossed, and the opacity there: 1 inside, 0.45 halfway into the
    /// band, 0.15 at its end.
    static func squeeze(_ y0: CGFloat) -> (y: CGFloat, alpha: CGFloat) {
        let bottom = top + h
        let y: CGFloat =
            y0 < top
            ? top - band * (1 - exp((y0 - top) / band))
            : y0 > bottom ? bottom + band * (1 - exp((bottom - y0) / band)) : y0
        let out = max(top - y, y - bottom, 0) / band
        let alpha: CGFloat = out <= 0 ? 1 : out <= 0.5 ? 1 - 1.1 * out : 0.45 - 0.6 * (out - 0.5)
        return (y, max(0.15, alpha))
    }
}

extension GlucoseCard {
    /// The sparkline's size in points (`sparkline`).
    public static let sparkSize = Spark.size

    /// THE sparkline of `readings` up to `now` (`Spark`), `sparkSize` points at `scale` pixels per point: the line, the
    /// range band (`bands`' low to high) in `ink`, the ray and the end dot in `dot`. `rate` nil = no trend (no ray, a
    /// hollow dot); `ray` = draw the ray (off beside the arrow, which says the same); `stale` = the reading is old (the
    /// line and dot dimmed, the dot hollow). Nil without a reading in
    /// the last 3 hours.
    public static func sparkline(
        _ readings: [GraphReading], now: TimeInterval, bands: Bands, rate: Double?, stale: Bool, ink: CGColor,
        dot: CGColor, ray: Bool = true, scale: CGFloat = 2
    ) -> CGImage? {
        let series = Spark.series(readings, now: now)
        let b = bands.sane()
        guard let first = series.first, let last = first.v,
            let mid = Spark.mid(series, low: Double(b.low), high: Double(b.high))
        else { return nil }
        let size = Spark.size
        guard
            let ctx = CGContext(
                data: nil, width: Int((size.width * scale).rounded()), height: Int((size.height * scale).rounded()),
                bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: size.height * scale)
        ctx.scaleBy(x: scale, y: -scale)
        let dim: CGFloat = stale ? 0.5 : 1
        func faded(_ c: CGColor, _ a: CGFloat) -> CGColor { c.copy(alpha: c.alpha * a) ?? c }

        // the range: a quiet band between the limits, inside the box only (a range out of the window shows no band:
        // at this size a squeezed sliver reads as an underline)
        let yHigh = max(Spark.top, Spark.y0(Double(b.high), mid: mid))
        let yLow = min(Spark.top + Spark.h, Spark.y0(Double(b.low), mid: mid))
        if yLow > yHigh {
            ctx.setFillColor(faded(ink, 0.14))
            ctx.fill(CGRect(x: 0, y: yHigh, width: Spark.w, height: yLow - yHigh))
        }

        // the line: oldest to newest, broken at a missed reading, every run one path (clean joins), drawn opaque in
        // one layer; the squeezed bands fade by height afterwards (`.destinationIn`, `Spark.fade`), so no joint of two
        // faded pieces adds up to a darker spot
        let runs = CGMutablePath()
        var dots: [CGPoint] = []
        let pts: [CGPoint?] = series.reversed().map { s in
            s.v.map { CGPoint(x: Spark.x(s.age), y: Spark.squeeze(Spark.y0($0, mid: mid)).y) }
        }
        for i in pts.indices {
            guard let a = pts[i] else { continue }
            let prev = i > 0 ? pts[i - 1] : nil
            let next = i + 1 < pts.count ? pts[i + 1] : nil
            if prev == nil && next == nil {
                dots.append(a)  // a lone reading between two gaps: a dot
            } else if let b = next {
                if prev == nil { runs.move(to: a) }
                runs.addLine(to: b)
            }
        }
        ctx.saveGState()
        ctx.setAlpha(ink.alpha * dim)
        ctx.group {
            let solid = ink.copy(alpha: 1) ?? ink
            ctx.setLineWidth(Spark.line)
            ctx.setLineCap(.round)
            ctx.setLineJoin(.round)
            ctx.setStrokeColor(solid)
            ctx.addPath(runs)
            ctx.strokePath()
            ctx.setFillColor(solid)
            let r = Spark.line / 2
            for p in dots { ctx.fillEllipse(in: CGRect(x: p.x - r, y: p.y - r, width: 2 * r, height: 2 * r)) }
            ctx.setBlendMode(.destinationIn)
            ctx.drawLinearGradient(
                Spark.fade(), start: .zero, end: CGPoint(x: 0, y: Spark.size.height), options: [])
        }
        ctx.restoreGState()

        // the ray at the trend's angle and the end dot, at the newest reading
        let end = CGPoint(x: Spark.x(first.age), y: Spark.squeeze(Spark.y0(last, mid: mid)).y)
        if let rate, !stale, ray {
            let a = CGFloat(TrendAngle.deg(rate)) * .pi / 180
            ctx.setLineWidth(Spark.rayWidth)
            ctx.setStrokeColor(dot)  // the value's colour, like the dot (SPEC §6.5)
            ctx.move(to: end)
            ctx.addLine(to: CGPoint(x: end.x + cos(a) * Spark.ray, y: end.y + sin(a) * Spark.ray))
            ctx.strokePath()
        }
        let r = Spark.dot
        let circle = CGRect(x: end.x - r, y: end.y - r, width: 2 * r, height: 2 * r)
        if rate != nil && !stale {
            ctx.setFillColor(dot)
            ctx.fillEllipse(in: circle)
        } else {
            ctx.setStrokeColor(faded(dot, dim))
            ctx.setLineWidth(1.1)
            ctx.strokeEllipse(in: circle.insetBy(dx: 0.55, dy: 0.55))
        }
        return ctx.makeImage()
    }
}
