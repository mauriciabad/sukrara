// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

enum TreatmentMarks {
    /// The kind a marker name draws in: a look's (`MarkLook`: the pile is insulin, a meal is carbs), else itself.
    static func kindOf(_ k: String) -> String { MarkLook(rawValue: k)?.kind ?? k }

    static func color(_ k: String, dark: Bool) -> CGColor {
        switch kindOf(k) {
        case "rapid": GraphPalette.hex(dark ? 0x8AB4FF : 0x1A62D6)
        case "long": GraphPalette.hex(dark ? 0xC9B0FF : 0x6D45C4)
        // light #A65A00: white on it 5.1:1 (#C86E00 was 3.7:1, UX review F5; Android TreatmentMarks.palette)
        case "carbs": GraphPalette.hex(dark ? 0xFFB74D : 0xA65A00)
        default: GraphPalette.hex(dark ? 0xB4B4B4 : 0x707070)
        }
    }

    /// Words and marker on a kind's tonal pill (its colour at 18 % over the light card): a deeper shade, ≥ 4.5:1 on
    /// that tint (the kind's own colour is 4.3:1 or less there, UX review F5). Dark theme: the kind's colour (≥ 5.6:1).
    static func tonalInk(_ k: String, dark: Bool) -> CGColor {
        if dark { return color(k, dark: true) }
        return switch kindOf(k) {
        case "rapid": GraphPalette.hex(0x1550B4)
        case "long": GraphPalette.hex(0x5A32A8)
        case "carbs": GraphPalette.hex(0x8A4A00)
        default: GraphPalette.hex(0x555555)
        }
    }

    /// Text on a filled chip of a kind's colour: near-black on the light dark-theme colours, white on the deep light ones.
    static func onColor(dark: Bool) -> CGColor { GraphPalette.hex(dark ? 0x1C1C1E : 0xFFFFFF) }

    /// "4.5u", "1.725u" (Spanish "1,725u": insulin exactly as dosed in `locale`'s decimal separator, `AmountText`),
    /// "12u", "30g" (whole grams; lowercase, no space: the user, 2026-10-18); nil for notes.
    /// contracts/treatments/amounts.json.
    static func amount(k: String, a: Double, locale: Locale) -> String? {
        switch k {
        case "rapid", "long": AmountText.units(a, locale: locale)
        case "carbs": AmountText.grams(a) + "g"
        default: nil
        }
    }
    static func amount(_ m: GraphMark, locale: Locale) -> String? { amount(k: m.k, a: m.a, locale: locale) }

    /// A pump entry's own words (`MarkLook`): the pile's amount with a "?" ("1.5u?", "?" when unknown), a meal's size
    /// ("usual"); nil = none (a treatment: its `amount`).
    static func own(_ m: GraphMark, _ look: MarkLook?, words: CardWords) -> String? {
        switch look {
        case nil: nil
        case .unconfirmed?: (m.a > 0 ? AmountText.units(m.a, locale: words.locale) : "") + "?"
        case .mealLess?: words.marks.meal(.less)
        case .mealUsual?: words.marks.meal(.usual)
        case .mealMore?: words.marks.meal(.more)
        }
    }

    /// Whether `amount` writes one for `m` (not a note).
    static func hasAmount(_ m: GraphMark) -> Bool { m.k == "rapid" || m.k == "long" || m.k == "carbs" }

    /// A short duration in the card's language (`CardWords.duration`): "now" under a minute, "12m", "1h 5m", "3h"
    /// (whole hours drop the minutes; from 6 h only hours), "2d" from two days; Spanish "ahora", "12 min", "1 h 5 min".
    /// `up` rounds partial minutes up (time left: "1m" until it is over).
    static func duration(_ s: TimeInterval, up: Bool = false, words: CardWords) -> String {
        words.duration(s, up: up)
    }

    private static let order = ["rapid": 0, "long": 1, "carbs": 2, "note": 3]

