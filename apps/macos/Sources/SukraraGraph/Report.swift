// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// The doctor's report for the last `days` (LibreView's AGP page, Android's ReportCard): time in the five ranges with
/// each share's consensus goal, average glucose, GMI, variability (CV) and the share of the window with sensor data.
/// Every number and its text comes from here (`GlucoseMetrics`, `ShareText`, `Goal`); the window only lays it out.
/// The periods and the window: contracts/graph/report/report.json (Android's `Report` the same).
public struct GlucoseReport: Equatable, Sendable {
    /// The report's periods (days), the window's segmented control (90: the longest, what the app holds in memory).
    public static let periods = [1, 7, 14, 30, 90]
    public static let defaultDays = 14
    /// A period ends at now rounded down to this: the report is counted again every 5 minutes, not every reading.
    public static let step: TimeInterval = 300

    /// Where a period counted at `now` ends (epoch s).
    public static func end(_ now: TimeInterval) -> TimeInterval { (now / step).rounded(.down) * step }

    /// One line of the time-in-ranges table, high on top.
    public struct Row: Equatable, Sendable, Identifiable {
        public enum Kind: String, Sendable {
            case veryHigh, high, above, target, tight, low, veryLow, below
        }
        public var kind: Kind
        public var id: String { kind.rawValue }
        /// The range in the user's unit ("≥ 250", "180–249"); empty for the group totals.
        public var range: String
        /// The share as a percentage's number ("64", "5.2"), without "%".
        public var share: String
        /// The goal ("< 5%") and whether it's met; nil for rows without a goal.
        public var goal: String?
        public var met: Bool?
        /// A group total (above / target / below): bold.
        public var strong: Bool
    }

    /// A piece of the stacked bar, very high on top: its band and share (0…1).
    public struct BarPiece: Equatable, Sendable {
        public var band: Band
        public var share: Double
    }

    /// A summary number with its goal: average glucose, GMI, CV; `met` nil = no verdict (too little data).
    public struct Metric: Equatable, Sendable {
        public var value: String
        /// The number alone, where there is little room: "138", "6.6 %".
        public var short: String
        public var goal: String
        public var met: Bool?
    }

    /// How loudly the report says its period lacks data, by the share of it with data (contracts/graph/report
    /// `notes`, the reasons there): none from 70 % (the consensus), quiet from 50 %, clear from 25 %, strong under a
    /// quarter (a metric beside the value isn't even drawn then: the goals get no verdict). Android's `CoverageNote`.
    public enum CoverageNote: String, Sendable, CaseIterable {
        case none, quiet, clear, strong

        /// The share of the period with data from which this note applies.
        public var from: Double {
            switch self {
            case .none: Goal.minCoverage
            case .quiet: 0.5
            case .clear: 0.25
            case .strong: 0
            }
        }

        static func of(_ m: GlucoseMetrics) -> CoverageNote {
            if m.empty { return .none }
            return allCases.first { m.tir.coverage >= $0.from } ?? .strong
        }
    }

    public var days: Int
    /// No reading in the window.
    public var empty: Bool
    /// "86": the share of the window with sensor data, as a percentage's number.
    public var coverage: String
    /// How loudly the report says the window lacks data (`CoverageNote`).
    public var note: CoverageNote
    /// Less than 70 % of the window has data: the numbers aren't representative.
    public var lowCoverage: Bool { note != .none }
    public var rows: [Row]
    public var bar: [BarPiece]
    public var average: Metric
    public var gmi: Metric
    public var cv: Metric

    /// A period's numbers without their words: counted where the history is, written where it is read (the watch has only
    /// the last day).
    public struct Counted: Codable, Equatable, Sendable {
        public var days: Int
        var metrics: GlucoseMetrics
    }

    public static func count(_ readings: [GraphReading], days: Int, now: TimeInterval, config: GraphConfig) -> Counted {
        let to = end(now)
        return Counted(
            days: days,
            metrics: GlucoseMetrics.of(
                readings, from: to - TimeInterval(days) * 86400, to: to, bands: config.bands.sane()))
    }

