// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraCore

/// The pump's entries as others follow them (`CareLinkState.pumpLog`): CareLink puts a bolus right after it ran, and lists one it rewrote
/// no more. Whoever has the entry takes only a newer version of it.
struct CareLinkPumpLogTests {
    private let now = 1_800_000_000

    private func says(_ entries: [CareLinkTreatment], _ state: inout CareLinkState, after seconds: Int) {
        let at = now + seconds
        var answer = CareLinkDisplay(offset: 0, blank: false, lastUpload: at, readings: [], treatments: entries)
        answer.covers = (at - 86_400)...at
        state.mirror(answer, at: Date(timeIntervalSince1970: TimeInterval(at)))
    }

    @Test func aChangeIsANewerVersionAndWhatIsGoneADeletedOne() throws {
        var state = CareLinkState(whose: "eva/eva")
        var bolus = CareLinkTreatment(id: "b", t: now - 300, kind: .rapid, amount: 6)
        let meal = CareLinkTreatment(id: "m", t: now - 300, kind: .carbs, amount: 40)
        says([bolus, meal], &state, after: 0)
        let first = state.pumpLog
        // its own time, on every device that reads the account
        #expect(first.map(\.u) == [Int64(now - 300) * 1000, Int64(now - 300) * 1000])
        says([bolus, meal], &state, after: 300)
        #expect(state.pumpLog == first)

        // stopped at 2u of the 6u
        (bolus.amount, bolus.programmed) = (2, 6)
        says([bolus, meal], &state, after: 600)
        let stopped = try #require(state.pumpLog.first { $0.id == "b" })
        #expect(stopped.a == 2 && stopped.u == Int64(now + 600) * 1000 && !stopped.del)
        #expect(state.pumpLog.first { $0.id == "m" } == first.first { $0.id == "m" })

        // CareLink wrote its stamp anew: the entry stands under another id, and the first one is gone
        let moved = CareLinkTreatment(id: "b2", t: now - 3900, kind: .rapid, amount: 2, programmed: 6)
        says([moved, meal], &state, after: 900)
        let gone = try #require(state.pumpLog.first { $0.id == "b" })
        #expect(gone.del && gone.a == 2 && gone.u > stopped.u)
        #expect(state.pumpLog.filter { !$0.del }.map(\.id).sorted() == ["b2", "m"])
        #expect(state.fromPump["b"] == nil)

        // kept with the rest, and back when it is listed again, also by a clock that was set back
        state = try JSONDecoder().decode(CareLinkState.self, from: JSONEncoder().encode(state))
        says([bolus, meal], &state, after: -600)
        let back = try #require(state.pumpLog.first { $0.id == "b" })
        #expect(!back.del && back.a == 2 && back.u == gone.u + 1)
        #expect(state.pumpLog.first { $0.id == "b2" }?.del == true)
    }

    /// CareLink lists 24 hours: what is older is no longer listed and still true.
    @Test func whatLeavesTheListOnlyForItsAgeStays() {
        var state = CareLinkState(whose: "eva/eva")
        says([CareLinkTreatment(id: "b", t: now - 300, kind: .rapid, amount: 6)], &state, after: 0)
        says([], &state, after: 86_400)
        #expect(state.pumpLog.map(\.del) == [false])
    }
}
