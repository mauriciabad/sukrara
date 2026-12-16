// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SwiftUI

/// A set of the catalogue she uses: its drawing, how many days it lasts her (its maker's, or her own), what kind it is and
/// the pumps it fits. Its days count at once, also for the one she wears: the line under them says the day it is due then.
struct SetSheet: View {
    let sets: InfusionSetModel
    let id: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.undoManager) private var undo

    var body: some View {
        // it can leave her list from another window while the sheet is open
        if let known = PumpSets.set(id), let set = sets.mine.first(where: { $0.id == id }) {
            VStack(spacing: 0) {
                Form {
                    Section {
                        NumberSettingRow(
                            label: L10n.t("Days it lasts"), format: SettingsSpec.setDays,
                            value: Binding(
                                get: { Double(set.days) },
                                set: { v in
                                    let changed = MySet(id: id, days: Int(v.rounded()))
                                    Task { await sets.put(changed) }
                                }),
                            span: { days in
                                SetDays.under(
                                    Int(days.rounded()), maker: known.days, worn: sets.worn, id: id, sets: sets)
                            })
                        LabeledContent(L10n.t("Type")) { Text(SetWords.type(known.kind)) }
                        LabeledContent(L10n.t("Pumps it fits")) {
                            Text(SetWords.pumps(known.pumps)).multilineTextAlignment(.trailing)
                        }
                    } header: {
                        SheetPicture(
                            image: SetTypeLook.picture(id, mine: []), title: known.name, detail: known.brand)
                    }
                    RemoveSetSection {
                        Task { await sets.remove(id, undo: undo) }
                        dismiss()
                    }
                }
                .formStyle(.grouped)
                .scrollContentBackground(.hidden)
                DialogButtons(L10n.t("Done"), cancel: nil) { dismiss() }
                    .padding([.horizontal, .bottom], 20)
            }
            .frame(width: 460, height: 450)
        }
    }
}

/// The line under *Days it lasts*.
enum SetDays {
    /// What its maker says of it, then the day it is due while she wears it.
    @MainActor static func under(
        _ days: Int, maker: Int?, worn: PumpPart?, id: String?, sets: InfusionSetModel
    ) -> String {
        let maker =
            switch maker {
            case nil: L10n.t("Then it is time to change it")
            case days?: L10n.t("What its maker says. Change it if yours lasts less")
            case let d?: L10n.t("Its maker says \(SetTypeLook.days(d))")
            }
        guard let worn, let id, worn.type == id else { return maker }
        var set = worn
        set.lifeDays = days
        guard let due = sets.due(set) else { return maker }
        return maker + "\n" + L10n.t("The one you wear is due on \(SetChangeText.day(due))")
    }
}

/// *Remove from My Sets*, with what stays.
private struct RemoveSetSection: View {
    let remove: () -> Void

    var body: some View {
        Section {
            HStack {
                Text(L10n.t("The changes you logged with it stay")).foregroundStyle(.secondary)
                Spacer()
                Button(L10n.t("Remove from My Sets"), role: .destructive, action: remove)
            }
        }
    }
}

/// A set's drawing over its name, on top of its sheet.
private struct SheetPicture: View {
    let image: NSImage?
    let title: String
    let detail: String?

    var body: some View {
        VStack(spacing: 2) {
            WornPicture(image: image, side: 112)
            Text(title).font(.title2.weight(.semibold)).foregroundStyle(.primary)
            if let detail { Text(detail).font(.body).fontWeight(.regular).foregroundStyle(.secondary) }
        }
        .frame(maxWidth: .infinity)
        .padding(.bottom, 8)
    }
}

