// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

extension GraphPart {
    /// Its row's title in the Graph pane.
    var rowTitle: String {
        switch self {
        case .iob: L10n.t("Active Insulin Graph")
        case .line: L10n.t("Pump Status Line")
        case .sensor: L10n.t("Sensor")
        case .set: L10n.t("Infusion Set")
        case .reservoir: L10n.t("Reservoir")
        case .battery: L10n.t("Pump Battery")
        }
    }

    /// Its page's: where the plain name is another thing's, it says which one this is.
    var pageTitle: String {
        switch self {
        case .sensor: L10n.t("Sensor on the Graph")
        case .set: L10n.t("Set on the Graph")
        default: rowTitle
        }
    }

    /// What it is, in the pane.
    var detail: String {
        switch self {
        case .iob: L10n.t("A blue area: how it went over these hours")
        case .line: L10n.t("Insulin suspended or stopped, and modes")
        case .sensor: L10n.t("Until it ends")
        case .set: L10n.t("Until you change it")
        case .reservoir: L10n.t("Insulin left, and for how long")
        case .battery: L10n.t("Charge left, and for how long")
        }
    }

    /// Its main switch, and the line under it.
    var switchTitle: String {
        switch self {
        case .iob, .line: L10n.t("Show it under the graph")
        default: L10n.t("Show it beside the graph")
        }
    }

    var note: String {
        switch self {
        case .iob: L10n.t("The blue area: how much insulin was still working at each moment.")
        case .line: L10n.t("When insulin was suspended or stopped, and which mode was on.")
        case .sensor: L10n.t("At the bottom left: how long until the sensor ends.")
        case .set: L10n.t("At the bottom left: how long until you change it.")
        case .reservoir: L10n.t("At the bottom left: the insulin left in the pump.")
        case .battery: L10n.t("At the bottom left: the charge left in the pump.")
        }
    }

    /// The picture of its row: the card's own.
    func picture(_ g: GraphConfig) -> RowPicture {
        switch self {
        case .iob: .shape(g.pump)
        case .line: .status(.paused, shaded: g.pump.bands.contains(.paused))
        case .sensor: .timeLeft(nil)
        case .set: .timeLeft(.site)
        case .reservoir: .timeLeft(.insulin)
        case .battery: .timeLeft(.battery)
        }
    }

    var needsPump: Bool { self != .sensor }
}

/// Graph › Time Shown: the menu bar's (mirrored) and the widgets'.
struct TimeShownPage: View {
    let model: SettingsModel

    var body: some View {
        SettingPage(model: model, page: .timeShown) {
            SettingsPreview(model: model, example: .card(pump: model.sendsIob))
        } sections: {
            Section {
                NumberSettingRow(
                    label: L10n.t("Menu bar"), format: MacSettings.graphHours.format,
                    value: model.numberValue(MacSettings.graphHours), readOnly: !model.editable,
                    source: model.mirrorSource)
            }
            WidgetsSection {
                NumberSettingRow(
                    label: L10n.t("Widgets"), format: GraphPlace.widget.hours.format,
                    value: Binding(get: { model.placeHours(.widget) }, set: { model.setPlaceHours($0, .widget) }),
                    follows: Double(model.graph.hours))
            }
        }
    }
}

/// Graph › Treatments: which parts of each kind's marks show under the graph, as one table (HIG: checkboxes for
/// independent options), with what each column is.
struct TreatmentsPage: View {
    let model: SettingsModel

    var body: some View {
        SettingPage(model: model, page: .treatments) {
            SettingsPreview(model: model, example: .card(pump: model.sendsIob, .marks))
        } sections: {
            Section {
                MarkTable(marks: model.graph.marks) { k, p, on in
                    model.updateGraph { $0.marks = $0.marks.setting(k, p, on) }
                }
                .greyed(model.mirrored)
            } header: {
                GroupHeader(L10n.t("What each one shows under the graph"))
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text("\(MarkTable.partName("point")): \(L10n.t("at the time of the treatment"))")
                    Text("\(MarkTable.partName("line")): \(L10n.t("until its automatic mute ends"))")
                    Text(L10n.t("Applies to every graph, the widgets' too. Close treatments share one label."))
                }
                .formFooter()
            }
            ResetSection(
                L10n.t("Reset Treatments"),
                why: model.mirrored ?? .unless(model.marksChanged, L10n.t("Nothing to reset"))
            ) { withAnimation(.snappy) { model.resetMarks() } }
        }
    }
}

