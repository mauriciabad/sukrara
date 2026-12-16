// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The mode bands against contracts/graph/pump/bands.json (Android's PumpBandsFixtureTest runs the same file): their
/// rank and defaults, every state's spans from the hub's data, the bands drawn for the switches, their place on a plot,
/// the blends' colours; and one pixel case per blend: Core Graphics' own `CGBlendMode` gives the colour the renderer
/// computes, within `tolerance`.
@Suite struct PumpBandsFixtureTests {
    static let root = GraphFixtures.object("pump/bands.json")
    static let now = PumpFloorFixtureTests.now
    /// The most a channel may differ (of 255) between the platform's blend mode and the computed blend: 8-bit
    /// rounding and premultiplied alpha.
    static let tolerance = 2

    static func list(_ key: String) -> [JSON] { (root[key] as? [[String: Any]] ?? []).map(JSON.init) }
    static func spans(_ a: Any?) -> [StateSpan] {
        (a as? [[Any]] ?? []).map {
            StateSpan(
                kind: FloorKind(rawValue: $0[0] as! String)!, start: now + ($0[1] as! NSNumber).int64Value,
                end: now + ($0[2] as! NSNumber).int64Value)
        }
    }
    static func rgb(_ s: Any?) -> PumpRgb { PumpRgb(hex: UInt32((s as! String).dropFirst(), radix: 16)!) }

    @Test func rankAndDefaults() {
        #expect(PumpBands.rank.map(\.rawValue) == Self.root["rank"] as? [String])
        let defaults = Self.root["defaults"] as! [String: Bool]
        #expect(Set(defaults.filter { $0.value }.keys) == Set(PumpBands.defaults.map(\.rawValue)))
        #expect(GraphStyle().pumpBands == PumpBands.defaults)
        for (k, f) in Self.root["grid"] as! [String: NSNumber] {
            #expect(abs(PumpBands.gridFactor(FloorKind(rawValue: k)!) - CGFloat(f.doubleValue)) < 1e-9, "\(k)")
        }
    }

    /// The line's colours over the card's ground (3:1 there at least) and the settings' tiles.
    @Test func lineMarksAndTiles() {
        func near(_ a: PumpRgb, _ b: PumpRgb) -> Bool {
            abs(a.r - b.r) < 0.006 && abs(a.g - b.g) < 0.006 && abs(a.b - b.b) < 0.006
        }
        for (theme, want) in Self.root["line"] as! [String: [String: String]] {
            let pal = GraphPalette.of(dark: theme == "dark"), ground = PumpRgb(pal.bg)
            for (id, hex) in want {
                let got = PumpArea.colour(FloorKind(rawValue: id)!, pal, ground)
                #expect(near(Self.rgb(hex), got), "\(theme) \(id)")
                #expect(PumpTone.contrast(got, ground) >= 3, "\(theme) \(id) keeps 3:1")
            }
        }
        let marks = Self.root["marks"] as! [String: Any]
        #expect(abs(PumpArea.dotsDp - CGFloat((marks["dots"] as! NSNumber).doubleValue)) < 1e-6)
        for (theme, want) in Self.root["tile"] as! [String: [String: [Any]]] {
            let pal = GraphPalette.of(dark: theme == "dark")
            #expect(Set(want.keys) == Set(FloorKind.allCases.map(\.rawValue)).subtracting(["flowing"]))
            for (id, e) in want {
                let (colour, alpha) = PumpPreview.tileGround(FloorKind(rawValue: id)!, pal)
                #expect(near(Self.rgb(e[0]), colour) && alpha == (e[1] as! NSNumber).intValue, "\(theme) \(id)")
                #expect(!near(colour, PumpRgb(pal.tight)), "never the range's green")
            }
        }
    }

    @Test func states() {
        let cases = Self.list("states")
        #expect(cases.count >= 10)
        for c in cases {
            let (status, slots, intervals, modes, iob) = PumpFloorFixtureTests.hub(c)
            let got = PumpFloor.decide(
                status, slots: slots, intervals: intervals, modes: modes, iob: iob, now: Self.now
            ).states
            #expect(got == Self.spans(c["expect"]), "\(c.string("name") ?? "?"): \(got)")
        }
    }

    @Test func resolve() {
        for c in Self.list("resolve") {
            var on = PumpBands.defaults
            for (k, v) in c["switches"] as? [String: Bool] ?? [:] {
                let kind = FloorKind(rawValue: k)!
                if v { on.insert(kind) } else { on.remove(kind) }
            }
            let got = PumpBands.resolve(Self.spans(c["states"]), on: on)
            #expect(got == Self.spans(c["expect"]), "\(c.string("name") ?? "?"): \(got)")
        }
    }

