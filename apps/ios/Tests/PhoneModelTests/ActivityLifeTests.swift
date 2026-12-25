// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// Whose doing it was that the Live Activity is gone.
struct ActivityLifeTests {
    private let start = Date(timeIntervalSince1970: 1_798_135_200)
    private func at(_ hours: Double) -> Date { start.addingTimeInterval(hours * 3600) }

    private func started() -> ActivityLife {
        var life = ActivityLife()
        life.started("a", at: start, build: "1")
        return life
    }

    @Test func aSwipeKeepsItAwayUntilThePersonWantsItOrTheHoursAreOver() {
        var life = started()
        life.look(dismissed: [], isAllowed: true, build: "1", at: at(1))
        #expect(life.staysAway(at: at(1)) == nil)
        life.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(2))
        #expect(life.staysAway(at: at(2)) == at(10))
        // iOS goes on listing it: its time doesn't begin anew
        life.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(5))
        #expect(life.staysAway(at: at(5)) == at(10))
        #expect(life.staysAway(at: at(10)) == nil)

        life.broughtBack()
        #expect(life.staysAway(at: at(5)) == nil)
        life.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(5))
        #expect(life.staysAway(at: at(5)) == nil)
    }

    /// Every one of these kept it away for 8 hours though nobody had swiped.
    @Test func whatIPhoneTookAwayIsNoSwipe() {
        // ended here before its 8 hours, and taken off the Lock Screen 4 hours later
        var ended = started()
        ended.ended()
        ended.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(12))
        #expect(ended.staysAway(at: at(12)) == nil)
        // ended by iOS while Sukrara slept
        var old = started()
        old.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(12))
        #expect(old.staysAway(at: at(12)) == nil)
        // an update of the app
        var updated = started()
        updated.look(dismissed: ["a"], isAllowed: true, build: "2", at: at(1))
        #expect(updated.staysAway(at: at(1)) == nil)
        // turned off in Settings, and on again
        var off = started()
        off.look(dismissed: ["a"], isAllowed: false, build: "1", at: at(1))
        off.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(2))
        #expect(off.staysAway(at: at(2)) == nil)
        // one from before
        var next = started()
        next.started("b", at: at(1), build: "1")
        next.look(dismissed: ["a"], isAllowed: true, build: "1", at: at(1))
        #expect(next.staysAway(at: at(1)) == nil)
    }

    @Test func itsAgeIsTheOneOfTheLastStarted() {
        #expect(ActivityLife().age(at: start) > ActivityLife.ends)
        #expect(started().age(at: at(3)) == 3 * 3600)
    }
}