private struct MarkTable: View {
    let marks: MarkShow
    let set: (_ kind: String, _ part: String, _ on: Bool) -> Void

    var body: some View {
        Grid(alignment: .leading, horizontalSpacing: 14, verticalSpacing: 10) {
            GridRow {
                Text(verbatim: "")
                ForEach(MarkShow.partIds, id: \.self) { p in
                    Text(Self.partName(p)).foregroundStyle(.secondary).font(.callout).gridColumnAlignment(.center)
                }
            }
            ForEach(MarkShow.kindIds, id: \.self) { k in
                GridRow {
                    Text(Self.kindName(k)).frame(maxWidth: .infinity, alignment: .leading)
                    ForEach(MarkShow.partIds, id: \.self) { p in
                        if MarkShow.partsOf(k).contains(p) {
                            Toggle(
                                Self.partName(p),
                                isOn: Binding(get: { marks.shows(k, p) }, set: { set(k, p, $0) })
                            )
                            .toggleStyle(.checkbox).labelsHidden()
                            .accessibilityLabel(L10n.t("\(Self.kindName(k)): \(Self.partName(p))"))
                        } else {
                            Text(verbatim: "–").foregroundStyle(.tertiary).accessibilityHidden(true)
                        }
                    }
                }
            }
        }
    }

    static func kindName(_ k: String) -> String {
        switch k {
        case "rapid": L10n.t("Rapid insulin")
        case "long": L10n.t("Long-acting insulin")
        case "carbs": L10n.t("Carbs")
        default: L10n.t("Notes")
        }
    }

    static func partName(_ p: String) -> String {
        switch p {
        case "point": L10n.t("Mark")
        case "line": L10n.t("Mute line")
        case "amount": L10n.t("Amount")
        default: L10n.t("How long ago")
        }
    }
}

/// The first group of a part's page: its main switch, with what it is.
private struct PartSwitchSection: View {
    let model: SettingsModel
    let part: GraphPart
    let needs: Greyed?

    var body: some View {
        Section {
            SwitchRow(
                part.switchTitle, isOn: Binding(get: { model.shows(part) }, set: { model.show(part, $0) }),
                greyed: needs ?? (part.own == nil ? model.mirrored : nil), says: false)
        } footer: {
            Text(part.note).formFooter()
        }
    }
}

/// The widgets' own switch of a part, at its page's end.
private struct PartWidgetsSection: View {
    let model: SettingsModel
    let part: GraphPart
    let needs: Greyed?

    var body: some View {
        WidgetsSection {
            SwitchPlacePopUp(
                label: L10n.t("Widgets"), menuBar: model.shows(part),
                own: Binding(get: { model.widgetsShow(part) }, set: { model.setWidgetsShow(part, $0) })
            )
            .greyedText(needs)
        }
    }
}

/// Graph › Active Insulin Graph, Sensor, Infusion Set, Reservoir, Pump Battery: its main switch, what it shows (the
/// reservoir's and the battery's, each choice as the card writes it), the sensor's countdown, the widgets' own, and where
/// else the same thing is.
struct GraphPartPage: View {
    let model: SettingsModel
    let part: GraphPart

