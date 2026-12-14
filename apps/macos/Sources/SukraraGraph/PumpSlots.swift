// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreGraphics
import Foundation
import SukraraCore

/// One pump state in a header slot (docs/50 "Slots and their priority"; contracts/graph/pump/slots.json; Android's
/// `PumpSlot` the same): the slot rule, a ring for a state that ends (`share` = its time left of the whole, emptying; a
/// bolus's delivered of programmed, filling) and a filled rounded square with no border for one that doesn't (nil);
/// `main` the time (left on a ring, since on a square) or a bolus's count-up, `sub` the mode's value or its word.
struct PumpSlot: Equatable {
    var kind: OverrideKind
    var share: Double?
    var main: String
    var sub: String
    /// The spoken sentence's pieces: the state's own `detail` (a mode's value or word, a bolus's count-up, the units
    /// still to come) and its time.
    var detail: String? = nil
    var leftS: Int64? = nil
    var sinceS: Int64? = nil
    /// A bolus's dose, as written without its unit ("6.5").
    var dose: String? = nil

    var ring: Bool { share != nil }

    /// The layout report's and the fixture's words: kind, the ring's share (two decimals) or square, the two lines.
    var describe: String {
        let look =
            share.map { "ring " + String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), $0) } ?? "square"
        return "\(kind.rawValue) \(look) \(main) · \(sub)"
    }
}

/// The pump's states in the header slots: what each says, which slots take them, and how one is drawn (PumpSlots.kt).
enum PumpSlots {
    /// Whether the slots may show `p`'s states at `now`: only fresh data (a state without its age is never shown).
    static func live(_ p: PumpCard, now: Int64) -> Bool { now - p.t < p.stale }

    /// `p`'s states as slots, most important first; none while its data is old (`live`).
    static func of(
        _ p: PumpCard, now: Int64, unit: GlucoseUnit, words w: CardWords, names: [OverrideKind: String] = [:]
    ) -> [PumpSlot] {
        guard live(p, now: now) else { return [] }
        // her own name for a mode (`pump.modeNames`) takes the place of her system's word
        return p.states.compactMap { s in
            var s = s
            if let name = names[s.kind], !name.trimmingCharacters(in: .whitespaces).isEmpty { s.name = name }
            return one(s, p, now: now, unit: unit, w)
        }
    }

    private static func whole(_ v: Double) -> Int { Int(v.rounded(.toNearestOrAwayFromZero)) }

