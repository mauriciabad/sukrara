// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

/// One moment of the chart as a finger or a VoiceOver step reads it: the reading there, and what had been logged by then
/// ("what was I at three o'clock, and what had I eaten?").
public struct GraphMoment: Equatable, Sendable {
    /// The reading's own time; without a reading the moment that was asked for.
    public let t: TimeInterval
    /// nil = nothing was read around then.
    public let reading: GraphReading?
    /// At most two, oldest first: those under the finger, else the last carbs and the last rapid insulin before it.
    public let entries: [GraphMark]

    public init(t: TimeInterval, reading: GraphReading?, entries: [GraphMark] = []) {
        self.t = t
        self.reading = reading
        self.entries = entries
    }

    /// How long before the moment something logged still belongs to it.
    public static let before: TimeInterval = 3 * 3600
    static let kinds: Set<String> = ["rapid", "long", "carbs", "note"]

    /// What is at `t`. `readings` oldest first; `near` = how much time a finger covers to each side: within it a treatment
    /// is meant, and across a gap in the readings half of it still reaches the one beside.
    public static func at(
        _ t: TimeInterval, readings: [GraphReading], marks: [GraphMark], near: TimeInterval
    ) -> GraphMoment {
        let reading = nearest(t, readings, reach: max(near / 2, 60))
        return GraphMoment(t: reading?.t ?? t, reading: reading, entries: entries(t, marks, near: near))
    }

    /// The reading nearest to `t`: always one where the line goes on, else only within `reach`.
    static func nearest(_ t: TimeInterval, _ readings: [GraphReading], reach: TimeInterval) -> GraphReading? {
        let i = readings.firstIndex(from: t)
        let after = i < readings.count ? readings[i] : nil
        let before = i > 0 ? readings[i - 1] : nil
        let nearest = [before, after].compactMap(\.self).min { abs($0.t - t) < abs($1.t - t) }
        if let before, let after, after.t - before.t <= GlucoseStats.maxGap { return nearest }
        return nearest.flatMap { abs($0.t - t) <= reach ? $0 : nil }
    }

    static func entries(_ t: TimeInterval, _ marks: [GraphMark], near: TimeInterval) -> [GraphMark] {
        let known = marks.filter { kinds.contains($0.k) }
        var out = Array(
            known.filter { abs($0.t - t) <= near }.sorted { (abs($0.t - t), $0.id) < (abs($1.t - t), $1.id) }.prefix(2))
        for kind in ["carbs", "rapid"] where out.count < 2 && !out.contains(where: { $0.k == kind }) {
            let last = known.filter { $0.k == kind && $0.t <= t && $0.t >= t - before }.max { $0.t < $1.t }
            if let last { out.append(last) }
        }
        return out.sorted { ($0.t, $0.id) < ($1.t, $1.id) }
    }
}

extension [GraphReading] {
    /// The first index at `t` or later (`self` oldest first).
    public func firstIndex(from t: TimeInterval) -> Int {
        var (low, high) = (0, count)
        while low < high {
            let middle = (low + high) / 2
            if self[middle].t < t { low = middle + 1 } else { high = middle }
        }
        return low
    }
}

/// What a finger's way over the chart passes, to be felt: the strongest one.
public enum GraphNotch: Int, Comparable, Sendable {
    case reading, edge, treatment

    public static func < (a: GraphNotch, b: GraphNotch) -> Bool { a.rawValue < b.rawValue }

    /// Between `old` and `new`: a treatment's time, a limit of the ranges, or another reading (`isApart`: at least one
    /// notch further along the chart than the last one felt). nil = nothing.
    public static func passed(
        from old: GraphMoment, to new: GraphMoment, marks: [GraphMark], bands: Bands, isApart: Bool
    ) -> GraphNotch? {
        guard old.t != new.t || old.reading != new.reading else { return nil }
        let (low, high) = (min(old.t, new.t), max(old.t, new.t))
        if marks.contains(where: { GraphMoment.kinds.contains($0.k) && $0.t > low && $0.t <= high }) {
            return .treatment
        }
        let bands = bands.sane()
        if let a = old.reading, let b = new.reading, bands.of(a.v) != bands.of(b.v) { return .edge }
        return isApart && new.reading != nil ? .reading : nil
    }
}

