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
        // what comes after a pause may be about what came before it
        #expect(say("5 de rápida hace una hora", "y 18 de lenta").fields == .init())
    }

    /// A sentence that isn't understood as a whole fills in nothing, not even the part that was, and says why. What was there
    /// before stays, with its marks.
    @Test func allOrNothing() {
        let before = say("30 gramos de hidratos hace 10 minutos")
        for (sentence, why) in [
            ("6 de rápida y 18 de Tokio", Why.unknown), ("6 de rápida y 18", .kind),
            ("6 de rápida y la lenta", .noAmount), ("20", .kind),
            ("¿Me pongo 6 de rápida?", .unknown), ("No me he puesto 6 de rápida", .unknown),
        ] {
            let form = say(sentence, to: before)
            #expect(form.fields == before.fields && form.when == before.when, "\(sentence)")
            #expect(form.filled == before.filled && form.times == before.times, "\(sentence)")
            #expect(form.unclear?.why == why && !form.isUnderstood, "\(sentence)")
        }
        #expect(say("6 de rápida y 18 de Tokio").unclear?.words == "Tokio")
        // nor the sentence before a correction that isn't understood
        #expect(say("18 de lenta y 4 de rápida", "ay perdón, eran 9").fields == .init())
    }

    private let twoTimes = "Me he puesto 5 de rápida hace 20 minutos y ahora he comido 45 gramos de hidratos"

    /// Two times in one sentence: both amounts are in the form, each is stored once and at its own time.
    @Test func eachItsOwnTime() throws {
        let form = say(twoTimes)
        #expect(form.fields == .init(rapid: "5", carbs: "45") && form.filled == [.rapid, .carbs])
        // the first one's time is the form's, and the other says its own
        #expect(form.when.pick == .ago(20) && form.times == [.carbs: .now] && form.filledTime)
        let entries = try #require(form.treatments(now: 100_000, u: 1))
        #expect(entries.map(\.k) == [.rapid, .carbs] && entries.map(\.t) == [98_800, 100_000])
        // the form's time was set by hand before anything was in it
        let byHand = say(twoTimes, to: SaidForm(when: .init(.ago(10))))
        #expect(byHand.when.pick == .ago(20) && byHand.times == [.carbs: .now])
        let long = say("5 de rápida ahora y 18 de lenta hace una hora")
        #expect(long.when.pick == .now && long.times == [.long: .ago(60)])
        // about all that is in the form, it is the form's time; beside something else it is its own
        #expect(say("6 de rápida hace 20 minutos").times.isEmpty)
        let beside = say("6 de rápida hace 20 minutos", to: SaidForm(fields: .init(long: "18")))
        #expect(beside.when.pick == .now && beside.times == [.rapid: .ago(20)])
    }

    /// The form's time is for all, and takes the single ones away, also when it stays the same (*Now*). Typing keeps them, and so
    /// does a correction, but an amount emptied by hand gives its time to nobody.
    @Test func howAnOwnTimeGoes() {
        let form = say("6 de rápida hace 20 minutos", to: SaidForm(fields: .init(carbs: "45")))
        #expect(form.when.pick == .now && form.times == [.rapid: .ago(20)] && !form.filledTime)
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
        #expect(form.typed(.rapid, shown: shown(.init(rapid: "5", carbs: "45"))).times == form.times)
        let corrected = say("no, 5 de rápida", to: form)
        #expect(corrected.fields == .init(rapid: "5", carbs: "45") && corrected.times == form.times)
        #expect(say("no, 6 de lenta", to: form).times == [.long: .ago(20)])
        // rapid emptied by hand, then another one corrected
        var long = SaidForm(fields: .init(long: "18"))
        long.times = [.rapid: .ago(20)]
        #expect(say("no, 16 de lenta", to: long).times[.long] == nil)
    }

    /// *Ahora* is now, whatever time the form has, and so is what is said without a time once another sentence said one for something
    /// else. A time set by hand is for what comes next.
    @Test func nowIsNow() {
        let hour = say("18 de lenta hace una hora")
        #expect(hour.when.pick == .ago(60) && hour.times.isEmpty && hour.filledTime)
        for rapid in ["5 de rápida ahora", "acabo de ponerme 5 de rápida", "5 de rápida"] {
            let both = say(rapid, to: hour)
            #expect(both.fields == .init(rapid: "5", long: "18"), "\(rapid)")
            #expect(both.when.pick == .ago(60) && both.times == [.rapid: .now], "\(rapid)")
            #expect(both.treatments(now: 100_000, u: 1)?.map(\.t) == [100_000, 96_400], "\(rapid)")
        }
        #expect(say("5 de rápida hace una hora", "no, ahora").when.pick == .now)
        let now = say("no, ahora", to: hour)
        #expect(now.fields == hour.fields && now.when.pick == .now && now.times.isEmpty && now.filledTime)
        // the 18 is gone, and its time with it
        #expect(say("5 de rápida", to: say("quita la lenta", to: hour)).when.pick == .now)
        #expect(say("5 de rápida", to: SaidForm(fields: .init(long: "18"), when: .init(.ago(60)))).times.isEmpty)
        #expect(say("quita la lenta y pon 5 de rápida", to: hour).when.pick == .now)
        #expect(say("bórralo", to: hour).when.pick == .now)
        let rapid = say("quita la lenta", to: say("5 de rápida ahora", to: hour))
        #expect(rapid.fields == .init(rapid: "5") && rapid.when.pick == .now && rapid.times.isEmpty)
        #expect(rapid.removed == [.long])
        // the same with a correction after a pause, and one that adds an amount moves none that was there
        #expect(say("5 de rápida", "no, 6 de rápida", to: hour).times == [.rapid: .now])
        #expect(say("5 de rápida", "quita la lenta", to: hour).when.pick == .now)
        let more = say("no, 20 de lenta y 5 de rápida", to: hour)
        #expect(more.fields == .init(rapid: "5", long: "20"))
        #expect(more.when.pick == .ago(60) && more.times == [.rapid: .now])
        #expect(say("5 de rápida hace una hora", "no, 6 de rápida y 30 gramos").times == [.carbs: .now])
        // the same time chosen by hand for all is no longer the sentence's
        let two = say("5 de rápida hace 20 minutos y 45 gramos ahora")
        let chosen = two.typed(nil, shown: SaidForm(fields: two.fields, when: two.when))
        #expect(say("18 de lenta", to: chosen).times.isEmpty && chosen.when.pick == .ago(20))
        // one set by hand stays
        #expect(say("bórralo", to: SaidForm(fields: .init(long: "18"), when: .init(.ago(60)))).when.pick == .ago(60))
        // the amount was heard as the wrong kind: it keeps its time
        #expect(say("no, 18 de rápida", to: hour).when.pick == .ago(60))
        #expect(say("no, 18 de rápida", to: hour).removed == [.long])
    }

    /// Dinner at 9, said the next morning: the day before, which the form says beside the hour.
    @Test func yesterday() throws {
        let zone = try #require(TimeZone(identifier: "Europe/Madrid"))
        let morning = Date(timeIntervalSince1970: 1_781_505_000)  // 15 June 2026, 8:30
        let form = SaidForm().saying(["he cenado 60 gramos a las 9"], language: "es", now: morning, zone: zone)
        #expect(form.fields.carbs == "60")
        #expect(form.when.pick == .at(TreatmentForm.Day(year: 2026, month: 6, day: 14), minute: 21 * 60))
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
        #expect(say("no, 6 de rápida", to: byHand, usual: usual).odd[.rapid] == nil)
        fields.rapid = "2"
        #expect(byHand.typed(.rapid, shown: SaidForm(fields: fields, when: more.when)).odd.isEmpty)
    }
}
