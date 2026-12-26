// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

/// How old the latest reading is decides what a surface shows (see Freshness.kt for the table).
public enum Freshness: Sendable {
    case fresh, late, stale, old, gone
    static let lateS: TimeInterval = 90, staleS: TimeInterval = 5 * 60, oldS: TimeInterval = 20 * 60,
        goneS: TimeInterval = 3 * 3600
    /// From 12 h `timeText` names the day too (a bare clock time could be today's or yesterday's); after 6 days the date.
    static let dayS: TimeInterval = 12 * 3600, dateS: TimeInterval = 6 * 86400
    /// How long past its usual time the next reading may arrive before the value turns old (docs/49 timings).
    static let staleMarginS: TimeInterval = 60
    /// The cadences counted (`every`): from a minute (also a reading with none before it) to 5 min, over the newest
    /// `everyN` reading times (Android `ReadingCadence`).
    static let everyMinS: TimeInterval = 60, everyMaxS: TimeInterval = 5 * 60, everyN = 6

    /// The age from which a reading is old (contracts/graph/freshness `stale`, #216): once the next one is overdue — its
    /// source's cadence `every` (nil = not known: a minute) plus how late it reaches this Mac `delay` plus
    /// `staleMarginS` — and never before 5 min. A 1-minute source stays at 5 min (Freshness.kt `staleAfterS`).
    public static func staleAfter(every: TimeInterval?, delay: TimeInterval) -> TimeInterval {
        min(oldS, max(staleS, (every ?? everyMinS) + delay + staleMarginS))
    }

    /// How often a source's readings come at the newest of `times` (s, any order), seen in the readings themselves: the
    /// lower middle of the gaps between the newest `everyN` distinct times, within a minute and 5 min; while there are
    /// fewer than `everyN` times, the source's declared `start` when it has one (sources.json `start_every_s`).
    static func every(_ times: [TimeInterval], start: TimeInterval? = nil) -> TimeInterval {
        let ts = Set(times).sorted()
        if let start, ts.count < everyN { return start }
        return everyOfSorted(Array(ts.suffix(everyN)))
    }

    private static func everyOfSorted(_ ts: [TimeInterval]) -> TimeInterval {
        guard ts.count > 1 else { return everyMinS }
        let gaps = zip(ts.dropFirst(), ts).map { $0 - $1 }.sorted()
        return min(everyMaxS, max(everyMinS, gaps[(gaps.count - 1) / 2]))
    }

    /// `readings` sorted by time, each with the age it turns old at (`GraphReading.stale`): its cadence from the
    /// reading times at or before it (the first `everyN - 1`: the source's declared `start`, when it has one), and
    /// `delay`, how late this Mac's source brings them (sources.json `delay_s`, `start_every_s`).
    public static func withStale(_ readings: [GraphReading], delay: TimeInterval, start: TimeInterval? = nil)
        -> [GraphReading]
    {
        // one pass in time order (a month of history on every new reading): the newest distinct times so far
        var out = readings.sorted { $0.t < $1.t }
        var recent: [TimeInterval] = []
        var seen = 0
        recent.reserveCapacity(everyN + 1)
        for i in out.indices {
            if recent.last != out[i].t {
                recent.append(out[i].t)
                seen += 1
                if recent.count > everyN { recent.removeFirst() }
            }
            let every = seen < everyN ? start ?? everyOfSorted(recent) : everyOfSorted(recent)
            out[i].stale = staleAfter(every: every, delay: delay)
        }
        return out
    }

    /// The step of a reading `age` old that turns old at `stale` (`GraphReading.stale`).
    static func of(age: TimeInterval?, stale: TimeInterval = staleS) -> Freshness {
        guard let a = age else { return .gone }
        if a <= lateS { return .fresh }
        if a <= stale { return .late }
        if a <= oldS { return .stale }
        if a <= goneS { return .old }
        return .gone
    }

    /// The step of the newest reading `latest` at `now` (nil = none yet).
    static func of(_ latest: GraphReading?, now: TimeInterval) -> Freshness {
        of(age: latest.map { now - $0.t }, stale: latest?.staleAge ?? staleS)
    }
    var showValue: Bool { self == .fresh || self == .late || self == .stale }
    var showTime: Bool { self != .fresh }
    var strike: Bool { self == .stale }
    var showGraph: Bool { self != .gone }

