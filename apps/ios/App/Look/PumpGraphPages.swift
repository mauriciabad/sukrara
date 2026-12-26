// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// A picture by the renderer in a row, as large as the text asks for.
struct RowDrawing: View {
    /// Points wide, and the picture for that width, a scale, dark or not and more contrast or not.
    var side: CGFloat = 40
    let draw: (_ side: CGFloat, _ scale: CGFloat, _ dark: Bool, _ contrast: Bool) -> CGImage?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale
    @ScaledMetric(relativeTo: .body) private var grows: CGFloat = 1

    var body: some View {
        if let drawn = draw(side * min(grows, 1.6), max(scale, 2), scheme == .dark, contrast == .increased) {
            Image(decorative: drawn, scale: max(scale, 2))
        }
    }
}

/// Its name and, under it, what it is.
private struct NameAndLine: View {
    let name: String
    let line: String
    init(_ name: String, _ line: String) { (self.name, self.line) = (name, line) }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: name)
            Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

extension AppModel {
    /// The set's days also count with a pump Sukrara can't read.
    var setNeeds: Greyed? { pump.source != nil || doors.pump.care?.usesPump == true ? nil : pumpNeeds }
}

/// Graph › Pump on the Graph: what of the pump stands under the graph and beside it, each with its switch, and from here
/// what the status line shows and how active insulin is drawn.
struct PumpGraphPage: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text(.look("Pump on the Graph")), example: .card(pump: true)) { draft, theirs in
            let config = draft.look.config
            let needs = model.pumpNeeds
            Section {
                Toggle(isOn: config.iobGraph) {
                    NameAndLine(L10n.t("Active Insulin Graph"), L10n.t("A blue area: how it went over these hours"))
                }
                .greyed(needs ?? theirs)
                PageRow(
                    title: L10n.t("Pump Status Line"),
                    line: config.wrappedValue.pumpLine
                        ? L10n.t("Insulin suspended or stopped, and modes") : L10n.t("Off")
                ) {
                    StatusLinePage()
                } picture: {
                }
            } header: {
                Text(.look("Under the Graph"))
            } footer: {
                if let why = needs ?? theirs { Text(why.reason) }
            }
            Section {
                Toggle(isOn: config.setTime) { NameAndLine(L10n.t("Infusion Set"), L10n.t("Until you change it")) }
                    .greyed(model.setNeeds)
                Toggle(isOn: config.reservoir) {
                    NameAndLine(L10n.t("Reservoir"), L10n.t("Insulin left, and for how long"))
                }
                .greyed(needs)
                Toggle(isOn: config.battery) {
                    NameAndLine(L10n.t("Pump Battery"), L10n.t("Charge left, and for how long"))
                }
                .greyed(needs)
            } header: {
                Text(.look("Beside the Graph"))
            } footer: {
                Text(
                    needs?.reason
                        ?? .look(
                            "At the bottom left: with little room, what needs you soonest stays. The Live Activity can have its own: Settings › Live Activity."
                        ))
            }
            BadgeSection(
                part: .insulin, format: config.pump.reservoir,
                greyed: needs ?? theirs ?? needsSwitch(L10n.t("Reservoir"), config.wrappedValue.reservoir))
            BadgeSection(
                part: .battery, format: config.pump.battery,
                greyed: needs ?? theirs ?? needsSwitch(L10n.t("Pump Battery"), config.wrappedValue.battery))
            Section {
                PageRow(
                    title: L10n.t("Active Insulin Shape"), line: InsulinShapePage.summary(config.wrappedValue.pump)
                ) {
                    InsulinShapePage()
                } picture: {
                    InsulinShape(kind: config.wrappedValue.pump.shape, scale: config.wrappedValue.pump.scale)
                }
            } header: {
                Text(.look("Beside Your Glucose"))
            } footer: {
                Text(
                    config.wrappedValue.pump.shape == .drop
                        ? .look("Its colour and tip say how much insulin works, and how fast more comes.")
                        : .look("Its colour and waves say how much insulin works, and how fast more comes."))
            }
        }
    }

    private func needsSwitch(_ name: String, _ isOn: Bool) -> Greyed? {
        .unless(isOn, .look("Needs \(name) beside the graph"))
    }
}

/// *What it shows*: the amount, the time left or both, each as the card writes the example's.
private struct BadgeSection: View {
    let part: PartKind
    @Binding var format: BadgeFormat
    let greyed: Greyed?
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        // the largest text has no room for a picture beside its words
        let row =
            size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6))
            : AnyLayout(HStackLayout(spacing: 8))
        Section {
            Picker(selection: $format) {
                ForEach([BadgeFormat.both, .timeFirst, .units, .time], id: \.self) { one in
                    row {
                        Text(verbatim: PumpGraphWords.name(one, of: part))
                            .frame(maxWidth: .infinity, alignment: .leading)
                        RowDrawing(side: 15) { side, scale, dark, _ in
                            ExampleCard.badge(part, one, height: side, scale: scale, dark: dark)
                        }
                    }
                    .tag(one)
                }
            } label: {
                EmptyView()
            }
            .pickerStyle(.inline)
            .labelsHidden()
            .greyed(greyed)
        } header: {
            Text(.look("What \(part == .insulin ? L10n.t("Reservoir") : L10n.t("Pump Battery")) Shows"))
        } footer: {
            if let greyed { Text(greyed.reason) }
        }
    }
}

