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

    var body: some View {
        if case .edit(let entry) = job, entry.k == .site {
            SetChangeSheet(entry: entry)
        } else if case .add = job, let care = model.pumpCare, care.offersSet {
            QuickSheet(job: job, care: care, model: model)
        } else {
            AmountsSheet(job: job)
        }
    }
}

private struct AmountsSheet: View {
    let job: TreatmentJob
    @State private var typed: AmountsEditor.Typed

    init(job: TreatmentJob) {
        self.job = job
        typed = AmountsEditor.Typed(job)
    }

    var body: some View { AmountsEditor(job: job, typed: $typed, sides: nil) }
}

/// Both sides, each with what was typed on it.
private struct QuickSheet: View {
    let job: TreatmentJob
    /// The change logged a moment ago, to correct it and never to log it twice; nil = a new one.
    private let entry: Treatment?
    /// A new reservoir nobody answered about: a new change starts at its time.
    private let reservoir: Int64?
    @State private var amounts: AmountsEditor.Typed
    @State private var set: SetChangeForm.Typed
    @State private var side: QuickSide

    init(job: TreatmentJob, care: PumpCare, model: AppModel) {
        self.job = job
        let logged = care.correcting.flatMap { model.lock($0) == nil ? $0 : nil }
        entry = logged
        reservoir = logged == nil ? care.refill : nil
        amounts = AmountsEditor.Typed(job)
        set = SetChangeForm.Typed(logged, at: logged == nil ? care.refill : nil)
        let isLow = model.readings.last.map { Double($0.mgdl) < model.alerts.rules[.low].threshold } ?? false
        var isForTreatment: Bool { if case .add(let focus) = job { focus != nil } else { true } }
        side = PumpSets.opens(
            refill: care.refill != nil, correcting: logged != nil, low: isLow, ringing: !model.ringing.isEmpty,
            treatment: isForTreatment)
    }

    var body: some View {
        switch side {
        case .treatment:
            AmountsEditor(job: job, typed: $amounts, sides: QuickSides(side: $side, otherHolds: set.isTouched))
        case .set:
            SetChangeForm(
                entry: entry, reservoir: reservoir, typed: $set,
                sides: QuickSides(side: $side, otherHolds: amounts.isTouched))
        }
    }
}

/// *Treatment* or *Set*, in the title's place.
struct QuickSides: View {
    @Binding var side: QuickSide
    /// The other side still holds something that isn't saved.
    let otherHolds: Bool
    @Environment(AppModel.self) private var model

    var body: some View {
        Picker(selection: $side) {
            Text(.pump("Treatment")).tag(QuickSide.treatment)
            Text(verbatim: PumpText.set(model.pumpCare)).tag(QuickSide.set)
        } label: {
            Text(.pump("What to Log"))
        }
        .pickerStyle(.segmented)
        .fixedSize()
    }

    /// The side that shows is saved; false = nothing is left on the other one.
    func next() -> Bool {
        guard otherHolds else { return false }
        side = side == .set ? .treatment : .set
        return true
    }
}

/// *Log Change…* and *Last Change* on the set's page, and a set change of the log.
struct SetChangeSheet: View {
    let entry: Treatment?
    @State private var typed: SetChangeForm.Typed

    init(entry: Treatment? = nil) {
        self.entry = entry
        typed = SetChangeForm.Typed(entry, at: nil)
    }

    var body: some View { SetChangeForm(entry: entry, reservoir: nil, typed: $typed, sides: nil) }
}

/// A set change, new or corrected: when, which set, where it went in.
struct SetChangeForm: View {
    struct Typed: Equatable {
        /// nil = now, as of the tap on the check mark.
        var at: Date?
        var type: String?
        var note: String
        private let opened: [String?]

        /// `reservoir`: the time of a new one, which a new change starts at; it is not theirs, so nothing was touched yet.
        init(_ entry: Treatment?, at reservoir: Int64?) {
            at = (entry?.t ?? reservoir).map { Date(timeIntervalSince1970: TimeInterval($0)) }
            (type, note) = (entry?.st, entry?.n ?? "")
            opened = [at.map { "\($0.timeIntervalSince1970)" }, type, note]
        }

