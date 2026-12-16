// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import ImageIO
import SukraraCore
import Testing
import UniformTypeIdentifiers

@testable import SukraraGraph

/// The active-insulin shape against contracts/graph/pump/shape.json (Android's PumpShapeFixtureTest runs the same
/// file): the log fill, its L*, the text picked by APCA and its contrast, the border fade, the number's size by its
/// length, and what the shape shows in every state of docs/50.
@Suite struct PumpShapeFixtureTests {
    static let root = GraphFixtures.object("pump/shape.json")
    static let now: Int64 = 1_800_000_000

    static func ground(_ theme: String) -> PumpRgb {
        let hex = (root["grounds"] as? [String: String])?[theme] ?? "#FFFFFF"
        return PumpRgb(hex: UInt32(hex.dropFirst(), radix: 16)!)
    }
    static func list(_ key: String) -> [JSON] {
        (root[key] as? [[String: Any]] ?? []).map(JSON.init)
    }

    @Test func tone() {
        let cases = Self.list("tone")
        #expect(cases.count >= 16)
        for c in cases {
            let theme = c.string("theme")!, v = c.number("v")!, peak = c.number("peak")!
            let name = "\(theme) \(v)u peak \(peak)"
            let t = PumpTone.tone(v, peak: peak, ground: Self.ground(theme))
            #expect(abs(t.strength - c.number("strength")!) < 0.0001, "\(name) strength")
            #expect(abs(PumpTone.lightness(t.fill) - c.number("lstar")!) < 0.06, "\(name) L*")
            #expect(t.fill.hex == c.string("fill"), "\(name) fill")
            #expect((t.white ? "white" : "navy") == c.string("ink"), "\(name) ink")
            #expect(t.ink.hex == c.string("inkHex"), "\(name) ink colour")
            #expect(t.rate.hex == c.string("rate"), "\(name) rate")
            let ratio = c.child("ratio")
            #expect(abs(PumpTone.contrast(t.ink, t.fill) - ratio.number("number")!) < 0.006, "\(name) number ratio")
            #expect(abs(PumpTone.contrast(t.rate, t.fill) - ratio.number("rate")!) < 0.006, "\(name) rate ratio")
        }
    }

