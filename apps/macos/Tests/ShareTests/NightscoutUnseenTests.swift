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
            // further back than the four days a question without a date gets
            let before = w.now - 7 * 86_400
            w.old.correct(dose.id, ["created_at": NightscoutTime.iso(TimeInterval(before))])
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.here(dose.id)?.t == before)
                #expect(w.old.units(dose.id) == [8])
            }
        }
    }

    @Test func aDosePutOnTheWrongDayOnTheSiteComesBackWhenItIsPutRight() async throws {
        try await NightscoutWorld.run { w in
            let dose = try await w.dose(8)
            try await w.later()
            w.old.correct(dose.id, ["created_at": NightscoutTime.iso(TimeInterval(w.now - 7 * 86_400))])
            try await w.later()
            let right = w.now - 600
            w.old.correct(dose.id, ["created_at": NightscoutTime.iso(TimeInterval(right))])
            try await w.later()
            #expect(await w.here(dose.id)?.t == right)
            #expect(w.old.units(dose.id) == [8])
        }
    }

    /// The question by identifier gets a proxy's page, not the site's answer: that says nothing about the dose.
    @Test func aPageThatIsNoAnswerDeletesNothing() async throws {
        try await NightscoutWorld.run { w in
            let dose = try await w.dose(8)
            try await w.later()
            w.old.delete(dose.id)
            w.old.errorPage.withLock { $0 = true }
            try await w.later()
            #expect(await w.here(dose.id)?.a == 8)
            w.old.errorPage.withLock { $0 = false }
            try await w.later()
            #expect(await w.here(dose.id) == nil)
        }
    }

    /// Read again exactly a day later, and a fraction of a second: still on the site, so still here.
    @Test func anotherAppsDoseStaysOnTheSecondItIsADayOld() async throws {
        try await NightscoutWorld.run { w in
            w.old.add(2, at: w.now)
            try await w.later()
            #expect(await w.here().map(\.a) == [2])
            try await w.later(86_400 - 300 + 0.4)
            #expect(await w.here().map(\.a) == [2])
        }
    }

    /// Deleted on the site, and so here; then someone puts it back there.
    @Test func aDosePutBackOnTheSiteIsBackHere() async throws {
        try await NightscoutWorld.run { w in
            let dose = try await w.dose(8)
            try await w.later()
            let documents = w.old.treatments
            w.old.delete(dose.id)
            try await w.later()
            #expect(await w.here(dose.id) == nil)
            w.old.treatments = documents
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.here(dose.id)?.a == 8)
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
            w.old.add(3, at: w.now - 72_000)
            let noon = w.old.add(2, at: w.now - 3600)
            let dose = try await w.dose(8)
            try await w.later()
            #expect(await w.here().map(\.a) == [3, 2, 8])
            w.old.delete(noon)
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
