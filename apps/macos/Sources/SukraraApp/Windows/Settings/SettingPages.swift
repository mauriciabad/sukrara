// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraGraph
import SwiftUI

// A pane's pages (#315), as System Settings' (Accessibility › Display): a row with a chevron opens a setting's page in the
// pane's place, with a back button and the page's name on top. Drawn by the pane itself rather than by a NavigationStack:
// the window's toolbar is AppKit's preference toolbar of panes, where SwiftUI's back button has no place.

/// A page inside a pane. Any pane can open any of them: a setting has one page and several doors (docs/SETTINGS.md §5).
enum SettingsPage: Hashable, Sendable {
    // Source
    /// The service that brings the glucose: how it's going, its account, whose glucose, *Sign Out*.
    case service(SourceKind)
    /// One picked that waits until it connects.
    case connect(SourceKind)
    /// A Medtrum Nano, read from EasyView.
    case medtrum
    // Graph
    case timeShown, treatments
    case part(GraphPart)
    // Metrics
    case metric(MetricSlot)
    case pumpStatus, lastTreatment, metricsShown, metricsOrder, ring
    /// *Active Insulin Shape*, from Metrics.
    case insulinShape
    // Insulin Pump
    case modeNames

    /// The page's name, its rows' too.
    var title: String {
        switch self {
        case .service(let kind), .connect(let kind): SourceChoiceModel.title(kind)
        case .medtrum: PumpSystem.medtrum.title
        case .timeShown: L10n.t("Time Shown")
        case .treatments: L10n.t("Treatments")
        case .part(let part): part.pageTitle
        case .metric(let slot): slot.title
        case .pumpStatus: L10n.t("Pump Status")
        case .lastTreatment: L10n.t("Last Treatment")
        case .metricsShown: L10n.t("Metrics Shown")
        case .metricsOrder: L10n.t("Metrics Order")
        case .ring: L10n.t("Time in Range Ring")
        case .insulinShape: L10n.t("Active Insulin Shape")
        case .modeNames: L10n.t("Mode Names")
        }
    }
}

/// A pane with its pages: the pane stays underneath while a page shows, so going back finds it where it was.
struct PagedPane<Root: View>: View {
    let model: SettingsModel
    @ViewBuilder var root: () -> Root
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let page = model.pages.last
        ZStack {
            root()
                .opacity(page == nil ? 1 : 0)
                .disabled(page != nil)
                .accessibilityHidden(page != nil)
            if let page {
                SettingsPageView(model: model, page: page)
                    .id(page)
                    .transition(reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity))
            }
        }
    }
}

extension SettingsModel {
    /// Opens `page` in the pane shown.
    func open(_ page: SettingsPage) { turn { pages.append(page) } }

    /// Back to the page before, or the pane.
    func back() { turn { _ = pages.popLast() } }

    private func turn(_ change: () -> Void) {
        withAnimation(NSWorkspace.shared.accessibilityDisplayShouldReduceMotion ? nil : .snappy, change)
    }
}

/// Which view is whose page.
private struct SettingsPageView: View {
    let model: SettingsModel
    let page: SettingsPage

    var body: some View {
        switch page {
        case .service(let kind): ServicePage(model: model, kind: kind)
        case .connect(let kind): ConnectPage(model: model, kind: kind)
        case .medtrum: MedtrumPage(model: model)
        case .timeShown: TimeShownPage(model: model)
        case .treatments: TreatmentsPage(model: model)
        case .part(.line): StatusLinePage(model: model)
        case .part(let part): GraphPartPage(model: model, part: part)
        case .metric(let slot): MetricPage(model: model, slot: slot)
        case .pumpStatus: PumpStatusPage(model: model)
        case .lastTreatment: LastTreatmentPage(model: model)
        case .metricsShown: MetricsShownPage(model: model)
        case .metricsOrder: MetricsOrderPage(model: model)
        case .ring: TirRingPage(model: model)
        case .insulinShape: InsulinShapePage(model: model)
        case .modeNames: ModeNamesPage(model: model)
        }
    }
}

