// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SwiftUI

/// Edit Treatment (a sheet over the Treatments window, for an entry this Mac wrote): its amount, or a note's text, and
/// *When?* (the entry's own time until another is picked). The same limits as Add Treatment; Save is off while
/// nothing changed or the amount is outside them. Return saves, Escape cancels. A *Set changed* entry edits its note,
/// its time and, when she uses two or more set types, its type.
struct EditTreatmentView: View {
    let treatment: Treatment
    /// The new amount (0 for a note or a set change), note, time (epoch s) and a set change's type and length (nil =
    /// kept).
    let save: (_ amount: Double, _ note: String, _ at: Int64, _ set: (type: String, days: Int?)?) -> Void
    let cancel: () -> Void
    var now: () -> Date = Date.init
    /// Her set types (a set change's picker shows with two or more) and her own type's length.
    var sets = SetChoice()
    @State private var text: String
    @State private var setType: String?
    /// nil = the entry's own time.
    @State private var when: TreatmentForm.When?
    /// Moved to *Now* or *Minutes ago*: from then on a picked time is today's or yesterday's, like a new entry's.
    @State private var moved = false
    @State private var pickTime = false
    @FocusState private var focused: Treatment.Kind?

    init(
        treatment: Treatment, save: @escaping (Double, String, Int64, (type: String, days: Int?)?) -> Void,
        cancel: @escaping () -> Void, sets: SetChoice = SetChoice()
    ) {
        self.treatment = treatment
        self.save = save
        self.cancel = cancel
        self.sets = sets
        _text = State(initialValue: Self.text(of: treatment))
        _setType = State(initialValue: treatment.st)
    }

    /// What the field starts with: the amount as the rows write it ("4.5"), or the note.
    static func text(of t: Treatment) -> String { t.k == .note || t.k == .site ? t.n : TreatmentsView.amount(t.a) }

    /// The edit as typed: (amount, note), or nil when it can't be saved (an amount outside the limits, an empty note).
    static func edited(_ t: Treatment, text: String) -> (amount: Double, note: String)? {
        if t.k == .site { return (0, Treatment.truncated(text.trimmingCharacters(in: .whitespacesAndNewlines))) }
        if t.k == .note {
            let n = text.trimmingCharacters(in: .whitespacesAndNewlines)
            return n.isEmpty ? nil : (0, Treatment.truncated(n))
        }
        guard case .value(let a) = TreatmentForm.parse(text, grams: t.k == .carbs) else { return nil }
        return (a, t.n)
    }

    private var at: Int64 { when?.resolve(now: Int64(now().timeIntervalSince1970)) ?? treatment.t }

    /// The set change's new type and length (nil = unchanged).
    private var newSet: (type: String, days: Int?)? {
        guard treatment.k == .site, let setType, setType != treatment.st else { return nil }
        return (setType, sets.days(setType))
    }

    /// Her sets, and the one it was logged with also after she stopped using it.
    private var setIds: [String] {
        let hers = sets.sets.map(\.id)
        return [treatment.st].compactMap { $0 }.filter { !hers.contains($0) } + hers
    }

    private var result: (amount: Double, note: String)? {
        guard let e = Self.edited(treatment, text: text),
            e.amount != treatment.a || e.note != treatment.n || at != treatment.t || newSet != nil
        else { return nil }
        return e
    }

    private var invalid: Bool {
        treatment.k != .note && treatment.k != .site
            && TreatmentForm.parse(text, grams: treatment.k == .carbs) == .invalid
    }

    /// The chip: the entry's day and time ("Today 14:05", "Monday 26 Oct 14:05") until another time is picked.
    private var whenLabel: String { AddTreatmentView.whenLabel(when ?? .at(treatment.t), now: now()) }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text(L10n.t("Edit Treatment")).font(.title2.weight(.semibold))
                Spacer()
                Button {
                    pickTime = true
                } label: {
                    Label(whenLabel, systemImage: "clock")
                }
                .buttonStyle(.bordered)
                .buttonBorderShape(.capsule)
                .help(L10n.t("When it happened"))
                .accessibilityLabel(L10n.t("When: \(whenLabel)"))
                .popover(isPresented: $pickTime, arrowEdge: .bottom) {
                    WhenPicker(when: when ?? .at(treatment.t), own: moved ? nil : treatment.t) { picked in
                        if let picked { pick(picked) }
                        pickTime = false
                    }
                }
            }
            VStack(alignment: .leading, spacing: 4) {
                KindLabel(kind: treatment.k)
                if treatment.k == .site, setIds.count > 1 {
                    Picker(L10n.t("Infusion set"), selection: $setType) {
                        ForEach(setIds, id: \.self) {
                            Text(SetTypeLook.name($0, mine: sets.sets)).tag(String?.some($0))
                        }
                    }
                }
                if treatment.k == .note || treatment.k == .site {
                    TextInput(
                        label: L10n.t("Note"),
                        text: Binding(get: { text }, set: { text = TreatmentForm.filterNote($0, old: text) })
                    )
                    .focused($focused, equals: .note)
                    .onSubmit(commit)
                } else {
                    AmountField(kind: treatment.k, text: $text, invalid: invalid, submit: commit, focus: $focused)
                }
            }
            if invalid {
                Text(L10n.t("Insulin up to 100u, carbs up to 500g.")).font(.callout).foregroundStyle(.red)
            }
            DialogButtons(
                L10n.t("Save"),
                greyed: .unless(
                    result != nil, invalid ? L10n.t("The amount is over the limit") : L10n.t("Type an amount")),
                cancel: cancel, confirm: commit)
        }
        .padding(20)
        .frame(width: 360)
        .fixedSize(horizontal: false, vertical: true)
        .onAppear { focused = treatment.k == .site ? .note : treatment.k }
    }

    private func pick(_ picked: TreatmentForm.When) {
        if case .at(let t) = picked {
            when = t == treatment.t ? nil : picked
        } else {
            when = picked
            moved = true
        }
    }

    private func commit() {
        guard let r = result else { return }
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
        save(r.amount, r.note, at, newSet)
    }
}
