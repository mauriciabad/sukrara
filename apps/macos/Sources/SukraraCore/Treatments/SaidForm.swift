// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The Add Treatment form after a sentence (*18 de lenta y 4 de rápida hace 20 minutos*), the same on the Mac and the
/// iPhone: its treatments go into the fields, the rest of the form stays as it was. A sentence that isn't understood as a whole
/// fills in nothing. Nothing is saved: *Save* is a press, on what the person sees.
public struct SaidForm: Equatable, Sendable {
    public var fields: TreatmentForm.Fields
    public var when: TreatmentForm.When
    /// The fields the sentence filled in.
    public var filled: Set<Treatment.Kind> = []
    /// It filled in the time too.
    public var filledTime = false
    /// The fields the sentence emptied (*quita la rápida*, *no, 18 de lenta* over 18 of rapid).
    public var removed: Set<Treatment.Kind> = []
    /// Amounts this person doesn't usually log, to be marked at their field.
    public var odd: [Treatment.Kind: OddAmount] = [:]
    /// The amount said last, which is what a sentence cut off in the middle has only half of (*lenta 20* of 22).
    public private(set) var last: Treatment.Kind?
    /// Amounts that may not be whole (`cutOff`), to be marked like `odd`.
    public private(set) var cut: Set<Treatment.Kind> = []
    /// Why nothing was filled in; nil = it was understood, `.odd` = it was, and is to be looked at (`odd`).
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
    /// one sentence, or one and its corrections, each after a pause: *18 de lenta y 4 de rápida* … *ay perdón, 9 de rápida*. Anything
    /// else said after a pause may be about what came before it (*hace una hora*), so it asks.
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
                if cut.contains(kind) { form.cut.insert(kind) }
            }
            form.filledTime = form.filledTime || filledTime && form.when == when
            return form
        }
        let whole = read(parts.joined(separator: " "), into: self).form
        guard whole.unclear != nil, parts.count > 1 else { return marked(whole) }
        var form = SaidForm(fields: fields, when: when), filled: Set<Treatment.Kind> = [], removed = filled
        form.times = times
        form.filledTime = filledTime
        var odd: [Treatment.Kind: OddAmount] = [:]
        for (i, part) in parts.enumerated() {
            let (next, corrects) = read(part, into: form)
            guard next.isUnderstood, i == 0 || corrects else { return marked(whole) }
            removed.formUnion(next.removed)
            // a time that was said stays one through a correction
            let isSaid = next.filledTime || form.filledTime && next.when == form.when
            form = next
            form.filledTime = isSaid
            filled.formUnion(next.filled)
            for kind in next.filled { odd[kind] = next.odd[kind] }
        }
        form.filled = filled.filter { form.amount($0) != nil }
        form.removed = removed.filter { form.amount($0) == nil && amount($0) != nil }
        form.odd = odd.filter { form.filled.contains($0.key) }
        form.unclear = form.odd.isEmpty ? nil : Unclear(why: .odd)
        form.filledTime = form.when != when
        return marked(form)
    }

    /// The sentence just read was ended while somebody may still have been speaking, or without its last words.
    public mutating func cutOff() {
        if isUnderstood, let last, filled.contains(last) { cut.insert(last) }
    }

    /// The form as it is on screen (`shown`) after `kind` (nil: the time or the note) was typed in by hand: only its mark goes.
    public func typed(_ kind: Treatment.Kind?, shown: SaidForm) -> SaidForm {
        var form = self
        form.fields = shown.fields
        if form.when != shown.when || form.times != shown.times { form.filledTime = false }
        form.when = shown.when
        form.times = shown.times
        guard let kind else { return form }
        form.filled.remove(kind)
        form.removed.remove(kind)
        form.odd[kind] = nil
        form.cut.remove(kind)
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

    /// All of it was understood: it is in the form.
    public var isUnderstood: Bool { unclear == nil || unclear?.why == .odd }

    /// `said` in the fields; nothing of it when it isn't understood.
    private func with(_ said: Said, numbers: Locale) -> SaidForm {
        var form = SaidForm(fields: fields, when: when)
        form.times = times
        form.unclear = said.unclear
        guard form.isUnderstood else { return form }
        // an amount emptied by hand leaves its time to nobody
        form.times = times.filter { amount($0.key) != nil }
        // *no, 18 de lenta* after 18 of rapid was heard: the wrong one goes, or both would be saved
        for kind in said.removes { form.set(kind, "") }
        form.removed = said.removes.subtracting(said.treatments.map(\.kind))
        var treatments = said.treatments
        form.last = treatments.last?.kind
        for (i, treatment) in treatments.enumerated() {
            form.set(treatment.kind, AmountText.of(treatment.amount, locale: numbers))
            form.filled.insert(treatment.kind)
            form.odd[treatment.kind] = treatment.odd
            // *hace una hora* was said of something else: what comes now without a time is of now. A time set by hand is for all
            if treatment.time == nil, filledTime, amount(treatment.kind) == nil { treatments[i].time = .now }
        }
        // the form's own time is for all: a sentence sets it when it says one for all that is in the form
        let timed = treatments.filter { $0.time != nil }, kinds = Set(timed.map(\.kind))
        if let first = timed.first?.time, form.treatments.allSatisfy({ kinds.contains($0.kind) }) {
            form.when.pick = first
        }
        for treatment in timed { form.times[treatment.kind] = treatment.time }
        // and it goes with the last amount it was said of, or what is typed next would get it
        if filledTime, !form.treatments.contains(where: { form.times[$0.kind] ?? form.when.pick == form.when.pick }) {
            form.when.pick = .now
        }
        form.filledTime = form.when != when
        form.times = form.times.filter { form.amount($0.key) != nil && $0.value != form.when.pick }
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