    /// One marker of kind `k` centred on (`x`, `y`), `r` = its half-size (4.5 on the chart). `hole` fills the
    /// outlined long-acting drop (the background colour, or nil for none).
    static func marker(
        _ ctx: CGContext, _ k: String, x: CGFloat, y: CGFloat, r: CGFloat, color c: CGColor, hole: CGColor? = nil
    ) {
        ctx.saveGState()
        defer { ctx.restoreGState() }
        switch k {
        case "rapid", "long":
            let p = CGMutablePath()
            p.move(to: CGPoint(x: x - r, y: y - r * 0.78)); p.addLine(to: CGPoint(x: x + r, y: y - r * 0.78))
            p.addLine(to: CGPoint(x: x, y: y + r * 0.89)); p.closeSubpath()
            if k == "rapid" { ctx.addPath(p); ctx.setFillColor(c); ctx.fillPath(); return }
            if let hole { ctx.addPath(p); ctx.setFillColor(hole); ctx.fillPath() }
            ctx.addPath(p); ctx.setStrokeColor(c); ctx.setLineWidth(r / 3); ctx.setLineJoin(.round); ctx.strokePath()
        // a Set changed entry (the treatment lists, the quick actions window; never a chart mark): the site badge's icon
        case "site": PumpBadges.siteMark(ctx, x: x, y: y, r: r, color: c)
        case "pod": PumpBadges.siteMark(ctx, x: x, y: y, r: r, color: c, icon: .pod)
        case "carbs":
            ctx.setFillColor(c)
            ctx.fillEllipse(in: CGRect(x: x - r * 0.8, y: y - r * 0.8, width: r * 1.6, height: r * 1.6))
        // a bolus the pump hasn't confirmed (MarkLook.unconfirmed): the ▼'s outline built from a 3-2-1 pile of balls
        // 0.25 of `r`, same box and centre as the ▼ (docs/50 "Treatments")
        case "unconfirmed":
            ctx.setFillColor(c)
            let b = r * 0.25, dx = r * 0.64, dy = dx * 0.866, top = y - r * 0.48
            for (row, n) in [3, 2, 1].enumerated() {
                let cy = top + CGFloat(row) * dy
                for i in 0..<n {
                    let cx = x + (CGFloat(i) - CGFloat(n - 1) / 2) * dx
                    ctx.fillEllipse(in: CGRect(x: cx - b, y: cy - b, width: 2 * b, height: 2 * b))
                }
            }
        // a meal announced by size (MarkLook.meal*): the level, a plate ring filled from the bottom a third, two
        // thirds or full (docs/50 "Treatments", the owner's pick)
        case "meal-less", "meal-usual", "meal-more":
            let w = r * 0.2, ro = r * 0.92
            ctx.setStrokeColor(c); ctx.setLineWidth(w)
            ctx.strokeEllipse(in: CGRect(x: x - ro + w / 2, y: y - ro + w / 2, width: 2 * ro - w, height: 2 * ro - w))
            let inner = ro - w - r * 0.12
            let h = 2 * inner * (k == "meal-less" ? 1.0 / 3 : k == "meal-usual" ? 2.0 / 3 : 1)
            ctx.addEllipse(in: CGRect(x: x - inner, y: y - inner, width: 2 * inner, height: 2 * inner))
            ctx.clip()
            ctx.setFillColor(c)
            ctx.fill(CGRect(x: x - inner, y: y + inner - h, width: 2 * inner, height: h))
        // the "Replace sensor" pill (StatusBadge.replaceSensor): the Libre sensor disc, a ring with a centre dot
        case "sensor":
            ctx.setStrokeColor(c); ctx.setLineWidth(r * 0.26)
            ctx.strokeEllipse(in: CGRect(x: x - r * 0.8, y: y - r * 0.8, width: r * 1.6, height: r * 1.6))
            ctx.setFillColor(c)
            ctx.fillEllipse(in: CGRect(x: x - r * 0.3, y: y - r * 0.3, width: r * 0.6, height: r * 0.6))
        // the "Now" pill over a scrolled chart (StatusBadge.backToNow): SF Symbol arrow.right (Android: Material arrow_forward)
        case "now":
            let size = r * 2.2
            SensorBadge.symbol(
                ctx, "arrow.right", centredIn: CGRect(x: x - size / 2, y: y - size / 2, width: size, height: size),
                size: size, color: c)
        default:
            let p = CGMutablePath(), q = r * 0.67
            p.move(to: CGPoint(x: x, y: y - q)); p.addLine(to: CGPoint(x: x + q, y: y))
            p.addLine(to: CGPoint(x: x, y: y + q)); p.addLine(to: CGPoint(x: x - q, y: y)); p.closeSubpath()
            ctx.addPath(p); ctx.setFillColor(c); ctx.fillPath()
        }
    }

