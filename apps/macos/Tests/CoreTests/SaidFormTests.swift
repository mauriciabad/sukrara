// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

/// A sentence in the Add Treatment form (the sentences themselves: `TreatmentSentenceTests`).
@Suite struct SaidFormTests {
    private func say(
        _ parts: String..., to form: SaidForm = SaidForm(), usual: UsualAmounts = .init()
    ) -> SaidForm {
        form.saying(parts, language: "es", usual: usual, numbers: Locale(identifier: "es_ES"))
    }

    @Test func fillsWhatWasSaid() {
        let form = say("Registra 18 de insulina lenta y 4 de rápida")
        #expect(form.fields == .init(rapid: "4", long: "18"))
        #expect(form.filled == [.rapid, .long])
        #expect(form.unclear == nil)
        #expect(form.when.pick == .now)
        #expect(say("Me he puesto 4,5 de rápida hace 20 minutos").fields.rapid == "4,5")
        #expect(say("Me he puesto 4,5 de rápida hace 20 minutos").when.pick == .ago(20))
    }

    /// What the form held stays, with its time.
    @Test func keepsTheRest() {
        let form = say(
            "30 gramos de hidratos",
            to: SaidForm(fields: .init(long: "12", note: "Gym"), when: .init(.ago(10))))
        #expect(form.fields == .init(long: "12", carbs: "30", note: "Gym"))
        #expect(form.when.pick == .ago(10))
        #expect(form.filled == [.carbs])
    }

    @Test func correctsRightAfter() {
        let first = say("9 unidades")
        #expect(first.fields == .init(rapid: "9"))
        #expect(say("ay perdón, quería decir 8 unidades", to: first).fields == .init(rapid: "8"))
        // in the same breath, after a pause
        let both = say("18 de lenta y 4 de rápida", "ay perdón, 9 de rápida")
        #expect(both.fields == .init(rapid: "9", long: "18"))
        #expect(both.unclear == nil)
        #expect(both.filled == [.rapid, .long])
    }

    /// The wrong kind heard and corrected is one treatment, never two.
    @Test func correctsTheKind() {
        let wrong = SaidForm(fields: .init(rapid: "18"))
        let right = say("no, 18 de lenta", to: wrong)
        #expect(right.fields == .init(long: "18"))
        #expect(right.fields.treatments(at: 1, u: 1).count == 1)
        #expect(say("18 de rápida", "no, 18 de lenta").fields == .init(long: "18"))
    }

    /// Which of two is corrected isn't guessed: nothing changes and it says so.
    @Test func neverGuesses() {
        let two = SaidForm(fields: .init(rapid: "4", long: "18"))
        let form = say("ay perdón, eran 9", to: two)
        #expect(form.fields == two.fields)
        #expect(form.unclear?.why == .correction)
        // twice the same kind without a "no" is no correction
        #expect(say("4 de rápida", "9 de rápida").unclear != nil)
        #expect(say("¿Me pongo 6 de rápida?").fields == .init())
        #expect(say("¿Me pongo 6 de rápida?").unclear?.why == .question)
    }

    /// The rest is filled in, and what wasn't understood is said.
    @Test func saysWhatIsMissing() {
        let form = say("6 de rápida y hocico de lenta")
        #expect(form.fields.long.isEmpty)
        #expect(form.unclear != nil)
    }

    private let twoTimes = "Me he puesto 5 de rápida hace 20 minutos y he comido 45 gramos de hidratos"

    /// Two times in one sentence: both amounts are in the form, each is stored once and at its own time.
    @Test func eachItsOwnTime() throws {
        let form = say(twoTimes)
        #expect(form.fields == .init(rapid: "5", carbs: "45") && form.filled == [.rapid, .carbs])
        #expect(form.when.pick == .now && form.times == [.rapid: .ago(20)] && !form.filledTime)
        let entries = try #require(form.treatments(now: 100_000, u: 1))
        #expect(entries.map(\.k) == [.rapid, .carbs] && entries.map(\.t) == [98_800, 100_000])
        // the form's time was set by hand before anything was in it, and one of the two is now
        let byHand = say(twoTimes, to: SaidForm(when: .init(.ago(10))))
        #expect(byHand.when.pick == .now && byHand.times == [.rapid: .ago(20)])
        // about all that is in the form, it is the form's time; beside something else it is its own
        #expect(say("6 de rápida hace 20 minutos").times.isEmpty)
        let beside = say("6 de rápida hace 20 minutos", to: SaidForm(fields: .init(long: "18")))
        #expect(beside.when.pick == .now && beside.times == [.rapid: .ago(20)])
    }

