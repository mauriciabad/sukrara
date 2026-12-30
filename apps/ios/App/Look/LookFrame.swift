// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// *Example* or *Your Data*: what the previews show, from page to page. Kept nowhere: they begin with the example.
@Observable
final class PreviewChoice {
    static let shared = PreviewChoice()
    var isYours = false
}

extension AppModel {
    /// The pump of the glucose that shows sends its active insulin.
    var sendsIob: Bool { pump.source?.caps.sendsIob == true }
    /// The connected pump's name ("MiniMed 780G"); nil = none, or not known.
    var pumpName: String? { pump.source?.model.flatMap { SetCatalog.pumps[$0] } }

    var pumpNeeds: Greyed? { .unless(pump.source != nil, "\(L10n.t("Needs an insulin pump"))") }
    var insulinNeeds: Greyed? {
        pumpNeeds ?? .unless(sendsIob, "\(L10n.t("Your pump doesn't send this"))")
    }
    /// The look is the followed person's.
    var theirs: Greyed? { .unless(!alerts.mirroring, "\(L10n.t("Comes from their phone"))") }

    /// How long the example's treatments quiet the alerts: as the person's own card has it.
    var exampleQuiet: ExampleCard.Quiet {
        func length(_ kind: String) -> TimeInterval? {
            CardAlertsMapping.muteEnd(GraphMark(t: 0, k: kind, a: 0), alerts.rules)
        }
        return ExampleCard.Quiet(rapid: length("rapid"), carbs: length("carbs"))
    }

    /// The sensor that gives this glucose, as far as somebody says which.
    var worn: WornKind { .of(source, link, history: glucose.history, wears: look.wears) }

    /// How the glucose arrives, for its map.
    var arrives: Arrives {
        Arrives(
            source: source, link: link, why: why, name: glucose.name, hasReadings: !readings.isEmpty,
            pump: pump, sensor: worn.flow,
            sends: ClinicSends.of(source, libreView, doors.sending.facts.tidepool))
    }
}

/// THE preview of a settings page, in a section of its own (docs/SETTINGS.md "Previews are real"): what the page changes, by the
/// renderer, with made-up data or the person's own, one tap apart.
struct LookPreview: View {
    let example: ExampleCard.Picture
    let look: LookFacts
    var note: String?
    @Environment(AppModel.self) private var model
    @State private var width: CGFloat = 0

    var body: some View {
        let nothing = Greyed.unless(!model.readings.isEmpty, "\(L10n.t("No readings yet"))")
        Section {
            VStack(spacing: 12) {
                EveryMinute { now in
                    // its height is the same whatever the page changes, also before the width is known
                    ExamplePicture(
                        picture: example, config: look.config, unit: look.unit,
                        own: PreviewChoice.shared.isYours && nothing == nil ? model.card(at: now) : nil,
                        quiet: model.exampleQuiet, width: max(width, 1), spoken: true)
                }
                .frame(maxWidth: .infinity)
                .onGeometryChange(for: CGFloat.self) {
                    $0.size.width
                } action: {
                    width = $0
                }
                ExampleOrYours(nothing: nothing)
            }
            .padding(.vertical, 4)
        } footer: {
            if let note { Text(verbatim: note) }
        }
    }
}

/// *Example · Your Data*.
struct ExampleOrYours: View {
    /// Why there is nothing of theirs to show.
    let nothing: Greyed?

    var body: some View {
        @Bindable var choice = PreviewChoice.shared
        Picker(selection: nothing == nil ? $choice.isYours : .constant(false)) {
            Text(verbatim: L10n.t("Example")).tag(false)
            Text(verbatim: L10n.t("Your Data")).tag(true)
        } label: {
            Text(verbatim: L10n.t("Preview"))
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .fixedSize()
        .greyed(nothing)
    }
}

/// A page about the card: the preview on top, then its settings. They are the followed person's while theirs apply.
struct LookPage<Rows: View>: View {
    let title: Text
    /// Not the card, but a part of it with more to see.
    var example: ExampleCard.Picture?
    /// What the preview is drawn with, when it isn't what is in use.
    var shows: (GraphConfig) -> GraphConfig = { $0 }
    var note: (GraphConfig) -> String? = { _ in nil }
    @ViewBuilder let rows: (Bindable<LookDraft>, Greyed?) -> Rows
    @Environment(AppModel.self) private var model
    @State private var draft: LookDraft?

