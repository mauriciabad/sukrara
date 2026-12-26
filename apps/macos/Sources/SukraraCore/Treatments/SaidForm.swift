// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The Add Treatment form after a sentence (*18 de lenta y 4 de rápida hace 20 minutos*), the same on the Mac and the
/// iPhone: what was understood goes into its fields, the rest of the form stays as it was. Nothing is saved: *Save* is a
/// press, on what the person sees.
public struct SaidForm: Equatable, Sendable {
    public var fields: TreatmentForm.Fields
    public var when: TreatmentForm.When
    /// The fields the sentence filled in.
    public var filled: Set<Treatment.Kind> = []
    /// It filled in the time too.
    public var filledTime = false
    /// Amounts this person doesn't usually log, to be marked at their field.
    public var odd: [Treatment.Kind: OddAmount] = [:]
    /// What wasn't understood, or isn't clear; nil = nothing.
    public var unclear: Unclear?
    /// Said with another time than the one filled in: the form has one time, so these stay out of it and it says so.
    public var otherTime: [SaidTreatment] = []

    public init(fields: TreatmentForm.Fields = .init(), when: TreatmentForm.When = .init()) {
        self.fields = fields
        self.when = when
    }

    /// This form with `parts` read into it, always from the form as it was before they were said: a word that the
    /// recogniser changes its mind about leaves nothing behind. `parts`: what was said, cut at its pauses. All of it is
    /// one sentence when it is clear as one; else each pause ends a sentence, as in *18 de lenta y 4 de rápida* … *ay
    /// perdón, 9 de rápida*, if all of them are clear that way.
    public func saying(
        _ parts: [String], language: String, now: Date = .now, zone: TimeZone = .current,
        usual: UsualAmounts = UsualAmounts(), numbers: Locale = .current
    ) -> SaidForm {
        func read(_ text: String, into form: SaidForm) -> (form: SaidForm, corrects: Bool) {
            let said = TreatmentSentence.read(
                text, language: language, now: now, zone: zone, usual: usual, before: form.treatments)
            return (form.with(said, numbers: numbers), said.corrects)
        }
        // what was marked before stays so, while its amount does
        func marked(_ form: SaidForm) -> SaidForm {
            var form = form
            for kind in self.filled.subtracting(form.filled) where form.amount(kind) == amount(kind) {
                form.filled.insert(kind)
                form.odd[kind] = self.odd[kind]
            }
            form.filledTime = form.filledTime || filledTime && form.when == when
            form.otherTime = otherTime.filter { !form.filled.contains($0.kind) } + form.otherTime
            return form
        }
        let whole = read(parts.joined(separator: " "), into: self).form
        guard whole.unclear != nil, parts.count > 1 else { return marked(whole) }
        var form = SaidForm(fields: fields, when: when), filled: Set<Treatment.Kind> = []
        var odd: [Treatment.Kind: OddAmount] = [:]
        for part in parts {
            let (next, corrects) = read(part, into: form)
            let clear = (next.unclear == nil || next.unclear?.why == .odd) && next.otherTime.isEmpty
            // an amount said again without a *no*: both of them, or the last?
            guard clear, corrects || filled.isDisjoint(with: next.filled) else { return marked(whole) }
            form = next
            filled.formUnion(next.filled)
            for kind in next.filled { odd[kind] = next.odd[kind] }
        }
        form.filled = filled.filter { form.amount($0) != nil }
        form.odd = odd.filter { form.filled.contains($0.key) }
        form.unclear = form.odd.isEmpty ? nil : Unclear(why: .odd)
        form.filledTime = form.when != when
        return marked(form)
    }

    /// The form as it is on screen after `kind` (nil: the time or the note) was typed in by hand: only its mark goes.
    public func typed(_ kind: Treatment.Kind?, fields: TreatmentForm.Fields, when: TreatmentForm.When) -> SaidForm {
        var form = self
        form.fields = fields
        if form.when != when { form.filledTime = false }
        form.when = when
        guard let kind else { return form }
        form.filled.remove(kind)
        form.odd[kind] = nil
        return form
    }

    /// Once this form is saved: a new one with what was said with another time; nil = nothing was.
    public func afterSaving(numbers: Locale = .current) -> SaidForm? {
        guard let first = otherTime.first else { return nil }
        var form = SaidForm()
        form.fill(otherTime, numbers)
        form.when.pick = first.time ?? .now
        form.filledTime = first.time != nil
        return form
    }

    /// `said` in the fields.
    private func with(_ said: Said, numbers: Locale) -> SaidForm {
        var form = SaidForm(fields: fields, when: when)
        form.unclear = said.unclear
        // *no, 18 de lenta* after 18 of rapid was heard: the wrong one goes, or both would be saved
        for kind in said.removes { form.set(kind, "") }
        guard let first = said.treatments.first else { return form }
        // when it was isn't clear: the form keeps its own time, and the sentence asks to look at it
        let unclear = said.unclear?.why == .time
        // no time said: it is the form's, unless another one of the sentence has its own
        let timed = !unclear && said.treatments.contains { $0.time != nil }
        form.fill(said.treatments, numbers, anyTime: unclear)
        if timed { form.when.pick = first.time ?? .now }
        form.filledTime = first.time != nil && !unclear
        return form
    }

    /// Those with the first one's time go into the fields, the others are left out.
    private mutating func fill(_ treatments: [SaidTreatment], _ numbers: Locale, anyTime: Bool = false) {
        for treatment in treatments {
            guard anyTime || treatment.time == treatments[0].time else {
                otherTime.append(treatment)
                continue
            }
            set(treatment.kind, AmountText.of(treatment.amount, locale: numbers))
            filled.insert(treatment.kind)
            odd[treatment.kind] = treatment.odd
        }
    }

    /// The amounts in the form, which *no, eran 9* corrects.
    private var treatments: [SaidTreatment] {
        fields.amounts.compactMap { kind, amount in
            guard case .value(let value) = amount else { return nil }
            return SaidTreatment(kind: kind, amount: value, time: when.pick == .now ? nil : when.pick)
        }
    }

    private func amount(_ kind: Treatment.Kind) -> Double? { treatments.first { $0.kind == kind }?.amount }

    private mutating func set(_ kind: Treatment.Kind, _ text: String) {
        switch kind {
        case .rapid: fields.rapid = text
        case .long: fields.long = text
        case .carbs: fields.carbs = text
        case .note, .site: break
        }
    }
}