    /// The floors hold at every active insulin, both themes: number ≥ 3:1, the line under it ≥ 4.5:1 (or Lc 60).
    @Test func contrastFloors() {
        for theme in ["light", "dark"] {
            for peak in [2.0, 5, 12] {
                for i in 0...300 {
                    let v = Double(i) * 0.05
                    let t = PumpTone.tone(v, peak: peak, ground: Self.ground(theme))
                    #expect(PumpTone.contrast(t.ink, t.fill) >= 3 - 1e-9, "\(theme) \(v) number")
                    #expect(
                        PumpTone.contrast(t.rate, t.fill) >= 4.5 || abs(PumpTone.apca(t.rate, t.fill)) >= 60,
                        "\(theme) \(v) rate")
                }
            }
        }
    }

    @Test func border() {
        for c in Self.list("border") {
            #expect(abs(PumpTone.borderWeight(c.number("v")!) - c.number("weight")!) < 0.0001, "\(c.number("v")!)")
        }
    }

    @Test func fit() {
        for c in Self.list("fit") {
            let name = c.string("name")!, n = c.child("number"), e = c.child("expect")
            let u = c["under"] == nil ? nil : c.child("under")
            func text(_ j: JSON) -> PumpWords.Text {
                .init(width: j.number("width")!, cap: j.number("cap")!, descent: j.number("descent") ?? 0)
            }
            let f = PumpWords.fit(
                radius: c.number("radius")!, margin: c.number("margin")!, gapMin: c.number("gapMin")!, number: text(n),
                under: u.map {
                    .init(
                        text: text($0), target: $0.number("target")!, floor: $0.number("floor")!, drop: $0.bool("drop")!
                    )
                }, icon: c.bool("icon") ?? false)
            #expect(abs(f.number - e.number("number")!) < 0.01, "\(name): \(f)")
            #expect(abs(f.baseline - e.number("baseline")!) < 0.01, "\(name): \(f)")
            #expect(abs(f.under - (e.number("under") ?? 0)) < 0.01, "\(name): \(f)")
            #expect(abs(f.underBaseline - (e.number("underBaseline") ?? 0)) < 0.01, "\(name): \(f)")
            if let icon = e.number("icon") { #expect(abs(f.icon - icon) < 0.01, "\(name): \(f)") }
        }
    }

    /// Whatever the face and the size: the number is the larger, a rate is never under 7 pt (it goes) and a state's
    /// word always shows.
    @Test func theWordsStayReadable() {
        for kind in PumpShapeKind.allCases {
            for (name, p, shown) in PumpShapeRenders.states {
                for rate in [0, 0.28, 0.57, 2.4] where p.rate != nil {
                    var p = p
                    p.rate = rate
                    guard
                        let face = PumpFace.of(
                            p, kind: kind, now: Self.now, full: PumpScale().tip(0.57), shown: shown,
                            words: .en)
                    else { continue }
                    for r in [15, 23, 32, 42] as [CGFloat] {
                        let o = PumpOutline.of(face, c: .zero, r: r)
                        let w = PumpShape.words(
                            face, circle: o.tr, band: PumpShape.bandWidth(r, d: 1), d: 1
                        ).fit
                        #expect(w.number >= w.under, "\(kind) \(name) \(r)")
                        #expect(w.under == 0 || face.underKind == .word || w.under >= 7, "\(kind) \(name) \(r)")
                        #expect(
                            face.underKind != .word || face.border == .ring || w.under > 0, "\(kind) \(name) \(r)")
                    }
                }
            }
        }
    }

    static func card(_ j: JSON) -> PumpCard {
        let c = j.child("card")
        func num(_ k: String) -> Double? { c.number(k) }
        let bolus =
            (c["bolus"] as? [NSNumber]).map {
                PumpCard.Bolus(delivered: $0[0].doubleValue, programmed: $0[1].doubleValue)
            }
            ?? (c["bolusPercent"] as? NSNumber).map {
                PumpCard.Bolus(delivered: 0, programmed: 0, percent: $0.doubleValue)
            }
        let ext = (c["extended"] as? [NSNumber]).map {
            PumpCard.Extended(end: now + $0[0].int64Value, length: $0[1].int64Value)
        }
        return PumpCard(
            t: now - Int64(num("age") ?? 0), iob: num("iob"), sendsIob: c.bool("sendsIob") ?? true, rate: num("rate"),
            flow: PumpFlow(rawValue: c.string("flow") ?? "flowing")!, usual: num("usual"), bolus: bolus,
            extended: ext,
            states: (c["overrides"] as? [String] ?? []).map { PumpCard.State(OverrideKind(rawValue: $0)!) },
            iobT: num("iobAge").map { now - Int64($0) })
    }

    @Test(arguments: list("faces")) func face(_ j: JSON) {
        let p = Self.card(j)
        let words: CardWords = j.string("locale") == "es" ? .es : .en
        let full = j.number("tipFixed") ?? PumpScale().tip(p.usual)
        let shown = Set((j["shown"] as? [String] ?? []).map { OverrideKind(rawValue: $0)! })
        let f = PumpFace.of(
            p, kind: PumpShapeKind(rawValue: j.string("kind")!)!, now: Self.now, full: full, shown: shown, words: words)
        guard let e = j["expect"] as? [String: Any] else {
            #expect(f == nil)
            return
        }
        let x = JSON(e)
        guard let f else {
            Issue.record("no shape")
            return
        }
        #expect(f.outline.rawValue == x.string("outline"))
        #expect(abs(f.level - x.number("level")!) < 0.005, "level \(f.level)")
        #expect(f.body.rawValue == x.string("body"))
        #expect(f.border.rawValue == x.string("border"))
        #expect(f.main == x.string("main"))
        #expect(f.under == x.string("under"))
        #expect(f.underKind.rawValue == x.string("underKind"))
        #expect(f.icon?.rawValue == x.string("icon"))
        #expect(f.strike == x.bool("strike"))
        if let ring = x.number("ring") {
            #expect(abs((f.ring ?? -1) - ring) < 0.0001, "ring \(f.ring ?? -1)")
        } else {
            #expect(f.ring == nil)
        }
    }
}

