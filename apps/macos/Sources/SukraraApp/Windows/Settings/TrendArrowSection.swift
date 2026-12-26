// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Readings › Trend arrow (#204, #295, #315; contracts/trend): where every arrow, spoken trend and the fast
/// alerts take the trend from, and how the arrow looks. *Same as your pump* / *Same as your sensor's app* is the parent of
/// both (on with a pump that sends its arrow until she chooses): while it is on, the choices under it are greyed with the
/// ones in use picked; off, her own come back. On top a value and its arrow (registered glyph surface `trend-preview`), an
/// example rising or her newest. Outside Custom everything is greyed, like the other mirrored settings.
struct TrendArrowSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let pump = model.pumpArrows(), same = model.trendSame
        let theirs = Greyed.theirs(!model.editable)
        let under = theirs ?? .unless(!same, Self.sameReason(pump: pump))
        let newest = model.newestReading()
        // on with no arrow arriving: the calculation that stands in for it is the one picked below, and the line says so
        let missing = same && !model.arrowArrives()
        let shown = missing ? model.trend : model.usedTrend
        let sample =
            (model.previewsYours ? newest.map { TrendPreview.Sample($0, setting: shown, unit: model.unit) } : nil)
            ?? .example(shown, unit: model.unit)
        PreviewSection {
            GroupHeader(L10n.t("Trend Arrow"), greyed: theirs).padding(.bottom, 8)
        } preview: {
            PreviewFrame(model: model, yoursGreyed: .unless(newest != nil, L10n.t("No readings yet"))) {
                TrendPreview(sample: sample, unit: model.unit, arrows: model.arrows)
            }
        }
        Section {
            SwitchRow(
                Self.sameTitle(pump: pump),
                missing
                    ? L10n.t("No arrow arrives now, so the trend comes from the last readings.")
                    : sameLine(pump: pump, on: same), isOn: $model.trendSame,
                // on with nothing to take, it can still be turned off
                greyed: theirs
                    ?? .unless(model.arrowArrives() || pump || same, L10n.t("Your sensor doesn't send its arrow")),
                says: theirs == nil)
            choice(L10n.t("How the trend is calculated")) {
                PictureChoice(
                    label: L10n.t("How the trend is calculated"),
                    options: TrendSetting.own.map { s in
                        .init(
                            value: s, title: Self.name(s, pump: pump), detail: Self.line(s, pump: pump),
                            mark: s == .ownStandard ? L10n.t("Recommended") : nil)
                    }, selection: $model.trend, greyed: under
                ) { _ in EmptyView() }
            }
            choice(L10n.t("How the arrow looks")) {
                PictureChoice(
                    label: L10n.t("How the arrow looks"),
                    options: ArrowStyle.allCases.map { a in
                        .init(
                            value: a, title: Self.name(a), detail: Self.line(a),
                            mark: a == .standard ? L10n.t("Recommended") : nil)
                    }, selection: $model.arrows, greyed: under, before: true
                ) { a in
                    // the moment the preview shows, in each look
                    TrendMark(look: TrendPreview.look(sample.reading, unit: model.unit), arrows: a, size: 22)
                        .frame(width: 26, height: 26)
                }
            }
        } footer: {
            Text(
                L10n.t(
                    "The alerts Falling fast and Rising fast, and the spoken trend, use the same calculation."
                )
            )
            .formFooter()
        }
    }

    /// A choice under its name, in one row.
    private func choice(_ title: String, @ViewBuilder _ options: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).fontWeight(.medium).accessibilityAddTraits(.isHeader)
            options()
        }
    }

    static func sameTitle(pump: Bool) -> String {
        pump ? L10n.t("Same as your pump") : L10n.t("Same as your sensor's app")
    }

    /// Why the choices under it can't be used while it is on.
    static func sameReason(pump: Bool) -> String {
        pump ? L10n.t("“Same as your pump” is on") : L10n.t("“Same as your sensor's app” is on")
    }

    private func sameLine(pump: Bool, on: Bool) -> String {
        if pump {
            guard let name = model.pumpName else {
                return on
                    ? L10n.t("The arrows you see on your pump. Turn it off to choose yours.")
                    : L10n.t("Turn it on for the arrows of your pump.")
            }
            return on
                ? L10n.t("The arrows you see on your \(name). Turn it off to choose yours.")
                : L10n.t("Turn it on for the arrows of your \(name).")
        }
        if model.source.running?.kind == .dexcomShare {
            return on
                ? L10n.t("The arrow you see in the Dexcom app. Turn it off to choose yours.")
                : L10n.t("Turn it on for the arrow of the Dexcom app.")
        }
        if model.source.running?.kind == .libreLinkUp {
            return on
                ? L10n.t("The arrow you see in the Libre app. Turn it off to choose yours.")
                : L10n.t("Turn it on for the arrow of the Libre app.")
        }
        return on
            ? L10n.t("The arrow you see in your sensor's app. Turn it off to choose yours.")
            : L10n.t("Turn it on for the arrow of your sensor's app.")
    }

    /// A calculation's name; the rate that comes with each reading is the pump's with one that sends its arrow.
    static func name(_ s: TrendSetting, pump: Bool) -> String {
        switch s {
        case .quick: L10n.t("Quick")
        case .balanced: L10n.t("Balanced")
        case .smooth: L10n.t("Smooth")
        case .sensor, .pump: pump ? L10n.t("By your pump") : L10n.t("By your sensor")
        }
    }

    static func line(_ s: TrendSetting, pump: Bool) -> String {
        switch s {
        case .quick: L10n.t("Reacts soonest, moves more")
        case .balanced: L10n.t("Steady, about 4 min behind")
        case .smooth: L10n.t("Calmest, about 6 min behind")
        case .sensor, .pump:
            pump ? L10n.t("Comes with each reading") : L10n.t("Comes with each reading, often late")
        }
    }

    static func name(_ a: ArrowStyle) -> String {
        switch a {
        case .turning: L10n.t("Precise angle")
        case .stepped: L10n.t("45° steps")
        case .stacked: L10n.t("Number of arrows")
        }
    }

    static func line(_ a: ArrowStyle) -> String {
        switch a {
        case .turning: L10n.t("One arrow that turns with the trend")
        case .stepped: L10n.t("One arrow at 0°, 45° or 90°, as on FreeStyle Libre")
        case .stacked: L10n.t("0 to 3 straight arrows by speed, as on MiniMed pumps")
        }
    }
}

