// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Testing

@testable import PhoneModel

struct TurnsTests {
    @Test func whoAsksForItselfIsNamedAndEverythingEnds() {
        var said: [String] = []
        let turns = Turns { said.append($0) }
        func all() -> [String] {
            turns.take("pump") { ["pump"] } + turns.take("settings") { ["settings"] + all() }
        }
        // inside its own answer *settings* has none, the others do
        #expect(all() == ["pump", "settings", "pump"])
        #expect(said == ["settings asks for itself"])
    }

    @Test func theSameOneIsAskedAgainOnceItHasAnswered() {
        var said: [String] = []
        let turns = Turns { said.append($0) }
        #expect((1...3).flatMap { n in turns.take("home") { [n] } } == [1, 2, 3])
        #expect(turns.take("home") { turns.take("settings") { [4] } } == [4])
        #expect(said.isEmpty)
    }
}
