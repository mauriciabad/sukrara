// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import SukraraApp

/// Pen entries on the Mac: the Treatments window's lines and Add Treatment's *Already logged by the pen?*.
@Suite struct PenEntriesTests {
    let t0: Int64 = 1_800_000_000

    func pen(_ k: Treatment.Kind = .rapid, at t: Int64, del: Bool = false) -> Treatment {
        Treatment(
            id: "p\(t)", k: k, a: 8.5, t: t, u: 1, del: del, o: .phone, pr: 1.5, pen: "NP1",
            pd: [.init(t: t - 60, a: 1.5, p: true), .init(t: t, a: 8.5)])
    }

    func typed(_ k: Treatment.Kind, at t: Int64) -> Treatment { Treatment(k: k, a: 8, t: t, u: 2, o: .mac) }

    @Test func aTypedInsulinNearAPenEntryOfItsKindAsksFirst() {
        let model = TreatmentsModel(
            rows: [.init(treatment: pen(at: t0 - 1800), delivery: nil)], canWrite: true, actions: nil)
        #expect(model.penDuplicates(of: [typed(.rapid, at: t0)]).map(\.id) == ["p\(t0 - 1800)"])
        // another kind, carbs only, or further than 45 min: no question
        #expect(model.penDuplicates(of: [typed(.long, at: t0)]).isEmpty)
        #expect(model.penDuplicates(of: [typed(.carbs, at: t0)]).isEmpty)
        #expect(model.penDuplicates(of: [typed(.rapid, at: t0 + 46 * 60)]).isEmpty)
        // a deleted pen entry or one typed by hand doesn't count
        let other = TreatmentsModel(
            rows: [
                .init(treatment: pen(at: t0, del: true), delivery: nil),
                .init(treatment: typed(.rapid, at: t0), delivery: nil),
            ], canWrite: true, actions: nil)
        #expect(other.penDuplicates(of: [typed(.rapid, at: t0)]).isEmpty)
    }

    /// #389: rapid and long-acting insulin, each logged by its pen and typed again. The question names both, as *Log Anyway*
    /// logs both; it named only the newest.
    @Test func everyInsulinThatAPenLoggedIsNamed() {
        let pens = [pen(at: t0 - 2400), pen(at: t0 - 600), pen(.long, at: t0 - 300)]
        let model = TreatmentsModel(
            rows: pens.map { .init(treatment: $0, delivery: nil) }, canWrite: true, actions: nil)
        let near = model.penDuplicates(of: [typed(.carbs, at: t0), typed(.rapid, at: t0), typed(.long, at: t0)])
        #expect(near.map(\.id) == ["p\(t0 - 600)", "p\(t0 - 300)"])
        let both = near.map(AddTreatmentView.penLine).joined(separator: "\n")
        #expect(AddTreatmentView.twiceQuestion(pens: near, pump: nil) {}.text == both)
        // and what the pump gave, in the same question
        let all = AddTreatmentView.twiceQuestion(pens: near, pump: (t: t0 - 60, units: 3)) {}
        #expect(all.title == "Already logged by the pen?")
        #expect(all.text.hasPrefix(both + "\nYour pump gave 3u at "))
    }

    @Test func penRowsSayWhereTheyCameFromAndThePriming() {
        let p = pen(at: t0)
        #expect(TreatmentsView.penLine(p) == "From the pen · \(here("1.5"))u primed")
        var noPrime = p
        noPrime.pr = nil
        #expect(TreatmentsView.penLine(noPrime) == "From the pen")
        #expect(TreatmentsView.penLine(typed(.rapid, at: t0)) == nil)
        #expect(TreatmentsView.doseText(.init(t: t0, a: 1, p: true)) == "1u primed")
        #expect(TreatmentsView.doseText(.init(t: t0, a: 8.5)) == "\(here("8.5"))u")
        #expect(TreatmentsView.loggedBy(p) == "Read from the pen on their phone")
        #expect(AddTreatmentView.penLine(p).hasPrefix("\(here("8.5"))u rapid at "))
    }
}