extension GraphPalette {
    /// The plate, over the ground, of what is about another time than now: a moment read, the day looked at.
    var pastPlate: CGColor { inkSoft.a(dark ? 0.22 : 0.12) }
}

/// How the chart shows the moment read (`ChartView.reading`).
public struct MomentLook: Equatable, Sendable {
    public var moment: GraphMoment
    /// 0…1 while it comes and goes.
    public var shown: CGFloat
    /// The system's text size, 1 = the usual one: the face grows with it as far as its place allows.
    public var textScale: CGFloat

    public init(_ moment: GraphMoment, shown: CGFloat = 1, textScale: CGFloat = 1) {
        self.moment = moment
        self.shown = shown
        self.textScale = textScale
    }
}

extension CardWords {
    /// The day of `t` as a person names it from `now`: "Today", "Yesterday", "Tuesday", "3 Dec".
    func day(_ t: TimeInterval, now: TimeInterval, calendar: Calendar = .current) -> String {
        let (date, today) = (Date(timeIntervalSince1970: t), Date(timeIntervalSince1970: now))
        let days =
            calendar.dateComponents(
                [.day], from: calendar.startOfDay(for: date), to: calendar.startOfDay(for: today)
            ).day ?? 0
        let style = Date.FormatStyle(locale: locale, calendar: calendar, timeZone: calendar.timeZone)
        switch days {
        case ...0: return drawn.today
        case 1: return drawn.yesterday
        case 2...6: return sentence(date.formatted(style.weekday(.wide)))
        default: return date.formatted(style.day().month(.abbreviated))
        }
    }

    /// Where a chart that has left now looks: its day, or its two ends' days, and how long ago it ends:
    /// "Yesterday · 16h ago", "Tuesday – Wednesday · 3d ago".
    func window(from: TimeInterval, to end: TimeInterval, now: TimeInterval, calendar: Calendar = .current) -> String {
        let (first, last) = (day(from, now: now, calendar: calendar), day(end - 1, now: now, calendar: calendar))
        return (first == last ? first : "\(first) – \(last)") + " · " + ago(short: now - end)
    }

    /// "16h ago", "just now" under a minute.
    func ago(short s: TimeInterval) -> String { s < 60 ? drawn.now : drawn.pumpAgo(duration(s)) }
}

