// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

// What can stand beside the glucose, in Settings › Metrics' words. The iPhone's app is built from this file too.

/// Why a metric isn't on the card (docs/44 Appendix G §4, the owner's Q3; Android `MetricNeed`): its readings cover
/// `have` of the last `window`, and the renderer draws a metric from `need` on (its 25 %: `SlotNumbers.need`).
/// Settings › Metrics says it in the metric's summary; the card stays the renderer's and says nothing.
struct MetricNeed: Equatable {
    var have: TimeInterval
    var window: TimeInterval
    var need: TimeInterval

    /// *Needs more readings: 12 h of the last 7 days, 42 h needed*.
    var text: String {
        L10n.t(
            "Needs more readings: \(Self.duration(have)) of the last \(Self.period(window)), \(Self.duration(need)) needed"
        )
    }

    /// A coverage as the person reads it: whole hours up to three days (*12 h*, *42 h*), then days (*8 days*).
    static func duration(_ seconds: TimeInterval) -> String {
        let hours = Int((seconds / 3600).rounded())
        return hours < 72 ? Durations.text(hours * 60) : days(seconds)
    }

    /// The metric's window: hours under a day (*12 h*), else days (*7 days*).
    static func period(_ seconds: TimeInterval) -> String {
        seconds < 86_400 ? Durations.text(Int((seconds / 60).rounded())) : days(seconds)
    }

    private static func days(_ seconds: TimeInterval) -> String {
        let n = Int((seconds / 86_400).rounded())
        return n == 1 ? L10n.t("1 day") : L10n.t("\(n) days")
    }
}

/// The metrics, each with options of its own (docs/39): always three (Android's `MetricSlot`).
enum MetricSlot: Int, CaseIterable, Identifiable, Sendable {
    case main, second, third

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .main: L10n.t("Main Metric")
        case .second: L10n.t("Second Metric")
        case .third: L10n.t("Third Metric")
        }
    }

    /// What choosing active insulin on another metric's page says while this one has it.
    var swap: String {
        switch self {
        case .main: L10n.t("It's the main metric now: choosing it here swaps the two")
        case .second: L10n.t("It's the second metric now: choosing it here swaps the two")
        case .third: L10n.t("It's the third metric now: choosing it here swaps the two")
        }
    }

    /// The main metric is never dimmed: it's the one at full strength.
    var dims: Bool { self != .main }

    /// Why a period can't be another metric's: this one, of its kind, shows it.
    var taken: String {
        switch self {
        case .main: L10n.t("Your main metric shows this already")
        case .second: L10n.t("Your second metric shows this already")
        case .third: L10n.t("Your third metric shows this already")
        }
    }
}

extension GraphConfig {
    /// These metrics (by the pump while not chosen) with the one at `slot` replaced by `r`. Active insulin is one of them
    /// once: choosing it where another has it swaps the two (Android `withMetric`).
    mutating func setMetric(_ slot: MetricSlot, _ r: RingSpec, sendsIob: Bool) {
        var all = metrics(sendsIob: sendsIob)
        if r.kind == .iob, let had = all.firstIndex(where: { $0.kind == .iob }) { all[had] = all[slot.rawValue] }
        all[slot.rawValue] = r
        slots = all
    }
}

extension GraphConfig {
    /// Everything on Settings › Metrics as Sukrara starts it: the metrics, the last treatment and the rings' look; the
    /// ranges stay.
    mutating func resetMetrics() {
        let d = GraphConfig()
        slots = d.slots
        lastOn = d.lastOn
        lastShown = d.lastShown
        metricsShown = d.metricsShown
        metricsSmaller = d.metricsSmaller
        mainLeft = d.mainLeft
        temporaryBefore = d.temporaryBefore
        pump.statuses = d.pump.statuses
        ringRange = d.ringRange
        ringMarks = d.ringMarks
        ringOrder = d.ringOrder
    }

    /// One of them differs from how Sukrara starts it.
    var metricsChanged: Bool {
        var start = self
        start.resetMetrics()
        return start != self
    }
}

