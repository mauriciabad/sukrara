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
    /// Amounts with a time of their own (*5 de rápida ahora y 18 de lenta hace una hora*), said at their field; all others have the
    /// form's (`when`). Touching the form's time takes these away.
    public var times: [Treatment.Kind: TreatmentForm.When.Pick] = [:]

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
            return form
        }
        let whole = read(parts.joined(separator: " "), into: self).form
        guard whole.unclear != nil, parts.count > 1 else { return marked(whole) }
        var form = SaidForm(fields: fields, when: when), filled: Set<Treatment.Kind> = []
        form.times = times
        var odd: [Treatment.Kind: OddAmount] = [:]
        for part in parts {
            let (next, corrects) = read(part, into: form)
            let clear = next.unclear == nil || next.unclear?.why == .odd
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
        if form.when != when {
            form.filledTime = false
            form.times = [:]
        }
        form.when = when
        guard let kind else { return form }
        form.filled.remove(kind)
        form.odd[kind] = nil
        return form
    }

    /// What *Save* stores, each at its own time (epoch s), written now (`u`, epoch ms); nil = one of the times is later than now.
    public func treatments(now: Int64, u: Int64) -> [Treatment]? {
        guard let at = when.resolve(now: now) else { return nil }
        var entries = fields.treatments(at: at, u: u)
        for i in entries.indices {
            guard let own = times[entries[i].k] else { continue }
            guard let t = TreatmentForm.When(own).resolve(now: now) else { return nil }
            entries[i].t = t
        }
        return entries
    }

    /// `said` in the fields.
    private func with(_ said: Said, numbers: Locale) -> SaidForm {
        var form = SaidForm(fields: fields, when: when)
        form.times = times
        form.unclear = said.unclear
        let corrects = said.corrects
        // *no, 18 de lenta* after 18 of rapid was heard: the wrong one goes, or both would be saved
        for kind in said.removes { form.set(kind, "") }
        let kinds = Set(said.treatments.map(\.kind))
        for treatment in said.treatments {
            form.set(treatment.kind, AmountText.of(treatment.amount, locale: numbers))
            form.filled.insert(treatment.kind)
            form.odd[treatment.kind] = treatment.odd
        }
        // when it was isn't clear: the form keeps its time, and the sentence asks to look at it
        let said =
            said.unclear?.why == .time
            ? said.treatments.map { SaidTreatment(kind: $0.kind, amount: $0.amount) } : said.treatments
        // the form's own time is for all: the sentence sets it when it is about all that is in the form
        if said.contains(where: { $0.time != nil }), form.treatments.allSatisfy({ kinds.contains($0.kind) }) {
            form.when.pick = said.allSatisfy { $0.time != nil } ? said[0].time ?? .now : .now
            form.filledTime = form.when.pick != .now
        }
        let corrected = self.times.first { form.amount($0.key) == nil }?.value
        for treatment in said {
            if let time = treatment.time {
                form.times[treatment.kind] = time == form.when.pick ? nil : time
            } else if !corrects {
                form.times[treatment.kind] = nil
            } else if times[treatment.kind] == nil {
                form.times[treatment.kind] = corrected
            }
        }
        form.times = form.times.filter { form.amount($0.key) != nil }
        return form
    }

    /// The amounts in the form, which *no, eran 9* corrects.
    private var treatments: [SaidTreatment] {
        fields.amounts.compactMap { kind, amount in
            guard case .value(let value) = amount else { return nil }
            return SaidTreatment(kind: kind, amount: value, time: times[kind] ?? (when.pick == .now ? nil : when.pick))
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
