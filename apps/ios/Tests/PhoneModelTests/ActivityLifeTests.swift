// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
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

    // MARK: what it shows, and until when

    private let now: TimeInterval = 1_798_135_200

    private func card(_ sensor: SensorInfo?, _ readings: [GraphReading] = []) -> CardData {
        CardData(readings: readings, sensor: sensor, now: now)
    }

    /// Scanned with Sukrara on the screen, then put away: only one that began then can show the first reading by itself.
    @Test func theWaitAfterAScanStartsOne() throws {
        let sensor = SensorInfo(start: now - 3 * 86_400, end: now + 11 * 86_400, warmupEnd: now - 3 * 86_400 + 3600)
        #expect(try #require(ActivityPicture(card(sensor))).starts == false)
        #expect(try #require(ActivityPicture(card(sensor), isFirst: true)).starts)
        // its answer to the scan had no start in it
        #expect(try #require(ActivityPicture(card(nil), isFirst: true)).starts)
    }

    /// iOS lets one start only with Sukrara on the screen: it must not end where glucose is about to begin.
    @Test func aWarmUpKeepsIt() throws {
        let sensor = SensorInfo(start: now - 600, end: now + 14 * 86_400, warmupEnd: now + 3000)
        let ready = Date(timeIntervalSince1970: now + 3000)
        let first = try #require(ActivityPicture(card(sensor)))
        #expect(first.at.timeIntervalSince1970 == now && first.stale == ready && first.starts)
        // the sensor before had readings: it is the new one's hour all the same, not an old value's
        let old = [GraphReading(t: now - 7200, v: 110)]
        #expect(ActivityPicture(card(sensor, old)) == first)
        // over, and the first reading isn't here yet: it goes on, and iOS has nothing to draw later
        var late = sensor
        late.warmupEnd = now - 60
        #expect(ActivityPicture(card(late))?.stale == nil && ActivityPicture(card(late))?.starts == true)
        // long over: one that is there still waits for it, a new one isn't worth it
        late.start = now - 8000
        late.warmupEnd = now - 4400
        let waits = try #require(ActivityPicture(card(late)))
        #expect(!waits.starts && waits.stale == nil)
    }

    @Test func aReadingIsItsOwnTime() throws {
        let sensor = SensorInfo(start: now - 7200, end: now + 14 * 86_400, warmupEnd: now - 3600)
        var reading = GraphReading(t: now - 60, v: 110)
        let one = try #require(ActivityPicture(card(sensor, [reading])))
        #expect(one.at.timeIntervalSince1970 == now - 60 && one.stale?.timeIntervalSince1970 == now + 240)
        reading.stale = 900
        #expect(ActivityPicture(card(nil, [reading]))?.stale?.timeIntervalSince1970 == now + 840)
    }

    /// Without glucose and without a sensor that will bring some there is nothing to show.
    @Test func nothingToShowEndsIt() {
        #expect(ActivityPicture(card(nil)) == nil)
        let ended = SensorInfo(start: now - 15 * 86_400, end: now - 3600, warmupEnd: now - 14 * 86_400)
        #expect(ActivityPicture(card(ended)) == nil)
    }
}