/// The preview: a value and its arrow as the card shows them (`GlucoseCard.face`, surface `trend-preview`), the arrow
/// turning with a short spring when the trend or the choice changes (none with Reduce Motion), and under them where the
/// trend comes from with its rate (and what the sensor says).
struct TrendPreview: View {
    /// What it shows: a reading as the card has it, and its line.
    struct Sample {
        var reading: GraphReading
        var line: String

        /// The person's newest reading.
        init(_ r: Reading, setting: TrendSetting, unit: GlucoseUnit) {
            reading = GraphReading(r)
            line = TrendPreview.detail(r, setting: setting, unit: unit)
        }

        private init(reading: GraphReading, line: String) {
            self.reading = reading
            self.line = line
        }

        /// Made up: 162, rising 2.4 a minute, as `setting` would say it.
        static func example(_ setting: TrendSetting, unit: GlucoseUnit) -> Sample {
            let from: TrendFrom = setting == .pump ? .pump : setting == .sensor ? .sensor : .readings
            return Sample(
                reading: GraphReading(t: Date().timeIntervalSince1970 - 60, v: 162, rate: 2.4),
                line: TrendPreview.line(2.4, from, unit))
        }
    }

    let sample: Sample
    let unit: GlucoseUnit
    var arrows = ArrowStyle.turning