    private static func one(_ s: PumpCard.State, _ p: PumpCard, now: Int64, unit: GlucoseUnit, _ w: CardWords)
        -> PumpSlot?
    {
        let since = s.since.map { max(0, now - $0) }
        let left = s.end.flatMap { $0 > now ? $0 - now : nil }
        let span: Int64? = {
            guard let e = s.end, let b = s.since, e > b else { return nil }
            return e - b
        }()
        // a state that ends: its time left on the ring (the share of the whole, a full ring when the start isn't known);
        // one that doesn't: the time since it began on the square
        func timed(_ sub: String, _ detail: String? = nil) -> PumpSlot {
            if let left {
                return PumpSlot(
                    kind: s.kind, share: span.map { Double(left) / Double($0) } ?? 1,
                    main: w.duration(TimeInterval(left), up: true), sub: sub, detail: detail, leftS: left)
            }
            return PumpSlot(
                kind: s.kind, share: nil, main: since.map { w.duration(TimeInterval($0)) } ?? sub,
                sub: since == nil ? "" : sub, detail: detail, sinceS: since)
        }
        let d = w.drawn
        switch s.kind {
        case .stopped, .pauseOver:
            return PumpSlot(
                kind: s.kind, share: nil, main: since.map { w.duration(TimeInterval($0)) } ?? d.pumpStopped,
                sub: since == nil ? "" : d.pumpStopped, sinceS: since)
        case .paused:
            return timed(d.pumpPaused)
        case .bolus:
            guard let b = p.bolus else { return nil }
            // only its share said (AAPS): the share, no dose
            if let pct = b.percent {
                let share = w.floor.percent("\(Int(pct.rounded()))")
                return PumpSlot(kind: s.kind, share: min(1, max(0.001, b.share)), main: share, sub: "", detail: share)
            }
            let sep = w.locale.decimalSeparator ?? "."
            let count = String(format: "%.1f", locale: Locale(identifier: "en_US_POSIX"), b.delivered)
                .replacingOccurrences(of: ".", with: sep)
            return PumpSlot(
                kind: s.kind, share: min(1, max(0.001, b.delivered / max(b.programmed, 0.01))), main: count,
                sub: d.pumpOf(PumpAmount.units(b.programmed, locale: w.locale)), detail: count,
                dose: PumpAmount.of(b.programmed, locale: w.locale))
        case .extended:
            guard let e = p.extended else { return nil }
            let l = max(0, e.end - now)
            let len = Double(max(e.length, 60))
            // the insulin still to come: its share of the slow part's units, as its time left says
            let toCome = e.units.map { $0 * min(1, Double(l) / len) }
            return PumpSlot(
                kind: s.kind, share: min(1, max(0.001, Double(l) / len)), main: w.duration(TimeInterval(l), up: true),
                sub: toCome.map { "+" + PumpAmount.units($0, locale: w.locale) } ?? d.pumpExtended,
                detail: toCome.map { PumpAmount.of($0, locale: w.locale) }, leftS: l)
        case .limited:
            return timed(d.pumpLimited)
        case .manual:
            let pct = s.percent.map { "\(whole($0))%" }
            return PumpSlot(
                kind: s.kind, share: nil, main: since.map { w.duration(TimeInterval($0)) } ?? (pct ?? d.pumpManual),
                sub: since == nil ? "" : pct ?? d.pumpManual, detail: pct, sinceS: since)
        case .more:
            // the owner: the value when it has one ("+35%", a target), else her system's word
            let pct: String? = s.percent.flatMap { p in
                let k = whole(p) - 100
                return k == 0 ? nil : "\(k > 0 ? "+" : "−")\(abs(k))%"
            }
            let word = pct ?? s.target.map { unit.format(whole($0), locale: w.locale) } ?? d.pumpMode(s.name, s.kind)
            return timed(word, word)
        case .less:
            let word =
                s.target.map { unit.format(whole($0), locale: w.locale) } ?? s.percent.map { "\(whole($0))%" }
                ?? d.pumpMode(s.name, s.kind)
            return timed(word, word)
        case .sleep:
            let word = d.pumpMode(s.name, s.kind)
            return timed(word, word)
        case .treatment:
            return nil
        }
    }

    /// What one place beside the shape shows (`order`).
    enum Pick: Equatable {
        case state(PumpSlot)
        /// The treatment logged in Sukrara (the last-treatment slot), priority 10.
        case treatment
        /// The user's `i`-th metric with data (the 7-day ring, then the 30-day one in the defaults).
        case ring(Int)
    }

    /// The places beside the shape, slot 2 first, at most `room`: every state by its priority with the `treatment`
    /// logged in Sukrara between less insulin and sleep, then the user's `rings` metrics (slot 2's ring when no state
    /// takes it; slot 3 the second state, else the ring slot 2 gave up, else the next one).
    static func order(_ states: [PumpSlot], treatment: Bool, rings: Int, room: Int) -> [Pick] {
        let t = OverrideKind.allCases.firstIndex(of: .treatment)!
        func rank(_ k: OverrideKind) -> Int { OverrideKind.allCases.firstIndex(of: k)! }
        let before = states.filter { rank($0.kind) < t }.map { Pick.state($0) }
        let after = states.filter { rank($0.kind) > t }.map { Pick.state($0) }
        let all = before + (treatment ? [.treatment] : []) + after + (0..<max(0, rings)).map { Pick.ring($0) }
        return Array(all.prefix(max(0, room)))
    }

