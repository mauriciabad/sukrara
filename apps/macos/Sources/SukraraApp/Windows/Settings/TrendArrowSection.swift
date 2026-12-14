// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Readings › Trend arrow (#204, contracts/trend): where every arrow, spoken trend and the fast alerts take
/// the trend from: with a pump that sends its own arrow first From the pump (the default, #289), then Quick / Balanced /
/// Smooth from the readings, or From the sensor. A live preview of the newest value
/// and its arrow on top (registered glyph surface `trend-preview`); outside Custom the choice is read-only with where
/// it comes from, like the other mirrored settings (the exit: Settings from › Custom, at the top of General).
struct TrendArrowSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let pump = model.pumpArrows()
        Section {
            TrendPreview(
                reading: model.newestReading(), setting: model.trendShown, unit: model.unit,
                arrows: model.arrows.drawn(pump: pump))
            if model.editable {
                Picker(L10n.t("Trend from"), selection: $model.trendShown) {
                    ForEach(TrendSetting.choices(pump: pump), id: \.self) { s in
                        VStack(alignment: .leading, spacing: 1) {
                            Text(Self.name(s))
                            Text(Self.line(s)).font(.callout).foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 2)
                        .tag(s)
                    }
                }
                .pickerStyle(.radioGroup)
            } else {
                LabeledContent(L10n.t("Trend from")) {
                    ReadOnlyValue(value: Self.name(model.trendShown), source: model.mirrorSource)
                }
            }
        } header: {
            Text(L10n.t("Trend arrow"))
        } footer: {
            Text(L10n.t("Every arrow, spoken trend and the Falling fast / Rising fast alerts use this."))
                .formFooter()
        }
    }

    /// A choice's name.
    static func name(_ s: TrendSetting) -> String {
        switch s {
        case .pump: L10n.t("From the pump")
        case .quick: L10n.t("Quick")
        case .balanced: L10n.t("Balanced")
        case .smooth: L10n.t("Smooth")
        case .sensor: L10n.t("From the sensor")
        }
    }

    /// A choice's one line.
    static func line(_ s: TrendSetting) -> String {
        switch s {
        case .pump: L10n.t("The pump's own arrows, as it shows them. Balanced when it sends none.")
        case .quick: L10n.t("From the readings: turns soonest, moves more.")
        case .balanced: L10n.t("From the readings: about 4 minutes behind, steady. Recommended.")
        case .smooth: L10n.t("From the readings: the calmest, about 6 minutes behind.")
        case .sensor: L10n.t("The sensor's own trend: calm, but often minutes late.")
        }
    }
}