/// The three metrics in use, by rank.
extension [RingSpec] {
    /// The metric at `slot` showing `kind`. A period the kind can't have becomes its default (a GMI needs a week at least),
    /// and one another metric shows already the first of the usual ones that is free: a metric is never there twice.
    func showing(_ kind: SlotKind, at slot: MetricSlot) -> RingSpec {
        if kind == .iob { return .insulin }
        var r = self[slot.rawValue]
        let format = GraphConfig.windowSpec(kind)
        let usual = GraphConfig.defaultSlots.map(\.window).filter(format.valid)
        let windows = (format.valid(r.window) ? [r.window] : []) + [format.default] + usual + format.presets
        r.kind = kind
        r.window = windows.first { w in shows(kind, w, but: slot) == nil } ?? format.default
        return r
    }

    /// The metric other than `slot` that shows `kind` over `window`.
    func shows(_ kind: SlotKind, _ window: TimeInterval, but slot: MetricSlot) -> MetricSlot? {
        MetricSlot.allCases.first { $0 != slot && self[$0.rawValue].kind == kind && self[$0.rawValue].window == window }
    }
}

/// The words the metrics share.
enum MetricWords {
    /// "Time in range · 1 d"; active insulin is always now: its name alone.
    static func summary(_ r: RingSpec) -> String {
        guard r.kind != .iob else { return name(.iob) }
        return "\(name(r.kind)) · \(period(r))"
    }

    /// "7 days".
    static func period(_ r: RingSpec) -> String { MetricNeed.period(r.window) }

    static func name(_ k: SlotKind) -> String {
        switch k {
        case .iob: L10n.t("Active insulin")
        case .tir: L10n.t("Time in range")
        case .gmi: L10n.t("GMI")
        case .average: L10n.t("Average glucose")
        case .cv: L10n.t("Variability")
        }
    }

    /// One line on what a kind is, with its goal (the gauge's tick).
    static func detail(_ k: SlotKind, unit: GlucoseUnit) -> String {
        switch k {
        case .iob: L10n.t("Insulin still working, as your pump counts it")
        case .tir: L10n.t("A ring of the time in each range")
        case .gmi: L10n.t("The A1c your average points to · goal: under \(Percent.text(7))")
        // the consensus goal the gauge's tick marks (`Goal.average`, 154 mg/dL)
        case .average: L10n.t("The mean of your readings · goal: under \(unit.format(154)) \(unit.symbol)")
        case .cv: L10n.t("How much your glucose swings · goal: \(Percent.text(36)) or less")
        }
    }

    /// *Metrics Shown*'s choices: none to all three.
    static let choices = Array(0...MetricSlot.allCases.count)

    /// One of them by its number, with what it leaves.
    static func shown(_ n: Int) -> (title: String, detail: String) {
        switch n {
        case 0: (L10n.t("None"), L10n.t("Only your glucose"))
        case 1: (L10n.t("Only 1"), L10n.t("The main one"))
        case 2: (L10n.t("Up to 2"), L10n.t("The main and the second"))
        default: (L10n.t("Up to 3"), L10n.t("All of them"))
        }
    }

    /// *Metrics Shown*'s row: "Up to 3, as many as fit".
    static func shownRow(_ g: GraphConfig) -> String {
        let name = shown(g.metricsShown).title
        return switch g.metricsShown {
        case ..<1: shown(0).detail
        case 1: name
        default: g.metricsSmaller ? L10n.t("\(name), smaller when they don't fit") : L10n.t("\(name), as many as fit")
        }
    }

    /// *Metrics Order*'s row.
    static func orderRow(_ g: GraphConfig) -> String {
        switch (g.mainLeft, g.temporaryBefore) {
        case (false, false): L10n.t("Main on the right, temporary ones after it")
        case (false, true): L10n.t("Main on the right, temporary ones before it")
        case (true, false): L10n.t("Main on the left, temporary ones after it")
        case (true, true): L10n.t("Main on the left, temporary ones before it")
        }
    }
}

/// "90%" / "90 %": a percentage as the language writes it (a literal % in a catalog key would be read as a format).
enum Percent {
    static func text(_ n: Int) -> String { L10n.locale.identifier.hasPrefix("es") ? "\(n)\u{00A0}%" : "\(n)%" }
}