    /// The state's colours, opaque over the ground: the ring's progress, its words and icon, the square's fill, the
    /// square's words and icon, the time, the ring's track.
    struct Inks: Equatable {
        var ring, ink, fill, squareInk, number, track: CGColor
    }

    /// More insulin's amber (round 17: the golden end, kept apart from high glucose's orange amber).
    static func boost(dark: Bool) -> PumpRgb { PumpRgb(hex: dark ? 0xFFD045 : 0xB38600) }
    /// Sleep's indigo.
    static func sleep(dark: Bool) -> PumpRgb { PumpRgb(hex: dark ? 0x9FA8DA : 0x3949AB) }

    static func inks(_ kind: OverrideKind, _ pal: GraphPalette, ground g: PumpRgb) -> Inks {
        if pal.knockout {
            // tinted widgets: hue is lost; white words and progress, a faint white track and fill
            let white = CGColor(gray: 1, alpha: 1)
            return Inks(
                ring: white, ink: white, fill: CGColor(gray: 1, alpha: 0.22), squareInk: white, number: white,
                track: CGColor(gray: 1, alpha: 0.25))
        }
        let dark = pal.dark
        func o(_ c: PumpRgb, _ a: Double = 1) -> CGColor { PumpTone.over(c, a, g).cg }
        let ink = PumpRgb(pal.ink)
        let greyRing = o(ink, 0.7), greyInk = o(ink, 0.8), greyFill = o(PumpRgb(pal.inkSoft), dark ? 0.24 : 0.16)
        let ring: CGColor, words: CGColor, fill: CGColor
        switch kind {
        case .stopped, .pauseOver:
            let low = PumpRgb(pal.low)
            (ring, words, fill) = (o(low), o(low), o(low, dark ? 0.26 : 0.14))
        case .limited, .manual:
            (ring, words, fill) = (o(PumpRgb(pal.inkSoft)), greyInk, greyFill)
        case .less:
            let c = PumpRgb(TreatmentMarks.color("long", dark: dark))
            (ring, words, fill) = (
                o(c), o(PumpRgb(TreatmentMarks.tonalInk("long", dark: dark))), o(c, dark ? 0.26 : 0.14)
            )
        case .more:
            let c = boost(dark: dark)
            (ring, words, fill) = (o(c), boostInk(c, dark: dark, ground: g), o(c, dark ? 0.26 : 0.16))
        case .sleep:
            let c = sleep(dark: dark)
            (ring, words, fill) = (o(c), o(c), o(c, dark ? 0.26 : 0.14))
        case .bolus, .extended:
            let c = PumpRgb(TreatmentMarks.color("rapid", dark: dark))
            (ring, words, fill) = (
                o(c), o(PumpRgb(TreatmentMarks.tonalInk("rapid", dark: dark))), o(c, dark ? 0.26 : 0.14)
            )
        default:
            (ring, words, fill) = (greyRing, greyInk, greyFill)
        }
        return Inks(ring: ring, ink: words, fill: fill, squareInk: words, number: o(ink), track: pal.grid)
    }

    /// Words in more insulin's amber: the colour itself in dark; in light a deeper shade that keeps 4.5:1 on `g`.
    private static func boostInk(_ c: PumpRgb, dark: Bool, ground g: PumpRgb) -> CGColor {
        let base = PumpTone.over(c, 1, g)
        if dark { return base.cg }
        var k = 0.0, ink = base
        while k < 0.6, PumpTone.contrast(ink, g) < 4.5 {
            k += 0.025
            ink = PumpTone.mix(base, .black, k)
        }
        return ink.cg
    }

    private static func fit(_ s: String, _ size: CGFloat, _ weight: NSFont.Weight, room: CGFloat) -> CGFloat {
        min(size, size * room / max(Ink.width(s, Ink.font(size, weight)), 1))
    }

