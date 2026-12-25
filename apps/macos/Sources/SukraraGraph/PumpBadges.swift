// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

/// The parts she looks after, stacked on the sensor badge (docs/50 "Badges and parts"; contracts/graph/pump/badges.json;
/// Android `PumpBadges` the same): set D or Pod A with its whole days, the drop with insulin left, Battery A (calm cyan
/// while charging), the controller phone only when low. Each item's text, colour and spoken words, which ones the
/// stack keeps where fewer rows fit, and its drawing (icons in opaque colours, centred by their ink).
enum PumpBadges {
    enum Icon: String { case set, pod, drop, battery, phone }

    struct Item: Equatable {
        var kind: PartKind
        var icon: Icon
        var text: String
        var level: CareLevel
        /// The icon's level: a drop's or battery's fill (0…1).
        var fill: Double
        var charging: Bool
        /// What VoiceOver says of it.
        var spoken: String
    }

    /// Sukrara's own thresholds where the pump says none (its low / empty alarm wins): insulin low at 20 u or under a
    /// day left, a battery low at 20 % or under a day left and empty at 5 %, the controller phone shown from 20 %.
    static let insulinLowU = 20.0
    static let batteryLowPct = 20.0
    static let batteryEmptyPct = 5.0
    static let lowLeftS: Int64 = 86_400
    /// The drop's fill: the time left over a reservoir's usual 3 days.
    static let fullS: Int64 = 3 * 86_400
    /// The stack's items at most, the sensor badge included (no pump needs a 5th).
    static let maxItems = 4
    /// The order bottom up, and the tie order when fewer rows fit.
    static let order: [PartKind] = [.site, .insulin, .battery, .controller]

    static func rank(_ l: CareLevel) -> Int { l == .error ? 2 : l == .warning ? 1 : 0 }
    static func worst(_ a: CareLevel, _ b: CareLevel?) -> CareLevel { b.map { rank($0) > rank(a) ? $0 : a } ?? a }

    /// The part's colour level: Sukrara's thresholds, the pump's own alarm when worse.
    static func level(_ p: PumpCard.Part) -> CareLevel {
        let mine: CareLevel
        switch p.kind {
        case .site:
            mine = p.days.map(PumpDays.level) ?? .ok
        case .insulin:
            if p.units.map({ $0 <= 0 }) == true || p.leftS == 0 {
                mine = .error
            } else if p.units.map({ $0 <= insulinLowU }) == true || p.leftS.map({ $0 < lowLeftS }) == true {
                mine = .warning
            } else {
                mine = .ok
            }
        case .battery, .controller:
            if p.charging { return .ok }
            let pct = p.pct ?? 100
            if pct <= batteryEmptyPct || p.leftS == 0 {
                mine = .error
            } else if pct <= batteryLowPct || p.leftS.map({ $0 < lowLeftS }) == true {
                mine = .warning
            } else {
                mine = .ok
            }
        }
        return worst(mine, p.alarm)
    }

    /// Every part with something to show, bottom up (site, insulin, battery, the controller phone only when low).
    static func items(
        _ parts: [PumpCard.Part], words w: CardWords, reservoir: BadgeFormat = .both, battery: BadgeFormat = .both
    ) -> [Item] {
        let pw = w.parts
        let dw = w.drawn.durations
        var out: [Item] = []
        for kind in order {
            guard let p = parts.first(where: { $0.kind == kind }) else { continue }
            let lv = level(p)
            switch kind {
            case .site:
                guard let d = p.days else { continue }
                let pod = p.look == .pod
                out.append(
                    Item(
                        kind: kind, icon: pod ? .pod : .set, text: (d < 0 ? PumpAmount.minus : "") + dw.days(abs(d)),
                        level: lv, fill: 1, charging: false, spoken: pw.site(pod, d, w)))
            case .insulin:
                let amount: String? =
                    p.units.map { "\(Int(clamping: max(0, $0)))u" } ?? p.atLeast.map { ">\(Int(clamping: $0))u" }
                // a time only beside an amount the source sent (">50u" has none), and none once empty
                let time =
                    (p.units ?? 1) > 0 && (p.units != nil || p.atLeast == nil)
                    ? p.leftS.map { Durations.whole(Int($0 / 60), dw) } : nil
                let text = reservoir.text(amount, time)
                guard !text.isEmpty else { continue }
                let fill =
                    p.leftS.map { min(1, Double($0) / Double(fullS)) } ?? p.units.map { min(1, $0 / 200) } ?? 0.5
                out.append(
                    Item(
                        kind: kind, icon: .drop, text: text, level: lv, fill: fill, charging: false,
                        spoken: pw.insulin(p, w)))
            case .battery, .controller:
                guard let pct = p.pct else { continue }
                if kind == .controller && (p.charging || lv == .ok) { continue }
                let level = w.floor.percent("\(Int(clamping: max(0, pct)))")
                let time = kind == .battery && !p.charging ? p.leftS.map { Durations.whole(Int($0 / 60), dw) } : nil
                out.append(
                    Item(
                        kind: kind, icon: kind == .battery ? .battery : .phone,
                        text: battery.text(level, time), level: lv,
                        fill: min(1, max(0, pct / 100)), charging: p.charging, spoken: pw.battery(p, w)))
            }
        }
        return out
    }

