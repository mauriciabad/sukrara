// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// What the form is open for.
enum TreatmentJob: Identifiable, Hashable {
    /// `focus`: the field a pill asked for.
    case add(focus: Treatment.Kind?)
    case edit(Treatment)

    var id: String {
        switch self {
        case .add: "add"
        case .edit(let entry): entry.id
        }
    }
}

/// *When*'s menu.
enum Moment: Hashable {
    case now
    case ago(Int)
    case custom
}

/// *Add Treatment* and *Edit Treatment*: a sheet as high as its rows, so that the glucose stays in sight. What the
/// fields keep, the limits and the entries they make are `TreatmentForm`'s, the same as every app's.
struct TreatmentEditor: View {
    let job: TreatmentJob
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var size
    @State private var fields: TreatmentForm.Fields
    @State private var moment: Moment
    @State private var date: Date
    @State private var isSaving = false
    @State private var saved = 0
    /// ✓ was pressed with something missing.
    @State private var wantsMore = false
    @State private var problem: Problem?
    @FocusState private var focus: Treatment.Kind?

    init(job: TreatmentJob) {
        self.job = job
        switch job {
        case .add:
            fields = TreatmentForm.Fields()
            moment = .now
            date = .now
        case .edit(let entry):
            fields = TreatmentForm.Fields(entry, locale: AppLanguage.current.locale)
            moment = .custom
            date = Date(timeIntervalSince1970: TimeInterval(entry.t))
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(kinds, id: \.self) { kind in
                        if kind != .note { AmountRow(kind: kind, text: amount(kind), focus: $focus) }
                    }
                } footer: {
                    if let missing { Text(missing).foregroundStyle(.low) }
                }
                Section {
                    WhenRows(moment: $moment, date: $date)
                    LabeledContent("Note") {
                        TextField("Optional", text: note)
                            .multilineTextAlignment(.trailing)
                            .focused($focus, equals: .note)
                            .submitLabel(.done)
                            .onSubmit(save)
                    }
                } footer: {
                    if let mutes { Text(verbatim: mutes) }
                }
            }
            .listSectionSpacing(14)
            .contentMargins(.top, 8, for: .scrollContent)
            .navigationTitle(isEditing ? "Edit Treatment" : "Add Treatment")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    // never dimmed: pressed too early, it says what is missing
                    Button(role: .confirm, action: save).tint(.prominent)
                }
            }
        }
        .presentationDetents([size.isAccessibilitySize ? .large : .height(height)])
        // not the system's glass: a dose is typed here, and the graph behind it would show between the numbers
        .presentationBackground(Color(uiColor: .systemGroupedBackground))
        // a swipe down doesn't throw away what was typed; ✕ does
        .interactiveDismissDisabled(!isEditing && fields != TreatmentForm.Fields())
        .sensoryFeedback(.success, trigger: saved)
        .sensoryFeedback(.selection, trigger: moment)
        .problemAlert($problem)
        .onAppear { focus = first }
        .onChange(of: fields) { wantsMore = false }
    }

    private var isEditing: Bool { if case .edit = job { true } else { false } }

    private var kinds: [Treatment.Kind] {
        if case .edit(let entry) = job { [entry.k] } else { [.rapid, .long, .carbs] }
    }

    private var first: Treatment.Kind? {
        switch job {
        case .add(let focus): focus ?? .rapid
        case .edit(let entry): entry.k
        }
    }

    /// The rows, their gaps and the bar at the ordinary text sizes.
    private var height: CGFloat {
        let rows = kinds.filter { $0 != .note }.count + (moment == .custom ? 3 : 2)
        return 140 + CGFloat(rows) * 52
    }

    private func amount(_ kind: Treatment.Kind) -> Binding<String> {
        let path: WritableKeyPath<TreatmentForm.Fields, String> =
            switch kind {
            case .long: \.long
            case .carbs: \.carbs
            case .rapid, .note, .site: \.rapid
            }
        return Binding(
            get: { fields[keyPath: path] }, set: { fields[keyPath: path] = TreatmentForm.filterAmount($0) })
    }

    private var note: Binding<String> {
        Binding(get: { fields.note }, set: { fields.note = TreatmentForm.filterNote($0, old: fields.note) })
    }

    private var when: TreatmentForm.When {
        switch moment {
        case .now: return TreatmentForm.When(.now)
        case .ago(let minutes): return TreatmentForm.When(.ago(minutes))
        case .custom:
            let parts = Calendar.current.dateComponents([.hour, .minute], from: date)
            let pick = TreatmentForm.When.Pick.at(
                TreatmentForm.Day(date), minute: (parts.hour ?? 0) * 60 + (parts.minute ?? 0))
            guard case .edit(let entry) = job else { return TreatmentForm.When(pick) }
            var when = TreatmentForm.When(own: entry.t)
            when.pick = pick
            return when
        }
    }

    /// Why ✓ can't save, once it was pressed.
    private var missing: LocalizedStringKey? {
        if fields.hasInvalidAmount { return "Up to 100u of insulin and 500g of carbs" }
        return wantsMore ? "Type an amount or a note" : nil
    }

    private var mutes: String? {
        let now = Int64(model.now.timeIntervalSince1970)
        guard !isEditing, let at = when.resolve(now: now) else { return nil }
        let kinds = (fields.entries ?? []).map(\.kind)
        return Words.mutes(
            rapid: kinds.contains(.rapid), carbs: kinds.contains(.carbs), at: at, now: now, rules: model.alerts.rules,
            mirroring: model.alerts.mirroring)
    }

    private func save() {
        guard !isSaving else { return }
        guard let entries = fields.entries, !entries.isEmpty, isEditing ? hasOwnAmount(entries) : true,
            let at = when.resolve(now: Int64(model.now.timeIntervalSince1970))
        else {
            wantsMore = true
            return
        }
        isSaving = true
        Task {
            switch job {
            case .add: problem = await model.add(entries, at: at)
            case .edit(let old):
                var new = old
                new.t = at
                new.n = Treatment.truncated(fields.note.trimmingCharacters(in: .whitespacesAndNewlines))
                if let amount = entries.first(where: { $0.kind == old.k })?.amount { new.a = amount }
                problem = await model.edit(old, to: new)
            }
            isSaving = false
            guard problem == nil else { return }
            saved += 1
            dismiss()
        }
    }

    /// An edited dose without its amount isn't a change, and a note alone doesn't stand for it.
    private func hasOwnAmount(_ entries: [(kind: Treatment.Kind, amount: Double, note: String)]) -> Bool {
        guard case .edit(let old) = job else { return true }
        return old.k == .site || entries.contains { $0.kind == old.k }
    }
}