/// The preview: the newest value and its arrow as the card shows them (`GlucoseCard.face`, surface `trend-preview`),
/// the arrow turning with a short spring when the trend or the choice changes (none with Reduce Motion), and where
/// the trend came from with its rate (and what the sensor says).
struct TrendPreview: View {
    let reading: Reading?
    let setting: TrendSetting
    let unit: GlucoseUnit
    var arrows = ArrowStyle.turning
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let look = Self.look(reading, unit: unit)
        HStack(alignment: .center, spacing: 12) {
            if let text = look?.text {
                HStack(spacing: 4) {
                    Text(text).font(.system(size: 28, weight: .bold, design: .rounded)).monospacedDigit()
                        .strikethrough(look?.strike == true)
                    arrow(look)
                }
                .foregroundStyle(look?.strike == true ? .secondary : .primary)
            }
            Text(Self.detail(reading, setting: setting, unit: unit))
                .font(.callout).foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            Text(
                [
                    reading.map {
                        GlucoseCard.accessibilityLabel(
                            Self.data($0), unit: unit, surface: .trendPreview, config: GraphConfig())
                    },
                    Self.detail(reading, setting: setting, unit: unit),
                ].compactMap { $0 }.joined(separator: ". ")))
    }

    /// The card's arrow in the *Arrow style* (`ArrowMark`), or the "no trend" ring.
    @ViewBuilder private func arrow(_ look: GlucoseLook?) -> some View {
        let size: CGFloat = 22
        if look?.trend == .arrow, let rate = look?.rate, let band = look?.band {
            ArrowMark(rate: rate, band: band, arrows: arrows, size: size)
        } else if look?.trend != nil,
            let cg = GlucoseCard.trendImage(rate: nil, band: nil, arrows: arrows, size: size, scale: 2, color: .black)
        {
            Image(decorative: cg, scale: 2).renderingMode(.template)
        }
    }

    /// The newest reading as the card's data now.
    static func data(_ r: Reading, now: Date = Date()) -> CardData {
        CardData(readings: [GraphReading(r)], now: now.timeIntervalSince1970)
    }

    /// The newest reading's look as the card shows it now.
    static func look(_ r: Reading?, unit: GlucoseUnit, now: Date = Date()) -> GlucoseLook? {
        r.map { GlucoseCard.face(data($0, now: now), unit: unit, surface: .trendPreview) }
    }

    /// "+1.0 mg/dL/min" in the unit.
    static func rateText(_ rate: Double, _ unit: GlucoseUnit) -> String {
        (rate < 0 ? "−" : "+") + unit.rateText(abs(rate)) + " " + unit.rateSymbol
    }

    /// Where the newest reading's trend came from, with its rate and what the sensor says.
    static func detail(_ r: Reading?, setting: TrendSetting, unit: GlucoseUnit) -> String {
        guard let r else { return L10n.t("No reading yet") }
        let sensor = TrendRate.sensorSays(r)
        let says = sensor.map { s in
            L10n.t("the sensor says \(TrendAngle.text(band: TrendRate.plainBand(s))) \(rateText(s, unit))")
        }
        guard let t = r.trend else {
            return setting == .sensor
                ? L10n.t("No trend: the sensor sent no rate.") : L10n.t("No trend yet: too few readings.")
        }
        switch (t.from, setting) {
        case (.pump, _): return L10n.t("From the pump: \(rateText(t.rate, unit))")
        case (.sensor, .sensor): return L10n.t("From the sensor: \(rateText(t.rate, unit))")
        case (.sensor, _): return L10n.t("Too few readings: the sensor's rate, \(rateText(t.rate, unit))")
        case (.readings, _):
            let own = L10n.t("From the readings: \(rateText(t.rate, unit))")
            return says.map { own + " · " + $0 } ?? own
        }
    }
}

/// THE trend mark of `rate` and `band` in `arrows`' style as the card draws it (`GlucoseCard.trendImage`), `size`
/// points square, in the text's colour: Sukrara's arrow turns to the new angle with a short spring (in steps: to the
/// band's angle; `follows`: a rate that already moves continuously, drawn as it is), the stacked arrows grow in and
/// out; Reduce Motion: drawn still.
struct ArrowMark: View {
    let rate: Double
    let band: Int
    let arrows: ArrowStyle
    let size: CGFloat
    var follows = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        switch arrows {
        case .turning, .stepped, .pump:
            let deg = TrendAngle.markDeg(rate: rate, band: band, arrows)
            if let cg = GlucoseCard.trendImage(rate: 0, band: band, arrows: .turning, size: size, color: .black) {
                Image(decorative: cg, scale: 2).renderingMode(.template)
                    .rotationEffect(.degrees(deg))
                    .animation(
                        reduceMotion || (follows && arrows == .turning) ? nil : .spring(duration: 0.3, bounce: 0),
                        value: deg)
            }
        case .stacked:
            ZStack {
                if let cg = GlucoseCard.trendImage(rate: rate, band: band, arrows: .stacked, size: size, color: .black)
                {
                    Image(decorative: cg, scale: 2).renderingMode(.template)
                        .id(TrendAngle.stack(band: band))
                        .transition(.scale(scale: 0.6).combined(with: .opacity))
                }
            }
            .frame(width: size, height: size)
            .animation(reduceMotion ? nil : .spring(duration: 0.3, bounce: 0.2), value: TrendAngle.stack(band: band))
        }
    }
}