    /// Every part `st` shows with something to say.
    static func items(_ parts: [PumpCard.Part], words w: CardWords, _ st: GraphStyle) -> [Item] {
        items(
            parts.filter { st.pumpParts.contains($0.kind) }, words: w, reservoir: st.pumpReservoir,
            battery: st.pumpBattery)
    }

    /// The rows the stack keeps where `room` fit (bottom up): every item while they fit, else the most urgent (ties:
    /// set, insulin, battery), in their order.
    static func pick(_ items: [Item], room: Int) -> [Item] {
        guard items.count > room else { return items }
        guard room > 0 else { return [] }
        let keep = items.indices.sorted {
            rank(items[$0].level) != rank(items[$1].level) ? rank(items[$0].level) > rank(items[$1].level) : $0 < $1
        }.prefix(room).sorted()
        return keep.map { items[$0] }
    }

    // MARK: drawing

    static func font(_ h: CGFloat) -> CTFont { Ink.font(h * 0.95, .semibold, rounded: true) }

    /// The icon's width at height `h`.
    static func iconW(_ i: Item, h: CGFloat) -> CGFloat {
        switch i.icon {
        case .set: h * 1.2
        case .pod: h * 1.1
        case .drop, .phone: h
        case .battery: i.charging ? h * 1.48 : h * 1.02
        }
    }

    /// The room a row keeps free (the `TextModel`, as the sensor badge's `sensorWidth`): what the dent steps by.
    static func room(_ i: Item, h: CGFloat) -> CGFloat { iconW(i, h: h) + h * 0.3 + TextModel.width(i.text, h * 0.95) }

    /// The row as drawn (the font's width).
    static func width(_ i: Item, h: CGFloat) -> CGFloat { iconW(i, h: h) + h * 0.3 + Ink.width(i.text, font(h)) }

    static func color(_ l: CareLevel, _ pal: GraphPalette) -> CGColor {
        switch l {
        case .ok: pal.inkSoft
        case .warning: pal.high
        case .error: pal.low
        }
    }

    /// The charging bolt's calm cyan: no range colour, not a warning's.
    static func charging(_ dark: Bool) -> PumpRgb { PumpRgb(hex: dark ? 0x5CC8DC : 0x0B7D91) }

    /// The item `h` tall, top-left at (`x`, `y`), its colours laid opaque over `ground`; returns its width.
    @discardableResult
    static func draw(
        _ ctx: CGContext, _ i: Item, x: CGFloat, y: CGFloat, h: CGFloat, _ pal: GraphPalette, ground: PumpRgb
    ) -> CGFloat {
        let text = color(i.level, pal)
        let ink = i.charging ? charging(pal.dark) : PumpRgb(text)
        drawIcon(ctx, i, box: CGRect(x: x, y: y, width: iconW(i, h: h), height: h), ink: ink, ground: ground)
        let f = font(h)
        Ink.draw(ctx, i.text, x: x + iconW(i, h: h) + h * 0.3, y: y + h / 2 + CTFontGetCapHeight(f) / 2, f, text)
        return width(i, h: h)
    }

    /// `i`'s icon alone, its ink centred in `box`.
    static func mark(_ ctx: CGContext, _ i: Item, centredIn box: CGRect, _ pal: GraphPalette, ground: PumpRgb) {
        let ink = PumpRgb(color(i.level, pal))
        let w = inkBounds(pieces(i, h: box.height, ink: ink, ground: ground)).width
        drawIcon(
            ctx, i, box: CGRect(x: box.midX - w / 2, y: box.minY, width: w, height: box.height), ink: ink,
            ground: ground)
    }