/// Pictures of the shape for a person to look at (not a test of pixels): with `PUMP_SHAPE_OUT=<dir>` set, the
/// intensity strip and every state, light and dark, drop and cookie, and a whole card with a pump.
@Suite struct PumpShapeRenders {
    static let out = ProcessInfo.processInfo.environment["PUMP_SHAPE_OUT"]

    static func canvas(_ w: CGFloat, _ h: CGFloat, scale: CGFloat = 3) -> CGContext {
        let ctx = CGContext(
            data: nil, width: Int(w * scale), height: Int(h * scale), bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        ctx.translateBy(x: 0, y: h * scale)
        ctx.scaleBy(x: scale, y: -scale)
        return ctx
    }
    static func write(_ ctx: CGContext, _ name: String) {
        guard let out, let img = ctx.makeImage() else { return }
        let url = URL(fileURLWithPath: out).appending(path: "\(name).png")
        let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
        CGImageDestinationAddImage(dest, img, nil)
        CGImageDestinationFinalize(dest)
    }

    static func shape(
        _ ctx: CGContext, _ p: PumpCard, _ kind: PumpShapeKind, at c: CGPoint, r: CGFloat, _ pal: GraphPalette,
        shown: Set<OverrideKind> = []
    ) {
        guard
            let f = PumpFace.of(
                p, kind: kind, now: PumpShapeFixtureTests.now, full: PumpScale().tip(p.usual),
                shown: shown, words: .en)
        else { return }
        let k = PumpInks.of(f, peak: p.peak, ground: PumpRgb(pal.bg), pal)
        PumpShape.draw(ctx, f, k, center: c, radius: r, d: 1, words: .en)
    }

    static let now = PumpShapeFixtureTests.now
    static func card(
        _ iob: Double?, rate: Double? = 0.57, flow: PumpFlow = .flowing, age: Int64 = 60,
        overrides: [OverrideKind] = [], bolus: PumpCard.Bolus? = nil, ext: PumpCard.Extended? = nil,
        sends: Bool = true
    ) -> PumpCard {
        PumpCard(
            t: now - age, iob: iob, sendsIob: sends, rate: rate, flow: flow, usual: 0.57, bolus: bolus, extended: ext,
            states: overrides.map { PumpCard.State($0) })
    }

    static let states: [(String, PumpCard, Set<OverrideKind>)] = [
        ("Fresh", card(1.8), []),
        ("Low rate", card(1.8, rate: 0.28), []),
        ("A lot", card(1.8, rate: 1.4), []),
        ("0u", card(0), []),
        ("0.25u", card(0.25), []),
        ("−0.3", card(-0.3, rate: 0.17), []),
        ("Holding", card(0.4, rate: 0, flow: .holding), []),
        ("Old", card(1.8, age: 22 * 60), []),
        ("No data", card(nil), []),
        ("No rate", card(2, rate: nil), []),
        ("Paused alone", card(0.9, rate: 0, flow: .paused, overrides: [.paused]), []),
        ("Paused beside", card(0.9, rate: 0, flow: .paused, overrides: [.paused]), [.paused]),
        ("Stopped alone", card(1.8, rate: 0, flow: .stopped, overrides: [.stopped]), []),
        ("Stopped beside", card(1.8, rate: 0, flow: .stopped, overrides: [.stopped]), [.stopped]),
        ("Sport alone", card(0.3, rate: 0.34, overrides: [.less]), []),
        ("Boost alone", card(2.2, rate: 0.91, overrides: [.more]), []),
        ("Limited alone", card(1.2, overrides: [.limited]), []),
        ("Manual alone", card(1.2, overrides: [.manual]), []),
        ("Sleep alone", card(1.2, overrides: [.sleep]), []),
        ("Bolus", card(3, overrides: [.bolus], bolus: .init(delivered: 3, programmed: 6.5)), []),
        ("Extended", card(2.7, overrides: [.extended], ext: .init(end: now + 62 * 60, length: 7200)), []),
        ("12.6u", card(12.6), []),
    ]

    @Test(.enabled(if: out != nil)) func pictures() {
        for dark in [false, true] {
            let pal = GraphPalette.of(dark: dark)
            let theme = dark ? "dark" : "light"
            // the intensity strip: 0 … 12.6u, drop over cookie
            let vs = [0, 0.25, 0.5, 1, 2, 4, 8, 12.6]
            var ctx = Self.canvas(CGFloat(vs.count) * 96 + 16, 2 * 96 + 16)
            ctx.setFillColor(pal.bg)
            ctx.fill(CGRect(x: 0, y: 0, width: 2000, height: 2000))
            for (row, kind) in [PumpShapeKind.drop, .cookie].enumerated() {
                for (i, v) in vs.enumerated() {
                    Self.shape(
                        ctx, Self.card(v), kind,
                        at: CGPoint(x: 8 + 48 + CGFloat(i) * 96, y: 8 + 48 + CGFloat(row) * 96),
                        r: 36, pal)
                }
            }
            Self.write(ctx, "intensity-\(theme)")
            // every state
            for kind in PumpShapeKind.allCases {
                let cols = 6, cell: CGFloat = 110
                let rows = (Self.states.count + cols - 1) / cols
                ctx = Self.canvas(CGFloat(cols) * cell, CGFloat(rows) * (cell + 16))
                ctx.setFillColor(pal.bg)
                ctx.fill(CGRect(x: 0, y: 0, width: 2000, height: 2000))
                for (i, (name, p, shown)) in Self.states.enumerated() {
                    let x = CGFloat(i % cols) * cell, y = CGFloat(i / cols) * (cell + 16)
                    Self.shape(
                        ctx, p, kind, at: CGPoint(x: x + cell / 2, y: y + cell / 2 + 4), r: 40, pal, shown: shown)
                    Ink.draw(
                        ctx, name, x: x + cell / 2, y: y + cell + 10, Ink.font(10, .medium), pal.inkSoft, align: 0.5)
                }
                Self.write(ctx, "states-\(kind.rawValue)-\(theme)")
            }
            // whole cards: the panel and the 332×138 widget
            let t = TimeInterval(Self.now)
            let readings = (0..<144).map { i in
                GraphReading(t: t - Double(143 - i) * 300, v: 120 + 40 * sin(Double(i) / 12), rate: 0.4)
            }
            for (name, surface, size) in [
                ("panel", CardSurface.menubarCard, CGSize(width: 360, height: 220)),
                ("widget", .widgetCombined, CGSize(width: 332, height: 138)),
            ] {
                let data = CardData(readings: readings, now: t, pump: Self.card(2.4))
                if let img = GlucoseCard.image(
                    surface: surface, size: size, config: GraphConfig(), data: data, unit: .mgdl, dark: dark, scale: 3)
                {
                    ctx = Self.canvas(size.width, size.height)
                    ctx.setFillColor(pal.bg)
                    ctx.fill(CGRect(x: 0, y: 0, width: 2000, height: 2000))
                    ctx.saveGState()
                    ctx.translateBy(x: 0, y: size.height)
                    ctx.scaleBy(x: 1, y: -1)
                    ctx.draw(img, in: CGRect(origin: .zero, size: size))
                    ctx.restoreGState()
                    Self.write(ctx, "card-\(name)-\(theme)")
                }
            }
        }
    }
}