extension GlucoseCard {
    /// What was read at `look`'s moment, right of the value of now, over the slots' place: never under the finger, and
    /// never like the value of now: a tenth of its size, on a plate, its time first.
    static func drawMoment(
        _ ctx: CGContext, _ box: CGRect, _ look: MomentLook, now: TimeInterval, bands: Bands, unit: GlucoseUnit,
        arrows: ArrowStyle, words: CardWords, _ pal: GraphPalette, d: CGFloat, rec: CardLayout
    ) {
        let m = look.moment
        let b = bands.sane()
        // as drawn at size 1; the whole face then shrinks or grows as one
        let bold = Ink.font(13, .semibold), soft = Ink.font(12, .regular)
        let time = Clock.time(Date(timeIntervalSince1970: m.t))
        let day = words.day(m.t, now: now)
        let isToday = day == words.drawn.today
        let head = isToday ? time : "\(day) \(time)"
        let tail = isToday ? " · " + words.ago(short: now - m.t) : ""
        let number = Ink.font(26, .bold, rounded: true), none = Ink.font(15, .semibold)
        let text = m.reading.map { Freshness.valueText($0.sgv, unit: unit) } ?? words.drawn.noReading
        let trend = m.reading.flatMap { r in r.trendBand.flatMap { band in r.rate.map { (rate: $0, band: band) } } }
        let arrow: CGFloat = trend == nil ? 0 : 20
        let entries = m.entries.map { MomentEntry($0, words: words) }
        let small = Ink.font(12, .semibold), smallSoft = Ink.font(12, .regular)
        // both logged in the same minute: the time once, after them
        let shared = Set(entries.map(\.time)).count == 1
        func width(_ i: Int) -> CGFloat {
            let e = entries[i]
            return 11 + Ink.width(e.text, small)
                + (shared && i < entries.count - 1 ? 0 : 4 + Ink.width(e.time, smallSoft))
        }
        let row = entries.indices.map(width).reduce(0, +) + CGFloat(max(0, entries.count - 1)) * 8
        let pad: CGFloat = 9
        let wide =
            max(
                Ink.width(head, bold) + Ink.width(tail, soft),
                Ink.width(text, m.reading == nil ? none : number) + arrow + 4, row) + 2 * pad
        let tall: CGFloat = 6 + 14 + 26 + (entries.isEmpty ? 0 : 17) + 6
        let s = min(box.width / wide, box.height / tall, max(1, look.textScale) * d)
        guard s > 0 else { return }
        let plate = CGRect(x: box.maxX - wide * s, y: box.midY - tall * s / 2, width: wide * s, height: tall * s)
        ctx.saveGState()
        defer { ctx.restoreGState() }
        let fades = look.shown < 0.999
        if fades {
            ctx.setAlpha(max(look.shown, 0))
            ctx.beginTransparencyLayer(in: plate.insetBy(dx: -2, dy: -2), auxiliaryInfo: nil)
        }
        defer { if fades { ctx.endTransparencyLayer() } }
        ctx.translateBy(x: plate.minX, y: plate.minY)
        ctx.scaleBy(x: s, y: s)
        let plateShape = CGPath(
            roundedRect: CGRect(x: 0, y: 0, width: wide, height: tall), cornerWidth: 12, cornerHeight: 12,
            transform: nil)
        ctx.addPath(plateShape)
        ctx.setFillColor(pal.bg)
        ctx.fillPath()
        ctx.addPath(plateShape)
        ctx.setFillColor(pal.pastPlate)
        ctx.fillPath()
        Ink.draw(ctx, head, x: pad, y: 18, bold, pal.ink)
        Ink.draw(ctx, tail, x: pad + Ink.width(head, bold), y: 18, soft, pal.inkSoft)
        if let r = m.reading {
            let color = pal.at(b, r.v)
            Ink.draw(ctx, text, x: pad, y: 42, number, color)
            if let trend {
                ctx.saveGState()
                ctx.translateBy(x: pad + Ink.width(text, number) + 4 + arrow / 2, y: 33)
                drawTrend(ctx, rate: trend.rate, band: trend.band, style: arrows, box: arrow, color: color)
                ctx.restoreGState()
            }
        } else {
            Ink.draw(ctx, text, x: pad, y: 38, none, pal.inkSoft)
        }
        var x = pad
        for (i, e) in entries.enumerated() {
            let color = TreatmentMarks.color(e.kind, dark: pal.dark)
            TreatmentMarks.marker(ctx, e.kind, x: x + 4, y: 56, r: 4, color: color)
            Ink.draw(ctx, e.text, x: x + 11, y: 60, small, color)
            if !shared || i == entries.count - 1 {
                Ink.draw(ctx, e.time, x: x + 11 + Ink.width(e.text, small) + 4, y: 60, smallSoft, pal.inkSoft)
            }
            x += width(i) + 8
        }
        rec.add(
            "moment", plate, ([head + tail, text] + entries.map { "\($0.text) \($0.time)" }).joined(separator: " | "))
    }
}

/// A treatment as the moment's face writes it: "55g 2:12 PM", a note by its first words.
private struct MomentEntry {
    let kind, text, time: String