    /// What a card WITHOUT a value (graph-only) shows of its data's age, so it never looks current when it isn't
    /// (contracts/graph/freshness `graph_only`; Freshness.kt AgeMark): the reading's time at every age, fresh too (a
    /// widget that stops redrawing still says when its data is from), then the value's strike and "no readings" steps.
    /// `none` = no label: only a card WITH a value.
    enum AgeMark: String, Sendable {
        case none, time, dimmed, noReadings = "no_readings", face
        /// The chart's opacity while dimmed.
        static let dimAlpha: CGFloat = 0.4
        var dims: Bool { self == .dimmed || self == .noReadings }
    }

    var ageMark: AgeMark {
        switch self {
        case .fresh, .late: .time
        case .stale: .dimmed
        case .old: .noReadings
        case .gone: .face
        }
    }

    /// The next age at which `of` or `timeText` changes (for a one-shot timer / timeline entry): else a widget last
    /// drawn at 3 h still says "No reading since 7:14" the next morning.
    static func nextChange(age: TimeInterval, stale: TimeInterval = staleS) -> TimeInterval? {
        [lateS, stale, oldS, goneS, dayS, dateS].first { $0 >= age }.map { $0 + 1 }
    }

    /// When what a reading taken at `t`, old from `stale`, looks like changes next, seen at `now`; nil = never again /
    /// no reading.
    public static func nextChangeAt(_ t: TimeInterval?, now: TimeInterval, stale: TimeInterval? = nil)
        -> TimeInterval?
    {
        guard let t else { return nil }
        return nextChange(age: now - t, stale: stale ?? staleS).map { t + $0 }
    }

    /// `nextChangeAt` for the newest reading `latest`.
    public static func nextChangeAt(_ latest: GraphReading?, now: TimeInterval) -> TimeInterval? {
        nextChangeAt(latest?.t, now: now, stale: latest?.staleAge ?? staleS)
    }

    /// What every glucose surface shows for the latest reading (`sgv` at `t`, its trend's `rate` mg/dL/min and `band`)
    /// at `now`: the one
    /// decision behind the card (menubar dropdown, widgets) and the menubar title. Android's `Freshness.look`
    /// (graph/Freshness.kt) is the same rule; both run contracts/graph/freshness. `warmup` = a new sensor's warm-up time
    /// left: its own state, before any value. `pastEnd` = the sensor is past its end and its readings still come (#343):
    /// the value as always, with the `GlucoseLook.pastEnd` flag, since whether a reading is valid is the sensor's own call
    /// and the alerts act on it (#3). `ended` = it has ended: its last value while it is neither struck nor gone, with the
    /// `GlucoseLook.ended` flag, then the ended state. Surfaces ask `GlucoseCard.face`.
    /// `format` writes a value in the user's unit (mg/dL by default); LO / HI outside 40–400 mg/dL. `stale` = the age it
    /// turns old at (`GraphReading.stale`).
    static func look(
        sgv: Int?, t: TimeInterval?, rate: Double?, band: Int? = nil, now: TimeInterval, ended: Bool = false,
        pastEnd: Bool = false,
        warmup: String? = nil, stale: TimeInterval = staleS,
        format: (Int) -> String = { "\($0)" }
    ) -> GlucoseLook {
        let fr = of(age: t.map { now - $0 }, stale: stale)
        if let warmup {
            return GlucoseLook(state: .warmingUp, fresh: fr, text: nil, strike: false, trend: nil, warmup: warmup)
        }
        if ended, sgv == nil || t == nil || !fr.showValue || fr.strike {
            return GlucoseLook(state: .ended, fresh: fr, text: nil, strike: false, trend: nil)
        }
        guard let sgv, t != nil else {
            return GlucoseLook(state: .none, fresh: fr, text: nil, strike: false, trend: nil)
        }
        guard fr.showValue else {
            return GlucoseLook(state: .noReadings, fresh: fr, text: nil, strike: false, trend: nil)
        }
        return GlucoseLook(
            state: .value, fresh: fr, text: valueText(sgv, format: format),
            strike: fr.strike,
            trend: rate != nil && !fr.strike ? TrendMark.arrow : TrendMark.noTrend, rate: rate,
            band: rate == nil ? nil : band ?? rate.map(TrendRate.plainBand), ended: ended,
            pastEnd: pastEnd && !ended)
    }

    /// A value as the card writes it: the number in the user's unit ("112", "6.2"), or LO / HI outside the sensor's
    /// 40–400 mg/dL (graph/Freshness.kt `valueText`). For a past reading a place shows as it was (the Treatments
    /// window's glucose then); the newest reading's value always comes from `GlucoseCard.face`.
    public static func valueText(_ sgv: Int, unit: GlucoseUnit) -> String {
        valueText(sgv, format: { unit.cardText($0) })
    }