    var body: some View {
        let needs = part.needsPump ? model.pumpNeeds : nil
        SettingPage(model: model, page: .part(part)) {
            SettingsPreview(
                model: model, example: .card(pump: part.needsPump || model.sendsIob), yoursGreyed: needs)
        } sections: {
            if part.needsPump { ChoosePumpSection(model: model) }
            PartSwitchSection(model: model, part: part, needs: needs)
            switch part {
            case .reservoir: FormatSection(model: model, part: .insulin, path: \.reservoir, needs: needs)
            case .battery: FormatSection(model: model, part: .battery, path: \.battery, needs: needs)
            case .sensor: CountdownSection(model: model)
            default: EmptyView()
            }
            PartWidgetsSection(model: model, part: part, needs: needs)
            switch part {
            case .iob:
                SeeAlsoSection(links: [
                    .pane(.metrics, L10n.t("Active insulin: the number beside your glucose"), model)
                ])
            case .set, .reservoir, .battery:
                SeeAlsoSection(links: [
                    .pane(
                        .pump,
                        model.pumpName.map { L10n.t("Your \($0)") }
                            ?? L10n.t("Infusion set, reservoir, battery, modes"),
                        model)
                ])
            default: EmptyView()
            }
        }
    }
}

/// *What it shows*: the amount, the time left or both, each as the card writes the example's.
private struct FormatSection: View {
    let model: SettingsModel
    let part: PartKind
    let path: WritableKeyPath<PumpLook, BadgeFormat>
    let needs: Greyed?

    var body: some View {
        let greyed =
            needs ?? model.mirrored ?? .bySwitch(model.shows(part == .insulin ? .reservoir : .battery))
        Section {
            Picker(
                L10n.t("What it shows"),
                selection: Binding(
                    get: { model.graph.pump[keyPath: path] }, set: { v in model.updatePump { $0[keyPath: path] = v } })
            ) {
                ForEach(BadgeFormat.pageOrder, id: \.self) { f in
                    HStack {
                        Text(name(f))
                        Spacer()
                        BadgePicture(part: part, format: f)
                    }
                    .opacity(greyed == nil ? 1 : 0.45)  // macOS dims the button alone
                    .padding(.vertical, 3)
                    .tag(f)
                }
            }
            .pickerStyle(.radioGroup)
            .labelsHidden()
            .greyed(greyed)
        } header: {
            GroupHeader(L10n.t("What it shows"))
        }
    }

    private func name(_ f: BadgeFormat) -> String {
        switch (f, part == .insulin) {
        case (.both, true): L10n.t("Insulin and time left")
        case (.both, false): L10n.t("Charge and time left")
        case (.timeFirst, true): L10n.t("Time left and insulin")
        case (.timeFirst, false): L10n.t("Time left and charge")
        case (.units, true): L10n.t("Insulin")
        case (.units, false): L10n.t("Charge")
        case (.time, _): L10n.t("Time left")
        }
    }
}

extension BadgeFormat {
    fileprivate static let pageOrder: [BadgeFormat] = [.both, .timeFirst, .units, .time]
}

private struct BadgePicture: View {
    let part: PartKind
    let format: BadgeFormat
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale

    var body: some View {
        if let cg = ExampleCard.badge(part, format, height: 13, scale: max(scale, 2), dark: scheme == .dark) {
            Image(decorative: cg, scale: max(scale, 2))
        }
    }
}

/// The sensor's last hours, around the main metric (the Mac has no page of its own for the sensor's reminders).
private struct CountdownSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            NumberSettingRow(
                label: L10n.t("Sensor countdown (last hours)"), format: MacSettings.countdownHours.format,
                value: model.numberValue(MacSettings.countdownHours), readOnly: !model.editable,
                source: model.mirrorSource)
        } footer: {
            Text(
                L10n.t(
                    "A ring over the main ring counts down the sensor's last hours. The warm-up and Sensor ended show either way."
                )
            ).formFooter()
        }
    }
}

// MARK: the pump status line

/// Graph › Pump Status Line: its main switch, then every status with its picture, what it means and how it shows; what the
/// connected pump never sends is greyed under *On other pumps*. On the Mac one pop-up per status has the three choices the
/// phone has as a switch and a dialog.
struct StatusLinePage: View {
    let model: SettingsModel