    // MARK: label layout: docs/16-graph.md "Treatment labels" (the same rules in TreatmentMarks.kt)

    /// Label text size; least space between two labels in a lane; entries this close in time (s) or on the chart (a
    /// marker's width) share a label; chart height from which a second lane may be used, and its height; how far a
    /// marker stays inside its label when the label slides (all dp).
    static let labelSize: CGFloat = 9, labelGap: CGFloat = 4, mergeS: TimeInterval = 180, mergeDp: CGFloat = 9
    static let twoLanesH: CGFloat = 90, laneH: CGFloat = 11, inset: CGFloat = 3
    static let sep = " · "

    /// One label: `members` in label order (kind, then time), the entries with a label part shown (`MarkShow.label`)
    /// `shownAmounts` = those whose amount shows and `amounts` their texts; `time` = since `timeOf`, the newest member
    /// whose time shows (nil = none wants it, or left out for room); `lane` 0 (the axis row) or 1 (under it), `left` +
    /// `w` = its modelled box (TextModel).
    /// Whether the sensor badge (drawn over the start of the first label row, its erased outline ending at `badgeEnd`)
    /// covers `l`: such a label is left out whole, as an hour label is (#71), so no amount ever shows cut ("5u" of
    /// "1.95u", #216); the labels are still laid out as if the badge weren't there (layout/rules.json `badge`).
    static func covered(_ l: Label, badgeEnd: CGFloat?) -> Bool {
        guard let badgeEnd else { return false }
        return l.lane == 0 && l.left < badgeEnd
    }

    struct Label {
        var members: [GraphMark]; var shownAmounts: [GraphMark]; var amounts: [String]; var timeOf: GraphMark?
        var time: String?
        var lane: Int; var left: CGFloat; var w: CGFloat
        var text: String { TreatmentMarks.text(amounts, time) }
    }

    /// "4u · 40g 1h 4m", "40g", "1h 4m": the amounts joined by " · ", then the time.
    static func text(_ amounts: [String], _ time: String?) -> String {
        [amounts.isEmpty ? nil : amounts.joined(separator: sep), time].compactMap { $0 }.joined(separator: " ")
    }

    /// Where the labels go; `dropped` = the groups left without a label (their markers stay).
    struct Layout {
        var labels: [Label]; var dropped: [[GraphMark]]
        var twoLanes: Bool { labels.contains { $0.lane == 1 } }
        /// Whether `a`…`b` touches a lane-0 label: an hour label there gives way.
        func blocks(_ a: CGFloat, _ b: CGFloat) -> Bool {
            labels.contains { $0.lane == 0 && $0.left < b && a < $0.left + $0.w }
        }
    }

