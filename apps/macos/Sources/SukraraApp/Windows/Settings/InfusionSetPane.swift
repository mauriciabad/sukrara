// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Infusion Set (#315; Android's the same, but for the reminders, which its phone rings): the set she wears, its
/// days left and *Log Change…*, the last change, *My Infusion Sets* and its time left on the graph. It works with any
/// pump, also one Sukrara can't read. Without a pump it is greyed below the way to one; following someone, what is on
/// their phone is.
struct InfusionSetPane: View {
    @Bindable var model: SettingsModel

    var body: some View {
        PagedPane(model: model) {
            if let sets = model.sets { InfusionSetForm(model: model, sets: sets) }
        }
    }
}

private struct InfusionSetForm: View {
    let model: SettingsModel
    @Bindable var sets: InfusionSetModel

    private var needsPump: Greyed? { .unless(model.hasPump, L10n.t("Needs an insulin pump")) }

    var body: some View {
        Form {
            if !model.hasPump { ChoosePumpSection(model: model) }
            Section {
                if model.hasPump, !sets.theirs, sets.mine.isEmpty, sets.worn?.lifeDays == nil {
                    NoSetsYet { sets.sheet = .add }
                } else {
                    TimelineView(.everyMinute) { _ in WornSetHeader(sets: sets, needsPump: needsPump) }
                }
                if needsPump == nil, let worn = sets.worn { lastChange(worn) }
            } footer: {
                if needsPump == nil, sets.worn != nil || !sets.mine.isEmpty {
                    Text(L10n.t("The reminders to change it come from Sukrara on an Android phone.")).formFooter()
                }
            }
            Section {
                MySetsList(sets: sets, greyed: needsPump ?? theirs)
            } header: {
                GroupHeader(L10n.t("My Infusion Sets"), greyed: needsPump == nil ? theirs : nil)
            } footer: {
                if needsPump == nil, theirs == nil {
                    Text(L10n.t("A new change starts with the set you used last. You can pick another one there."))
                        .formFooter()
                }
            }
            Section(L10n.t("On the Graph")) {
                PageRow(
                    title: L10n.t("Time Left"), detail: L10n.t("Until you change it"),
                    value: ReadOnlyValue.onOff(model.graph.setTime), greyed: needsPump, says: false
                ) {
                    model.open(.part(.set))
                } picture: {
                    RowPicture.timeLeft(.site)
                }
            }
        }
        .formStyle(.grouped)
        .sheet(item: $sets.sheet) { sheet in
            switch sheet {
            case .add: AddSetSheet(sets: sets)
            case .custom(let set): CustomSetSheet(sets: sets, set: set)
            case .set(let set): SetSheet(sets: sets, id: set.id)
            }
        }
    }

    private var theirs: Greyed? { .theirs(sets.theirs) }

    /// When the set went in, and who says so; *Edit…* corrects the entry where this Mac may.
    private func lastChange(_ worn: PumpPart) -> some View {
        LabeledContent(L10n.t("Last Change")) {
            HStack {
                let day = SensorLifeRows.day(Date(timeIntervalSince1970: TimeInterval(worn.start)))
                Text(worn.by == .pump ? L10n.t("\(day) · from the pump") : day)
                if let last = sets.last {
                    Button(L10n.t("Edit…")) { sets.editChange(last) }
                        .accessibilityLabel(L10n.t("Edit Set Change"))
                }
            }
        }
    }
}

/// The set she wears: its name, *5 days left* with the graph's *Time Left* icon and colour, *Change it on Mon 21 Dec*, and
/// *Log Change…*; without a pump, what would be here.
private struct WornSetHeader: View {
    let sets: InfusionSetModel
    let needsPump: Greyed?
    @Environment(\.colorScheme) private var scheme

    /// The set drawn where none is known yet.
    private static let pictured = "minimed-extended"

    var body: some View {
        let worn = needsPump == nil ? sets.worn : nil
        let left = worn.flatMap(sets.left)
        let shown = worn == nil ? sets.mine.first?.id : worn?.type
        WornHeader(
            // one she wears that nobody can name: the card's own icon, never a guess
            picture: SetTypeLook.picture(shown, mine: sets.mine)
                ?? (worn == nil ? SetTypeLook.picture(Self.pictured, mine: []) : SetGlyph.image(64)),
            headline: worn == nil && shown == nil
                ? L10n.t("Your Infusion Set") : SetTypeLook.name(shown, mine: sets.mine),
            detail: due(worn, left)
        ) {
            if let left {
                WornState(
                    text: SetWords.sentence(SetWords.left(left)),
                    color: PumpPartLine.color(PumpDays.level(left), dark: scheme == .dark).map { Color(cgColor: $0) }
                ) { SetGlyph(side: 18, pod: worn?.look == .pod) }
            } else if needsPump != nil {
                WornState(text: L10n.t("The days it has left")) { SetGlyph(side: 18) }
            } else if worn == nil {
                WornState(L10n.t("No set change logged yet"))
            }
        } action: {
            Button(L10n.t("Log Change…"), action: sets.logChange)
                .greyed(needsPump ?? sets.logBlocked.map { Greyed(reason: $0) })
        }
        .opacity(needsPump == nil ? 1 : 0.45)
    }