/// Settings › Readings › Arrow style (#295, schema `graph.arrowStyle`, mirrored): with a pump that sends its own arrow
/// first As on the pump (the default, #289: its own look, MiniMed's stacked arrows), then Sukrara's arrow turning with the
/// trend's rate, stacked arrows (0–3 by the band, none when steady, MiniMed's look) or the arrow in 45° steps (the
/// band's angle, the Libre's look). Each choice shows its live preview, THE renderer's mark following one rate that
/// sweeps continuously through a rise and a fall, in step with the others (`ArrowStylePreview`, `ArrowSweep`);
/// outside Custom read-only with where it comes from, like the trend.
struct ArrowStyleSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let pump = model.pumpArrows()
        Section {
            if model.editable {
                Picker(L10n.t("Arrow style"), selection: $model.arrowsShown) {
                    ForEach(ArrowStyle.choices(pump: pump), id: \.self) { a in
                        HStack(spacing: 12) {
                            VStack(alignment: .leading, spacing: 1) {
                                Text(Self.name(a))
                                Text(Self.line(a)).font(.callout).foregroundStyle(.secondary)
                            }
                            Spacer(minLength: 8)
                            ArrowStylePreview(arrows: a.drawn(pump: pump))
                        }
                        .padding(.vertical, 2)
                        .tag(a)
                    }
                }
                .pickerStyle(.radioGroup)
            } else {
                LabeledContent(L10n.t("Arrow style")) {
                    HStack(spacing: 8) {
                        ArrowStylePreview(arrows: model.arrows.drawn(pump: pump))
                        ReadOnlyValue(value: Self.name(model.arrowsShown), source: model.mirrorSource)
                    }
                }
            }
        } footer: {
            Text(L10n.t("Only the look: the trend, its words and the alerts stay the same.")).formFooter()
        }
    }

    static func name(_ a: ArrowStyle) -> String {
        switch a {
        case .pump: L10n.t("As on the pump")
        case .turning: L10n.t("Precise angle")
        case .stacked: L10n.t("Number of arrows")
        case .stepped: L10n.t("45° steps")
        }
    }

    static func line(_ a: ArrowStyle) -> String {
        switch a {
        case .pump: L10n.t("Your pump's own look: 0 to 3 arrows on MiniMed.")
        case .turning: L10n.t("One arrow that turns with the trend.")
        case .stacked: L10n.t("0 to 3 straight arrows by speed, as on MiniMed pumps.")
        case .stepped: L10n.t("One arrow at 0°, 45° or 90°, as on FreeStyle Libre.")
        }
    }
}

/// The style previews' sweep: one rate moving continuously, `peak · sin(2π · phase)` over `period` (a sine, so it eases
/// into each turn): steady → rising very fast → steady → falling very fast → steady. Its band is what the card would show
/// for it (`TrendRate.bands`: the 0.2 hysteresis and the 2-min hold for ±3) at `readings` readings `readingS` apart per
/// sweep (it stands for 96 min of readings), so *Arrow in steps* and *Stacked arrows* change exactly where the card
/// would while Sukrara's arrow turns smoothly. Reduce Motion: still at `still` (rising fast, between the steps' ↗ and
/// ↑). Android's ArrowSweep.
enum ArrowSweep {
    static let period: TimeInterval = 8
    static let peak = 3.6
    static let still = 2.4
    static let readings = 240
    static let readingS: TimeInterval = 24

    /// The sweep's phase at `date` (cycles, 0 ..< 1): from the clock, so every preview is in step.
    static func phase(_ date: Date) -> Double {
        date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: period) / period
    }

    /// The rate at `phase` (cycles; only its fraction counts), mg/dL/min.
    static func rate(_ phase: Double) -> Double { peak * sin(2 * .pi * phase) }

    /// The card's band at each reading of one sweep (the second of two, so the hysteresis carries over its start).
    static let bands: [Int] = {
        let n = 2 * readings
        let ts = (0..<n).map { TimeInterval($0) * readingS }
        let rates = (0..<n).map { Optional(rate(Double($0) / Double(readings))) }
        return TrendRate.bands(ts: ts, rates: rates).suffix(readings).map { $0 ?? 0 }
    }()

    /// The band at `phase`: the newest reading's.
    static func band(_ phase: Double) -> Int {
        bands[max(0, min(readings - 1, Int((phase - phase.rounded(.down)) * Double(readings))))]
    }
}

/// A style's live preview: the mark following the `ArrowSweep`, every preview in step (the clock picks the phase), each
/// frame drawn by THE renderer; paused while its window can't be seen; Reduce Motion: still, rising fast.
struct ArrowStylePreview: View {
    let arrows: ArrowStyle
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var visible = true

    var body: some View {
        Group {
            if reduceMotion {
                ArrowMark(
                    rate: ArrowSweep.still, band: TrendRate.plainBand(ArrowSweep.still), arrows: arrows, size: 22)
            } else {
                TimelineView(.animation(minimumInterval: 1.0 / 60, paused: !visible)) { t in
                    let phase = ArrowSweep.phase(t.date)
                    ArrowMark(
                        rate: ArrowSweep.rate(phase), band: ArrowSweep.band(phase), arrows: arrows, size: 22,
                        follows: true)
                }
            }
        }
        .frame(width: 26, height: 26)
        .background(WindowVisibility { visible = $0 })
        .accessibilityHidden(true)
    }
}