    /// One piece of an icon: a path filled or stroked (width, in units of h) in a colour.
    private struct Piece {
        var path: CGPath
        var stroke: CGFloat = 0
        var color: CGColor
        var clip: CGPath? = nil
    }

    /// The icon's pieces in a box `h` tall at the origin (the prototype's drawings: set D, Pod A, the drop, Battery A,
    /// the phone).
    private static func pieces(_ i: Item, h: CGFloat, ink: PumpRgb, ground g: PumpRgb) -> [Piece] {
        let col = ink.cg
        let faint = PumpTone.over(ink, 0.31, g).cg, soft = PumpTone.over(ink, 0.42, g).cg
        let sw = h * 0.14
        func rr(_ r: CGRect, _ k: CGFloat) -> CGPath {
            let k = min(k, r.width / 2, r.height / 2)
            return CGPath(roundedRect: r, cornerWidth: k, cornerHeight: k, transform: nil)
        }
        let f = CGFloat(min(1, max(0, i.fill)))
        switch i.icon {
        case .set:
            // a soft round pad, the hub at its edge, the tube curving up to the side
            let r = h * 0.31, w = h * 1.2
            let pc = CGPoint(x: r + sw / 2, y: h - r - sw / 2)
            let a = CGPoint(x: pc.x + r * 0.6, y: pc.y), e = CGPoint(x: w - sw / 2, y: h * 0.08)
            let tube = CGMutablePath()
            tube.move(to: a)
            tube.addCurve(
                to: e, control1: CGPoint(x: e.x - h * 0.02, y: a.y), control2: CGPoint(x: e.x, y: a.y - h * 0.2))
            let s = h * 0.22
            return [
                Piece(
                    path: CGPath(
                        ellipseIn: CGRect(x: 0, y: pc.y - r - sw / 2, width: 2 * r + sw, height: 2 * r + sw),
                        transform: nil), color: soft),
                Piece(path: tube, stroke: sw, color: col),
                Piece(path: rr(CGRect(x: a.x - s / 2, y: a.y - s / 2, width: s, height: s), s * 0.28), color: col),
            ]
        case .pod:
            // the device on its adhesive, seen from the side
            let strip = CGRect(x: 0, y: h * 0.74, width: h * 1.1, height: h * 0.22)
            let body = CGRect(x: h * 0.16 + sw / 2, y: h * 0.16, width: h * 0.78 - sw, height: h * 0.58)
            return [
                Piece(path: rr(strip, strip.height / 2), color: soft),
                Piece(path: rr(body, h * 0.2), color: soft),
                Piece(path: rr(body, h * 0.2), stroke: sw * 0.9, color: col),
            ]
        case .drop:
            // a drop filled to what is left: the faint outline, then the level over the body and its outline
            let p = dropPath(cx: h / 2, y: sw * 0.4, h: h - sw * 0.9)
            let outline = p.copy(strokingWithWidth: sw * 0.9, lineCap: .round, lineJoin: .round, miterLimit: 4)
            let whole = CGMutablePath()
            whole.addPath(p)
            whole.addPath(outline)
            let level = CGPath(
                rect: CGRect(x: -h, y: h - h * 0.94 * f - sw * 0.3, width: 3 * h, height: 2 * h), transform: nil)
            return [
                Piece(path: p, stroke: sw * 0.9, color: f >= 0.99 ? col : faint),
                Piece(path: level, color: col, clip: whole),
            ]
        case .battery:
            // the level battery, its nub, and the bolt beside it while charging
            let r = CGRect(x: sw / 2, y: h * 0.23, width: h * 0.9 - sw, height: h * 0.54)
            let inner = r.insetBy(dx: sw, dy: sw)
            var out = [
                Piece(path: rr(r, h * 0.1), stroke: sw, color: faint),
                Piece(
                    path: CGPath(
                        rect: CGRect(
                            x: inner.minX, y: inner.minY, width: max(inner.width * f, sw * 0.6), height: inner.height),
                        transform: nil), color: col),
                Piece(
                    path: CGPath(
                        rect: CGRect(x: r.maxX + sw * 0.5, y: h * 0.4, width: h * 0.1, height: h * 0.2), transform: nil),
                    color: col),
            ]
            if i.charging { out.append(Piece(path: bolt(CGPoint(x: h * 1.26, y: h / 2), h * 0.8), color: col)) }
            return out
        case .phone:
            let r = CGRect(x: h * 0.2 + sw / 2, y: sw / 2, width: h * 0.6 - sw, height: h - sw)
            let inner = r.insetBy(dx: sw * 1.1, dy: sw * 1.1)
            let fh = (inner.height - h * 0.1) * f
            return [
                Piece(path: rr(r, h * 0.14), stroke: sw * 0.9, color: col),
                Piece(
                    path: CGPath(
                        rect: CGRect(x: inner.minX, y: inner.maxY - fh, width: inner.width, height: fh), transform: nil),
                    color: soft),
                Piece(
                    path: CGPath(
                        rect: CGRect(x: h * 0.42, y: r.minY + sw * 0.9, width: h * 0.16, height: sw * 0.55),
                        transform: nil), color: col),
            ]
        }
    }

