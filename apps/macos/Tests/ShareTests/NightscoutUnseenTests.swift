// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// Treatments both ways: only what is deleted on the site is deleted on this Mac (#356). A day's read doesn't show everything
/// that is still there.
@Suite(.endsInTime) struct NightscoutUnseenTests {
    @Test func aDoseGivenAnotherDaysTimeOnTheSiteIsStillHere() async throws {
        try await NightscoutWorld.run { w in
            let dose = try await w.dose(8)
            try await w.later()
            let before = w.now - 3 * 86_400
            w.old.correct(dose.id, ["created_at": NightscoutTime.iso(TimeInterval(before))])
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.here(dose.id)?.t == before)
                #expect(w.old.units(dose.id) == [8])
            }
        }
    }

    @Test func aSetChangeStaysAndItsTimeCanBeCorrected() async throws {
        try await NightscoutWorld.run { w in
            let change = Treatment(k: .site, a: 0, t: w.now, u: w.now * 1000, o: .mac, st: "mio", sd: 3)
            try await w.log(change)
            try await w.later()
            #expect(await w.here(change.id) == change)
            let before = w.now - 7200
            w.old.correct(change.id, ["created_at": NightscoutTime.iso(TimeInterval(before))])
            try await w.later()
            let corrected = await w.here(change.id)
            #expect(corrected?.t == before && corrected?.k == .site && corrected?.st == "mio" && corrected?.sd == 3)
            #expect(w.old.treatments.count == 1)
            w.old.delete(change.id)
            try await w.later()
            #expect(await w.here(change.id) == nil)
        }
    }

    /// A loop writes hundreds of documents a day: an answer as long as asked for has lost the oldest, not the site.
    @Test func anAnswerCutOffDeletesNothingItLeftOut() async throws {
        try await NightscoutWorld.run { w in
            w.old.add("morning", 3, at: w.now - 72_000)
            w.old.add("noon", 2, at: w.now - 3600)
            let dose = try await w.dose(8)
            try await w.later()
            #expect(await w.here().map(\.a) == [3, 2, 8])
            w.old.delete("noon")
            w.old.treatments += (0..<1000).map { n -> [String: Any] in
                [
                    "_id": "loop\(n)", "eventType": "Temp Basal", "rate": 0.5, "duration": 30,
                    "created_at": NightscoutTime.iso(TimeInterval(w.now - 7200 + Int64(n) * 7)),
                ]
            }
            try await w.later()
            #expect(await w.here().map(\.a) == [3, 8])
            #expect(w.old.units(dose.id) == [8])
        }
    }
}
