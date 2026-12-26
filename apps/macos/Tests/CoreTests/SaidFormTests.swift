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

    /// The form has one time: what was said with another one stays out, and one that isn't clear changes nothing.
    @Test func oneTimeInTheForm() {
        let form = say("Me he puesto 6 de rápida hace 20 minutos y he comido 45 gramos de hidratos")
        #expect(form.fields == .init(rapid: "6"))
        #expect(form.when.pick == .ago(20))
        #expect(form.otherTime.map(\.kind) == [.carbs])
        let two = say(
            "Me he puesto 6 de rápida hace 20 minutos y 18 de lenta hace 10 minutos", to: SaidForm(when: .init(.ago(5)))
        )
        #expect(two.fields == .init(rapid: "6", long: "18"))
        #expect(two.when.pick == .ago(5))
        #expect(two.unclear?.why == .time)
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
        let byHand = more.typed(.carbs, fields: fields, when: more.when)
        #expect(byHand.fields.carbs == "35" && byHand.odd[.rapid] != nil && byHand.filled == [.rapid])
        #expect(say("6 de rápida", to: byHand, usual: usual).odd[.rapid] == nil)
        fields.rapid = "2"
        #expect(byHand.typed(.rapid, fields: fields, when: more.when).odd.isEmpty)
    }

    /// What was said with another time comes next, with that time.
    @Test func theOtherTimeComesNext() throws {
        let form = say("Me he puesto 6 de rápida hace 20 minutos y he comido 45 gramos de hidratos")
        #expect(form.filledTime)
        let next = try #require(form.afterSaving(numbers: Locale(identifier: "es_ES")))
        #expect(next.fields == .init(carbs: "45") && next.when.pick == .now && next.filled == [.carbs])
        #expect(!next.filledTime && next.afterSaving() == nil)
        // said meanwhile, it is no longer left out
        #expect(say("45 gramos de hidratos", to: form).otherTime.isEmpty)
        #expect(say("6 de rápida").afterSaving() == nil)
    }
}
