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

    /// Its line has left, and a shake still takes the change back, once.
    @Test func aShakeTakesBackWhatTheLineNoLongerOffers() async throws {
        let model = DebugScene.ordinary.model()
        let entry = try #require(model.treatments.first)
        #expect(await model.delete(entry) == nil)
        model.fade(try #require(model.change))
        #expect(model.change == nil)
        #expect(await model.undo(try #require(model.lastChange)) == nil)
        #expect(model.treatments.contains { $0.id == entry.id })
        #expect(model.lastChange == nil)
    }

    @Test func aBuildWithoutLogicHasNoValueAndSavesNothing() async {
        let model = DebugScene.notConnected.model()
        #expect(model.isReady)
        #expect(model.card(at: .now).latest == nil)
        #expect(!model.canLog)
        #expect(await model.logCarbs(15) == Problem(doing: .log, why: .noLogic))
    }

    /// Which entries are whose the logic says: another follower's look like this phone's (`o`).
    @Test func aFollowerChangesOnlyItsOwn() async throws {
        let model = DebugScene.following.model()
        var theirs = try #require(model.treatments.first)
        #expect(model.lock(theirs) == .entry(.others))
        theirs.o = .follower
        #expect(model.lock(theirs) == .entry(.others))
        #expect(await model.add([(.carbs, 20, "")], at: Int64(Date.now.timeIntervalSince1970)) == nil)
        let mine = try #require(model.treatments.first)
        #expect(mine.o == .follower)
        #expect(model.lock(mine) == nil)
    }

    @Test func whatThePumpGaveIsLocked() throws {
        let model = DebugScene.setChange.model()
        #expect(model.treatments.filter { model.lock($0) == .entry(.pump) }.count == 1)
        let change = try #require(model.treatments.first)
        #expect(change.k == .site)
        #expect(model.lock(change) == nil)
    }

    @Test func aFollowerWhoMayNotAddIsToldWhy() {
        let model = DebugScene.followingReadOnly.model()
        #expect(model.logLock == .notAllowed(Followed(whose: .theirs, name: "Ana")))
        #expect(!model.logsInOneTap)
    }

    /// Your own glucose from your other phone: yours, so with carbs in one tap, and written as a follower's.
    @Test func yourOtherPhoneIsStillYou() async {
        let model = DebugScene.otherPhone.model()
        #expect(model.logsInOneTap)
        #expect(await model.logCarbs(15) == nil)
        #expect(model.treatments.first?.o == .follower)
    }

    @Test func deletedInTheLogTheOneTapCarbsHaveNoUndoLeft() async throws {
        let model = DebugScene.low.model()
        #expect(await model.logCarbs(15) == nil)
        let entry = try #require(model.treatments.first)
        #expect(await model.delete(entry) == nil)
        #expect(model.oneTap == nil)
        #expect(model.lastChange?.kind == .deleted)
    }

    /// Insulin quiets a high, and taking it back rings for a high again, not for a low.
    @Test func aHighGoesBackToAHigh() async throws {
        let model = DebugScene.high.model()
        #expect(await model.add([(.rapid, 2, "")], at: Int64(Date.now.timeIntervalSince1970)) == nil)
        #expect(model.alerts.quiets.first?.kind == .high)
        let change = try #require(model.change)
        #expect(await model.undo(change) == nil)
        #expect(model.alerts.card.status == .needed(.high))
    }

    /// Whatever ended it, without a source there is the first start, and nothing set up before is asked again.
    @Test(arguments: [DebugScene.following, .waiting, .declined]) func stoppingLeadsToTheFirstStart(
        scene: DebugScene
    ) async {
        let model = scene.model()
        await model.readPhone()
        #expect(model.page == .home)
        #expect(await model.stopFollowing() == nil)
        #expect(model.page == .start)
        #expect(StartStep.resumed(model.source, model.phone) == [])
        let invite = InviteFacts(link: "https://sukrara.mauri.app/join#example", by: "Ana")
        #expect(await model.join(invite, whose: .theirs, as: "") == nil)
        #expect(model.page == .home)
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