    /// The label layout (TreatmentMarks.kt `layout`, same steps): group (≤ `mergeS` after the group's last entry,
    /// chained, or < `mergeDp` from the group's first marker), label = amounts in kind order joined by " · " + the time since the newest,
    /// anchored mid-group; newest group first, each in the first of lane 0 / lane 1 with the time, lane 0 / lane 1
    /// without it that has a free place (`place`), else no label.
    /// Nothing else takes room in the lanes: the sensor badge is drawn over the row, masking what passes under it.
    /// `textScale` = the chart's text scale (`GlucoseGraph.textScale`): the labels' size, not the markers' spacing.
    static func layout(
        _ marks: [GraphMark], x: (TimeInterval) -> CGFloat, now: TimeInterval?, minX: CGFloat, maxX: CGFloat,
        lanes: Int, d: CGFloat, show: MarkShow = .defaults, words: CardWords, textScale: CGFloat = 1,
        reserve: CGFloat? = nil,
        looks: [String: MarkLook] = [:]
    ) -> Layout {
        // a pump entry's own words show wherever the entry does (the "?" and the meal's size are what it says)
        let items = marks.filter { hasAmount($0) && order[$0.k] != nil && (show.label($0.k) || looks[$0.id] != nil) }
            .sorted { ($0.t, order[$0.k]!, $0.a, $0.id) < ($1.t, order[$1.k]!, $1.a, $1.id) }
        var groups: [[GraphMark]] = []
        for m in items {
            if let g = groups.last, m.t - g.last!.t <= mergeS || x(m.t) - x(g.first!.t) < mergeDp * d {
                groups[groups.count - 1].append(m)
            } else {
                groups.append([m])
            }
        }
        let size = labelSize * d * textScale, gap = labelGap * d
        // a pump card's hour row up to `reserve` is the badge stack's (PumpDent.hourX): a label there slides clear of it
        var taken: [[(CGFloat, CGFloat)]] = [reserve.map { [(minX - gap, $0)] } ?? [], []]
        var labels: [Label] = [], dropped: [[GraphMark]] = []
        for g in groups.sorted(by: { $0.last!.t > $1.last!.t }) {
            let members = g.sorted { (order[$0.k]!, $0.t, $0.a, $0.id) < (order[$1.k]!, $1.t, $1.a, $1.id) }
            let shownAmounts = members.filter { show.has($0.k, MarkShow.amount) || looks[$0.id] != nil }
            let amounts = shownAmounts.compactMap {
                own($0, looks[$0.id], words: words) ?? amount($0, locale: words.locale)
            }
            // the time once, since the newest member that wants it
            let timeOf = g.last { show.has($0.k, MarkShow.time) }
            let time = timeOf.flatMap { m in now.map { words.duration($0 - m.t) } }
            let cx = (x(g.first!.t) + x(g.last!.t)) / 2
            var placed: Label?
            var tries: [(Int, String?)] = []
            for (lane, t) in [(0, time), (1, time), (0, nil), (1, nil)]
            where lane < lanes && (!amounts.isEmpty || t != nil) {
                if !tries.contains(where: { $0.0 == lane && $0.1 == t }) { tries.append((lane, t)) }
            }
            for (lane, t) in tries {
                let w = TextModel.width(text(amounts, t), size)
                if let left = place(cx, w, taken[lane], minX: minX, maxX: maxX, gap: gap, inset: inset * d) {
                    taken[lane].append((left - gap / 2, left + w + gap / 2))
                    placed = Label(
                        members: members, shownAmounts: shownAmounts, amounts: amounts, timeOf: timeOf, time: t,
                        lane: lane, left: left, w: w)
                    break
                }
            }
            if let placed { labels.append(placed) } else { dropped.append(members) }
        }
        return Layout(labels: labels, dropped: dropped)
    }

    /// The left edge for a box `w` wide anchored at `cx` in a lane holding `taken`, or nil (TreatmentMarks.kt `place`):
    /// centred if free, else slid while the anchor stays `inset` inside the box; candidates in order: preferred, the
    /// slide's two ends, then right of / left of each taken box; the free one nearest the preferred wins (first on a tie).
    static func place(
        _ cx: CGFloat, _ w: CGFloat, _ taken: [(CGFloat, CGFloat)], minX: CGFloat, maxX: CGFloat,
        gap: CGFloat, inset: CGFloat
    ) -> CGFloat? {
        if w > maxX - minX { return nil }
        let pref = min(max(cx - w / 2, minX), max(maxX - w, minX))
        var lo = max(minX, cx - w + inset), hi = min(maxX - w, cx - inset)
        if lo > hi { lo = pref; hi = pref }
        func free(_ l: CGFloat) -> Bool {
            !taken.contains { l - gap / 2 < $0.1 - 0.01 && $0.0 + 0.01 < l + w + gap / 2 }
        }
        let cands = [min(max(pref, lo), hi), lo, hi] + taken.flatMap { [$0.1 + gap / 2, $0.0 - w - gap / 2] }
        var best: CGFloat?
        for c in cands where c >= lo && c <= hi && free(c) {
            if best == nil || abs(c - pref) < abs(best! - pref) { best = c }
        }
        return best
    }