    var body: some View {
        let look = draft?.look ?? model.look
        List {
            LookPreview(
                example: example ?? .card(pump: model.sendsIob),
                look: LookFacts(unit: look.unit, config: shows(look.config), wears: look.wears),
                note: note(look.config))
            if let draft { rows(Bindable(draft), model.theirs) }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if draft == nil { draft = LookDraft(model) } }
        .problemAlert(
            Binding {
                draft?.problem
            } set: {
                draft?.problem = $0
            })
    }
}

/// One of several looks or contents: its picture, what it is, and a checkmark on the one in use.
struct ChoiceRow<Picture: View>: View {
    let title: String
    var line: String?
    /// *Recommended*.
    var isRecommended = false
    let isChosen: Bool
    var greyed: Greyed?
    /// Why this one can't be chosen, on the row itself.
    var says: Greyed?
    /// The picture is as wide as the row, under the words.
    var isWide = false
    let choose: () -> Void
    @ViewBuilder let picture: Picture

    var body: some View {
        Button(action: choose) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 14) {
                    if !isWide { picture }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: title).foregroundStyle(Color.primary)
                        if let line {
                            Text(verbatim: line).font(.subheadline).foregroundStyle(Color.secondary)
                        }
                        if isRecommended {
                            Text(verbatim: L10n.t("Recommended")).font(.footnote.weight(.semibold))
                                .foregroundStyle(Color.accentColor)
                        }
                        if let says { Text(says.reason).font(.subheadline).foregroundStyle(Color.primary) }
                    }
                    .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                    Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(Color.accentColor)
                        .opacity(isChosen ? 1 : 0)
                        .accessibilityHidden(true)
                }
                if isWide { picture.frame(maxWidth: .infinity) }
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .opacity(greyed == nil && says == nil ? 1 : 0.45)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isChosen ? [.isButton, .isSelected] : .isButton)
        .greyed(greyed ?? says)
        .sensoryFeedback(.selection, trigger: isChosen) { _, new in new }
    }
}

extension ChoiceRow where Picture == EmptyView {
    init(
        title: String, line: String? = nil, isRecommended: Bool = false, isChosen: Bool,
        greyed: Greyed? = nil,
        says: Greyed? = nil, choose: @escaping () -> Void
    ) {
        self.init(
            title: title, line: line, isRecommended: isRecommended, isChosen: isChosen, greyed: greyed,
            says: says,
            choose: choose
        ) { EmptyView() }
    }
}

/// A row that opens a page: its picture, its name and what is chosen there.
struct PageRow<Picture: View, Page: View>: View {
    let title: String
    let line: String
    var greyed: Greyed?
    @ViewBuilder let page: () -> Page
    @ViewBuilder let picture: Picture

    var body: some View {
        // its page opens all the same: it says what the thing is
        NavigationLink(destination: page) {
            HStack(spacing: 14) {
                picture
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: title)
                    Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
                    if let greyed { Text(greyed.reason).font(.subheadline) }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            .opacity(greyed == nil ? 1 : 0.6)
        }
        .accessibilityElement(children: .combine)
    }
}

/// A metric, a status or the last treatment alone, as the card draws it.
struct MetricPicture: View {
    let picture: ExampleCard.Picture
    let look: LookFacts
    @Environment(AppModel.self) private var model
    @ScaledMetric(relativeTo: .body) private var width: CGFloat = 40

    var body: some View {
        ExamplePicture(
            picture: picture, config: look.config, unit: look.unit, quiet: model.exampleQuiet,
            width: min(width, 64))
    }
}