    static func valueText(_ sgv: Int, format: (Int) -> String) -> String {
        GlucoseRange.isLo(sgv) ? "LO" : GlucoseRange.isHi(sgv) ? "HI" : format(sgv)
    }

    /// "14:05" today and under 12 h old, "Tue 14:05" from 12 h or on another day, "12 Oct" from 6 days (`timeKind`);
    /// the time in the Mac's 12/24-hour setting (`Clock`). A clock time doesn't tick.
    public static func timeText(_ t: TimeInterval, now: TimeInterval) -> String {
        let d = Date(timeIntervalSince1970: t)
        let time = Clock.time(d)
        switch timeKind(t, now: now) {
        case .time: return time
        case .day: return d.formatted(.dateTime.weekday(.abbreviated)) + " " + time
        case .date: return d.formatted(.dateTime.day().month(.abbreviated))
        }
    }

    /// `timeText`'s three forms ("14:05", "Tue 14:05", "12 Oct"), by their contract names (contracts/graph/freshness
    /// `times`; Freshness.kt TimeKind).
    enum TimeKind: String, Sendable { case time, day, date }

    /// Which form `timeText` writes for `t` seen at `now`: the clock time alone while it is today's and at most 12 h
    /// old, the day with it from then or on another day, the date after 6 days. A future time (a sensor's *Ready at*)
    /// is a clock time unless it falls on another day.
    static func timeKind(_ t: TimeInterval, now: TimeInterval, calendar: Calendar = .current) -> TimeKind {
        let sameDay = calendar.isDate(
            Date(timeIntervalSince1970: t), inSameDayAs: Date(timeIntervalSince1970: now))
        let age = now - t
        if sameDay && age <= dayS { return .time }
        return age <= dateS ? .day : .date
    }
}

/// The trend beside a value: the arrow, or `.noTrend` = no trend to show (no rate, or the value is struck through): a
/// hollow ring of the arrow's size (graph/Freshness.kt TrendMark: a circle has no direction, so it can't read as steady,
/// and unlike the old dot it doesn't look like a speck). Text places write it as `ring`.
public enum TrendMark: String, Sendable {
    case arrow, noTrend = "none"
    static let ring = "○"
    static func ringRadius(_ size: CGFloat) -> CGFloat { size * 0.24 }
    static func ringStroke(_ size: CGFloat) -> CGFloat { size * 0.11 }
}

/// The trend arrow's one decision (graph/CardModel.kt TrendAngle; contracts/trend `bands.json`): the drawn arrow turns
/// with the trend's rate, continuously (`TrendRate.deg`: flat at 0, vertical from ±3 mg/dL/min), and is doubled with
/// the band (±3); THE text arrow every text place writes (the menu bar, alert titles) and the words are the trend's
/// band (Nightscout's ±1 / 2 / 3 with hysteresis). No place maps a rate to an arrow itself.
public enum TrendAngle {
    /// The drawn arrow's rotation in degrees, y-down (negative = up): continuous, ±90 from ±3 mg/dL/min.
    public static func deg(_ rate: Double) -> Double { TrendRate.deg(rate) }

    /// The band's own angle (0, ±45, ±90; contracts/trend `bands.json` `step`), for `ArrowStyle.stepped`.
    public static func bandDeg(band: Int) -> Double { -Double(max(-2, min(2, band))) * 45 }

    /// The drawn arrow's angle in `style`: `.stepped` its band's (`bandDeg`), else the rate's (`deg`).
    public static func markDeg(rate: Double, band: Int, _ style: ArrowStyle) -> Double {
        style == .stepped ? bandDeg(band: band) : deg(rate)
    }

    /// The band whose words fit beside the drawn arrow: a turning arrow that visibly points up says *rising*, also below the band's own
    /// limit, and one that lies flat says *steady*. The other looks draw the band itself.
    static func seen(rate: Double?, band: Int, _ style: ArrowStyle) -> Int {
        guard style == .turning, let rate else { return band }
        let up = -deg(rate)
        if abs(up) < flat { return 0 }
        return up > 0 ? max(1, band) : min(-1, band)
    }
    /// Up to this angle (degrees) an arrow is taken for level: 0.5 mg/dL per minute.
    private static let flat = 15.0

    /// The arrow is drawn doubled (⇈ / ⇊): band ±3.
    public static func isDouble(band: Int) -> Bool { abs(band) == 3 }

    /// The stacked arrows of a band (`ArrowStyle.stacked`, contracts/trend `bands.json` `stack`): how many (0–3), signed
    /// up (+) or down (−).
    public static func stack(band: Int) -> Int { max(-3, min(3, band)) }