    var body: some View {
        let look = Self.look(sample.reading, unit: unit)
        VStack(spacing: 4) {
            if let text = look.text {
                HStack(spacing: 5) {
                    Text(text).font(.system(size: 34, weight: .bold, design: .rounded)).fontWeight(.bold)
                        .monospacedDigit()
                        .strikethrough(look.strike)
                    TrendMark(look: look, arrows: arrows, size: 26)
                }
                .foregroundStyle(look.strike ? .secondary : .primary)
            }
            Text(sample.line)
                .font(.callout).fontWeight(.regular).foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(.horizontal, 12)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            GlucoseCard.accessibilityLabel(
                Self.data(sample.reading, now: Date()), unit: unit, surface: .trendPreview, config: GraphConfig())
                + ". "
                + sample.line)
    }

    /// `r` as the card's data now, and its look as the card shows it.
    private static func data(_ r: GraphReading, now: Date) -> CardData {
        CardData(readings: [r], now: now.timeIntervalSince1970)
    }

    static func look(_ r: GraphReading, unit: GlucoseUnit, now: Date = Date()) -> GlucoseLook {
        GlucoseCard.face(data(r, now: now), unit: unit, surface: .trendPreview)
    }

    /// "+1.0 mg/dL/min" in the unit.
    static func rateText(_ rate: Double, _ unit: GlucoseUnit) -> String {
        (rate < 0 ? "−" : "+") + unit.rateText(abs(rate)) + " " + unit.rateSymbol
    }

    /// "+2.4 mg/dL/min · from your pump".
    static func line(_ rate: Double, _ from: TrendFrom, _ unit: GlucoseUnit) -> String {
        let rate = rateText(rate, unit)
        return switch from {
        case .pump: L10n.t("\(rate) · from your pump")
        case .sensor: L10n.t("\(rate) · from your sensor")
        case .readings: L10n.t("\(rate) · from the last readings")
        }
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
        case (.pump, _), (.sensor, .sensor): return line(t.rate, t.from, unit)
        case (.sensor, _): return L10n.t("Too few readings: the sensor's rate, \(rateText(t.rate, unit))")
        case (.readings, _):
            let own = line(t.rate, .readings, unit)
            return says.map { own + " · " + $0 } ?? own
        }
    }
}

/// The arrow of `look` in a look of its own (`ArrowMark`), or the "no trend" ring.
private struct TrendMark: View {
    let look: GlucoseLook
    let arrows: ArrowStyle
    let size: CGFloat

    var body: some View {
        if look.trend == .arrow, let rate = look.rate, let band = look.band {
            ArrowMark(rate: rate, band: band, arrows: arrows, size: size)
        } else if look.trend != nil,
            let cg = GlucoseCard.trendImage(rate: nil, band: nil, arrows: arrows, size: size, scale: 2, color: .black)
        {
            Image(decorative: cg, scale: 2).renderingMode(.template)
        }
    }
}

/// THE trend mark of `rate` and `band` in `arrows`' style as the card draws it (`GlucoseCard.trendImage`), `size`
/// points square, in the text's colour: Sukrara's arrow turns to the new angle with a short spring (in steps: to the
/// band's angle), the stacked arrows grow in and out; Reduce Motion: drawn still.
struct ArrowMark: View {
    let rate: Double
    let band: Int
    let arrows: ArrowStyle
    let size: CGFloat
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        switch arrows {
        case .turning, .stepped:
            let deg = TrendAngle.markDeg(rate: rate, band: band, arrows)
            if let cg = GlucoseCard.trendImage(rate: 0, band: band, arrows: .turning, size: size, color: .black) {
                Image(decorative: cg, scale: 2).renderingMode(.template)
                    .rotationEffect(.degrees(deg))
                    .animation(reduceMotion ? nil : .spring(duration: 0.3, bounce: 0), value: deg)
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
