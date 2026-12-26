// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraGraph
import SwiftUI

/// What the shape's pictures draw and count with: active insulin and what goes in now (nil = not sent), her average insulin
/// rate (nil under a day of data) and her typical daily peak, both over the days her scale counts (Android `ShapeData`).
struct ShapeData: Equatable {
    var iob: Double?
    var rate: Double?
    var usual: Double?
    var typical: Double

    static let example = ShapeData(
        iob: ExampleCard.iob, rate: ExampleCard.rate, usual: ExampleCard.rate, typical: ExampleCard.peak)

    /// The shape alone, no state over it.
    func card(iob: Double? = nil, rate: Double? = nil) -> PumpCard {
        var c = PumpPreview.card(
            now: 0, iob: iob ?? self.iob, rate: rate ?? self.rate, usual: usual ?? ExampleCard.rate)
        c.peak = typical
        return c
    }
}

extension SettingsModel {
    /// The connected pump's own numbers now; nil = none yet.
    var shapeData: ShapeData? {
        let now = Int64(Date().timeIntervalSince1970)
        guard let c = PumpCard.of(pumpState(), now: now, params: pumpParams()) else { return nil }
        return ShapeData(iob: c.iob, rate: c.rate, usual: c.usual, typical: c.peak)
    }
}

/// Active Insulin Shape (from a metric that shows it, and from Insulin Pump): drop or cookie, each as the card draws it;
/// *How to read it*, the shape across active insulin and the insulin rate; its *Scale*; and the insulin rate under the
/// number: the time it averages and whether automatic corrections count. The shape is this Mac's own, the rest the wearer's.
struct InsulinShapePage: View {
    let model: SettingsModel

    /// "Drop · insulin rate over 30 min": its row.
    static func summary(_ look: PumpLook) -> String {
        L10n.t(
            "\(name(look.shape)) · insulin rate over \(NumberSettingRow.word(SettingsSpec.rateWindow, Double(look.windowMin)))"
        )
    }

    /// An insulin rate as this page writes it, to the cent: "1.14u/h".
    static func rate(_ uh: Double) -> String {
        uh.formatted(.number.precision(.fractionLength(0...2)).locale(L10n.numbers)) + "u/h"
    }

    static func name(_ k: PumpShapeKind) -> String { k == .drop ? L10n.t("Drop") : L10n.t("Cookie") }

    var body: some View {
        let needs = model.insulinNeeds
        let data = model.previewsYours && needs == nil ? model.shapeData ?? .example : .example
        SettingPage(model: model, page: .insulinShape) {
            SettingsPreview(
                model: model, example: .header(pump: true, all: false), yoursGreyed: needs)
        } sections: {
            ChoosePumpSection(model: model)
            ShapeSection(model: model, data: data, needs: needs)
            HowToReadSection(shape: model.pumpShape, scale: model.graph.pump.scale, data: data)
            ScaleSections(model: model, data: data, needs: needs)
            RateSection(model: model, needs: needs)
        }
    }
}

/// The shape alone, by the renderer, `side` points square.
private struct ShapePicture: View {
    let card: PumpCard
    let kind: PumpShapeKind
    let scale: PumpScale
    let side: CGFloat
    /// On the preview's ground, else a row's.
    var onGround = false

    var body: some View {
        RowPicture(
            draw: { px, row, dark, _ in
                PumpPreview.image(
                    card, kind: kind, look: scale, now: 0, words: .current, side: side, scale: px,
                    ground: onGround ? PreviewGround.cg(dark: dark) : row, dark: dark)
            }, side: side
        )
        .accessibilityHidden(true)
    }
}

private struct ShapeSection: View {
    let model: SettingsModel
    let data: ShapeData
    let needs: Greyed?

