// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// What the shape's pictures draw and count with: active insulin and what goes in now (nil = not sent), the average insulin
/// rate (nil under a day of data) and the typical daily peak, both over the days the scale counts.
private struct ShapeNumbers: Equatable {
    var iob: Double?
    var rate: Double?
    var usual: Double?
    var typical: Double

    static let example = ShapeNumbers(
        iob: ExampleCard.iob, rate: ExampleCard.rate, usual: ExampleCard.rate, typical: ExampleCard.peak)

    /// The shape alone, nothing the pump does over it.
    func card(iob: Double? = nil, rate: Double? = nil) -> PumpCard {
        var card = PumpPreview.card(
            now: 0, iob: iob ?? self.iob, rate: rate ?? self.rate, usual: usual ?? ExampleCard.rate)
        card.peak = typical
        return card
    }
}

/// Active insulin's shape, by the renderer; decorative.
struct InsulinShape: View {
    let kind: PumpShapeKind
    let scale: PumpScale
    var side: CGFloat = 40
    fileprivate var card = ShapeNumbers.example.card()
    /// On the preview's ground, else a row's.
    fileprivate var onGround = false

    init(kind: PumpShapeKind, scale: PumpScale) { (self.kind, self.scale) = (kind, scale) }

    fileprivate init(kind: PumpShapeKind, scale: PumpScale, side: CGFloat, card: PumpCard, onGround: Bool = false) {
        (self.kind, self.scale, self.side, self.card, self.onGround) = (kind, scale, side, card, onGround)
    }

    var body: some View {
        RowDrawing(side: side) { side, px, dark, _ in
            PumpPreview.image(
                card, kind: kind, look: scale, now: 0, words: .current, side: side, scale: px,
                ground: onGround ? PreviewGround.cg(dark: dark) : PreviewGround.row(dark: dark), dark: dark)
        }
    }
}

/// Active Insulin Shape: a drop or a cookie as the card draws it, how it is read, what its darkest colour and longest tip
/// mean, and the insulin rate it shows. The shape is this iPhone's own, the rest the wearer's while theirs applies.
struct InsulinShapePage: View {
    @Environment(AppModel.self) private var model

    /// "Drop · insulin rate over 30 min".
    static func summary(_ look: PumpLook) -> String {
        L10n.t("\(PumpGraphWords.name(look.shape)) · insulin rate over \(Durations.text(look.windowMin))")
    }

    var body: some View {
        LookPage(
            title: Text(verbatim: L10n.t("Active Insulin Shape")), example: .header(pump: true, all: false)
        ) { draft, theirs in
            let pump = draft.look.config.pump
            let needs = model.insulinNeeds
            let numbers = numbers(needs)
            Section {
                ForEach(PumpShapeKind.allCases, id: \.self) { kind in
                    ChoiceRow(
                        title: PumpGraphWords.name(kind), isChosen: pump.wrappedValue.shape == kind, greyed: needs
                    ) {
                        pump.wrappedValue.shape = kind
                    } picture: {
                        InsulinShape(kind: kind, scale: pump.wrappedValue.scale, side: 48, card: numbers.card())
                    }
                }
            } header: {
                Text(verbatim: L10n.t("Shape"))
            } footer: {
                if let needs { Text(needs.reason) }
            }
            HowToRead(shape: pump.wrappedValue.shape, scale: pump.wrappedValue.scale, numbers: numbers)
            ScaleRows(pump: pump, numbers: numbers, needs: needs ?? theirs)
            NumberSection(
                title: "Insulin Rate Over", table: "Look", spec: SettingsSpec.rateWindow, unitName: "min",
                shown: { Durations.text(Int($0.rounded())) },
                level: Binding {
                    Double(pump.wrappedValue.windowMin)
                } set: {
                    pump.wrappedValue.windowMin = Int($0.rounded())
                }, greyed: needs ?? theirs)
            Section {
                let isTold = model.pump.source?.caps.separatesAutoBoluses != false
                Toggle(isOn: pump.corrections) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: L10n.t("Automatic corrections"))
                        Text(verbatim: L10n.t("They count in the rate, with the basal"))
                            .font(.subheadline).foregroundStyle(.secondary)
                        if needs == nil, !isTold {
                            Text(verbatim: L10n.t("Your pump doesn't send this")).font(.subheadline)
                        }
                    }
                }
                .greyed(needs ?? .unless(isTold, "\(L10n.t("Your pump doesn't send this"))") ?? theirs)
            } footer: {
                Text(needs?.reason ?? "\(L10n.t("Pumps give it little by little: more time, steadier"))")
            }
        }
    }

    /// The person's own, while the preview shows them.
    private func numbers(_ needs: Greyed?) -> ShapeNumbers {
        guard needs == nil, PreviewChoice.shared.isYours, let card = model.card(at: .now).pump else { return .example }
        return ShapeNumbers(iob: card.iob, rate: card.rate, usual: card.usual, typical: card.peak)
    }
}