    /// The report over `readings` for the `days` before `now`, with the user's ranges and unit.
    public static func of(
        _ readings: [GraphReading], days: Int, now: TimeInterval, config: GraphConfig, unit: GlucoseUnit
    ) -> GlucoseReport {
        of(count(readings, days: days, now: now, config: config), config: config, unit: unit)
    }

    public static func of(_ counted: Counted, config: GraphConfig, unit: GlucoseUnit) -> GlucoseReport {
        of(counted.metrics, days: counted.days, config: config, unit: unit)
    }

    /// The same between two times that aren't whole days back from now (a night: `AssistantAnswer`).
    static func of(
        _ readings: [GraphReading], from: TimeInterval, to: TimeInterval, days: Int, config: GraphConfig,
        unit: GlucoseUnit, words: CardWords = .current
    ) -> GlucoseReport {
        let m = GlucoseMetrics.of(readings, from: from, to: to, bands: config.bands.sane())
        return of(m, days: days, config: config, unit: unit, words: words)
    }

    private static func of(
        _ m: GlucoseMetrics, days: Int, config: GraphConfig, unit: GlucoseUnit, words: CardWords = .current
    ) -> GlucoseReport {
        let b = config.bands.sane()
        let t = m.tir
        // every number in the card's language, like the values: "5,2", "6,8 %" in Spanish
        let locale = words.locale
        func u(_ mg: Int) -> String { unit.format(mg, locale: locale) }
        /// A band's whole values, a limit in the range beyond it ("180–249", "≥ 250"; Android ReportCard the same).
        func span(_ band: Band) -> String {
            switch b.span(band) {
            case (nil, let hi?): "≤ \(u(hi))"
            case (let lo?, nil): "≥ \(u(lo))"
            case (let lo?, let hi?): "\(u(lo))–\(u(hi))"
            default: ""
            }
        }
        let note = CoverageNote.of(m)
        // under a quarter of the window the goals get no verdict (no check, no colour): too little to judge
        let judged = note != .strong
        func row(_ kind: Row.Kind, _ range: String, _ share: Double, _ goal: Goal?, strong: Bool = false) -> Row {
            Row(
                kind: kind, range: range, share: ShareText.of(share, goal, locale: locale), goal: goal?.text,
                met: judged ? goal.flatMap { $0.metShare(share) } : nil, strong: strong)
        }
        let rows = [
            row(.veryHigh, span(.veryHigh), t.veryHigh, .veryHigh),
            row(.high, span(.high), t.high, nil),
            row(.above, "", t.above, .above, strong: true),
            row(.target, "\(u(b.low))–\(u(b.high - 1))", t.inRange, .inRange, strong: true),
            row(.tight, span(.tight), t.tight, nil),
            row(.low, span(.low), t.low, nil),
            row(.veryLow, span(.veryLow), t.veryLow, .veryLow),
            row(.below, "", t.below, .below, strong: true),
        ]
        let order: [Band] = [.veryHigh, .high, .target, .tight, .low, .veryLow]
        let mean = Int(m.mean.rounded())
        return GlucoseReport(
            days: days, empty: m.empty, coverage: ShareText.coverage(t.coverage, locale: locale),
            note: note, rows: rows,
            bar: order.map { BarPiece(band: $0, share: t.share($0)) }.filter { $0.share > 0 },
            average: Metric(
                value: "\(u(mean)) \(unit.symbol)", short: u(mean),
                goal: unit == .mgdl ? Goal.average.text : "< \(u(154)) \(unit.symbol)",
                met: judged ? Goal.average.met(m) : nil),
            gmi: Metric(
                value: String(format: "%.1f %%  ·  %d mmol/mol", locale: locale, m.gmi, Int(m.gmiMmolMol.rounded())),
                short: String(format: "%.1f %%", locale: locale, m.gmi),
                goal: Goal.gmi.text + " · < 53", met: judged ? Goal.gmi.met(m) : nil),
            cv: Metric(
                value: String(format: "%.1f %%", locale: locale, m.cv),
                short: String(format: "%.0f %%", locale: locale, m.cv), goal: Goal.cv.text,
                met: judged ? Goal.cv.met(m) : nil
            ))
    }

    /// A band's colour on the card's palette (the bar).
    public static func color(_ band: Band, dark: Bool) -> CGColor { GraphPalette.of(dark: dark).of(band) }
}
