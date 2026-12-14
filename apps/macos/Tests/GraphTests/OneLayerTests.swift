// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// A translucent element reads as one even layer: drawn on a transparent canvas, no pixel is more opaque than the
/// element's own strength (where two of its pieces overlap they would add up to a darker patch: double opacity). And
/// SF Symbols sit centred by their ink, not their padded image box. (Android: OneLayerTest.)
@Suite struct OneLayerTests {
    static let scale: CGFloat = 3

    /// A transparent y-down canvas `w` × `h` points.
    static func canvas(_ w: CGFloat, _ h: CGFloat) -> CGContext {
        let ctx = CGContext(
            data: nil, width: Int(w * scale), height: Int(h * scale), bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        ctx.translateBy(x: 0, y: h * scale)
        ctx.scaleBy(x: scale, y: -scale)
        return ctx
    }

    /// The alpha of every pixel, rows top to bottom.
    static func alphas(_ ctx: CGContext) -> [[UInt8]] {
        let img = ctx.makeImage()!
        let w = img.width, h = img.height
        var px = [UInt8](repeating: 0, count: w * h * 4)
        let out = CGContext(
            data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        out.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
        return (0..<h).map { y in (0..<w).map { x in px[(y * w + x) * 4 + 3] } }
    }

    static func maxAlpha(_ ctx: CGContext) -> Int { Int(alphas(ctx).joined().max() ?? 0) }

    /// At most `a` (0–1) plus rounding.
    static func limit(_ a: CGFloat) -> Int { Int((a * 255).rounded()) + 2 }

    static func metrics(tir: Double, mean: Double = 150, sd: Double = 75) -> GlucoseMetrics {
        GlucoseMetrics(
            tir: TimeInRange(tight: tir * 0.6, target: tir * 0.4, high: 1 - tir, coverage: 1), mean: mean, sd: sd,
            readings: 2000)
    }

    @Test(arguments: [false, true]) func fadedGaugeIsOneLayer(dark: Bool) {
        let ctx = Self.canvas(120, 120)
        MetricGauge.draw(
            ctx, center: CGPoint(x: 60, y: 60), radius: 40, m: Self.metrics(tir: 0.7),
            spec: RingSpec(window: 14 * 86400, kind: .cv), GraphPalette.of(dark: dark), emphasis: 0.55, d: 1,
            glucose: .mgdl, words: .en)
        // the arc over the track, the goal tick over both
        #expect(Self.maxAlpha(ctx) <= Self.limit(0.55))
    }

    @Test(arguments: [false, true]) func fadedLaurelsAndFlowersAreOneLayer(dark: Bool) {
        let r: CGFloat = 30
        for tir in [0.92, 0.97, 0.95] {  // laurels alone; a flower (centre piece); lavender
            let ctx = Self.canvas(260, 120)
            let spec = RingSpec(window: 14 * 86400)
            let items: [SlotItem] = [
                .metric(spec, Self.metrics(tir: tir), emphasis: 0.55),
                .metric(spec, Self.metrics(tir: tir), emphasis: 0.55),
            ]
            // two laurelled rings 2.5 r apart: their merged sides' stems touch, the leaves cross
            Slots.drawUnder(ctx, items, cx: [90, 90 + 2.5 * r], cy: 60, radius: r, GraphPalette.of(dark: dark))
            #expect(Self.maxAlpha(ctx) <= Self.limit(0.55), "tir \(tir)")
        }
        // a 0.55 ring beside a 0.35 one: where they meet the stronger shows, never the two added
        let ctx = Self.canvas(260, 120)
        let spec = RingSpec(window: 14 * 86400)
        Slots.drawUnder(
            ctx,
            [
                .metric(spec, Self.metrics(tir: 0.97), emphasis: 0.55),
                .metric(spec, Self.metrics(tir: 0.97), emphasis: 0.35),
            ],
            cx: [90, 90 + 2.5 * r], cy: 60, radius: r, GraphPalette.of(dark: dark))
        #expect(Self.maxAlpha(ctx) <= Self.limit(0.55))
    }

    @Test(arguments: [false, true]) func muteLinesAreOneLayer(dark: Bool) {
        let ctx = Self.canvas(200, 40)
        let now: TimeInterval = 10_000
        // two insulin mutes on one y, both still running (their chevrons on one another), a carbs mute that is over
        // (its tick crosses the insulin line's cap), all lines without the markers
        let marks = [
            GraphMark(t: now - 900, k: "rapid", a: 2), GraphMark(t: now - 600, k: "rapid", a: 1),
            GraphMark(t: now - 950, k: "carbs", a: 30),
        ]
        let show = MarkShow.kinds.reduce(MarkShow.all) { $0.with($1, MarkShow.point, false) }
        TreatmentMarks.draw(
            ctx, marks, x: { 10 + CGFloat($0 - (now - 1000)) / 1000 * 180 }, left: 10, right: 190, bottom: 30,
            dark: dark, d: 1, layout: nil, base0: 0, base1: 0, sep: GraphPalette.hex(0), now: now,
            muteUntil: { $0.k == "carbs" ? now - 100 : now + 600 }, show: show)
        #expect(Self.maxAlpha(ctx) > 0)
        #expect(Self.maxAlpha(ctx) <= Self.limit(TreatmentMarks.muteAlpha))
    }

    @Test func sparklineFadesAsOneLayer() throws {
        // a zigzag far above the window: its runs squeezed into the fading band, many joints there
        let now: TimeInterval = 100_000
        let readings = (0..<36).map { i in
            GraphReading(t: now - Double(i) * 300, v: i < 3 ? 140 : (i % 2 == 0 ? 330 : 260))
        }
        let ink = CGColor(gray: 0, alpha: 0.85)
        let img = try #require(
            GlucoseCard.sparkline(
                readings, now: now, bands: Bands(), rate: nil, stale: false, ink: ink,
                dot: CGColor(gray: 0, alpha: 0), ray: false, scale: Self.scale))
        let ctx = Self.canvas(Spark.size.width, Spark.size.height)
        ctx.draw(img, in: CGRect(origin: .zero, size: Spark.size))
        func fade(_ y: CGFloat) -> CGFloat {
            let out = max(Spark.top - y, y - (Spark.top + Spark.h), 0) / Spark.band
            return max(0.15, out <= 0 ? 1 : out <= 0.5 ? 1 - 1.1 * out : 0.45 - 0.6 * (out - 0.5))
        }
        // the rows past the box (no range band there): never more than the band's fade at that height
        var checked = 0
        for (row, alphas) in Self.alphas(ctx).enumerated() {
            let y0 = CGFloat(row) / Self.scale, y1 = CGFloat(row + 1) / Self.scale
            guard y1 <= Spark.top || y0 >= Spark.top + Spark.h, let a = alphas.max(), a > 0 else { continue }
            checked += 1
            #expect(Int(a) <= Self.limit(0.85 * max(fade(y0), fade(y1))), "row \(row)")
        }
        #expect(checked > 0)
    }

    @Test(arguments: [false, true]) func glucoseLineIsOneLayer(dark: Bool) {
        let ctx = Self.canvas(120, 120)
        let pal = GraphPalette.of(dark: dark)
        // a sharp peak (the round caps overlap past the dot) and a change of band (a segment over the previous one)
        let p = [CGPoint(x: 20, y: 100), CGPoint(x: 30, y: 10), CGPoint(x: 40, y: 100), CGPoint(x: 80, y: 60)]
        let segs = [(p[0], p[1], pal.high), (p[1], p[2], pal.high), (p[2], p[3], pal.tight)]
        GlucoseGraph.drawSegments(ctx, segs, width: 1.6 * 3, room: CGRect(x: 0, y: 0, width: 120, height: 120))
        #expect(Self.maxAlpha(ctx) <= Self.limit(GlucoseGraph.lineAlpha))
    }

    /// The ink's middle (alpha-weighted bounding box of what is drawn) in points.
    static func inkCentre(_ ctx: CGContext) -> CGPoint? {
        var x0 = Int.max, x1 = -1, y0 = Int.max, y1 = -1
        for (y, row) in alphas(ctx).enumerated() {
            for (x, a) in row.enumerated() where a > 96 {
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
            }
        }
        guard x1 >= 0 else { return nil }
        return CGPoint(x: CGFloat(x0 + x1 + 1) / 2 / scale, y: CGFloat(y0 + y1 + 1) / 2 / scale)
    }

    @Test func symbolsAreCentredByTheirInk() throws {
        let black = CGColor(gray: 0, alpha: 1)
        // the "Now" pill's arrow, a mark centred on its point
        let now = Self.canvas(60, 60)
        TreatmentMarks.marker(now, "now", x: 30, y: 30, r: 10, color: black)
        let c = try #require(Self.inkCentre(now))
        #expect(abs(c.x - 30) <= 0.5 && abs(c.y - 30) <= 0.5, "now \(c)")
        // the mute pills' bells in their squares
        for off in [false, true] {
            let ctx = Self.canvas(60, 60)
            StatusBadge.bell(ctx, x: 10, y: 10, size: 40, color: black, off: off)
            let c = try #require(Self.inkCentre(ctx))
            #expect(abs(c.x - 30) <= 0.5 && abs(c.y - 30) <= 0.5, "bell off \(off) \(c)")
        }
        // the card's symbols in their boxes
        for name in [GlucoseLook.noReadingsSymbol, "flag.checkered", "arrow.right"] {
            let ctx = Self.canvas(60, 60)
            SensorBadge.symbol(
                ctx, name, centredIn: CGRect(x: 10, y: 10, width: 40, height: 40), size: 24, color: black)
            let c = try #require(Self.inkCentre(ctx))
            #expect(abs(c.x - 30) <= 0.5 && abs(c.y - 30) <= 0.5, "\(name) \(c)")
        }
    }

    @Test func translucentSymbolIsOneEvenTint() throws {
        // a tint under full strength fades the symbol as a whole: no pixel stronger than the tint (the black symbol
        // under a translucent tint showed through)
        let ctx = Self.canvas(60, 60)
        SensorBadge.symbol(
            ctx, "flag.checkered", centredIn: CGRect(x: 10, y: 10, width: 40, height: 40), size: 30,
            color: CGColor(red: 0.9, green: 0.2, blue: 0.2, alpha: 0.5))
        #expect(Self.maxAlpha(ctx) <= Self.limit(0.5))
        #expect(Self.maxAlpha(ctx) >= Self.limit(0.5) - 4)
    }
}