/// A page's frame: the back button and its name at the top, the preview under them, then its sections. ⌘[ and Esc go
/// back too.
struct SettingPage<Preview: View, Sections: View>: View {
    let model: SettingsModel
    let page: SettingsPage
    /// One line about the preview, under it.
    var note: String? = nil
    @ViewBuilder var preview: () -> Preview
    @ViewBuilder var sections: () -> Sections

    var body: some View {
        Form {
            // the page's header is the section's, so it sits on the form's own background
            PreviewSection(note: note) {
                PageHeader(title: page.title, back: model.back)
            } preview: {
                preview()
            }
            sections()
        }
        .formStyle(.grouped)
    }
}

/// The back button and the page's name (with its service's icon, or its pump's drawing); ⌘[ and Esc go back too.
struct PageHeader: View {
    let title: String
    var service: AppService? = nil
    /// A page about a pump has its drawing.
    var pump: PumpSystem? = nil
    let back: () -> Void
    @AccessibilityFocusState private var titleFocused: Bool

    var body: some View {
        HStack(spacing: 10) {
            Button(action: back) {
                Image(systemName: "chevron.left")
                    .fontWeight(.semibold)
                    .frame(width: 14, height: 16)
            }
            .keyboardShortcut("[", modifiers: .command)
            .help(L10n.t("Back"))
            .accessibilityLabel(L10n.t("Back"))
            if let service { ServiceIcon(service: service) }
            if let drawing = pump?.drawing { DrawnPicture(image: drawing.image, side: 24) }
            Text(title)
                .font(.title3.weight(.semibold))
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($titleFocused)
            Spacer()
            // Esc goes back as well (a navigation key, not a dialog's Cancel)
            Button("", action: back).keyboardShortcut(.escape, modifiers: []).opacity(0).frame(width: 0, height: 0)
                .accessibilityHidden(true)
        }
        .foregroundStyle(.primary)
        .padding(.bottom, 8)
        .onAppear { titleFocused = true }
    }
}

// MARK: rows

/// A row's words, with a picture before them: its title, what it is (never only its value), and why it can't be used, not
/// dimmed. Every row with a description is this, so they all read alike.
struct RowLabel<Picture: View>: View {
    let title: String
    var detail: String? = nil
    /// Why it's greyed, where the row says it (a section says one for all of its rows, a switch above says its own).
    var reason: String? = nil
    var dimmed = false
    @ViewBuilder var picture: () -> Picture

    var body: some View {
        HStack(spacing: 10) {
            picture()
                .opacity(dimmed ? 0.45 : 1)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    if let detail {
                        Text(detail).font(.callout).foregroundStyle(.secondary)
                            .contentTransition(.opacity)
                            .animation(.snappy, value: detail)
                    }
                }
                .opacity(dimmed ? 0.45 : 1)
                if let reason { Text(reason).font(.callout).foregroundStyle(.secondary) }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }
}

extension RowLabel where Picture == EmptyView {
    init(_ title: String, _ detail: String? = nil, reason: String? = nil, dimmed: Bool = false) {
        self.init(title: title, detail: detail, reason: reason, dimmed: dimmed) { EmptyView() }
    }
}

/// A row that opens a page: its words, the value it has now and a chevron. Greyed it still opens, so people see what is
/// there (docs/SETTINGS.md §2); `says`: the reason stands on the row (false = the section's header or the row above says it).
struct PageRow<Picture: View>: View {
    let title: String
    var detail: String? = nil
    /// The value in words ("12 h", "On") and as VoiceOver says it ("12 hours").
    var value: String? = nil
    var spokenValue: String? = nil
    var greyed: Greyed? = nil
    var says = true
    let open: () -> Void
    @ViewBuilder var picture: () -> Picture

