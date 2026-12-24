// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// The model over the scripted logic: what a tap changes.
struct AppModelTests {
    @Test func oneTapLogsAndUndoTakesItBack() async throws {
        let model = DebugScene.low.model()
        let before = model.treatments.count
        #expect(await model.logCarbs(15) == nil)
        #expect(model.treatments.count == before + 1)
        #expect(model.treatments.first?.a == 15)
        let tap = try #require(model.oneTap)
        #expect(await model.undo(tap) == nil)
        #expect(model.treatments.count == before)
        #expect(model.oneTap == nil)
    }

    @Test func aDeletedEntryComesBack() async throws {
        let model = DebugScene.ordinary.model()
        let entry = try #require(model.treatments.first)
        #expect(await model.delete(entry) == nil)
        #expect(!model.treatments.contains { $0.id == entry.id })
        let change = try #require(model.change)
        #expect(await model.undo(change) == nil)
        #expect(model.treatments.contains { $0.id == entry.id })
    }

    @Test func aBuildWithoutLogicHasNoValueAndSavesNothing() async {
        let model = DebugScene.notConnected.model()
        #expect(model.isReady)
        #expect(model.card(at: .now).latest == nil)
        #expect(!model.canLog)
        #expect(await model.logCarbs(15) == Problem(doing: .log, why: .noLogic))
    }

    @Test func aFollowerChangesOnlyItsOwn() throws {
        let model = DebugScene.following.model()
        let theirs = try #require(model.treatments.first)
        #expect(!model.canChange(theirs))
        var mine = theirs
        mine.o = .follower
        #expect(model.canChange(mine))
    }

    @Test func theGlucoseThenIsTheNearestReading() throws {
        let model = DebugScene.ordinary.model()
        let entry = try #require(model.treatments.first)
        let reading = try #require(model.reading(at: entry))
        #expect(abs(reading.t - TimeInterval(entry.t)) <= 60)
        var old = entry
        old.t -= 30 * 86_400
        #expect(model.reading(at: old) == nil)
    }
}
