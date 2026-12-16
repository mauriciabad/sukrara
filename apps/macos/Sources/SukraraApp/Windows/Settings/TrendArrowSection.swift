// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Readings › Trend arrow (#204, #295, #315; contracts/trend): where every arrow, spoken trend and the fast
/// alerts take the trend from, and how the arrow looks. *Same as your pump* / *Same as your sensor's app* is the parent of
/// both (on with a pump that sends its arrow until she chooses): while it is on, the choices under it are greyed with the
/// ones in use picked; off, her own come back. A live preview of the newest value and its arrow on top (registered glyph
/// surface `trend-preview`). Outside Custom everything is greyed, like the other mirrored settings.
struct TrendArrowSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let pump = model.pumpArrows(), same = model.trendSame
        let theirs = Greyed.theirs(!model.editable)
        let under = theirs ?? .unless(!same, Self.sameReason(pump: pump))
        Section {
            TrendPreview(
                reading: model.newestReading(), setting: model.usedTrend, unit: model.unit, arrows: model.arrows)
            Toggle(isOn: $model.trendSame) { words(Self.sameTitle(pump: pump), sameLine(pump: pump, on: same)) }
                // on with nothing to take, it can still be turned off
                .greyed(
                    theirs
                        ?? .unless(model.arrowArrives() || pump || same, L10n.t("Your sensor doesn't send its arrow")),
                    reason: theirs == nil ? .under : .onClick)
            Picker(L10n.t("How the trend is calculated"), selection: $model.trend) {
                ForEach(TrendSetting.own, id: \.self) { s in
                    words(Self.name(s, pump: pump), Self.line(s, pump: pump), recommended: s == .ownStandard).tag(s)
                }
            }
            .pickerStyle(.radioGroup)
            .greyed(under)
            Picker(L10n.t("How the arrow looks"), selection: $model.arrows) {
                ForEach(ArrowStyle.allCases, id: \.self) { a in
                    HStack(spacing: 12) {
                        words(Self.name(a), Self.line(a), recommended: a == .standard)
                        Spacer(minLength: 8)
                        ArrowStylePreview(arrows: a)
                    }
                    .tag(a)
                }
            }
            .pickerStyle(.radioGroup)
            .greyed(under)
        } header: {
            VStack(alignment: .leading, spacing: 2) {
                Text(L10n.t("Trend Arrow"))
                GreyedNote(why: theirs)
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

    /// A choice: its name, *Recommended* right after it, and its line.
    private func words(_ title: String, _ line: String, recommended: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            HStack(spacing: 6) {
                Text(title)
                if recommended {
                    Text(L10n.t("Recommended")).font(.caption.weight(.medium)).foregroundStyle(.secondary)
                        .padding(.horizontal, 6).padding(.vertical, 1)
                        .background(.quaternary, in: Capsule())
                }
            }
            Text(line).font(.callout).foregroundStyle(.secondary)
        }
        .padding(.vertical, 2)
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
            guard let name = model.pumpState().source?.model.flatMap({ SetCatalog.pumps[$0] }) else {
                return on
                    ? L10n.t("The arrows you see on your pump. Turn it off to choose yours.")
                    : L10n.t("Turn it on for the arrows of your pump.")
            }
            return on
                ? L10n.t("The arrows you see on your \(name). Turn it off to choose yours.")
                : L10n.t("Turn it on for the arrows of your \(name).")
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
        case (.pump, _): return L10n.t("\(rateText(t.rate, unit)) · from your pump")
        case (.sensor, .sensor): return L10n.t("\(rateText(t.rate, unit)) · from your sensor")
        case (.sensor, _): return L10n.t("Too few readings: the sensor's rate, \(rateText(t.rate, unit))")
        case (.readings, _):
            let own = L10n.t("\(rateText(t.rate, unit)) · from the last readings")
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
        case .turning, .stepped:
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

/// The style previews' sweep: one rate moving continuously, `peak · sin(2π · phase)` over `period` (a sine, so it eases
/// into each turn): steady → rising very fast → steady → falling very fast → steady. Its band is what the card would show
/// for it (`TrendRate.bands`: the 0.2 hysteresis and the 2-min hold for ±3) at `readings` readings `readingS` apart per
/// sweep (it stands for 96 min of readings), so *45° steps* and *Number of arrows* change exactly where the card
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
