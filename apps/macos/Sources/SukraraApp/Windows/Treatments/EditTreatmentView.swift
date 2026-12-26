// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SwiftUI

/// Edit Treatment (a sheet over the Treatments window, for an entry this Mac wrote): its amount, or a note's text, and
/// when it happened: the time button unfolds the time as in Add Treatment, on the entry's own day, and any past day can be
/// picked. The same limits as Add Treatment; Save is off while nothing changed, the amount is outside them or the time is
/// later than now. Return saves, Escape folds the time, then cancels. A *Set changed* entry edits its note,
/// its time and, when she uses two or more set types, its type.
struct EditTreatmentView: View {
    let treatment: Treatment
    /// The new amount (0 for a note or a set change), note, time (epoch s) and a set change's type and length (nil =
    /// kept), waited for: false = this Mac couldn't store it, and the sheet says so with what was typed still in it.
    let save: (_ amount: Double, _ note: String, _ at: Int64, _ set: (type: String, days: Int?)?) async -> Bool
    let cancel: () -> Void
    var now: () -> Date = HeardClock.rightNow
    /// Her set types (a set change's picker shows with two or more) and her own type's length.
    var sets = SetChoice()
    @State private var text: String
    @State private var setType: String?
    /// The entry's own time, to the second, until another is picked.
    @State private var when: TreatmentForm.When
    @State private var timeOpen: Bool
    @State private var storing = false
    @State private var notSaved = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @FocusState private var focused: Treatment.Kind?

    init(
        treatment: Treatment, save: @escaping (Double, String, Int64, (type: String, days: Int?)?) async -> Bool,
        cancel: @escaping () -> Void, sets: SetChoice = SetChoice(),
        when: TreatmentForm.When.Pick? = nil, timeOpen: Bool = false
    ) {
        self.treatment = treatment
        self.save = save
        self.cancel = cancel
        self.sets = sets
        _text = State(initialValue: Self.text(of: treatment))
        _setType = State(initialValue: treatment.st)
        var own = TreatmentForm.When(own: treatment.t)
        if let when { own.pick = when }
        _when = State(initialValue: own)
        _timeOpen = State(initialValue: timeOpen)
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

    /// nil = later than now: no save.
    private var at: Int64? { when.resolve(now: Int64(now().timeIntervalSince1970)) }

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

    private var result: (amount: Double, note: String, at: Int64)? {
        guard let e = Self.edited(treatment, text: text), let at,
            e.amount != treatment.a || e.note != treatment.n || at != treatment.t || newSet != nil
        else { return nil }
        return (e.amount, e.note, at)
    }

    private var invalid: Bool {
        treatment.k != .note && treatment.k != .site
            && TreatmentForm.parse(text, grams: treatment.k == .carbs) == .invalid
    }

    /// Why Save can't be pressed, said by a click on it.
    private var greyed: Greyed? {
        .unless(!invalid, L10n.t("Insulin up to 100u, carbs up to 500g."))
            ?? .unless(Self.edited(treatment, text: text) != nil, L10n.t("Type an amount or a note"))
            ?? .unless(at != nil, L10n.t("Can't be in the future"))
            ?? .unless(result != nil, L10n.t("Nothing changed yet"))
    }

    var body: some View {
        // "20 min ago" and a time later than now follow the clock while the sheet is open
        TimelineView(.everyMinute) { _ in form(now()) }
            .padding(20)
            .frame(width: 380)
            .modifier(FollowsHeight())
            .animation(reduceMotion ? nil : .snappy, value: timeOpen)
            .onAppear { if !timeOpen { focused = field } }
            .onChange(of: focused) { _, field in if field != nil { timeOpen = false } }
    }

    private var field: Treatment.Kind { treatment.k == .site ? .note : treatment.k }

    private func fold() {
        timeOpen = false
        focused = field
    }

    private func form(_ now: Date) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text(L10n.t("Edit Treatment")).font(.title2.weight(.semibold))
                Spacer()
                WhenButton(when: when, now: now, open: timeOpen) {
                    if timeOpen {
                        fold()
                    } else {
                        focused = nil
                        timeOpen = true
                    }
                }
            }
            if timeOpen {
                WhenPicker(when: $when, now: now, done: fold, submit: commit)
                    .transition(WhenPicker.transition(reduceMotion: reduceMotion))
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
            if notSaved {
                Text(L10n.t("Treatment not saved. Try again.")).font(.callout).foregroundStyle(.red)
            }
            DialogButtons(
                L10n.t("Save"), greyed: greyed, escape: timeOpen ? { fold() } : nil, cancel: cancel, confirm: commit)
        }
    }

    private func commit() {
        if timeOpen { WhenPicker.endTyping() }
        guard !storing, let r = result else { return }
        let set = newSet
        storing = true
        notSaved = false
        Task {
            let stored = await save(r.amount, r.note, r.at, set)
            storing = false
            if stored {
                NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
            } else {
                notSaved = true
                AccessibilityNotification.Announcement(L10n.t("Treatment not saved. Try again.")).post()
            }
        }
    }
}
