// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// What **+** and *Edit* open. For a person with a pump it has two sides, a treatment and their infusion set (#315); for everybody
/// else, and for an entry of the log, it is one form.
struct TreatmentEditor: View {
    let job: TreatmentJob
    @Environment(AppModel.self) private var model

    // one sheet whatever is known of a pump: with another in its place all that was typed would be gone
    var body: some View { QuickSheet(QuickForm.of(job, model)) }
}

/// *Log Change…* and *Last Change* on the set's page, and a set change of the log.
struct SetChangeSheet: View {
    let entry: Treatment?
    @Environment(AppModel.self) private var model

    init(entry: Treatment? = nil) { self.entry = entry }

    var body: some View { QuickSheet(QuickForm(set: entry, model: model)) }
}

/// The side that shows of a form, until all that was typed is saved.
private struct QuickSheet: View {
    @State private var form: QuickForm
    @Environment(\.dismiss) private var dismiss

    init(_ form: QuickForm) { self.form = form }

    var body: some View {
        Group {
            switch form.side {
            case .treatment: AmountsEditor(form: form)
            case .set: SetChangeForm(form: form)
            }
        }
        .sensoryFeedback(.success, trigger: form.saved)
        .onChange(of: form.isOver) { if form.isOver { dismiss() } }
    }
}

/// *Treatment* or *Set*, in the title's place.
struct QuickSides: View {
    @Bindable var form: QuickForm
    @Environment(AppModel.self) private var model

    var body: some View {
        Picker(selection: $form.side) {
            Text(.pump("Treatment")).tag(QuickSide.treatment)
            Text(verbatim: PumpText.set(model.pumpCare)).tag(QuickSide.set)
        } label: {
            Text(.pump("What to Log"))
        }
        .pickerStyle(.segmented)
        .fixedSize()
    }
}

/// ✕, and the question before it when the side that doesn't show holds something.
struct QuickClose: View {
    @Bindable var form: QuickForm
    let dismiss: () -> Void

    var body: some View {
        Button(role: .cancel) { form.close(dismiss) }
            .confirmationDialog(
                Text(verbatim: PumpText.unsaved(form.unseen)), isPresented: $form.asksToClose, titleVisibility: .visible
            ) {
                Button(role: .destructive, action: dismiss) { Text(.pump("Discard")) }
                Button {
                    form.turn()
                } label: {
                    Text(.pump("Keep Editing"))
                }
            }
    }
}

/// A set change, new or corrected: when, which set, where it went in.
struct SetChangeForm: View {
    @Bindable var form: QuickForm
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    private var entry: Treatment? { form.start.entry }
    private var typed: TypedSet {
        get { form.set }
        nonmutating set { form.set = newValue }
    }

    var body: some View {
        NavigationStack {
            Form {
                if let care = model.pumpCare {
                    let set = form.chosen(care)
                    whenRows(care, set)
                    sets(care, set)
                    Section {
                        TextField(text: note) { Text(.pump("Note, such as where it went in")) }.submitLabel(.done)
                    }
                    if let entry {
                        Section {
                            Button(role: .destructive) {
                                form.delete(entry)
                            } label: {
                                Text(.pump("Delete Set Change"))
                            }
                        }
                    }
                }
            }
            .navigationTitle(Text(entry == nil ? .pump("Log Set Change") : .pump("Edit Set Change")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { QuickClose(form: form) { dismiss() } }
                if form.hasSides { ToolbarItem(placement: .principal) { QuickSides(form: form) } }
                ToolbarItem(placement: .confirmationAction) { Button(role: .confirm) { form.yes() }.tint(.prominent) }
            }
        }
        .presentationBackground(Color(uiColor: .systemGroupedBackground))
        .interactiveDismissDisabled(typed.isTouched || form.otherHolds)
        .sensoryFeedback(.selection, trigger: typed.type)
        .problemAlert($form.problem)
        .takesFiles()
    }

    private var note: Binding<String> {
        Binding(get: { typed.note }, set: { typed.note = TreatmentForm.filterNote($0, old: typed.note) })
    }

    private func whenRows(_ care: PumpCare, _ set: String?) -> some View {
        Section {
            DatePicker(
                selection: Binding {
                    typed.at ?? PhoneClock().now
                } set: {
                    typed.at = $0
                }, in: ...PhoneClock().now
            ) {
                Text(.pump("When"))
            }
            if typed.at != nil, entry == nil {
                Button {
                    typed.at = nil
                } label: {
                    Text(.pump("Now"))
                }
            }
        } footer: {
            VStack(alignment: .leading, spacing: 4) {
                if let reservoir = form.start.reservoir,
                    typed.at == Date(timeIntervalSince1970: TimeInterval(reservoir))
                {
                    Text(.pump("With the new reservoir at \(PumpText.time(reservoir))"))
                } else if let entry, form.hasSides {
                    // so that the same change isn't logged twice
                    Text(
                        verbatim: String(
                            localized: .pump("Logged at \(PumpText.time(entry.t)). Change it here, or delete it.")
                        ).oneStop)
                }
                if let days = form.days(care, set) {
                    let start = Int64((typed.at ?? PhoneClock().now).timeIntervalSince1970)
                    Text(.pump("Next change: \(PumpText.day(care.due(start, days: days)))"))
                }
            }
        }
    }

    private func sets(_ care: PumpCare, _ set: String?) -> some View {
        Section {
            ForEach(options(care)) { one in
                Button {
                    typed.type = one.id
                } label: {
                    HStack(spacing: 12) {
                        SetPicture(id: one.id, mine: care.sets)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: SetTypeLook.name(one.id, mine: care.sets)).foregroundStyle(Color.primary)
                            Text(verbatim: SetTypeLook.days(one.days)).font(.subheadline)
                                .foregroundStyle(Color.secondary)
                        }
                        Spacer()
                        if one.id == set { Image(systemName: "checkmark").fontWeight(.semibold) }
                    }
                }
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(one.id == set ? .isSelected : [])
            }
            if !care.now.isTheirs, !care.now.isLinked {
                NavigationLink {
                    AddSetPage()
                } label: {
                    Text(.pump("Add Infusion Set"))
                }
            }
        } header: {
            Text(.pump("Set"))
        } footer: {
            if care.choice.sets.isEmpty {
                Text(.pump("Without a set Sukrara can’t say when the next change is due."))
            }
        }
    }

    /// Their sets, and the logged change's own with its days, also once it left their list.
    private func options(_ care: PumpCare) -> [MySet] {
        let sets = care.choice.sets
        guard let st = entry?.st, let days = form.days(care, st) else { return sets }
        guard let i = sets.firstIndex(where: { $0.id == st }) else { return [MySet(id: st, days: days)] + sets }
        var own = sets
        own[i].days = days
        return own
    }
}