/// *Custom Set*: a set the list doesn't have, by its name, how many days it lasts and the drawing most like it. One she
/// added before (`set`) opens here too, to change or remove it.
struct CustomSetSheet: View {
    let sets: InfusionSetModel
    let set: MySet?
    /// Back to the list it was opened from.
    var cancel: (() -> Void)?
    @State private var name: String
    @State private var days: Double
    @State private var look: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.undoManager) private var undo

    init(sets: InfusionSetModel, set: MySet?, cancel: (() -> Void)? = nil) {
        self.sets = sets
        self.set = set
        self.cancel = cancel
        _name = State(initialValue: set?.name ?? "")
        _days = State(initialValue: Double(set?.days ?? Int(SettingsSpec.setDays.default)))
        _look = State(initialValue: set?.look ?? SetCatalog.customLooks[0])
    }

    private var trimmed: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        VStack(spacing: 0) {
            Form {
                Section {
                    LabeledContent(L10n.t("Name")) {
                        TextInput(
                            label: L10n.t("Name"),
                            text: Binding(get: { name }, set: { name = String($0.prefix(SetConfig.nameMax)) })
                        )
                        .frame(width: 240)
                    }
                    NumberSettingRow(
                        label: L10n.t("Days it lasts"), format: SettingsSpec.setDays, value: $days,
                        span: { d in
                            // what is typed here counts with *Save*
                            SetDays.under(
                                Int(d.rounded()), maker: nil, worn: set?.days == Int(d.rounded()) ? sets.worn : nil,
                                id: set?.id, sets: sets)
                        })
                } header: {
                    SheetPicture(image: SetTypeLook.picture(look: look), title: L10n.t("Custom Set"), detail: nil)
                }
                Section(L10n.t("Look")) { LookGrid(look: $look) }
                if let set {
                    RemoveSetSection {
                        Task { await sets.remove(set.id, undo: undo) }
                        dismiss()
                    }
                }
            }
            .formStyle(.grouped)
            .scrollContentBackground(.hidden)
            DialogButtons(
                L10n.t("Save"), greyed: .unless(!trimmed.isEmpty, L10n.t("Type a name")),
                cancel: { if let cancel { cancel() } else { dismiss() } }
            ) {
                let saved = MySet(
                    id: set?.id ?? PumpSets.newCustomId(), days: Int(days.rounded()), name: trimmed, look: look)
                Task { await sets.put(saved) }
                if let cancel { cancel() } else { dismiss() }
            }
            .padding([.horizontal, .bottom], 20)
        }
        .frame(width: 500, height: set == nil ? 530 : 600)
    }
}

/// The drawings a custom set can have, the chosen one outlined.
private struct LookGrid: View {
    @Binding var look: String

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 6), spacing: 8) {
            ForEach(SetCatalog.customLooks, id: \.self) { l in
                let on = l == look
                Button {
                    look = l
                    if !on { NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .default) }
                } label: {
                    WornPicture(image: SetTypeLook.picture(look: l), side: 48)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                        .background(
                            on ? AnyShapeStyle(.tint.opacity(0.15)) : AnyShapeStyle(.clear), in: .rect(cornerRadius: 8)
                        )
                        .overlay {
                            RoundedRectangle(cornerRadius: 8)
                                .strokeBorder(
                                    on ? AnyShapeStyle(.tint) : AnyShapeStyle(.separator), lineWidth: on ? 2 : 1)
                        }
                        .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SetWords.look(l))
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }
}

/// *Add Infusion Set*: the pump's sets first, then every other brand's, all in one list to search; a click adds one, another
/// takes it out. Ended ones only by the search. For one that isn't here, *Custom Set…*.
struct AddSetSheet: View {
    let sets: InfusionSetModel
    @State private var query: String
    @State private var custom = false
    @Environment(\.dismiss) private var dismiss

    init(sets: InfusionSetModel, query: String = "") {
        self.sets = sets
        _query = State(initialValue: query)
    }

    private struct Group: Identifiable {
        let title: String
        let sets: [CatalogSet]
        var id: String { title }
    }

