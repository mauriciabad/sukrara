// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel
@testable import SukraraCore

/// A bolus that CareLink puts right or takes back is put right or taken back wherever it went: followers and Apple Health here, the uploads by
/// the same log and its versions (`SendingPart.entries`).
struct PumpCorrectedTests {
    @Test func aBolusPutRightAndTakenBackIsSoEverywhere() async throws {
        let engines = HandEngines(), health = HandHealth()
        let world = LiveWorld(shares: engines.shares)
        world.logic.parts.health.store = health
        await world.start(SourceFacts(person: .yours, kind: .careLink))
        engines.isFollowed()
        #expect((try? await world.logic.doors.health.set(on: true).get()) != nil)
        engines.engine.clearLines()

        let start = Int(world.clock.now.timeIntervalSince1970)
        var state = CareLinkState(whose: "eva/eva")
        /// CareLink's answer now, from the account to the hub.
        func says(_ units: Double?) async throws {
            let now = Int(world.clock.now.timeIntervalSince1970)
            let listed = units.map { [CareLinkTreatment(id: "b", t: start - 300, kind: .rapid, amount: $0)] } ?? []
            var answer = CareLinkDisplay(offset: 0, blank: false, lastUpload: now, readings: [], treatments: listed)
            answer.covers = (now - 86_400)...now
            state.mirror(answer, at: world.clock.now)
            var account = CareLinkSnapshot(username: "eva", running: true, whose: "eva/eva")
            account.pumpLog = state.pumpLog
            let heard = try #require(account.heard(of: "eva/eva", at: world.clock.now))
            #expect(heard.log.locks["b"] == .pump)
            await world.tell(.treatments(heard.log))
            await world.logic.parts.health.writer?.settled()
            world.clock.advance(by: 300)
        }
        var insulin: [Double] { health.held.values.filter { $0.kind == .insulin }.map(\.amount) }

        try await says(6)
        #expect(insulin == [6])
        try await says(6)
        // stopped at 2u
        try await says(2)
        #expect(insulin == [2])
        try await says(nil)
        #expect(insulin.isEmpty)

        let sent = engines.engine.stored
        #expect(sent.map(\.a) == [6, 2, 2] && sent.map(\.del) == [false, false, true])
        #expect(zip(sent, sent.dropFirst()).allSatisfy { $0.u < $1.u }, "a follower takes only a newer version")
        // the uploads read the same
        let kept = try #require(world.logic.history?.files.log)
        let up = world.logic.parts.sending.entries(of: kept, since: .distantPast)
        #expect(up.map(\.entry.treatment) == [sent[2]] && up[0].via == .pump)
    }
}