    private func due(_ worn: PumpPart?, _ left: Int?) -> String? {
        guard let worn, let left, left != 0, let due = sets.due(worn) else { return nil }
        let day = SetChangeText.day(due)
        return left < 0 ? L10n.t("It was due on \(day)") : L10n.t("Change it on \(day)")
    }
}

/// No set added yet: what adding one is good for, and the way to it.
private struct NoSetsYet: View {
    let add: () -> Void

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: -14) {
                // "sets", not one of them: round, with its inserter, a pod
                ForEach(["minimed-quick-set", "minimed-extended", "omnipod-5"], id: \.self) {
                    SetPicture(id: $0, mine: [], size: 72)
                }
            }
            Text(L10n.t("No infusion sets yet")).font(.title2.weight(.semibold))
            Text(L10n.t("Sukrara counts the days of the ones you use.")).foregroundStyle(.secondary)
            Button(L10n.t("Add Infusion Set…"), action: add).padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
    }
}

/// *My Infusion Sets*: the ones she uses with their drawings, the one she wears marked *In Use*, + and − under them
/// (System Settings' lists). A double-click, Return or ⓘ opens one.
private struct MySetsList: View {
    let sets: InfusionSetModel
    let greyed: Greyed?
    @State private var selected: String?
    @Environment(\.undoManager) private var undo

    private static let row: CGFloat = 50

    var body: some View {
        let mine = sets.mine
        VStack(spacing: 0) {
            if !mine.isEmpty {
                List(mine, selection: $selected) { set in row(set, mine).tag(set.id) }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                    .scrollDisabled(true)
                    .frame(height: CGFloat(mine.count) * Self.row)
                    .contextMenu(forSelectionType: String.self) { ids in
                        if let id = ids.first {
                            Button(L10n.t("Details…")) { open(id) }
                            Button(L10n.t("Remove from My Sets"), role: .destructive) { remove(id) }
                        }
                    } primaryAction: { ids in
                        if let id = ids.first { open(id) }
                    }
                    .onDeleteCommand { if let selected { remove(selected) } }
                Divider()
            }
            HStack(spacing: 0) {
                bar("plus", L10n.t("Add Infusion Set…"), greyed) { sets.sheet = .add }
                Divider().frame(height: 16)
                bar(
                    "minus", L10n.t("Remove from My Sets"),
                    greyed ?? .unless(mine.contains { $0.id == selected }, L10n.t("Select a set first"))
                ) { if let selected { remove(selected) } }
                Spacer()
                if mine.isEmpty {
                    Text(L10n.t("The ones you use, from a list with pictures"))
                        .font(.callout).foregroundStyle(.secondary).opacity(greyed == nil ? 1 : 0.45)
                }
            }
            .padding(.top, mine.isEmpty ? 0 : 6)
        }
    }

    private func bar(_ symbol: String, _ label: String, _ why: Greyed?, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Image(systemName: symbol).frame(width: 26, height: 20).contentShape(.rect)
        }
        .buttonStyle(.borderless)
        .help(label)
        .accessibilityLabel(label)
        .greyed(why)
    }

    private func row(_ set: MySet, _ mine: [MySet]) -> some View {
        HStack(spacing: 10) {
            SetPicture(id: set.id, mine: mine, size: 38)
            VStack(alignment: .leading, spacing: 2) {
                Text(SetTypeLook.name(set.id, mine: mine))
                Text("\(PumpSets.set(set.id)?.brand ?? L10n.t("Custom set")) · \(SetTypeLook.days(set.days))")
                    .font(.callout).foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            if set.id == sets.worn?.type {
                CheckedMark(text: L10n.t("In Use"))
            }
            Button {
                open(set.id)
            } label: {
                Image(systemName: "info.circle").imageScale(.large)
            }
            .buttonStyle(.borderless)
            .help(L10n.t("Details…"))
            .accessibilityLabel(L10n.t("\(SetTypeLook.name(set.id, mine: mine)) details"))
        }
        .frame(height: Self.row - 8)
    }

    private func open(_ id: String) {
        guard let set = sets.mine.first(where: { $0.id == id }) else { return }
        sets.sheet = PumpSets.set(id) == nil ? .custom(set) : .set(set)
    }

    private func remove(_ id: String) {
        selected = nil
        Task { await sets.remove(id, undo: undo) }
    }
}