    @Test func layout() {
        for c in Self.list("layout") {
            let name = c.string("name") ?? "?"
            let w = c["window"] as! [NSNumber], p = c["plot"] as! [NSNumber]
            let px = CGFloat(c.number("px")!)
            let drawn = PumpBands.layout(
                Self.spans(c["bands"]), from: Self.now + w[0].int64Value, end: Self.now + w[1].int64Value,
                left: CGFloat(p[0].doubleValue), right: CGFloat(p[1].doubleValue), d: 1
            ) { ($0 * px).rounded() / px }
            let want = c["expect"] as! [[Any]]
            #expect(drawn.count == want.count, "\(name): \(drawn)")
            for (d, e) in zip(drawn, want) {
                #expect(d.kind.rawValue == e[0] as? String, "\(name)")
                #expect(abs(d.a - CGFloat((e[1] as! NSNumber).doubleValue)) < 0.001, "\(name) a \(d)")
                #expect(abs(d.b - CGFloat((e[2] as! NSNumber).doubleValue)) < 0.001, "\(name) b \(d)")
            }
        }
    }

    @Test func blends() {
        let cases = Self.list("blend")
        #expect(cases.count >= 10)
        for c in cases {
            let b = Self.rgb(c["backdrop"]), s = Self.rgb(c["source"]), a = c.number("alpha")!
            let got = c.string("blend") == "hue" ? PumpBands.hue(b, s, a) : PumpBands.saturation(b, s, a)
            #expect(got.hex == c.string("expect"), "\(c.string("blend")!) \(b.hex) \(s.hex)")
        }
    }

    @Test func looks() {
        let looks = Self.root["looks"] as! [String: [String: [String: Any]]]
        for (theme, rows) in looks {
            let pal = GraphPalette.of(dark: theme == "dark")
            for (row, kinds) in rows {
                let c = PumpRgb(row == "tight" ? pal.tight : pal.target)
                for (k, v) in kinds {
                    let got = PumpBands.look(FloorKind(rawValue: k)!, row: c, dark: pal.dark)
                    let want = v as? [Any]
                    let wantHex: String? = want.map { $0[0] as! String }
                    let wantF: Double? = want.map { ($0[1] as! NSNumber).doubleValue }
                    let gotHex: String? = got.map { $0.0.hex }
                    let gotF: Double? = got.map { $0.1 }
                    #expect(gotHex == wantHex, "\(theme) \(row) \(k)")
                    #expect(gotF == wantF, "\(theme) \(row) \(k)")
                }
            }
        }
    }

    /// `source` at `alpha` with `mode` over the opaque `backdrop`, drawn by Core Graphics in an sRGB bitmap.
    static func platform(_ backdrop: PumpRgb, _ source: PumpRgb, _ alpha: Double, _ mode: CGBlendMode) -> [Int] {
        let ctx = CGContext(
            data: nil, width: 4, height: 4, bitsPerComponent: 8, bytesPerRow: 16,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        ctx.setFillColor(backdrop.cg)
        ctx.fill(CGRect(x: 0, y: 0, width: 4, height: 4))
        ctx.setBlendMode(mode)
        ctx.setFillColor(source.cg.a(CGFloat(alpha)))
        ctx.fill(CGRect(x: 0, y: 0, width: 4, height: 4))
        let p = ctx.data!.assumingMemoryBound(to: UInt8.self)
        return [Int(p[0]), Int(p[1]), Int(p[2])]
    }

    static func bytes(_ c: PumpRgb) -> [Int] { [c.r, c.g, c.b].map { Int((min(1, max(0, $0)) * 255).rounded()) } }

    /// One pixel case per blend: `CGBlendMode.hue` and `.saturation` against the renderer's colours (and so against
    /// Android's `BlendMode`, whose test checks the same cases).
    @Test func platformBlendsMatch() {
        var worst = 0
        for c in Self.list("blend") {
            let b = Self.rgb(c["backdrop"]), s = Self.rgb(c["source"]), a = c.number("alpha")!
            let hue = c.string("blend") == "hue"
            let got = Self.platform(b, s, a, hue ? .hue : .saturation)
            let want = Self.bytes(Self.rgb(c["expect"]))
            let diff = zip(got, want).map { abs($0 - $1) }.max()!
            worst = max(worst, diff)
            #expect(diff <= Self.tolerance, "\(c.string("blend")!) \(b.hex) \(s.hex) \(a): \(got) vs \(want)")
        }
        print("PumpBands: CGBlendMode within \(worst)/255 of the computed blends")
    }
}