        var isTouched: Bool { opened != [at.map { "\($0.timeIntervalSince1970)" }, type, note] }
    }

    let entry: Treatment?
    let reservoir: Int64?
    @Binding var typed: Typed
    let sides: QuickSides?
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var isSaving = false
    @State private var saved = 0
    @State private var problem: Problem?

    var body: some View {
        NavigationStack {
            Form {
                if let care = model.pumpCare {
                    let set = chosen(care)
                    whenRows(care, set)
                    sets(care, set)
                    Section {
                        TextField(text: note) { Text(.pump("Note, such as where it went in")) }.submitLabel(.done)
                    }
                    if let entry {
                        Section {
                            Button(role: .destructive) {
                                run { await model.delete(entry) }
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
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                if let sides { ToolbarItem(placement: .principal) { sides } }
                ToolbarItem(placement: .confirmationAction) { Button(role: .confirm, action: save).tint(.prominent) }
            }
        }
        .presentationBackground(Color(uiColor: .systemGroupedBackground))
        .interactiveDismissDisabled(typed.isTouched || sides?.otherHolds == true)
        .sensoryFeedback(.selection, trigger: typed.type)
        .sensoryFeedback(.success, trigger: saved)
        .problemAlert($problem)
        .takesFiles()
    }

    /// The set picked, else the one that goes in next.
    private func chosen(_ care: PumpCare) -> String? { typed.type ?? (entry == nil ? care.choice.next : nil) }

    /// The same set keeps the days it was logged with.
    private func days(_ care: PumpCare, _ set: String?) -> Int? {
        set == entry?.st ? entry?.sd ?? care.choice.days(set) : care.choice.days(set)
    }

    private var note: Binding<String> {
        Binding(get: { typed.note }, set: { typed.note = TreatmentForm.filterNote($0, old: typed.note) })
    }

    private func whenRows(_ care: PumpCare, _ set: String?) -> some View {
        Section {
            DatePicker(
                selection: Binding {
                    typed.at ?? .now
                } set: {
                    typed.at = $0
                }, in: ...Date.now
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
                if let reservoir, typed.at == Date(timeIntervalSince1970: TimeInterval(reservoir)) {
                    Text(.pump("With the new reservoir at \(PumpText.time(reservoir))"))
                } else if let entry, sides != nil {
                    // so that the same change isn't logged twice
                    Text(.pump("Logged at \(PumpText.time(entry.t)). Change it here, or delete it."))
                }
                if let days = days(care, set) {
                    let start = Int64((typed.at ?? .now).timeIntervalSince1970)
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
                            Text(verbatim: SetTypeLook.days(one.days)).font(.subheadline).foregroundStyle(.secondary)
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
        guard let st = entry?.st, let days = days(care, st) else { return sets }
        guard let i = sets.firstIndex(where: { $0.id == st }) else { return [MySet(id: st, days: days)] + sets }
        var own = sets
        own[i].days = days
        return own
    }

    private func save() {
        guard let care = model.pumpCare else { return }
        // nothing changed: there is nothing to store
        if entry != nil, !typed.isTouched { return close() }
        let set = chosen(care)
        var new = care.change(
            at: typed.at.map { Int64($0.timeIntervalSince1970) }, set: set, days: days(care, set))
        new.n = Treatment.truncated(typed.note.trimmingCharacters(in: .whitespacesAndNewlines))
        if var same = entry {
            (same.t, same.st, same.sd, same.n) = (new.t, set, new.sd, new.n)
            new = same
        }
        run { await model.log(set: new, instead: entry) }
    }

    private func run(_ ask: @escaping () async -> Problem?) {
        guard !isSaving else { return }
        isSaving = true
        Task {
            problem = await ask()
            isSaving = false
            guard problem == nil else { return }
            saved += 1
            close()
        }
    }

    /// This side is saved: the treatment's is next while it still holds something.
    private func close() { if sides?.next() != true { dismiss() } }
}