    /// A *Set changed* entry's marker (`TreatmentMarks.marker` "site"; "pod" = Pod A): set D in `color`, `r` = half its
    /// height, centred on (`x`, `y`); the soft pieces in the colour at 42 % (Android `PumpBadges.siteMark`).
    static func siteMark(_ ctx: CGContext, x: CGFloat, y: CGFloat, r: CGFloat, color: CGColor, icon: Icon = .set) {
        let ink = PumpRgb(color)
        let item = Item(kind: .site, icon: icon, text: "", level: .ok, fill: 0, charging: false, spoken: "")
        let ps = pieces(item, h: 2 * r, ink: ink, ground: ink)
        let bounds = inkBounds(ps)
        // the set's pad; the pod's strip and the inside of its body
        let soft = icon == .pod ? 2 : 1
        ctx.saveGState()
        ctx.translateBy(x: x - bounds.midX, y: y - bounds.midY)
        for (k, p) in ps.enumerated() {
            let c = k < soft ? color.copy(alpha: color.alpha * 0.42) ?? color : color
            ctx.addPath(p.path)
            if p.stroke > 0 {
                ctx.setStrokeColor(c)
                ctx.setLineWidth(p.stroke)
                ctx.setLineCap(.round)
                ctx.setLineJoin(.round)
                ctx.strokePath()
            } else {
                ctx.setFillColor(c)
                ctx.fillPath()
            }
        }
        ctx.restoreGState()
    }

    /// The icon in `box`, its ink centred vertically and starting at the box's left.
    private static func drawIcon(_ ctx: CGContext, _ i: Item, box: CGRect, ink: PumpRgb, ground: PumpRgb) {
        let ps = pieces(i, h: box.height, ink: ink, ground: ground)
        let bounds = inkBounds(ps)
        ctx.saveGState()
        ctx.translateBy(x: box.minX - bounds.minX, y: box.midY - bounds.midY)
        for p in ps {
            ctx.saveGState()
            if let c = p.clip {
                ctx.addPath(c)
                ctx.clip()
            }
            ctx.addPath(p.path)
            if p.stroke > 0 {
                ctx.setStrokeColor(p.color)
                ctx.setLineWidth(p.stroke)
                ctx.setLineCap(.round)
                ctx.setLineJoin(.round)
                ctx.strokePath()
            } else {
                ctx.setFillColor(p.color)
                ctx.fillPath()
            }
            ctx.restoreGState()
        }
        ctx.restoreGState()
    }

    /// Where the pieces put ink (a stroke's half width outside its path, a clipped fill inside its clip).
    private static func inkBounds(_ ps: [Piece]) -> CGRect {
        ps.reduce(CGRect.null) { acc, p in
            var b = p.path.boundingBoxOfPath
            if p.stroke > 0 { b = b.insetBy(dx: -p.stroke / 2, dy: -p.stroke / 2) }
            if let c = p.clip { b = b.intersection(c.boundingBoxOfPath) }
            return acc.union(b)
        }
    }

    static func dropPath(cx: CGFloat, y: CGFloat, h: CGFloat) -> CGPath {
        let r = h * 0.36, c = CGPoint(x: cx, y: y + h - r)
        let p = CGMutablePath()
        p.move(to: CGPoint(x: cx, y: y))
        p.addCurve(
            to: CGPoint(x: cx + r, y: c.y), control1: CGPoint(x: cx + r * 0.25, y: y + h * 0.2),
            control2: CGPoint(x: cx + r, y: c.y - r * 0.6))
        p.addArc(center: c, radius: r, startAngle: 0, endAngle: .pi, clockwise: false)
        p.addCurve(
            to: CGPoint(x: cx, y: y), control1: CGPoint(x: cx - r, y: c.y - r * 0.6),
            control2: CGPoint(x: cx - r * 0.25, y: y + h * 0.2))
        p.closeSubpath()
        return p
    }