    /// What the layout report writes for the drawn mark of `band` in `style` ("arrow single", "stacked 2 up", "stepped
    /// -45", "stepped 90 double").
    static func layoutInfo(band: Int, _ style: ArrowStyle) -> String {
        switch style {
        case .turning: return isDouble(band: band) ? "arrow double" : "arrow single"
        case .stepped: return "stepped \(Int(bandDeg(band: band)))" + (isDouble(band: band) ? " double" : "")
        case .stacked:
            let n = stack(band: band)
            return n == 0 ? "stacked 0" : "stacked \(abs(n)) \(n > 0 ? "up" : "down")"
        }
    }

    /// The text arrow of a band.
    public static func symbol(band: Int) -> String { symbols[max(-3, min(3, band)) + 3] }

    private static let symbols = ["⇊", "↓", "↘", "→", "↗", "↑", "⇈"]

    /// `symbol` for a band that may be missing: no trend = the "no trend" ring, as the card draws it.
    public static func text(band: Int?) -> String { band.map { symbol(band: $0) } ?? TrendMark.ring }
}

/// How the drawn trend arrow looks (schema `graph.arrowStyle`, #295; graph/CardModel.kt ArrowStyle): only the look, on
/// every surface that draws the arrow. The trend, its band, the words and the text arrows stay the same. Surfaces draw
/// `GraphConfig.drawnArrows`: while *Same as your pump* / *Same as your sensor's app* is on, theirs.
public enum ArrowStyle: String, CaseIterable, Codable, Sendable {
    /// *Precise angle*: one arrow turning with the rate (`TrendAngle.deg`), doubled at ±3.
    case turning
    /// *45° steps* (FreeStyle Libre's look): the arrow at its band's angle (`TrendAngle.bandDeg`: flat, ±45°, ±90°),
    /// doubled at ±3 like the turning arrow (the Libre has no such level; it keeps "very fast" in the picture).
    case stepped
    /// *Number of arrows* (MiniMed's look): as many straight arrows as the band (`TrendAngle.stack`: 0–3), up when
    /// rising, down when falling, nothing when steady.
    case stacked

    /// The default (`graph.arrowStyle`).
    public static let standard = ArrowStyle.turning

    /// A stored value; anything else reads as the default.
    public init(stored: String) { self = ArrowStyle(rawValue: stored) ?? Self.standard }

    /// The look of the trend's own device: a pump's arrows (MiniMed's), else a sensor's app's (FreeStyle Libre's).
    public static func same(pump: Bool) -> ArrowStyle { pump ? .stacked : .stepped }
}

/// `Freshness.look`'s answer (graph/Freshness.kt GlucoseLook): the state; for a value its text, whether it's struck
/// through and grey (5–20 min) and its trend (nil without a value).
public struct GlucoseLook: Equatable, Sendable {
    public enum State: String, Sendable {
        case value, noReadings = "no_readings", none, ended, warmingUp = "warming_up"
        /// The name the layout report uses (Android's enum names).
        var layoutName: String { rawValue.uppercased() }
    }
    public var state: State
    public var fresh: Freshness
    public var text: String?
    public var strike: Bool
    public var trend: TrendMark?
    /// While warming up: the time left ("42m").
    public var warmup: String? = nil
    public var rate: Double? = nil
    /// The trend's band (-3 … 3), nil without a trend: the text arrow, the words and the doubled arrow.
    public var band: Int? = nil
    /// A sensor's last value once it has ended (#3): the card adds the "Ended · Replace sensor" pill (`StatusBadge.sensor`).
    public var ended = false
    /// A value of a sensor past its end that still sends (#343): the card adds the "Replace sensor" pill.
    public var pastEnd = false
    /// Where a new sensor is started (`SensorInfo.renew`): the ended sensor's pill names it.
    public var renew: SensorRenew = .here
    public var grey: Bool { strike }
    public var shown: Bool { state == .value }
    /// The trend as text for places that can only write text (the menu bar): the arrow of `rate` when the card draws
    /// one, the ring when it draws the "no trend" ring, nil without a value (graph/Freshness.kt `arrowText`).
    public var arrowText: String? {
        switch trend {
        case .arrow: TrendAngle.text(band: band)
        case .noTrend: TrendMark.ring
        case nil: nil
        }
    }
    /// SF Symbol for "no readings for 20 min" (Android: Material Symbols sensors_off): the menubar and the card.
    static let noReadingsSymbol = "antenna.radiowaves.left.and.right.slash"
}