    /// Draw `s` in the slot of `r` around `c` (round 16's `drawState`): a ring with its time left (grey track, the
    /// state's colour from 12 o'clock) or a rounded square with no border, simply filled, with the time since; the
    /// state's icon above the time, the value or word under it.
    /// `square` = the panel's morph between ring (0) and square (1) while a state gains or loses its end (`CardMotion`);
    /// nil = drawn as it is.
    static func draw(
        _ ctx: CGContext, _ s: PumpSlot, _ inks: Inks, center c: CGPoint, radius r: CGFloat, rec: CardLayout? = nil,
        square: CGFloat? = nil
    ) {
        let inner: CGFloat
        let words: CGColor
        if let m = square {
            // the ring's outline becomes the square's: the size and the corners meet halfway, the ring's stroke fades
            // out as the fill fades in
            let sw = r * 0.2, rr = r - sw / 2
            let hs = rr + (r * 0.84 - rr) * m
            let rho = hs + (hs * 0.42 - hs) * m
            let box = CGRect(x: c.x - hs, y: c.y - hs, width: 2 * hs, height: 2 * hs)
            let path = CGPath(roundedRect: box, cornerWidth: rho, cornerHeight: rho, transform: nil)
            ctx.saveGState()
            ctx.setAlpha(m)
            ctx.addPath(path); ctx.setFillColor(inks.fill); ctx.fillPath()
            ctx.setAlpha(1 - m)
            ctx.setLineWidth(sw * (1 - m)); ctx.setLineCap(.round)
            ctx.addPath(path); ctx.setStrokeColor(inks.ring); ctx.strokePath()
            ctx.restoreGState()
            inner = (r - sw) + (hs * 0.92 - (r - sw)) * m
            words = m < 0.5 ? inks.ink : inks.squareInk
        } else if let share = s.share {
            let sw = r * 0.2, rr = r - sw / 2
            ctx.saveGState()
            ctx.setLineWidth(sw); ctx.setLineCap(.round)
            ctx.setStrokeColor(inks.track)
            ctx.strokeEllipse(in: CGRect(x: c.x - rr, y: c.y - rr, width: 2 * rr, height: 2 * rr))
            ctx.setStrokeColor(inks.ring)
            let sweep = max(2, 360 * CGFloat(share)) * .pi / 180
            ctx.addArc(center: c, radius: rr, startAngle: -.pi / 2, endAngle: -.pi / 2 + sweep, clockwise: false)
            ctx.strokePath()
            ctx.restoreGState()
            inner = r - sw
            words = inks.ink
        } else {
            let hs = r * 0.84, rho = hs * 0.42
            ctx.saveGState()
            ctx.addPath(
                CGPath(
                    roundedRect: CGRect(x: c.x - hs, y: c.y - hs, width: 2 * hs, height: 2 * hs), cornerWidth: rho,
                    cornerHeight: rho, transform: nil))
            ctx.setFillColor(inks.fill); ctx.fillPath()
            ctx.restoreGState()
            inner = hs * 0.92
            words = inks.squareInk
        }
        let gs = r * 0.36
        icon(ctx, s.kind, box: CGRect(x: c.x - gs / 2, y: c.y - r * 0.42 - gs / 2, width: gs, height: gs), color: words)
        let size = fit(s.main, r * 0.5, .heavy, room: inner * 2 * 0.86)
        let base = c.y + r * 0.17
        Ink.draw(ctx, s.main, x: c.x, y: base, Ink.font(size, .heavy), inks.number, align: 0.5)
        if !s.sub.isEmpty {
            let sub = fit(s.sub, min(r * 0.3, size * 0.75), .bold, room: inner * 2 * 0.72)
            Ink.draw(ctx, s.sub, x: c.x, y: base + r * 0.375, Ink.font(sub, .bold), words, align: 0.5)
        }
        rec?.add("slot.state", CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r), s.describe)
    }

    /// Material Symbols Rounded, filled (Apache 2.0): "report" (the octagon, a pump that stopped itself) and
    /// "water_drop" (a fingerstick: Enter BG).
    private static let reportPath =
        "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm0-160q17 0 "
        + "28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480-440ZM363-120q-16 0-"
        + "30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-11 25.5-17t30.5-6h234q16 0 30.5 6t"
        + "25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143q-11 11-25.5 17t-30.5 6H363Z"
    private static let dropPath =
        "M480-80q-137 0-228.5-94T160-408q0-62 28-124t70-119q42-57 91-107t91-87q8-8 18.5-11.5T480-860q11 0 21.5 3.5T520-845q42 "
        + "37 91 87t91 107q42 57 70 119t28 124q0 140-91.5 234T480-80Zm11-120q12-1 20.5-9.5T520-230q0-14-9-22.5t-23-7.5q-41 3-87-"
        + "22.5T343-375q-2-11-10.5-18t-19.5-7q-14 0-23 10.5t-6 24.5q17 91 80 130t127 35Z"
    /// Immutable once built (CGPath has no mutating API), so sharing them across threads is safe.
    nonisolated(unsafe) private static let report: CGPath = SVGPath.parse(reportPath)
    nonisolated(unsafe) private static let drop: CGPath = SVGPath.parse(dropPath)

    /// The octagon (`stop`) or the drop, its ink centred in `box` (Glyphs.drawCentred on Android: the 960 box fitted).
    static func glyph(_ ctx: CGContext, stop: Bool, box: CGRect, color: CGColor) {
        let path = stop ? report : drop, ink = path.boundingBoxOfPath, k = min(box.width, box.height) / 960
        ctx.saveGState()
        ctx.translateBy(x: box.midX - ink.midX * k, y: box.midY - ink.midY * k)
        ctx.scaleBy(x: k, y: k)
        ctx.addPath(path)
        ctx.setFillColor(color)
        ctx.fillPath(using: .evenOdd)
        ctx.restoreGState()
    }

    /// A state's icon in `box` (its ink fitted to it): the octagon, ❙❙, the half-shield, the hand, the rocket, the
    /// runner, the moon, the ▼.
    static func icon(_ ctx: CGContext, _ kind: OverrideKind, box: CGRect, color: CGColor) {
        let s = box.width
        switch kind {
        case .stopped: glyph(ctx, stop: true, box: box, color: color)
        case .pauseOver: PumpIcons.draw(ctx, .paused, box: box.insetBy(dx: s * 0.05, dy: s * 0.05), color: color)
        case .bolus:
            TreatmentMarks.marker(ctx, "rapid", x: box.midX, y: box.midY + s * 0.03, r: s * 0.5, color: color)
        case .extended: extended(ctx, box, color)
        case .treatment: break
        default: PumpIcons.draw(ctx, kind, box: box.insetBy(dx: s * 0.04, dy: s * 0.04), color: color)
        }
    }

    /// An extended bolus: the bolus ▼ with its floor-line stretch running on from it (the chart's own picture of one),
    /// wider than the box and centred on it.
    private static func extended(_ ctx: CGContext, _ box: CGRect, _ color: CGColor) {
        let s = box.width, r = s * 0.5, lw = s * 0.2, len = s * 0.62
        let tx = box.midX - (2 * r + len) / 2 + r, ty = box.midY + s * 0.03
        TreatmentMarks.marker(ctx, "rapid", x: tx, y: ty, r: r, color: color)
        ctx.saveGState()
        ctx.setStrokeColor(color); ctx.setLineWidth(lw); ctx.setLineCap(.round)
        let ly = ty - r * 0.78 + lw / 2
        ctx.strokeLineSegments(between: [CGPoint(x: tx + r * 0.5, y: ly), CGPoint(x: tx + r + len - lw / 2, y: ly)])
        ctx.restoreGState()
    }
}