extension TreatmentForm.Fields {
    /// `entry` as it is typed in the form.
    init(_ entry: Treatment, locale: Locale) {
        self.init(note: entry.n)
        switch entry.k {
        case .rapid: rapid = AmountText.of(entry.a, locale: locale)
        case .long: long = AmountText.of(entry.a, locale: locale)
        case .carbs: carbs = AmountText.grams(entry.a)
        case .note, .site: break
        }
    }
}

/// A row for one amount: the mark, the name, the number at the end with its unit.
private struct AmountRow: View {
    let kind: Treatment.Kind
    @Binding var text: String
    var focus: FocusState<Treatment.Kind?>.Binding

    var body: some View {
        LabeledContent {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                TextField("0", text: $text)
                    .keyboardType(kind == .carbs ? .numberPad : .decimalPad)
                    .multilineTextAlignment(.trailing)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(.primary)
                    .focused(focus, equals: kind)
                    .accessibilityLabel(name)
                Text(verbatim: kind == .carbs ? "g" : "u").accessibilityHidden(true)
            }
        } label: {
            Label {
                Text(name)
            } icon: {
                KindMark(kind: kind)
            }
        }
        .contentShape(.rect)
        .onTapGesture { focus.wrappedValue = kind }
    }

    private var name: LocalizedStringKey {
        switch kind {
        case .long: "Long-Acting"
        case .carbs: "Carbs"
        case .rapid, .note, .site: "Rapid"
        }
    }
}

/// *When*: a menu of moments; *Custom* adds iOS's own date and time, never later than now.
private struct WhenRows: View {
    @Binding var moment: Moment
    @Binding var date: Date

    var body: some View {
        Picker("When", selection: $moment) {
            Text("Now").tag(Moment.now)
            ForEach(TreatmentForm.agoMinutes, id: \.self) { minutes in
                Text("\(minutes) min ago").tag(Moment.ago(minutes))
            }
            Divider()
            Text("Custom").tag(Moment.custom)
        }
        .pickerStyle(.menu)
        .onChange(of: moment) { old, new in
            // *Custom* starts at the moment that was picked
            guard new == .custom else { return }
            if case .ago(let minutes) = old { date = .now.addingTimeInterval(TimeInterval(-minutes * 60)) }
            if old == .now { date = .now }
        }
        if moment == .custom {
            DatePicker("Time", selection: $date, in: ...Date.now)
        }
    }
}