    var body: some View {
        Section {
            HStack(spacing: 12) {
                ForEach(PumpShapeKind.allCases, id: \.self) { tile($0) }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(L10n.t("Shape"))
            .greyed(needs)
        } header: {
            GroupHeader(L10n.t("Shape"))
        }
    }

    private func tile(_ k: PumpShapeKind) -> some View {
        let on = model.pumpShape == k
        return Button {
            withAnimation(.snappy) { model.pumpShape = k }
            NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .default)
        } label: {
            VStack(spacing: 6) {
                ShapePicture(card: data.card(), kind: k, scale: model.graph.pump.scale, side: 72)
                HStack(spacing: 6) {
                    Image(systemName: on ? "largecircle.fill.circle" : "circle")
                        .foregroundStyle(on ? Color.accentColor : .secondary)
                    Text(InsulinShapePage.name(k)).fontWeight(on ? .semibold : .regular)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(10)
            .background(RoundedRectangle(cornerRadius: 12).fill(.quaternary.opacity(0.5)))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(on ? Color.accentColor : .clear, lineWidth: 2))
            .contentShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .opacity(needs == nil ? 1 : 0.45)
        .accessibilityLabel(InsulinShapePage.name(k))
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

/// *How to read it*: the chosen shape across active insulin (the colour, up to the darkest) and down the insulin rate (the
/// tip or the waves: none, her average, the longest), on the preview's ground; one sentence for VoiceOver.
private struct HowToReadSection: View {
    let shape: PumpShapeKind
    let scale: PumpScale
    let data: ShapeData

    var body: some View {
        let drop = shape == .drop
        let columns = PumpPreview.columns(scale.colour(data.typical))
        let usual = data.usual ?? ExampleCard.rate
        let rows = [
            (0, L10n.t("none")), (usual, L10n.t("your average")), (scale.tip(usual) ?? 2 * usual, L10n.t("maximum")),
        ].sorted { $0.0 < $1.0 }
        Section {
            Grid(alignment: .center, horizontalSpacing: 4, verticalSpacing: 6) {
                GridRow {
                    axis(drop ? L10n.t("Tip") : L10n.t("Waves"), L10n.t("insulin rate"), .leading)
                        .gridColumnAlignment(.leading)
                    axis(L10n.t("Colour"), L10n.t("active insulin"), .center).gridCellColumns(columns.count)
                }
                GridRow {
                    Color.clear.frame(width: 1, height: 1)
                    ForEach(columns, id: \.self) { v in
                        Text(PumpAmount.units(v, locale: L10n.numbers)).font(.callout).foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity)
                    }
                }
                ForEach(rows, id: \.1) { r, word in
                    GridRow {
                        axis(InsulinShapePage.rate(r), word, .leading)
                        ForEach(columns, id: \.self) { v in
                            ShapePicture(
                                card: data.card(iob: v, rate: r), kind: shape, scale: scale, side: 54,
                                onGround: true)
                        }
                    }
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity)
            .background(PreviewGround.color, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .overlay { PreviewEdge() }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(
                drop
                    ? L10n.t(
                        "The more active insulin, the darker the drop. The higher the insulin rate, the longer its tip."
                    )
                    : L10n.t(
                        "The more active insulin, the darker the cookie. The higher the insulin rate, the deeper its waves."
                    ))
        } header: {
            GroupHeader(L10n.t("How to read it"))
        }
    }

    private func axis(_ title: String, _ detail: String, _ side: HorizontalAlignment) -> some View {
        VStack(alignment: side, spacing: 0) {
            Text(title).font(.callout.weight(.medium))
            Text(detail).font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// *Scale*: Automatic, the main switch, then the two highest values, each with what it is now and how it is made. Off, they
/// start from the automatic ones.
private struct ScaleSections: View {
    let model: SettingsModel
    let data: ShapeData
    let needs: Greyed?

    var body: some View {
        let scale = model.graph.pump.scale
        let drop = model.pumpShape == .drop
        let off = needs ?? model.mirrored ?? .unless(!scale.auto, L10n.t("Needs Automatic off"))
        let tip = scale.tip(data.usual)
        Section {
            Toggle(
                isOn: Binding(get: { scale.auto }, set: { on in model.updatePump { $0.scale = PumpScale(auto: on) } })
            ) {
                RowLabel(
                    L10n.t("Automatic"),
                    drop
                        ? L10n.t("What the darkest colour and the longest tip mean")
                        : L10n.t("What the darkest colour and the deepest waves mean"), dimmed: needs != nil)
            }
            .greyed(needs ?? model.mirrored)
        } header: {
            GroupHeader(L10n.t("Scale"))
        } footer: {
            Text(
                scale.auto
                    ? L10n.t("Adapts to your last 7 days. Turn it off to change what is below.")
                    : L10n.t("Turn it on and it adapts to your last 7 days.")
            ).formFooter()
        }
        TopSection(
            title: L10n.t("Darkest colour"),
            value: L10n.t("\(PumpAmount.units(scale.colour(data.typical), locale: L10n.numbers)) of active insulin"),
            made: made(
                scale.used.colourTimes, PumpAmount.units(data.typical, locale: L10n.numbers), scale.used.colourExtra,
                { PumpAmount.units($0, locale: L10n.numbers) }, L10n.t("your typical daily peak")),
            times: (SettingsSpec.colourTimes, \.colourTimes, L10n.t("Times your typical daily peak")),
            days: \.colourDays, extra: (SettingsSpec.colourExtra, \.colourExtra),
            typical: data.typical,
            least: (PumpScale.colourLeast, PumpAmount.units(PumpScale.colourLeast, locale: L10n.numbers)), model: model,
            greyed: off)
        TopSection(
            title: drop ? L10n.t("Longest tip") : L10n.t("Deepest waves"),
            value: tip.map { L10n.t("An insulin rate of \(InsulinShapePage.rate($0))") }
                ?? L10n.t("Needs a day of pump data"),
            made: data.usual.flatMap { u in
                made(
                    scale.used.tipTimes, InsulinShapePage.rate(u), scale.used.tipExtra,
                    { InsulinShapePage.rate($0) }, L10n.t("your average insulin rate"))
            },
            times: (SettingsSpec.tipTimes, \.tipTimes, L10n.t("Times your average insulin rate")),
            days: \.tipDays, extra: (SettingsSpec.tipExtra, \.tipExtra),
            typical: data.usual ?? ExampleCard.rate,
            least: (PumpScale.tipLeast, InsulinShapePage.rate(PumpScale.tipLeast)),
            model: model, greyed: off)
    }

    /// "2.5 × 4.4u, your typical daily peak, + 2u"; "A fixed maximum" with the multiplier at 0.
    private func made(_ times: Double, _ typical: String, _ extra: Double, _ word: (Double) -> String, _ name: String)
        -> String
    {
        guard times > 0 else { return L10n.t("A fixed maximum") }
        let k = times.formatted(.number.precision(.fractionLength(0...2)).locale(L10n.numbers))
        let base = "\(k) × \(typical), \(name)"
        return extra > 0 ? "\(base), + \(word(extra))" : base
    }
}

/// One of the two highest values: what it is, how it is made, and its three numbers. One that would make it too low is
/// refused.
private struct TopSection: View {
    let title: String
    let value: String
    let made: String?
    let times: (format: NumberSpec, path: WritableKeyPath<PumpScale, Double>, detail: String)
    let days: WritableKeyPath<PumpScale, Int>
    let extra: (format: NumberSpec, path: WritableKeyPath<PumpScale, Double>)
    /// What the multiplier counts, and the least the highest value can be.
    let typical: Double
    let least: (value: Double, text: String)
    let model: SettingsModel
    let greyed: Greyed?

    var body: some View {
        let scale = model.graph.pump.scale
        let unused = Greyed.unless(scale[keyPath: times.path] > 0, L10n.t("Not used with the multiplier at 0"))
        Section {
            RowLabel(value, made)
            row(
                L10n.t("Multiplier"), times.detail, times.format, number(times.path), greyed,
                refuse: tooLow(times.path))
            row(
                L10n.t("Days counted"), L10n.t("With more days it changes more slowly"), SettingsSpec.scaleDays,
                Binding(
                    get: { Double(scale[keyPath: days]) },
                    set: { v in model.updatePump { $0.scale[keyPath: days] = Int(v.rounded()) } }),
                greyed ?? unused, says: greyed == nil)
            row(
                L10n.t("Extra"), L10n.t("Added on top. With the multiplier at 0, it's all that counts"), extra.format,
                number(extra.path), greyed, refuse: tooLow(extra.path))
        } header: {
            GroupHeader(title)
        }
    }

    private func row(
        _ label: String, _ detail: String, _ format: NumberSpec, _ value: Binding<Double>, _ greyed: Greyed?,
        says: Bool = false, refuse: ((Double) -> String?)? = nil
    ) -> some View {
        NumberSettingRow(
            label: label, detail: detail, format: format, value: value, greyed: greyed, says: says, refuse: refuse)
    }

    /// Why a number can't be `path`'s: the highest value it makes would be too low.
    private func tooLow(_ path: WritableKeyPath<PumpScale, Double>) -> (Double) -> String? {
        { v in
            var s = model.graph.pump.scale
            s[keyPath: path] = v
            let made = s[keyPath: times.path] * typical + s[keyPath: extra.path]
            return made < least.value ? L10n.t("At least \(least.text)") : nil
        }
    }

    private func number(_ path: WritableKeyPath<PumpScale, Double>) -> Binding<Double> {
        Binding(
            get: { model.graph.pump.scale[keyPath: path] },
            set: { v in model.updatePump { $0.scale[keyPath: path] = v } })
    }
}

/// The insulin rate under the number.
private struct RateSection: View {
    let model: SettingsModel
    let needs: Greyed?

    var body: some View {
        let look = model.graph.pump
        let told = model.pumpState().source?.caps.separatesAutoBoluses != false
        Section {
            NumberSettingRow(
                label: L10n.t("Time averaged"),
                detail: L10n.t("Pumps give it little by little: more time, steadier"), format: SettingsSpec.rateWindow,
                value: Binding(
                    get: { Double(look.windowMin) }, set: { v in model.updatePump { $0.windowMin = Int(v.rounded()) } }),
                greyed: needs ?? model.mirrored)
            SwitchRow(
                L10n.t("Automatic corrections"), L10n.t("They count in the rate, with the basal"),
                isOn: Binding(get: { look.corrections }, set: { v in model.updatePump { $0.corrections = v } }),
                greyed: needs ?? .unless(told, L10n.t("Your pump doesn't send this")) ?? model.mirrored,
                says: needs == nil && !told)
        } header: {
            GroupHeader(L10n.t("Insulin rate, under the number"))
        }
    }
}
