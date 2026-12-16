// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// An opaque sRGB colour in 0…1 doubles: the shape's colours are worked out unrounded (the same arithmetic as
/// Android's `PumpRgb`) and every one is opaque, pre-blended over the card (no double opacity).
struct PumpRgb: Equatable {
    var r, g, b: Double

    static let black = PumpRgb(r: 0, g: 0, b: 0)
    static let white = PumpRgb(r: 1, g: 1, b: 1)

    init(r: Double, g: Double, b: Double) {
        self.r = r
        self.g = g
        self.b = b
    }
    init(hex v: UInt32) {
        self.init(r: Double((v >> 16) & 0xFF) / 255, g: Double((v >> 8) & 0xFF) / 255, b: Double(v & 0xFF) / 255)
    }
    /// `c`'s colour (its alpha ignored; `PumpTone.over` takes it).
    init(_ c: CGColor) {
        let k = c.converted(to: CGColorSpace(name: CGColorSpace.sRGB)!, intent: .defaultIntent, options: nil) ?? c
        let p = (k.components ?? [0, 0, 0, 1]).map(Double.init)
        self = p.count >= 3 ? PumpRgb(r: p[0], g: p[1], b: p[2]) : PumpRgb(r: p[0], g: p[0], b: p[0])
    }

    var cg: CGColor { CGColor(srgbRed: r, green: g, blue: b, alpha: 1) }
    /// "#RRGGBB".
    var hex: String {
        func q(_ v: Double) -> Int { Int((min(1, max(0, v)) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", q(r), q(g), q(b))
    }
}

/// The shape's colour arithmetic (docs/50 "The active-insulin shape"; contracts/graph/pump/shape.json; Android's
/// `PumpTone` the same): the log fill, the border fade, WCAG and APCA contrast, the text colour.
enum PumpTone {
    /// The insulin blue the fill runs to: the light theme's saturated one on both themes (white keeps 5:1 on it).
    static let base = PumpRgb(hex: 0x1A62D6)

    /// `c` at `a` laid over the opaque `g`.
    static func over(_ c: PumpRgb, _ a: Double, _ g: PumpRgb) -> PumpRgb {
        PumpRgb(r: g.r + (c.r - g.r) * a, g: g.g + (c.g - g.g) * a, b: g.b + (c.b - g.b) * a)
    }
    /// `a` → `b` by `t`.
    static func mix(_ a: PumpRgb, _ b: PumpRgb, _ t: Double) -> PumpRgb { over(b, t, a) }

    static func lum(_ c: PumpRgb) -> Double {
        func lin(_ v: Double) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(c.r) + 0.7152 * lin(c.g) + 0.0722 * lin(c.b)
    }
    /// The WCAG contrast ratio.
    static func contrast(_ a: PumpRgb, _ b: PumpRgb) -> Double {
        let la = lum(a), lb = lum(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
    /// CIE L* (D65).
    static func lightness(_ c: PumpRgb) -> Double {
        let y = lum(c)
        return 116 * (y > 0.008856 ? pow(y, 1.0 / 3) : 7.787 * y + 16.0 / 116) - 16
    }
    /// APCA 0.0.98G-4g lightness contrast Lc of `txt` on `bg` (positive: dark on light).
    static func apca(_ txt: PumpRgb, _ bg: PumpRgb) -> Double {
        func y(_ c: PumpRgb) -> Double {
            let v = 0.2126729 * pow(c.r, 2.4) + 0.7151522 * pow(c.g, 2.4) + 0.0721750 * pow(c.b, 2.4)
            return v < 0.022 ? v + pow(0.022 - v, 1.414) : v
        }
        let yt = y(txt), yb = y(bg)
        guard abs(yb - yt) >= 0.0005 else { return 0 }
        if yb > yt {
            let s = (pow(yb, 0.56) - pow(yt, 0.57)) * 1.14
            return s < 0.1 ? 0 : (s - 0.027) * 100
        }
        let s = (pow(yb, 0.65) - pow(yt, 0.62)) * 1.14
        return s > -0.1 ? 0 : (s + 0.027) * 100
    }

    /// 0…1 on the log curve: ln(1 + v/a) ÷ ln(1 + top/a), a = her typical peak ÷ 10, top = 2.5 × it (peak ≥ 2u).
    static func strength(_ v: Double, peak: Double) -> Double {
        let p = max(PumpPeak.atLeast, peak), a = p / 10, top = p * 2.5
        return min(1, max(0, log(1 + max(0, v) / a) / log(1 + top / a)))
    }
    /// The low fill's border: 1 at 0u, gone from 0.45u, 1 − smoothstep between.
    static func borderWeight(_ v: Double) -> Double {
        let x = min(1, max(0, v / 0.45))
        return 1 - x * x * (3 - 2 * x)
    }

    /// `start` faded towards `fill` as far as `kMax` while it keeps `keep`:1.
    static func faded(_ start: PumpRgb, on fill: PumpRgb, upTo kMax: Double, keep: Double) -> PumpRgb {
        var k = kMax, c = mix(start, fill, k)
        while k > 0, contrast(c, fill) < keep {
            k -= 0.025
            c = mix(start, fill, max(0, k))
        }
        return c
    }
    /// `start` faded towards `fill` as far as `kMax` while it keeps `wcag`:1, or APCA |Lc| `lc` where even `start`
    /// can't reach `wcag`.
    static func floorFade(_ start: PumpRgb, on fill: PumpRgb, upTo kMax: Double, wcag: Double, lc: Double) -> PumpRgb {
        let useW = contrast(start, fill) >= wcag
        func ok(_ c: PumpRgb) -> Bool { useW ? contrast(c, fill) >= wcag : abs(apca(c, fill)) >= lc }
        var k = kMax, c = mix(start, fill, k)
        while k > 0, !ok(c) {
            k -= 0.025
            c = mix(start, fill, max(0, k))
        }
        return k > 0 ? c : start
    }
    /// The rate's digits (≥ 4.5:1, else Lc 60) and its unit a step quieter (≥ 2.5:1, else Lc 45), from `ink` on `fill`.
    static func rateInks(_ ink: PumpRgb, on fill: PumpRgb) -> (PumpRgb, PumpRgb) {
        (
            floorFade(ink, on: fill, upTo: 0.35, wcag: 4.5, lc: 60),
            floorFade(ink, on: fill, upTo: 0.8, wcag: 2.5, lc: 45)
        )
    }

    /// The fill and its text for active insulin `v`: the insulin blue at the log strength over `ground`; the text the
    /// near-black navy or white, whichever has the higher APCA |Lc|; where white wins but misses 3:1 the fill deepens.
    struct Tone: Equatable {
        var strength: Double
        var fill: PumpRgb
        var ink: PumpRgb
        var white: Bool
        var rate: PumpRgb
        var unit: PumpRgb
    }

    static func tone(_ v: Double, peak: Double, ground g: PumpRgb) -> Tone {
        let t0 = strength(v, peak: peak)
        var t = t0
        var fill = over(base, t, g)
        let deep = mix(base, .black, 0.94)
        let whiteWins = abs(apca(.white, fill)) > abs(apca(deep, fill))
        if whiteWins {
            while t < 1, contrast(.white, fill) < 3 {
                t = min(1, t + 0.005)
                fill = over(base, t, g)
            }
        }
        let ink = whiteWins ? PumpRgb.white : deep
        let (rate, unit) = rateInks(ink, on: fill)
        return Tone(strength: t0, fill: fill, ink: ink, white: whiteWins, rate: rate, unit: unit)
    }

    /// The number's size, × the text radius, by its length (1 character 0.98 … 5 and more 0.52).
    static func size(_ text: String) -> Double {
        switch text.count {
        case ...1: 0.98
        case 2: 0.86
        case 3: 0.74
        case 4: 0.62
        default: 0.52
        }
    }
    /// The number never shrinks under this × the text radius while the rate line shows: then the rate goes.
    static let minNumber = 0.42
}

/// What the shape shows for a card's pump at `now` (docs/50 "States"; contracts/graph/pump/shape.json `faces`;
/// Android's `PumpFace` the same): the outline, the body, the border, the words, the icon. nil = no shape (iLet).
struct PumpFace: Equatable {
    enum Outline: String { case drop, cookie, octagon }
    /// What fills the body: the insulin fill, the card's ground (0u, a minus), the paused grey or stopped red octagon
    /// (alone), old data's grey, no data's grey.
    enum Body: String { case insulin, ground, paused, stopped, old, missing }
    /// The edge: none, the band in the insulin tone (0u, a minus), the low fill's fading band, the dashed ring (no
    /// data), the outside ring of a bolus or an extended bolus.
    enum Border: String { case none, band, fade, dashed, ring }
    enum Under: String { case none, rate, word }

    var outline: Outline
    /// The point / ruffle, 0 (round) … 1 (full).
    var level: Double
    var body: Body
    var border: Border
    /// The outside ring's share (a bolus: delivered of programmed; an extended bolus: the time left).
    var ring: Double?
    var main: String
    var under: String?
    var underKind: Under
    /// A state's icon on the shape alone.
    var icon: OverrideKind?
    var strike: Bool
    /// The active insulin the fill is toned for (0 for every body but the insulin fill).
    var v: Double
    /// What the outside ring shows (`ring`): a bolus going in or an extended bolus's slow part; nil = no ring.
    var ringKind: OverrideKind? = nil

    /// The kinds whose icon the shape wears alone.
    static let iconKinds: [OverrideKind] = [.paused, .limited, .manual, .more, .less, .sleep]

    /// `shown` = the pump states a slot beside the shape shows (G2): a state shown there isn't repeated on the shape.
    /// `full` = *Full at* (u/h): the point is full there; nil = no scale (the neutral form).
    static func of(
        _ p: PumpCard, kind: PumpShapeKind, now: Int64, full: Double?, shown: Set<OverrideKind>, words w: CardWords
    ) -> PumpFace? {
        guard p.sendsIob else { return nil }
        // the number by its own time, what the pump is doing by the rest's
        let age = now - p.numberT
        let missing = p.iob == nil || age >= p.lost
        let stale = !missing && age >= p.stale
        let live = !stale && !missing && now - p.t < p.stale
        let iob = missing ? 0 : p.iob ?? 0
        let paused = live && p.flow == .paused
        let stopped = live && (p.flow == .stopped || p.flow == .pauseOver)
        let holding = live && p.flow == .holding
        let still = p.flow != .flowing
        // a fresh number over an older status: the neutral form, as a source that sends no rate
        let alongside = !missing && !stale && !live
        let bolusHere = live && p.bolus != nil && !shown.contains(.bolus)
        let extHere = live && !bolusHere && p.extended != nil && !shown.contains(.extended)
        let ringed = bolusHere || extHere
        // the state shows in its own slot; only when no slot beside shows a pump state is the shape alone
        let alone = shown.subtracting([.treatment]).isEmpty
        let stateFill = (paused || stopped) && alone
        let hollow = live && !ringed && !stateFill && iob < 0.005
        let level: Double =
            missing || alongside
            ? 0.5 : still ? 0 : p.rate.flatMap { r in full.map { min(1, max(0, r / max($0, 0.001))) } } ?? 0.5
        let outline: Outline = live && (paused || stopped) ? .octagon : kind == .drop ? .drop : .cookie
        let body: Body =
            missing ? .missing : stale ? .old : stateFill ? (stopped ? .stopped : .paused) : hollow ? .ground : .insulin
        let lowFade = body == .insulin && !ringed && PumpTone.borderWeight(max(0, iob)) > 0.002
        let border: Border =
            missing ? .dashed : ringed ? .ring : hollow ? .band : lowFade ? .fade : .none
        let ring: Double? =
            bolusHere
            ? p.bolus.map(\.share)
            : extHere ? p.extended.map { Double(max(0, $0.end - now)) / Double(max($0.length, 60)) } : nil
        // only its share said (AAPS): the share, nothing under it
        let pctBolus = bolusHere ? p.bolus?.percent : nil
        let count: String? =
            bolusHere
            ? p.bolus.map {
                String(format: "%.1f", $0.delivered).replacingOccurrences(
                    of: ".", with: w.locale.decimalSeparator ?? ".")
            } : nil
        let main =
            missing
            ? "--"
            : pctBolus.map { w.floor.percent("\(Int($0.rounded()))") } ?? count ?? PumpAmount.of(iob, locale: w.locale)
        let word: String? =
            pctBolus != nil
            ? nil
            : bolusHere
                ? p.bolus.map { w.drawn.pumpOf(PumpAmount.units($0.programmed, locale: w.locale)) }
                : stale
                    ? w.drawn.pumpAgo(w.duration(TimeInterval(age)))
                    : missing ? w.drawn.pumpNoData : stopped && alone ? w.drawn.pumpStopped : nil
        var rate: String? =
            word == nil && live && pctBolus == nil
            ? (holding || paused || stopped
                ? PumpAmount.rate(0, locale: w.locale)
                : p.rate.map { PumpAmount.rate($0, locale: w.locale) })
            : nil
        // alone, the state slot 2 would show wears its icon, in the rate's place
        let top = live && alone && !stopped ? p.overrides.first : nil
        let icon = top.flatMap { iconKinds.contains($0) ? $0 : nil }
        if icon != nil { rate = nil }
        return PumpFace(
            outline: outline, level: level, body: body, border: border, ring: ring, main: main, under: word ?? rate,
            underKind: word != nil ? .word : rate != nil ? .rate : .none, icon: icon, strike: stale,
            v: body == .insulin ? max(0, iob) : 0, ringKind: bolusHere ? .bolus : extHere ? .extended : nil)
    }

    /// Whether the body is drawn smaller than the outline (a band inside it, or the outside ring).
    var banded: Bool { border != .none }

    /// The layout report's words: outline, body, border, the number, the line under it, the icon.
    var describe: String {
        ([outline.rawValue, body.rawValue, border.rawValue, main] + [under, icon?.rawValue].compactMap { $0 }
            + (strike ? ["struck"] : [])).joined(separator: " ")
    }
}

/// The shape's colours for a face, all opaque over `ground` (`pal` the card's palette).
struct PumpInks: Equatable {
    var fill: PumpRgb
    var ink: PumpRgb
    /// The line under the number: its digits and its unit a step quieter.
    var under: PumpRgb
    var unit: PumpRgb
    /// The band (0u, a minus, the low fill's border), the dashes and their gaps, the ring's track and progress.
    var band: PumpRgb
    var gap: PumpRgb
    var progress: PumpRgb
    /// The icon on the shape alone.
    var icon: PumpRgb

    static func of(_ f: PumpFace, peak: Double, ground g: PumpRgb, _ pal: GraphPalette) -> PumpInks {
        let dark = pal.dark
        let ink = PumpRgb(pal.ink), soft = PumpRgb(pal.inkSoft), low = PumpRgb(pal.low)
        let accent = PumpRgb(TreatmentMarks.tonalInk("rapid", dark: dark))
        let t = PumpTone.tone(f.v, peak: peak, ground: g)
        var fill = t.fill, text = t.ink, rate = t.rate, unit = t.unit
        var word: PumpRgb? = nil
        var iconCol = t.ink
        switch f.body {
        case .insulin: break
        case .ground:
            fill = g
            text = PumpTone.over(ink, 1, g)
        case .paused:
            fill = PumpTone.over(soft, dark ? 0.24 : 0.16, g)
            text = ink
            (rate, unit) = PumpTone.rateInks(text, on: fill)
            iconCol = PumpTone.over(ink, 0.8, g)
        case .stopped:
            fill = PumpTone.over(low, dark ? 0.26 : 0.14, g)
            text = ink
            (rate, unit) = PumpTone.rateInks(text, on: fill)
            word = low
        case .old, .missing:
            fill = PumpTone.over(soft, dark ? 0.16 : 0.10, g)
            text = soft
            (rate, unit) = PumpTone.rateInks(text, on: fill)
            word = soft
        }
        if f.body == .ground {
            // the rate on the card's own ground, in the insulin tone
            rate = PumpTone.faded(accent, on: g, upTo: 0.35, keep: 4.5)
            unit = PumpTone.faded(accent, on: g, upTo: 0.8, keep: 2.5)
        }
        // a word ("22m ago", "no data", "stopped") in its state's ink, its unit a step quieter; a bolus's "of 6.5u" and
        // the rate in the rate's inks
        var under = rate, underUnit = unit
        if f.underKind == .word && f.border != .ring, let word {
            under = word
            underUnit = PumpTone.faded(word, on: fill, upTo: 0.8, keep: 2.5)
        }
        let band: PumpRgb =
            switch f.border {
            case .band: PumpTone.over(accent, 0.5, g)
            case .fade: PumpTone.mix(fill, PumpTone.over(accent, 0.5, g), PumpTone.borderWeight(f.v))
            case .dashed: PumpTone.over(soft, 0.6, g)
            case .ring: PumpRgb(pal.grid)
            case .none: fill
            }
        return PumpInks(
            fill: fill, ink: text, under: under, unit: underUnit, band: band,
            gap: PumpTone.over(soft, dark ? 0.22 : 0.155, g),
            progress: PumpRgb(TreatmentMarks.color("rapid", dark: dark)), icon: iconCol)
    }
}