/// *How to read it*: the chosen shape across active insulin (the colour) and down the insulin rate (the tip or the waves);
/// one sentence for VoiceOver.
private struct HowToRead: View {
    let shape: PumpShapeKind
    let scale: PumpScale
    let numbers: ShapeNumbers
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let isDrop = shape == .drop
        let all = PumpPreview.columns(scale.colour(numbers.typical))
        // the largest text has room for none, some and the darkest
        let columns = size.isAccessibilitySize ? [all[0], all[2], all[all.count - 1]] : all
        let usual = numbers.usual ?? ExampleCard.rate
        let rows = [
            (0, L10n.t("none")), (usual, L10n.t("your average")), (scale.tip(usual) ?? 2 * usual, L10n.t("maximum")),
        ].sorted { $0.0 < $1.0 }
        Section {
            Group {
                if size.isAccessibilitySize {
                    stacked(columns, rows)
                } else {
                    grid(columns, rows)
                }
            }
            .padding(.vertical, 6)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(
                Text(
                    verbatim: isDrop
                        ? L10n.t(
                            "The more active insulin, the darker the drop. The higher the insulin rate, the longer its tip."
                        )
                        : L10n.t(
                            "The more active insulin, the darker the cookie. The higher the insulin rate, the deeper its waves."
                        )))
        } header: {
            Text(verbatim: L10n.t("How to read it"))
        }
    }

    private func grid(_ columns: [Double], _ rows: [(Double, String)]) -> some View {
        Grid(alignment: .center, horizontalSpacing: 4, verticalSpacing: 6) {
            GridRow {
                rateAxis.gridColumnAlignment(.leading)
                colourAxis(.center).gridCellColumns(columns.count)
            }
            GridRow {
                Color.clear.frame(width: 1, height: 1)
                amounts(columns)
            }
            ForEach(rows, id: \.1) { rate, word in
                GridRow {
                    axis(PumpGraphWords.rate(rate), word, .leading)
                    shapes(columns, rate)
                }
            }
        }
    }

    /// For the largest text: beside the shapes the words have no room, so each rate stands over its own.
    private func stacked(_ columns: [Double], _ rows: [(Double, String)]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            colourAxis(.leading)
            HStack(spacing: 4) { amounts(columns) }
            rateAxis
            ForEach(rows, id: \.1) { rate, word in
                axis(PumpGraphWords.rate(rate), word, .leading)
                HStack(spacing: 4) { shapes(columns, rate) }
            }
        }
    }

    private var rateAxis: some View {
        axis(shape == .drop ? L10n.t("Tip") : L10n.t("Waves"), L10n.t("insulin rate"), .leading)
    }

    private func colourAxis(_ side: HorizontalAlignment) -> some View {
        axis(L10n.t("Colour"), L10n.t("active insulin"), side)
    }

    private func amounts(_ columns: [Double]) -> some View {
        ForEach(columns, id: \.self) { amount in
            Text(verbatim: PumpGraphWords.units(amount)).font(.footnote).foregroundStyle(.secondary)
                .frame(maxWidth: .infinity)
        }
    }

    private func shapes(_ columns: [Double], _ rate: Double) -> some View {
        ForEach(columns, id: \.self) { amount in
            InsulinShape(kind: shape, scale: scale, side: 34, card: numbers.card(iob: amount, rate: rate))
                .frame(maxWidth: .infinity)
        }
    }

    private func axis(_ title: String, _ line: String, _ side: HorizontalAlignment) -> some View {
        VStack(alignment: side, spacing: 0) {
            Text(verbatim: title).font(.footnote.weight(.medium))
            Text(verbatim: line).font(.caption2).foregroundStyle(.secondary)
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// *Scale*: automatic, or the darkest colour and the longest tip each by numbers of one's own, on a page of its own.
private struct ScaleRows: View {
    @Binding var pump: PumpLook
    let numbers: ShapeNumbers
    let needs: Greyed?

    var body: some View {
        let scale = pump.scale
        let isDrop = pump.shape == .drop
        let off = needs ?? .unless(!scale.auto, "\(L10n.t("Needs Automatic off"))")
        Section {
            Toggle(
                isOn: Binding {
                    scale.auto
                } set: {
                    pump.scale = PumpScale(auto: $0)
                }
            ) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: L10n.t("Automatic"))
                    Text(
                        verbatim: isDrop
                            ? L10n.t("What the darkest colour and the longest tip mean")
                            : L10n.t("What the darkest colour and the deepest waves mean")
                    )
                    .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .greyed(needs)
            PageRow(title: L10n.t("Darkest colour"), line: colour, greyed: needs == nil ? off : nil) {
                TopPage(top: .colour, title: L10n.t("Darkest colour"), typical: numbers.typical)
            } picture: {
            }
            PageRow(
                title: isDrop ? L10n.t("Longest tip") : L10n.t("Deepest waves"), line: tip,
                greyed: needs == nil ? off : nil
            ) {
                TopPage(
                    top: .tip, title: isDrop ? L10n.t("Longest tip") : L10n.t("Deepest waves"), typical: numbers.usual)
            } picture: {
            }
        } header: {
            Text(verbatim: L10n.t("Scale"))
        } footer: {
            Text(
                needs?.reason
                    ?? (scale.auto
                        ? "\(L10n.t("Adapts to your last 7 days. Turn it off to change what is below."))"
                        : "\(L10n.t("Turn it on and it adapts to your last 7 days."))"))
        }
    }

    private var colour: String {
        L10n.t("\(PumpGraphWords.units(pump.scale.colour(numbers.typical))) of active insulin")
    }

    private var tip: String {
        pump.scale.tip(numbers.usual).map { L10n.t("An insulin rate of \(PumpGraphWords.rate($0))") }
            ?? L10n.t("Needs a day of pump data")
    }
}

/// One of the two highest values: how many times what is typical, over how many days, and what is added.
private struct TopPage: View {
    enum Top { case colour, tip }

    let top: Top
    let title: String
    /// The typical daily peak, or the average insulin rate; nil = under a day of data.
    let typical: Double?
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text(verbatim: title), example: .header(pump: true, all: false)) { draft, theirs in
            let scale = draft.look.config.pump.scale
            let now = scale.wrappedValue
            let isColour = top == .colour
            let greyed =
                model.insulinNeeds ?? theirs ?? .unless(!now.auto, "\(L10n.t("Needs Automatic off"))")
            let times = isColour ? scale.colourTimes : scale.tipTimes
            let extra = isColour ? scale.colourExtra : scale.tipExtra
            let days = isColour ? scale.colourDays : scale.tipDays
            let least = isColour ? PumpScale.colourLeast : PumpScale.tipLeast
            let typical = typical ?? ExampleCard.rate
            NumberSection(
                title: "Multiplier", table: "Look",
                spec: isColour ? SettingsSpec.colourTimes : SettingsSpec.tipTimes,
                // what is above none but would be no scale can't be chosen
                room: LevelRoom(over: (least - extra.wrappedValue) / typical - 1e-9), isBetweenAlerts: false,
                unitName: "×",
                shown: PumpGraphWords.times, level: times,
                about: String(
                    localized: isColour
                        ? .look("The multiplier counts from your typical daily peak of active insulin.")
                        : .look("The multiplier counts from your average insulin rate.")), greyed: greyed)
            NumberSection(
                title: "Days Counted", table: "Look", spec: SettingsSpec.scaleDays, unitName: L10n.t("days"),
                shown: PumpGraphWords.days,
                level: Binding {
                    Double(days.wrappedValue)
                } set: {
                    days.wrappedValue = Int($0.rounded())
                },
                about: L10n.t("With more days it changes more slowly"),
                greyed: greyed
                    ?? .unless(times.wrappedValue > 0, "\(L10n.t("Not used with the multiplier at 0"))"),
                saysWhy: greyed == nil)
            NumberSection(
                title: "Extra", table: "Look", spec: isColour ? SettingsSpec.colourExtra : SettingsSpec.tipExtra,
                room: LevelRoom(over: least - times.wrappedValue * typical - 1e-9), isBetweenAlerts: false,
                unitName: isColour ? "u" : "u/h",
                shown: isColour ? PumpGraphWords.units : PumpGraphWords.rate, level: extra,
                about: L10n.t("Added on top. With the multiplier at 0, it's all that counts"), greyed: greyed)
            if let greyed {
                Section {
                } footer: {
                    Text(greyed.reason)
                }
            }
        }
    }
}