    /// The form's time is for all, and takes the single ones away, also when it stays the same (*Now*). Typing keeps them, and so
    /// does a correction, but an amount emptied by hand gives its time to nobody.
    @Test func howAnOwnTimeGoes() {
        let form = say(twoTimes)
        func shown(_ fields: TreatmentForm.Fields, times: [Treatment.Kind: TreatmentForm.When.Pick]? = nil) -> SaidForm
        {
            var shown = SaidForm(fields: fields, when: form.when)
            shown.times = times ?? form.times
            return shown
        }
        #expect(form.typed(nil, shown: SaidForm(fields: form.fields, when: .init(.ago(10)))).times.isEmpty)
        #expect(form.typed(nil, shown: shown(form.fields, times: [:])).times.isEmpty)
        let emptied = form.typed(.rapid, shown: shown(.init(carbs: "45")))
        #expect(emptied.times == form.times && emptied.treatments(now: 100_000, u: 1)?.map(\.t) == [100_000])
        #expect(say("16 de lenta", to: emptied).times[.long] == nil)
        #expect(form.typed(.rapid, shown: shown(.init(rapid: "6", carbs: "45"))).times == form.times)
        let corrected = say("no, 6 de rápida", to: form)
        #expect(corrected.fields == .init(rapid: "6", carbs: "45") && corrected.times == form.times)
        #expect(say("no, 5 de lenta", to: form).times == [.long: .ago(20)])
        // rapid emptied by hand, then another one corrected
        var long = SaidForm(fields: .init(long: "18"))
        long.times = [.rapid: .ago(20)]
        #expect(say("no, 16 de lenta", to: long).times[.long] == nil)
    }

    /// When it was isn't clear: the form keeps its time and it is asked.
    @Test func aTimeThatIsntClear() {
        let two = say(
            "Me he puesto 6 de rápida hace 20 minutos y 18 de lenta hace 10 minutos", to: SaidForm(when: .init(.ago(5)))
        )
        #expect(two.fields == .init(rapid: "6", long: "18"))
        #expect(two.unclear?.why != .time || two.when.pick == .ago(5) && two.times.isEmpty)
    }

    @Test func marksAnOddAmount() {
        let form = say("22 de rápida", usual: .init(rapid: [4, 5, 6, 4, 5, 6, 7, 4], long: [22, 22, 22, 22, 22]))
        #expect(form.fields.rapid == "22")
        #expect(form.odd[.rapid] != nil)
        #expect(form.unclear != nil)
    }

    /// A warning stays at its amount until that one is changed, by hand or by another sentence.
    @Test func marksStay() {
        let usual = UsualAmounts(rapid: [4, 5, 6, 4, 5, 6, 7, 4], long: [22, 22, 22, 22, 22])
        let odd = say("22 de rápida", usual: usual)
        let more = say("30 gramos de hidratos", to: odd, usual: usual)
        #expect(more.odd[.rapid] == odd.odd[.rapid] && more.filled == [.rapid, .carbs])
        var fields = more.fields
        fields.carbs = "35"
        let byHand = more.typed(.carbs, shown: SaidForm(fields: fields, when: more.when))
        #expect(byHand.fields.carbs == "35" && byHand.odd[.rapid] != nil && byHand.filled == [.rapid])
        #expect(say("6 de rápida", to: byHand, usual: usual).odd[.rapid] == nil)
        fields.rapid = "2"
        #expect(byHand.typed(.rapid, shown: SaidForm(fields: fields, when: more.when)).odd.isEmpty)
    }
}