    init(_ m: GraphMark, words: CardWords) {
        kind = m.k
        let note = m.n.count > 14 ? m.n.prefix(13).trimmingCharacters(in: .whitespaces) + "…" : m.n
        text = TreatmentMarks.amount(m, locale: words.locale) ?? note
        time = Clock.time(Date(timeIntervalSince1970: m.t))
    }
}

extension GraphMoment {
    /// What VoiceOver says for it: "3:02 PM, 6 h ago: 187 milligrams per decilitre, rising, high. 2:12 PM, carbs 55 grams".
    public func spoken(now: TimeInterval, unit: GlucoseUnit, bands: Bands, words w: CardWords = .current) -> String {
        let logged = entries.reversed().map { m in
            let time = Clock.time(Date(timeIntervalSince1970: m.t))
            return m.k == "note" && !m.n.isEmpty ? "\(time), \(m.n)" : A11y.logged(m.k, amount: m.a, at: time, words: w)
        }
        let value = reading.map { A11y.number($0.sgv, unit: unit, words: w) } ?? w.drawn.noReading
        return ([head(now, w) + ": " + ([value] + state(bands, w)).joined(separator: ", ")] + logged)
            .map(w.sentence).joined(separator: ". ")
    }

    /// The same to be read, for text larger than the card's: two lines, the second what was logged.
    public func written(now: TimeInterval, unit: GlucoseUnit, bands: Bands, words w: CardWords = .current) -> String {
        let value =
            reading.map { r in
                Freshness.valueText(r.sgv) { "\(unit.format($0, locale: w.locale)) \(unit.symbol)" }
            } ?? w.drawn.noReading
        let logged = entries.map { m in
            (TreatmentMarks.amount(m, locale: w.locale) ?? m.n) + " " + Clock.time(Date(timeIntervalSince1970: m.t))
        }
        return [
            w.sentence(head(now, w)), ([value] + state(bands, w)).joined(separator: ", "),
            logged.joined(separator: " · "),
        ].filter { !$0.isEmpty }.joined(separator: "\n")
    }

    private func head(_ now: TimeInterval, _ w: CardWords) -> String {
        let time = GlucoseCard.spokenTime(t, now: now, words: w)
        return w.day(t, now: now) == w.drawn.today ? "\(time), \(w.age(now - t))" : time
    }

    private func state(_ bands: Bands, _ w: CardWords) -> [String] {
        reading.map { [w.trend($0.trendBand), w.range($0.sgv, bands.sane())] } ?? []
    }
}

extension GlucoseCard {
    /// "3:02 PM", another day with its name: "Yesterday 3:02 PM", "3 Dec 3:02 PM".
    public static func spokenTime(_ t: TimeInterval, now: TimeInterval, words w: CardWords = .current) -> String {
        let time = Clock.time(Date(timeIntervalSince1970: t))
        let day = w.day(t, now: now)
        return day == w.drawn.today ? time : "\(day) \(time)"
    }

    /// The window a chart shows, for VoiceOver: "Yesterday 5:40 AM – 5:40 PM. 82% in range, 3% below, 15% above".
    public static func spokenWindow(
        _ readings: [GraphReading], from: TimeInterval, to end: TimeInterval, now: TimeInterval, bands: Bands,
        words w: CardWords = .current
    ) -> String {
        let sameDay = w.day(from, now: now) == w.day(end, now: now)
        let last = sameDay ? Clock.time(Date(timeIntervalSince1970: end)) : spokenTime(end, now: now, words: w)
        let tir = GlucoseStats.timeInRange(readings, from: from, to: end, bands: bands.sane())
        let shares = GlucoseGraph.pct3(tir.below, tir.inRange, tir.above)
        return spokenTime(from, now: now, words: w) + " – " + last + ". "
            + (tir.empty ? w.drawn.noReading : w.shares(shares.1, shares.0, shares.2))
    }
}