    /// The mute lines' strength (0xB0), the whole set faded as one layer.
    static let muteAlpha: CGFloat = 0xB0 / 255.0

    /// Draw `marks` (live entries) into the plot `left`…`right` × …`bottom`: markers, mute lines (`muteUntil`, nil =
    /// none; `now` = the plot's right edge), then `layout`'s labels with baselines `base0` / `base1`. Each label's
    /// outline (3 dp) is first erased (`.destinationOut`) from what is under it, so it reads over anything on any
    /// background (the caller draws the chart in its own transparency layer).
    static func draw(
        _ ctx: CGContext, _ marks: [GraphMark], x: (TimeInterval) -> CGFloat, left: CGFloat, right: CGFloat,
        bottom: CGFloat, dark: Bool, d: CGFloat, layout: Layout?, base0: CGFloat, base1: CGFloat, sep sepColor: CGColor,
        now: TimeInterval? = nil, muteUntil: ((GraphMark) -> TimeInterval?)? = nil, show: MarkShow = .defaults,
        textScale: CGFloat = 1, badgeEnd: CGFloat? = nil, looks: [String: MarkLook] = [:], ride: Bool = false
    ) {
        let items = marks.filter { order[$0.k] != nil }.map { ($0, x($0.t)) }.filter {
            $0.1 >= left - 1 && $0.1 <= right + 1
        }
        guard !items.isEmpty else { return }
        let cy = bottom - 5 * d
        let back = items.sorted { order[$0.0.k]! > order[$1.0.k]! }  // notes at the back, insulin in front

        let mutes = back.filter { show.has($0.0.k, MarkShow.line) }.compactMap { m, px in
            muteUntil?(m).map { (m, px, until: $0) }
        }
        if !mutes.isEmpty {
            // one layer at the lines' strength, opaque inside: a chevron or tick over its line's cap, two mutes of a
            // kind on one y, a chevron across the other kind's line never add up to a darker patch
            let room = CGRect(x: left - 6 * d, y: cy - 8 * d, width: right - left + 12 * d, height: 16 * d)
            ctx.oneLayer(alpha: muteAlpha, in: room) {
                ctx.saveGState()
                ctx.setLineWidth(2 * d); ctx.setLineCap(.round); ctx.setLineJoin(.round)
                // Insulin's line just above the lane's middle, carbs' just below: a meal's two lines lie side by side.
                for (m, px, until) in mutes {
                    let ly = cy + (m.k == "carbs" ? 1.5 : -1.5) * d
                    let running = now.map { until > $0 } ?? false
                    let ex = running ? right : min(x(until), right)
                    if ex <= px + d { continue }
                    ctx.setStrokeColor(color(m.k, dark: dark))
                    ctx.strokeLineSegments(between: [CGPoint(x: px, y: ly), CGPoint(x: ex, y: ly)])
                    if running {
                        if ex - px > 8 * d {  // still muting: a chevron at the edge
                            ctx.move(to: CGPoint(x: ex - 3 * d, y: ly - 3 * d)); ctx.addLine(to: CGPoint(x: ex, y: ly))
                            ctx.addLine(to: CGPoint(x: ex - 3 * d, y: ly + 3 * d)); ctx.strokePath()
                        }
                    } else {
                        // over: a tick
                        ctx.strokeLineSegments(between: [CGPoint(x: ex, y: ly - 3 * d), CGPoint(x: ex, y: ly + 3 * d)])
                    }
                }
                ctx.restoreGState()
            }
        }
        // a pump card's carbs ride on their bolus's ▼ (● only for carbs alone: docs/50 "The chart")
        for (m, px) in back where show.has(m.k, MarkShow.point) && !(ride && PumpMarks.rides(m, marks, looks: looks)) {
            marker(ctx, looks[m.id]?.rawValue ?? m.k, x: px, y: cy, r: 4.5 * d, color: color(m.k, dark: dark))
        }

        guard let layout, !layout.labels.isEmpty else { return }
        let bold = Ink.font(labelSize * d * textScale, .bold), medium = Ink.font(labelSize * d * textScale, .medium)
        // pieces (text, font, colour) and the start of the real text, centred in its modelled box
        let drawn: [(Label, [(String, CTFont, CGColor)], CGFloat)] = layout.labels.filter {
            !covered($0, badgeEnd: badgeEnd)
        }.map { l in
            var pieces: [(String, CTFont, CGColor)] = []
            for (i, (m, text)) in zip(l.shownAmounts.filter(hasAmount), l.amounts).enumerated() {
                if i > 0 { pieces.append((sep, medium, sepColor.copy(alpha: 0xC0 / 255.0)!)) }
                pieces.append((text, bold, color(m.k, dark: dark)))
            }
            if let t = l.time, let of = l.timeOf {
                pieces.append(
                    ((pieces.isEmpty ? "" : " ") + t, medium, color(of.k, dark: dark).copy(alpha: 0xC0 / 255.0)!))
            }
            let w = pieces.reduce(0) { $0 + Ink.width($1.0, $1.1) }
            return (l, pieces, l.left + (l.w - w) / 2)
        }
        func each(_ f: (String, CTFont, CGColor, CGFloat, CGFloat) -> Void) {
            for (l, pieces, x0) in drawn {
                var px = x0
                for (s, font, c) in pieces { f(s, font, c, px, l.lane == 0 ? base0 : base1); px += Ink.width(s, font) }
            }
        }
        ctx.saveGState()
        ctx.setBlendMode(.destinationOut)
        ctx.setLineJoin(.round)
        each { s, font, _, px, base in Ink.halo(ctx, s, x: px, y: base, font, width: 3 * d) }
        ctx.restoreGState()
        each { s, font, c, px, base in Ink.draw(ctx, s, x: px, y: base, font, c) }
    }
}