    var body: some View {
        let needs = model.pumpNeeds
        let off = needs ?? .bySwitch(model.shows(.line))
        let source = model.pumpState().source
        let words = PumpWords.of(source?.model)
        let sent = source.map(PumpWords.line)
        let all = Self.first + Self.rest
        let mine = all.filter { sent?.contains($0) ?? true }, others = all.filter { !mine.contains($0) }
        SettingPage(model: model, page: .part(.line)) {
            SettingsPreview(model: model, example: .card(pump: true), yoursGreyed: needs)
        } sections: {
            ChoosePumpSection(model: model)
            PartSwitchSection(model: model, part: .line, needs: needs)
            Section {
                StoppedRow(greyed: off)
                ForEach(mine, id: \.self) {
                    StatusRow(model: model, kind: $0, words: words, greyed: off ?? model.mirrored)
                }
            } header: {
                GroupHeader(L10n.t("What it shows"))
            } footer: {
                Text(L10n.t("With the shading, the graph above the line is shaded too.")).formFooter()
            }
            if !others.isEmpty {
                let why = Greyed(reason: PumpWords.notSent(model.pumpName))
                Section {
                    // another pump's: the plain words, not this one's
                    ForEach(others, id: \.self) { StatusRow(model: model, kind: $0, words: .plain, greyed: why) }
                } header: {
                    GroupHeader(L10n.t("On other pumps"), greyed: why)
                }
            }
            PartWidgetsSection(model: model, part: .line, needs: needs)
            SeeAlsoSection(links: [.pane(.metrics, L10n.t("Pump status beside your glucose"), model)])
        }
    }

    /// What every pump with an auto mode can say, then what only some send.
    private static let first: [FloorKind] = [.paused, .holding, .limited, .manual, .less]
    private static let rest: [FloorKind] = [.more, .sleep]

    /// How a status shows on the line.
    enum Look: Hashable { case shaded, line, off }
}

private struct StatusRow: View {
    let model: SettingsModel
    let kind: FloorKind
    let words: PumpWords
    let greyed: Greyed?

    var body: some View {
        let look = model.graph.pump
        let shaded = look.bands.contains(kind)
        let (title, detail) = words.line(kind)
        Picker(
            selection: Binding(
                get: { !look.line.contains(kind) ? StatusLinePage.Look.off : shaded ? .shaded : .line }, set: set)
        ) {
            LineLookItems()
        } label: {
            RowLabel(title: title, detail: detail, dimmed: greyed != nil) { RowPicture.status(kind, shaded: shaded) }
        }
        .greyed(greyed)
    }

    /// Off keeps the shading as it was for when it comes back.
    private func set(_ to: StatusLinePage.Look) {
        model.updatePump {
            if to == .off { $0.line.remove(kind) } else { $0.line.insert(kind) }
            if to == .shaded { $0.bands.insert(kind) }
            if to == .line { $0.bands.remove(kind) }
        }
    }
}

private struct LineLookItems: View {
    var body: some View {
        Text(L10n.t("Line and Shading")).tag(StatusLinePage.Look.shaded)
        Text(L10n.t("Only the Line")).tag(StatusLinePage.Look.line)
        Divider()
        Text(L10n.t("Off")).tag(StatusLinePage.Look.off)
    }
}

/// *Insulin stopped*: always on the line and shaded.
private struct StoppedRow: View {
    let greyed: Greyed?

    var body: some View {
        let always = Greyed(reason: L10n.t("Always shown: it needs you"))
        let (title, detail) = PumpWords.plain.line(.stopped)
        Picker(selection: .constant(StatusLinePage.Look.shaded)) {
            LineLookItems()
        } label: {
            // the status itself isn't greyed: it shows
            RowLabel(title: title, detail: detail, reason: greyed == nil ? always.reason : nil, dimmed: greyed != nil) {
                RowPicture.status(.stopped, shaded: true)
            }
        }
        .greyed(greyed ?? always)
    }
}