    static func bolt(_ c: CGPoint, _ s: CGFloat) -> CGPath {
        let p = CGMutablePath()
        let pts: [(CGFloat, CGFloat)] = [
            (0.12, -0.5), (-0.3, 0.08), (-0.02, 0.08), (-0.12, 0.5), (0.3, -0.08), (0.02, -0.08),
        ]
        for (k, q) in pts.enumerated() {
            let pt = CGPoint(x: c.x + q.0 * s, y: c.y + q.1 * s)
            if k == 0 { p.move(to: pt) } else { p.addLine(to: pt) }
        }
        p.closeSubpath()
        return p
    }
}

/// The parts' spoken words (Android `a11y_part_*`), English and Spanish: one sentence per badge, as the sensor badge's
/// "Sensor ends in 13 days".
struct PartWords: Sendable {
    let setLeft, podLeft: @Sendable (_ left: String, _ one: Bool) -> String
    let setDue, podDue: String
    let setLate, podLate: @Sendable (String) -> String
    /// "Insulin left 112 units, 2 days"; "over 50 units".
    let insulin: @Sendable (String) -> String
    let over: @Sendable (String) -> String
    let pumpBattery, phoneBattery: @Sendable (String) -> String
    let left: @Sendable (_ left: String, _ one: Bool) -> String
    let charging: String

    /// A whole number of days as said ("3 days", "1 day").
    func site(_ pod: Bool, _ d: Int, _ w: CardWords) -> String {
        if d > 0 { return (pod ? podLeft : setLeft)(w.days(d), d == 1) }
        if d == 0 { return pod ? podDue : setDue }
        return (pod ? podLate : setLate)(w.days(-d))
    }

    /// A time left as said: whole days from a day, else hours and minutes ("5 h", "30 min"), and whether it's one unit.
    static func time(_ s: Int64, _ w: CardWords) -> (String, Bool) {
        let m = Int(max(0, s) / 60)
        if m >= 1440 { return (w.days(m / 1440), m / 1440 == 1) }
        if m >= 60 { return (Durations.text(m / 60 * 60), m / 60 == 1) }
        return (Durations.text(m), m == 1)
    }

    func insulin(_ p: PumpCard.Part, _ w: CardWords) -> String {
        let amount: String? =
            p.units.map { u -> String in
                let n = Int(clamping: max(0, u))
                return w.units("\(n)", n == 1)
            } ?? p.atLeast.map { over(w.units("\(Int(clamping: $0))", false)) }
        let time: String? =
            (p.units ?? 1) > 0 && (p.units != nil || p.atLeast == nil) ? p.leftS.map { Self.time($0, w).0 } : nil
        return insulin([amount, time].compactMap { $0 }.joined(separator: ", "))
    }

    func battery(_ p: PumpCard.Part, _ w: CardWords) -> String {
        let pct = w.floor.percent("\(Int(clamping: max(0, p.pct ?? 0)))")
        if p.kind == .controller { return phoneBattery(pct) }
        if p.charging { return pumpBattery(pct) + ", " + charging }
        guard let s = p.leftS else { return pumpBattery(pct) }
        let (t, one) = Self.time(s, w)
        return pumpBattery(pct) + ", " + left(t, one)
    }

    static let en = PartWords(
        setLeft: { l, _ in "Infusion set, \(l) left" }, podLeft: { l, _ in "Pod, \(l) left" },
        setDue: "Infusion set due today", podDue: "Pod due today", setLate: { "Infusion set \($0) late" },
        podLate: { "Pod \($0) late" }, insulin: { "Insulin left \($0)" }, over: { "over \($0)" },
        pumpBattery: { "Pump battery \($0)" }, phoneBattery: { "Phone battery \($0)" },
        left: { l, _ in "\(l) left" }, charging: "charging")
    static let es = PartWords(
        setLeft: { l, one in "Equipo de infusión, \(one ? "queda" : "quedan") \(l)" },
        podLeft: { l, one in "Pod, \(one ? "queda" : "quedan") \(l)" },
        setDue: "Equipo de infusión: cambiar hoy", podDue: "Pod: cambiar hoy",
        setLate: { "Equipo de infusión, \($0) de retraso" }, podLate: { "Pod, \($0) de retraso" },
        insulin: { "Insulina restante \($0)" }, over: { "más de \($0)" },
        pumpBattery: { "Batería de la bomba \($0)" }, phoneBattery: { "Batería del teléfono \($0)" },
        left: { l, one in "\(one ? "queda" : "quedan") \(l)" }, charging: "cargando")
}