/// Pump on the Graph › Pump Status Line: its switch, then every status with its picture, what it means and how it shows;
/// what the connected pump never sends is greyed under *On other pumps*.
struct StatusLinePage: View {
    /// What every pump with an auto mode can say, then what only some send.
    private static let all: [FloorKind] = [.paused, .holding, .limited, .manual, .less, .more, .sleep]
    @Environment(AppModel.self) private var model

    var body: some View {
        let source = model.pump.source
        let words = PumpWords.of(source?.model)
        let sent = source.map(PumpWords.line)
        let mine = Self.all.filter { sent?.contains($0) ?? true }
        let others = Self.all.filter { !mine.contains($0) }
        LookPage(title: Text(verbatim: L10n.t("Pump Status Line")), example: .card(pump: true)) { draft, theirs in
            let config = draft.look.config
            let needs = model.pumpNeeds ?? theirs
            let off = needs ?? .bySwitch(config.wrappedValue.pumpLine)
            Section {
                Toggle(isOn: config.pumpLine) { Text(verbatim: L10n.t("Show it under the graph")) }.greyed(needs)
            } footer: {
                Text(
                    needs?.reason
                        ?? "\(L10n.t("When insulin was suspended or stopped, and which mode was on."))")
            }
            Section {
                LineStatusRow(
                    kind: .stopped, words: .plain, pump: config.pump,
                    greyed: off ?? Greyed(reason: "\(L10n.t("Always shown: it needs you"))"), says: off == nil)
                ForEach(mine, id: \.self) { LineStatusRow(kind: $0, words: words, pump: config.pump, greyed: off) }
            } header: {
                Text(verbatim: L10n.t("What it shows"))
            } footer: {
                Text(
                    needs == nil && off != nil
                        ? off!.reason : "\(L10n.t("With the shading, the graph above the line is shaded too."))")
            }
            if !others.isEmpty {
                let why = Greyed(reason: "\(PumpWords.notSent(model.pumpName))")
                Section {
                    // another pump's: the plain words, not this one's
                    ForEach(others, id: \.self) {
                        LineStatusRow(kind: $0, words: .plain, pump: config.pump, greyed: why)
                    }
                } header: {
                    Text(verbatim: L10n.t("On other pumps"))
                } footer: {
                    Text(why.reason)
                }
            }
        }
    }
}

/// One status of the line: with the shading above it, only the line, or not there. Insulin stopped always is.
private struct LineStatusRow: View {
    private enum Look: Hashable { case shaded, line, off }

    let kind: FloorKind
    let words: PumpWords
    @Binding var pump: PumpLook
    let greyed: Greyed?
    /// Why it can't be changed, on the row itself.
    var says = false

    var body: some View {
        let isShaded = kind == .stopped || pump.bands.contains(kind)
        let (title, line) = words.line(kind)
        // the whole row opens it, and what is chosen stands under its words: beside them it has no room, and a picker puts it
        // under the picture then
        Menu {
            Picker(selection: look) {
                ForEach([Look.shaded, .line, .off], id: \.self) { Text(verbatim: name($0)).tag($0) }
            } label: {
                Text(verbatim: title)
            }
            .pickerStyle(.inline)
            .labelsHidden()
        } label: {
            HStack(spacing: 14) {
                RowDrawing { side, scale, dark, contrast in
                    PumpPreview.tile(
                        kind, shade: isShaded, side: side, scale: scale, ground: PreviewGround.row(dark: dark),
                        dark: dark, contrast: contrast)
                }
                VStack(alignment: .leading, spacing: 2) {
                    NameAndLine(title, line).foregroundStyle(Color.primary)
                    if says, let greyed {
                        Text(greyed.reason).font(.subheadline).foregroundStyle(Color.primary)
                    }
                    HStack(spacing: 4) {
                        Text(verbatim: name(look.wrappedValue))
                        Image(systemName: "chevron.up.chevron.down").imageScale(.small).accessibilityHidden(true)
                    }
                    .font(.subheadline)
                    .foregroundStyle(Color.accentColor)
                    .opacity(greyed == nil ? 1 : 0.45)
                    .padding(.top, 2)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .contentShape(.rect)
        }
        .greyed(greyed)
    }

    private func name(_ look: Look) -> String {
        switch look {
        case .shaded: L10n.t("Line and Shading")
        case .line: L10n.t("Only the Line")
        case .off: L10n.t("Off")
        }
    }

    /// *Off* keeps the shading as it was, for when it comes back.
    private var look: Binding<Look> {
        Binding {
            if kind == .stopped { return .shaded }
            return !pump.line.contains(kind) ? .off : pump.bands.contains(kind) ? .shaded : .line
        } set: { new in
            var changed = pump
            if new == .off { changed.line.remove(kind) } else { changed.line.insert(kind) }
            if new == .shaded { changed.bands.insert(kind) }
            if new == .line { changed.bands.remove(kind) }
            pump = changed
        }
    }
}