    var body: some View {
        Button(action: open) {
            HStack(spacing: 8) {
                RowLabel(
                    title: title, detail: detail, reason: says ? greyed?.reason : nil, dimmed: greyed != nil,
                    picture: picture)
                Spacer(minLength: 8)
                if let value {
                    Text(value).foregroundStyle(.secondary).opacity(greyed == nil ? 1 : 0.45)
                        .contentTransition(.numericText())
                }
                Image(systemName: "chevron.right")
                    .font(.callout.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .frame(minHeight: 22)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .animation(.snappy, value: value)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue(
            [greyed.map { _ in L10n.t("not available") }, spokenValue ?? value, detail].compactMap { $0 }
                .joined(separator: ", ")
        )
        .accessibilityHint(greyed?.reason ?? "")
        .accessibilityAddTraits(.isButton)
        .help(greyed?.reason ?? "")
    }
}

extension PageRow where Picture == EmptyView {
    init(
        _ title: String, _ detail: String? = nil, value: String? = nil, spokenValue: String? = nil,
        greyed: Greyed? = nil, says: Bool = true, open: @escaping () -> Void
    ) {
        self.init(
            title: title, detail: detail, value: value, spokenValue: spokenValue, greyed: greyed, says: says, open: open
        ) { EmptyView() }
    }
}

/// A switch with its description (and picture). Greyed for a reason of its own, it says it under the description.
struct SwitchRow<Picture: View>: View {
    let title: String
    var detail: String? = nil
    @Binding var isOn: Bool
    var greyed: Greyed? = nil
    var says = true
    @ViewBuilder var picture: () -> Picture

    var body: some View {
        Toggle(isOn: $isOn) {
            RowLabel(
                title: title, detail: detail, reason: says ? greyed?.reason : nil, dimmed: greyed != nil,
                picture: picture)
        }
        .greyed(greyed)
    }
}

extension SwitchRow where Picture == EmptyView {
    init(
        _ title: String, _ detail: String? = nil, isOn: Binding<Bool>, greyed: Greyed? = nil, says: Bool = true
    ) {
        self.init(title: title, detail: detail, isOn: isOn, greyed: greyed, says: says) { EmptyView() }
    }
}

/// A group's title, with the one reason everything in it is greyed for (docs/SETTINGS.md §2).
struct GroupHeader: View {
    let title: String
    var greyed: Greyed? = nil

    init(_ title: String, greyed: Greyed? = nil) {
        self.title = title
        self.greyed = greyed
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
            if let greyed {
                Text(greyed.reason).font(.callout).fontWeight(.regular).foregroundStyle(.secondary)
            }
        }
    }
}

/// One option of a `PictureChoice`. `mark`: *Recommended*, right after the title.
struct PictureOption<V: Hashable> {
    let value: V
    let title: String
    var detail: String? = nil
    var mark: String? = nil
    /// Why this one can't be chosen.
    var greyed: Greyed? = nil
}

/// A single choice where each option shows its look: radio buttons, each with its words and its picture under them.
struct PictureChoice<V: Hashable, Picture: View>: View {
    let label: String
    let options: [PictureOption<V>]
    @Binding var selection: V
    var greyed: Greyed? = nil
    /// Where each option's picture stands: under its words, or before them.
    var before = false
    @ViewBuilder var picture: (V) -> Picture

    var body: some View {
        RadioChoice(
            label: label, values: options.map(\.value), selection: $selection, greyed: greyed,
            why: { v in options.first { $0.value == v }?.greyed }
        ) { v in
            if let o = options.first(where: { $0.value == v }) { row(o) }
        }
    }

    private func row(_ o: PictureOption<V>) -> some View {
        // macOS dims the button alone
        let dimmed = (o.greyed ?? greyed) != nil
        return HStack(spacing: 10) {
            if before { picture(o.value).opacity(dimmed ? 0.45 : 1).accessibilityHidden(true) }
            VStack(alignment: .leading, spacing: 2) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(o.title)
                        if let mark = o.mark { RecommendedMark(text: mark) }
                    }
                    if let detail = o.detail { Text(detail).font(.callout).foregroundStyle(.secondary) }
                }
                .opacity(dimmed ? 0.45 : 1)
                if let why = o.greyed { Text(why.reason).font(.callout).foregroundStyle(.secondary) }
                if !before { picture(o.value).opacity(dimmed ? 0.45 : 1).padding(.top, 4).accessibilityHidden(true) }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// THE radio buttons of the settings (the owner: before their choice and centred on it, as a Mac has them). A `Picker` puts
/// them at a grouped form's trailing edge, or at the first line of a choice of two; VoiceOver still gets the picker. A
/// click anywhere on a choice takes it.
struct RadioChoice<V: Hashable, Row: View>: View {
    let label: String
    let values: [V]
    @Binding var selection: V
    var greyed: Greyed? = nil
    /// Why one of them can't be chosen.
    var why: (V) -> Greyed? = { _ in nil }
    @ViewBuilder var row: (V) -> Row

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(values, id: \.self) { v in
                Button {
                    selection = v
                } label: {
                    HStack(spacing: 8) {
                        RadioMark(on: v == selection).allowsHitTesting(false)
                        row(v).frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .padding(.vertical, 4)
                    .contentShape(.rect)
                }
                .buttonStyle(Still())
                .greyed(greyed == nil ? why(v) : nil)
            }
        }
        .greyed(greyed)
        .accessibilityRepresentation {
            Picker(label, selection: $selection) {
                ForEach(values, id: \.self) { v in row(v).tag(v).selectionDisabled(why(v) != nil) }
            }
            .pickerStyle(.radioGroup)
            .greyed(greyed)
        }
    }

    /// The row as it is: each dims its own words.
    private struct Still: ButtonStyle {
        func makeBody(configuration: Configuration) -> some View { configuration.label }
    }
}

/// AppKit's radio button, showing whether it is `on`; what it stands in takes the click.
private struct RadioMark: NSViewRepresentable {
    let on: Bool

    func makeNSView(context: Context) -> NSButton {
        let button = NSButton(radioButtonWithTitle: "", target: nil, action: nil)
        button.imagePosition = .imageOnly
        button.refusesFirstResponder = true
        return button
    }

    func updateNSView(_ button: NSButton, context: Context) {
        // SwiftUI itself dims an AppKit control in a greyed view
        button.state = on ? .on : .off
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: NSButton, context: Context) -> CGSize? {
        nsView.intrinsicContentSize
    }
}

/// *Recommended*, in the title's line.
struct RecommendedMark: View {
    let text: String

    var body: some View {
        Text(text).font(.caption.weight(.medium)).foregroundStyle(.secondary)
            .padding(.horizontal, 6).padding(.vertical, 1)
            .background(.quaternary, in: Capsule())
    }
}

// MARK: a pump

extension SettingsModel {
    /// They have a pump, whether or not its data comes.
    var hasPump: Bool { pumpUser || pumpState().source != nil }

    /// Why what needs a pump's data is greyed (docs/SETTINGS.md §2; Android `pumpNeeds`): no pump, with the way to choose
    /// one, or one whose data doesn't come; nil = it comes.
    var pumpNeeds: Greyed? {
        guard pumpState().source == nil else { return nil }
        return pumpUser
            ? Greyed(reason: L10n.t("Sukrara has no data from your pump"))
            : Greyed(
                reason: L10n.t("Needs an insulin pump"),
                fix: .init(label: L10n.t("Choose Pump…")) { [weak self] in self?.choose(.pump) })
    }

    /// Why a setting about one's own glucose is greyed: this Mac shows someone else's.
    var ownGlucoseNeeds: Greyed? { .unless(!followsSomeoneElse(), L10n.t("Only with your own glucose")) }

    /// Why an alert about one's own pump is greyed (Android `pumpRowGreyed`): someone else's glucose, or no pump, with the way
    /// to choose one. A pump whose data doesn't come is still one.
    var ownPumpNeeds: Greyed? {
        ownGlucoseNeeds
            ?? .unless(
                hasPump, L10n.t("Needs an insulin pump"),
                fix: .init(label: L10n.t("Choose Pump…")) { [weak self] in self?.choose(.pump) })
    }

    /// Why this Mac can't alert when the wearer answers nothing: it follows no Sukrara, or not with their settings.
    var escalationNeeds: Greyed? {
        .unless(linkSource, L10n.t("Needs to follow someone"))
            ?? .unless(settingsFrom == .wearer, L10n.t("Needs their settings in use"))
    }

    /// Why active insulin can't be used: `pumpNeeds`, or a pump that doesn't send it.
    var insulinNeeds: Greyed? { pumpNeeds ?? .unless(sendsIob, L10n.t("Your pump doesn't send this")) }

    /// Why a mirrored setting can't be changed here: it comes from the wearer, or Sukrara's defaults are in use.
    var mirrored: Greyed? { .theirs(!editable) }

    /// The connected pump's name ("MiniMed 780G"); nil = none, or not known.
    var pumpName: String? { pumpState().source?.model.flatMap { SetCatalog.pumps[$0] } }
}

/// THE first row of a page that needs a pump (Android `ChoosePumpRow`): without one, *Choose Pump…* with the pumps Sukrara
/// reads on a Mac; with one whose data doesn't come, that pump as Settings › Source says it, which opens it there.
struct ChoosePumpSection: View {
    let model: SettingsModel

    var body: some View {
        if model.pumpState().source == nil {
            Section {
                if let line = SourceWords.pumpLine(model.sourceNow(), at: Date()) {
                    PageRow(L10n.t("Insulin Pump"), line) { model.pane = .source }
                } else if model.pumpUser {
                    PageRow(L10n.t("Insulin Pump"), L10n.t("Sukrara has no data from your pump")) {
                        model.pane = .source
                    }
                } else {
                    ChoosePumpRow(model: model, detail: L10n.t("This page needs one"))
                }
            }
        }
    }
}

/// *Choose Pump…*, wherever it is: one line about it, and with no pump yet the ones Sukrara reads on a Mac.
struct ChoosePumpRow: View {
    let model: SettingsModel
    let detail: String
    var brands = true
    var greyed: Greyed? = nil

    var body: some View {
        ChooserRow(
            title: L10n.t("Insulin Pump"), detail: detail, button: L10n.t("Choose Pump…"), greyed: greyed
        ) {
            model.choose(.pump)
        } trailing: {
            if brands { PumpBrands() }
        }
    }
}

/// The pumps a Mac shows live, so people see there is something here for them; decorative (the row says the rest).
struct PumpBrands: View {
    var body: some View {
        HStack(spacing: -4) {
            ForEach([AppService.miniMed, .nightscout, .easyPatch], id: \.self) { ServiceIcon(service: $0) }
        }
        .accessibilityHidden(true)
    }
}

/// *See also*: the other places of the same thing, at a page's end.
struct SeeAlsoSection: View {
    struct Link: Identifiable {
        let title: String
        let detail: String
        let open: () -> Void
        var id: String { title + detail }

        /// Another pane.
        @MainActor static func pane(_ p: SettingsModel.Pane, _ detail: String, _ model: SettingsModel) -> Link {
            Link(title: p.title, detail: detail) { model.pane = p }
        }

        /// A page of the pane shown.
        @MainActor static func page(_ p: SettingsPage, _ detail: String, _ model: SettingsModel) -> Link {
            Link(title: p.title, detail: detail) { model.open(p) }
        }
    }

    let links: [Link]

    var body: some View {
        Section(L10n.t("See also")) {
            ForEach(links) { PageRow($0.title, $0.detail, open: $0.open) }
        }
    }
}