extension CardWords {
    /// The parts' spoken words in this language.
    var parts: PartWords { language.hasPrefix("es") ? .es : .en }
}

/// One part as the Pump page lists it (docs/50 "Badges and parts"; Android `PumpPartLine` the same): the card's badge
/// text exactly (`PumpBadges`, so the page and the card never disagree), its level and what VoiceOver says.
public struct PumpPartLine: Equatable {
    public let kind: PartKind
    public let text: String
    public let spoken: String
    public let level: CareLevel
    let item: PumpBadges.Item

    /// Every part with something to show, the card's order (site, insulin, battery, the phone only when low).
    public static func of(_ parts: [PumpCard.Part], words: CardWords = .current) -> [PumpPartLine] {
        PumpBadges.items(parts, words: words).map {
            PumpPartLine(kind: $0.kind, text: $0.text, spoken: $0.spoken, level: $0.level, item: $0)
        }
    }

    /// The set's own icon (set D, or Pod A) alone in `size` × `size`, black with its soft parts see-through: a template
    /// image (the panel's *Log Set Change*).
    public static func setIcon(pod: Bool, size: CGFloat, scale: CGFloat = 2) -> CGImage? {
        square(size: size, scale: scale) { ctx in
            PumpBadges.siteMark(
                ctx, x: size / 2, y: size / 2, r: size * 0.4, color: CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1),
                icon: pod ? .pod : .set)
        }
    }

    /// The icon beside the graph of `kind`'s time left (nil = the sensor's), alone in `size` × `size` as the card draws
    /// it, its colours laid over `ground`: its row's picture in Settings.
    public static func icon(_ kind: PartKind?, size: CGFloat, scale: CGFloat = 2, dark: Bool, ground: CGColor)
        -> CGImage?
    {
        square(size: size, scale: scale) { ctx in
            let pal = GraphPalette.of(dark: dark)
            let h = size * 0.7, top = (size - h) / 2
            if let kind, let item = PumpBadges.items(ExampleCard.parts.filter { $0.kind == kind }, words: .en).first {
                PumpBadges.mark(
                    ctx, item, centredIn: CGRect(x: 0, y: top, width: size, height: h), pal, ground: PumpRgb(ground))
            } else if kind == nil {
                let now = TimeInterval(ExampleCard.now)
                let sensor = SensorInfo(start: now - 6 * 86_400, end: now + 9 * 86_400, warmupEnd: now - 5 * 86_400)
                if let look = SensorBadge.look(sensor, now: now, latest: now, words: .en) {
                    SensorBadge.draw(ctx, x: top, y: top, h: h, look, pal, label: false)
                }
            }
        }
    }

    private static func square(size: CGFloat, scale: CGFloat, _ draw: (CGContext) -> Void) -> CGImage? {
        let px = max(4, Int(size * scale))
        guard
            let ctx = CGContext(
                data: nil, width: px, height: px, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: CGFloat(px))
        ctx.scaleBy(x: scale, y: -scale)
        draw(ctx)
        return ctx.makeImage()
    }

    /// A pod or patch, not a set with a tube.
    public var pod: Bool { item.icon == .pod }

    /// The badge as the card draws it (icon and text), `height` tall, at `scale` px per point: for the quick actions
    /// window's switch and the panel's row (Android `PumpPartBadge`).
    public func image(height: CGFloat, scale: CGFloat = 2, dark: Bool) -> CGImage? {
        let width = PumpBadges.width(item, h: height)
        let w = Int((width * scale).rounded(.up)), h = Int((height * scale).rounded(.up))
        guard w > 0, h > 0,
            let ctx = CGContext(
                data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        // y-down points, like the chart
        ctx.translateBy(x: 0, y: CGFloat(h))
        ctx.scaleBy(x: scale, y: -scale)
        PumpBadges.draw(
            ctx, item, x: 0, y: 0, h: height, GraphPalette.of(dark: dark),
            ground: PumpRgb(hex: dark ? 0x3A3A3C : 0xF2F2F2)
        )
        return ctx.makeImage()
    }

    /// The colour `level` has on the card's badges (a warning the high amber, an error the low red; ok = nil): for the
    /// words a page writes beside a part (the Pump page's set state and parts), so the page and the badge say it alike.
    /// Android's twin is `pumpLevelColor`.
    public static func color(_ level: CareLevel, dark: Bool) -> CGColor? {
        level == .ok ? nil : PumpBadges.color(level, GraphPalette.of(dark: dark))
    }
}
