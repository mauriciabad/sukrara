// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// How often the readings go out to the followers over the internet.
struct UploadIntervalTests {
    private let engines = HandEngines()

    /// The engine hears it before a word of the glucose, at every start.
    @Test func itIsKeptAndSaidFirst() async {
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        #expect(engines.engine.every == 0 && world.seen.sharing.every == 0)
        #expect(await world.logic.sharing.set(every: 15).isDone)
        #expect(engines.engine.every == 15 && world.seen.sharing.every == 15)
        await world.logic.settled()
        world.endAndMakeAgain()
        await world.start()
        #expect(engines.engine.every == 15)
        engines.isFollowed()
        #expect(world.seen.sharing.every == 15)
    }

    @Test(arguments: [(0, 0), (1, 1), (17, 17), (240, 240), (500, 240), (-3, 1)]) func itIsANumberOfTheSchema(
        _ asked: Int, _ kept: Int
    ) async {
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        #expect(await world.logic.sharing.set(every: asked).isDone)
        #expect(world.seen.sharing.every == kept)
    }

    @Test func theWords() {
        #expect(Words.uploads(every: 0) == "Every reading" && Words.uploads(every: 60) == "Every 1 h")
        var facts = SharingFacts(state: .sharing, reach: .connected)
        facts.followers = [Follower(id: "a", name: "Berta", since: .now, canAdd: false)]
        #expect(Words.goesOut(facts) == "Connected · each reading goes out as it comes")
        facts.every = 15
        #expect(Words.goesOut(facts) == "Connected · readings go out every 15 min")
        #expect(!Words.outlastsNoReadings(0) && !Words.outlastsNoReadings(15) && Words.outlastsNoReadings(30))
    }
}
