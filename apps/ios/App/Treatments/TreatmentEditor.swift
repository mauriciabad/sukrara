// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// *Add Treatment* and *Edit Treatment*: a sheet as high as its rows, so that the glucose stays in sight. What the
/// fields keep, the limits and the entries they make are `TreatmentForm`'s, the same as every app's.
struct AmountsEditor: View {
    @Bindable var form: QuickForm
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var size
    @State private var readsPen = false
    @FocusState private var focus: Treatment.Kind?

    private var job: TreatmentJob { form.job }
    private var fields: TreatmentForm.Fields {
        get { form.amounts.fields }
        nonmutating set { form.amounts.fields = newValue }
    }

    var body: some View {
        NavigationStack {
            Form {
                if !amounts.isEmpty {
                    Section {
                        ForEach(amounts, id: \.self) { kind in
                            AmountRow(kind: kind, text: amount(kind), focus: $focus)
                        }
                    } footer: {
                        if let missing { Text(missing).foregroundStyle(.low) }
                    }
                }
                if !form.isEditing, model.doors.pens.lastScan != nil || Greyed.pens(model) == nil {
                    Section { ReadPenButton(isOn: $readsPen) }
                }
                Section {
                    WhenRows(moment: $form.amounts.moment, date: $form.amounts.date)
                    LabeledContent("Note") {
                        TextField("Optional", text: note)
                            .multilineTextAlignment(.trailing)
                            .focused($focus, equals: .note)
                            .submitLabel(.done)
                            .onSubmit { form.yes() }
                    }
                } footer: {
                    if amounts.isEmpty, let missing {
                        Text(missing).foregroundStyle(.low)
                    } else if let mutes {
                        Text(verbatim: mutes)
                    }
                }
            }
            .listSectionSpacing(14)
            .contentMargins(.top, 8, for: .scrollContent)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { QuickClose(form: form) { dismiss() } }
                if form.hasSides { ToolbarItem(placement: .principal) { QuickSides(form: form) } }
                ToolbarItem(placement: .confirmationAction) {
                    // never dimmed: pressed too early, it says what is missing
                    Button(role: .confirm) { form.yes() }.tint(.prominent)
                }
            }
        }
        .presentationDetents([size.isAccessibilitySize ? .large : .height(height)])
        // not the system's glass: a dose is typed here, and the graph behind it would show between the numbers
        .presentationBackground(Color(uiColor: .systemGroupedBackground))
        // a swipe down doesn't throw away what was typed; ✕ does
        .interactiveDismissDisabled(form.amounts.isTouched || hasOtherTime || form.otherHolds)
        .sensoryFeedback(.selection, trigger: form.amounts.moment)
        .problemAlert($form.problem)
        .readsPen($readsPen, carbs: fields.carbs) {
            // the page of the pen has logged the carbs too
            fields.carbs = ""
            if fields == TreatmentForm.Fields() { form.done(with: .treatment) }
        }
        .asksAboutPens($form.pens) { form.yes(knows: $0) }
        .takesFiles()
        .onAppear { focus = first }
    }

    private var title: LocalizedStringKey {
        switch job {
        case .add: "Add Treatment"
        case .edit(let entry): entry.k == .site ? "Set Change" : "Edit Treatment"
        }
    }

    /// The rows for an amount: a note and a set change have none.
    private var amounts: [Treatment.Kind] {
        guard case .edit(let entry) = job else { return [.rapid, .long, .carbs] }
        return entry.k == .note || entry.k == .site ? [] : [entry.k]
    }

    private var first: Treatment.Kind? {
        switch job {
        case .add(let focus): focus ?? .rapid
        // of a set change it is the time that gets corrected: no keyboard over it
        case .edit(let entry): entry.k == .site ? nil : entry.k
        }
    }

    /// Whether an edit has moved its entry; a new one's moment is quickly picked again.
    private var hasOtherTime: Bool {
        guard case .edit(let entry) = job else { return false }
        return form.amounts.when.resolve(now: Int64(model.now.timeIntervalSince1970)) != entry.t
    }

    /// The rows, their gaps and the bar at the ordinary text sizes.
    private var height: CGFloat {
        let rows = amounts.count + (form.amounts.moment == .custom ? 3 : 2)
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

    /// Why ✓ can't save, once it was pressed.
    private var missing: LocalizedStringKey? {
        if fields.hasInvalidAmount { return "Up to 100u of insulin and 500g of carbs" }
        guard form.wantsMore else { return nil }
        guard case .edit(let entry) = job else { return "Type an amount or a note" }
        return switch entry.k {
        case .rapid, .long, .carbs: "Type an amount"
        case .note: "Type a note"
        case .site: nil
        }
    }

    private var mutes: String? {
        let now = Int64(model.now.timeIntervalSince1970)
        guard !form.isEditing, let at = form.amounts.when.resolve(now: now) else { return nil }
        let kinds = (fields.entries ?? []).map(\.kind)
        return Words.mutes(
            rapid: kinds.contains(.rapid), carbs: kinds.contains(.carbs), at: at, now: now, rules: model.alerts.rules,
            mirroring: model.alerts.mirroring)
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
                    .accessibilityLabel(spoken)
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

    /// With the unit, which is only drawn.
    private var spoken: LocalizedStringKey {
        switch kind {
        case .long: "Long-acting insulin, units"
        case .carbs: "Carbs, grams"
        case .rapid, .note, .site: "Rapid insulin, units"
        }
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
                Text(verbatim: Self.ago(minutes)).tag(Moment.ago(minutes))
            }
            Divider()
            Text("Custom").tag(Moment.custom)
        }
        .pickerStyle(.menu)
        .onChange(of: moment) { old, new in
            // *Custom* starts at the moment that was picked
            guard new == .custom else { return }
            if case .ago(let minutes) = old { date = PhoneClock().now.addingTimeInterval(TimeInterval(-minutes * 60)) }
            if old == .now { date = PhoneClock().now }
        }
        if moment == .custom {
            DatePicker("Time", selection: $date, in: ...PhoneClock().now)
        }
    }

    /// "5 min ago", "Hace 5 min": a choice starts with a capital.
    private static func ago(_ minutes: Int) -> String {
        let text = String(localized: "\(Durations.text(minutes)) ago")
        return text.prefix(1).localizedUppercase + text.dropFirst()
    }
}