extension GlucoseCard {
    /// A treatment kind's badge for places that list entries (the Treatments window): THE chart's marker (`marker`:
    /// rapid ▼ filled, long ▽ outlined, carbs ●, note ◆, and a pump entry's look: the unconfirmed bolus's ball pile, a
    /// meal's level) in the kind's tonal ink on a circle of its tonal tint, the colours of the card's taken (tonal) pill
    /// (`StatusBadge.colors`). `kind` = rapid | long | carbs | note | a `MarkLook` id; `size` points square, `scale`
    /// pixels per point.
    public static func treatmentBadge(kind: String, size: CGFloat, scale: CGFloat = 2, dark: Bool) -> CGImage? {
        let px = max(4, Int(size * scale))
        guard
            let ctx = CGContext(
                data: nil, width: px, height: px, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        // y-down points, like the chart
        ctx.translateBy(x: 0, y: CGFloat(px))
        ctx.scaleBy(x: scale, y: -scale)
        let (tint, ink) = StatusBadge.colors(
            StatusBadge.Look(kind: TreatmentMarks.kindOf(kind), text: "", short: "", tonal: true), dark: dark,
            knockout: false)
        ctx.setFillColor(tint)
        ctx.fillEllipse(in: CGRect(x: 0, y: 0, width: size, height: size))
        // a drop's area sits above its box's centre: nudged down so it looks centred in the circle
        let dy: CGFloat = kind == "rapid" || kind == "long" || kind == "unconfirmed" ? size * 0.03 : 0
        TreatmentMarks.marker(ctx, kind, x: size / 2, y: size / 2 + dy, r: size * 0.26, color: ink)
        return ctx.makeImage()
    }

    /// A treatment's amount as the chart writes it ("3.5u", "40g"; nil = a note), for a place that lists them itself.
    public static func amount(_ mark: GraphMark, words: CardWords = .current) -> String? {
        TreatmentMarks.amount(mark, locale: words.locale)
    }

    /// A treatment kind's colour on the card.
    public static func treatmentColor(_ kind: String, dark: Bool) -> CGColor { TreatmentMarks.color(kind, dark: dark) }

    /// A past reading as VoiceOver says it, in the card's words: "142 milligrams per decilitre, rising" (`band` = the
    /// reading's own trend band, nil = "trend unknown"); LO / HI as "below 40 …" / "above 400 …".
    public static func spokenReading(sgv: Int, band: Int?, unit: GlucoseUnit, words: CardWords = .current) -> String {
        A11y.reading(sgv, band: band, unit: unit, words: words)
    }
}
