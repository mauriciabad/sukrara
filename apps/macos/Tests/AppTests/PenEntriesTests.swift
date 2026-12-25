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

    func pen(_ k: Treatment.Kind = .rapid, at t: Int64, _ a: Double = 8.5, del: Bool = false) -> Treatment {
        Treatment(
            id: "p\(t)", k: k, a: a, t: t, u: 1, del: del, o: .phone, pr: 1.5, pen: "NP1",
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

    /// #389: two injections of rapid insulin and one of long-acting, all logged by the pens, and both insulins typed again. The
    /// question names all three, as the rapid typed can be either and *Log Anyway* logs all that is typed.
    @Test func everyDoseThatAPenLoggedIsNamed() {
        let pens = [pen(at: t0 - 2400), pen(at: t0 - 600, 2), pen(.long, at: t0 - 300, 14), pen(at: t0 - 2760)]
        let model = TreatmentsModel(
            rows: pens.map { .init(treatment: $0, delivery: nil) }, canWrite: true, actions: nil)
        let near = model.penDuplicates(of: [typed(.carbs, at: t0), typed(.rapid, at: t0), typed(.long, at: t0)])
        #expect(near.map(\.id) == [2400, 600, 300].map { (ago: Int64) in "p\(t0 - ago)" })
        // and what the pump gave, in the same question
        let all = AddTreatmentView.twiceQuestion(pens: near, pump: [(t: t0 - 90, units: 1), (t: t0 - 60, units: 3)]) {}
        #expect(all.title == "Already logged by the pen?")
        func at(_ ago: Int64) -> String { Clock.time(Date(timeIntervalSince1970: TimeInterval(t0 - ago))) }
        let lines = [
            "\(here("8.5"))u rapid at \(at(2400))", "2u rapid at \(at(600))", "14u long-acting at \(at(300))",
            "Your pump gave 1u at \(at(90))", "Your pump gave 3u at \(at(60))", "Log what you typed too?",
        ]
        #expect(all.text.components(separatedBy: "\n") == lines)
        #expect(all.spoken?.components(separatedBy: "\n")[1] == "2 units rapid at \(at(600))")
        #expect(all.spoken?.components(separatedBy: "\n")[3] == "Your pump gave 1 unit at \(at(90))")
        // one that came while the question was open: another question
        #expect(
            AddTreatmentView.twiceQuestion(pens: near, pump: [], again: true) {}.title == "Another dose was just logged"
        )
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
