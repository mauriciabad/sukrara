// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraShare
import Testing

@testable import PhoneModel

/// Somebody who listens to Sukrara with VoiceOver answers a very low for the followers; VoiceOver by itself doesn't (#411).
struct SharingVoiceOverTests {
    @Test func twoMovesApartAreAPerson() {
        let focus = Moves()
        #expect(!focus.moved(at: 5), "not in front yet")
        focus.changed(at: 10)
        // where it lands by itself
        #expect(!focus.moved(at: 10.4))
        #expect(!focus.moved(at: 11.2))
        #expect(!focus.moved(at: 13))
        #expect(focus.moved(at: 14.2))
    }

    @Test func movesOfOneCauseAreNobody() {
        let focus = Moves()
        focus.changed(at: 0)
        #expect(!focus.moved(at: 5))
        #expect(!focus.moved(at: 5.3))
        #expect(!focus.moved(at: 5.9))
    }

    /// Each minute's reading may take what VoiceOver was on.
    @Test func oneMoveWithEachReadingIsNobody() {
        let focus = Moves()
        focus.changed(at: 0)
        for minute in 1...30 {
            let at = Double(minute) * 60
            #expect(!focus.moved(at: at - 0.1), "just before it is told")
            focus.changed(at: at)
            #expect(!focus.moved(at: at + 0.1))
            #expect(!focus.moved(at: at + 1.5))
        }
    }

    @Test func movesFarApartAreNobody() {
        let focus = Moves()
        focus.changed(at: 0)
        for time in stride(from: 5.0, to: 300, by: 20) { #expect(!focus.moved(at: time)) }
    }

    private func veryLow() async -> (world: LiveWorld, engines: HandEngines) {
        let engines = HandEngines()
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        world.logic.cameToFront()
        await world.reading(48)
        return (world, engines)
    }

    private func pass(_ minutes: Int, _ world: LiveWorld, each: (LiveWorld) -> Void = { _ in }) async {
        for _ in 1...minutes {
            world.clock.advance(by: 60)
            await world.reading(48)
            world.logic.alerts.tick()
            each(world)
        }
    }

    @Test func listeningAnswersForTheFollowers() async {
        let (world, engines) = await veryLow()
        await pass(1, world)
        for _ in 1...3 {
            world.clock.advance(by: 3)
            world.logic.focusMoved()
        }
        let rang = world.notifier.rang
        await pass(7, world)
        #expect(!engines.engine.alerts.isEmpty)
        #expect(!engines.engine.alerts.contains { $0.esc != nil })
        #expect(world.notifier.rang.prefix(rang.count) == rang[...], "nothing changes on this iPhone")
    }

    @Test func voiceOverByItselfAnswersNothing() async {
        let (world, engines) = await veryLow()
        world.logic.focusMoved()
        await pass(7, world) { $0.logic.focusMoved() }
        #expect(engines.engine.alerts.contains { $0.esc != nil })
    }

    /// The iPhone in a pocket: iOS says nothing of the app, and what is left of it counts for nobody.
    @Test func nothingCountsWithSukraraAway() async {
        let (world, engines) = await veryLow()
        await world.logic.wentAway()
        for _ in 1...3 {
            world.clock.advance(by: 3)
            world.logic.focusMoved()
        }
        await pass(7, world)
        #expect(engines.engine.alerts.contains { $0.esc != nil })
    }
}

/// `FocusMoves` that `#expect` can ask: each question changes it.
private final class Moves {
    private var it = FocusMoves()
    func changed(at time: Double) { it.changed(at: time) }
    func moved(at time: Double) -> Bool { it.moved(at: time) }
}