    private var groups: [Group] {
        let model = sets.pumpModel
        let hers = PumpSets.forPump(model: model)
        let name = model.flatMap { SetCatalog.pumps[$0] }
        return (hers.isEmpty ? [] : [Group(title: L10n.t("For Your \(name ?? L10n.t("Pump"))"), sets: hers)])
            + PumpSets.brands(model: model).map { Group(title: $0.brand, sets: $0.sets) }
    }

    var body: some View {
        if custom {
            CustomSetSheet(sets: sets, set: nil) { custom = false }
        } else {
            list
        }
    }

    private var list: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 10) {
                Text(L10n.t("Add Infusion Set")).font(.title2.weight(.semibold)).accessibilityAddTraits(.isHeader)
                SearchInput(label: L10n.t("Search by name or brand"), text: $query)
            }
            .padding([.horizontal, .top], 20)
            Form {
                if query.trimmingCharacters(in: .whitespaces).isEmpty {
                    let hers = sets.mine.filter { PumpSets.isCustom($0.id) }
                    if !hers.isEmpty { Section(L10n.t("Custom Sets")) { ForEach(hers) { own($0) } } }
                    ForEach(groups) { group in
                        Section(group.title) { ForEach(group.sets) { row($0, brand: false) } }
                    }
                } else {
                    let found = PumpSets.search(query)
                    Section {
                        ForEach(found) { row($0, brand: true) }
                    } footer: {
                        if found.isEmpty { Text(L10n.t("No set matches “\(query)”")).formFooter() }
                    }
                }
            }
            .formStyle(.grouped)
            .scrollContentBackground(.hidden)
            DialogButtons(L10n.t("Done"), cancel: nil) {
                dismiss()
            } leading: {
                Button(L10n.t("Custom Set…")) { custom = true }
                    .help(L10n.t("If yours isn't here: its name, days and look"))
            }
            .padding([.horizontal, .bottom], 20)
            .padding(.top, 8)
        }
        .frame(width: 500, height: 620)
    }

    private func row(_ set: CatalogSet, brand: Bool) -> some View {
        let added = sets.mine.contains { $0.id == set.id }
        let kind = set.status == .ended ? L10n.t("no longer sold") : SetWords.kind(set.kind)
        return AddRow(
            id: set.id, mine: [], title: set.name,
            detail: ([brand ? set.brand : nil, SetTypeLook.days(set.days), kind].compactMap { $0 }).joined(
                separator: " · "), added: added
        ) { Task { await sets.toggle(set) } }
    }

    /// One of her custom sets: there already, until a click takes it out.
    private func own(_ set: MySet) -> some View {
        AddRow(id: set.id, mine: [set], title: set.name ?? "", detail: SetTypeLook.days(set.days), added: true) {
            Task { await sets.remove(set.id) }
        }
    }
}

/// "✓ Added", "✓ In Use" at a row's end.
struct CheckedMark: View {
    let text: String

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "checkmark").fontWeight(.semibold).accessibilityHidden(true)
            Text(text)
        }
        .font(.callout)
    }
}

/// A set in the list: its drawing, its name, its days and kind, and + or *Added*.
private struct AddRow: View {
    let id: String
    let mine: [MySet]
    let title: String
    let detail: String
    let added: Bool
    let tap: () -> Void

    var body: some View {
        Button {
            tap()
            NSHapticFeedbackManager.defaultPerformer.perform(
                added ? .alignment : .levelChange, performanceTime: .default)
        } label: {
            HStack(spacing: 12) {
                SetPicture(id: id, mine: mine, size: 40)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    Text(detail).font(.callout).foregroundStyle(.secondary)
                }
                Spacer(minLength: 8)
                if added {
                    CheckedMark(text: L10n.t("Added"))
                        .transition(.scale(scale: 0.8).combined(with: .opacity))
                } else {
                    Image(systemName: "plus.circle").imageScale(.large).foregroundStyle(.tint)
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .animation(.snappy, value: added)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(added ? .isSelected : [])
        .accessibilityHint(added ? L10n.t("Removes it from My Infusion Sets") : L10n.t("Adds it to My Infusion Sets"))
    }
}
