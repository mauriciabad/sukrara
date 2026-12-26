// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// Past a sensor's end, every stop of the readings is told by a sound (contracts/alerts/SPEC.md §1 "A disproved end", §10):
/// whole nights minute by minute, with what sounded and when. Minutes count from the sensor's end; Android's are in
/// `SensorEndedStopsTest`.
@Suite struct SensorEndedStopsTests {
    /// This Mac, minute after minute, its source answering each time and still knowing no other sensor.
    final class Night {
        let clock = FakeClock(steady: true)
        let store = MemoryAlertStore()
        let notifier = RecordingNotifier()
        let wake = RecordingWake()
        let end: Int64
        var c: AlertController
        /// What sounded: the minute, and *ended* or *no data*.
        var sounds: [String] = []
        private var minute: Int

        init(from: Int) {
            minute = from - 1
            end = Int64(clock.now.timeIntervalSince1970) - Int64(minute) * 60
            c = AlertController(
                settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
            c.sourceStarted("a")
        }

        /// The app is closed until `to`, and opens again.
        func closed(until to: Int) {
            c.stop()
            clock.advance(by: TimeInterval((to - 1 - minute) * 60))
            minute = to - 1
            c = AlertController(
                settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
            c.sourceStarted("a")
        }

        /// `reads(minute)`: a new reading comes, dated `ahead` s after this Mac's clock.
        func walk(to last: Int, ahead: TimeInterval = 0, reads: (Int) -> Bool) {
            while minute < last {
                minute += 1
                clock.advance(by: 60)
                let (posts, ended) = (notifier.posts.count, notifier.endedCalls.count)
                let start = end - 15 * 86_400
                c.sensor(
                    SensorWindow(
                        start: Date(timeIntervalSince1970: TimeInterval(start)),
                        end: Date(timeIntervalSince1970: TimeInterval(end)),
                        warmupEnd: Date(timeIntervalSince1970: TimeInterval(start + 3600)), word: .asked(clock.now)))
                if reads(minute) { c.reading(Reading(t: clock.now.addingTimeInterval(ahead), mgdl: 120)) }
                c.sensorEnd(
                    SensorEndNow(end: end, start: start, id: "a", saidAt: Int64(clock.now.timeIntervalSince1970)))
                if let at = wake.at, at <= clock.now { c.tick() }
                if notifier.endedCalls[ended...].contains(true) { sounds.append("\(minute) ended") }
                for case .post(.noData, _, true, _) in notifier.posts[posts...] { sounds.append("\(minute) no data") }
            }
        }

        /// It rings at the end, once.
        func ended() {
            walk(to: 0) { _ in true }
            walk(to: 30) { _ in false }
            #expect(sounds == ["16 ended"])
        }
    }

    /// The sensor was changed at 10 pm and nobody logged it; its readings are back an hour later and stop past midnight.
    @Test func readingsBackFor50MinutesAndAStopInTheNightRingAgain() {
        let n = Night(from: -30)
        n.ended()
        n.walk(to: 130) { $0 >= 80 }
        n.walk(to: 600) { _ in false }
        #expect(n.sounds == ["16 ended", "146 ended"])
    }

    /// A bad signal: the rings have an end, because an hour after the first reading back *No data*'s own rules count.
    @Test func aReadingEvery18MinutesRingsThreeTimesAndTheLastStopWithin20() {
        let n = Night(from: -30)
        n.ended()
        n.walk(to: 751) { ($0 - 31) % 18 == 0 }
        #expect(n.sounds == ["16 ended", "65 ended", "101 ended"])
        n.walk(to: 800) { _ in false }
        #expect(n.sounds.dropFirst(3) == ["771 no data"])
    }

    @Test func lessThan15MinutesOfReadingsStayWithoutSound() {
        let n = Night(from: -30)
        n.ended()
        n.walk(to: 54) { $0 >= 40 }
        n.walk(to: 300) { _ in false }
        #expect(n.sounds == ["16 ended"])
        #expect(n.notifier.endedCalls.last == false)
    }

    /// Closed before the readings came back, it opens once they have stopped.
    @Test func readingsThatThisMacMissedCount() {
        let n = Night(from: -30)
        n.ended()
        n.closed(until: 340)
        n.c.reading(Reading(t: Date(timeIntervalSince1970: TimeInterval(n.end + 300 * 60)), mgdl: 118))
        n.walk(to: 400) { _ in false }
        #expect(n.sounds.count == 2 && n.sounds.last?.hasSuffix("ended") == true, "\(n.sounds)")
    }

    /// What was missed comes at once, the oldest hour first, and the sensor still sends.
    @Test func missedHoursThatArriveOldestFirstRingNothing() {
        let n = Night(from: -30)
        n.ended()
        n.walk(to: 299) { _ in false }
        let was = n.notifier.endedCalls.count
        for h in [119, 179, 239, 299] {
            n.c.reading(Reading(t: Date(timeIntervalSince1970: TimeInterval(n.end + Int64(h) * 60)), mgdl: 120))
            n.c.sensorEnd(
                SensorEndNow(
                    end: n.end, start: n.end - 15 * 86_400, id: "a",
                    saidAt: Int64(n.clock.now.timeIntervalSince1970) + 1))
        }
        #expect(Array(n.notifier.endedCalls[was...]) == [nil])
    }

    @Test func readingsBackADayPastTheEndRingNothing() {
        let n = Night(from: -30)
        n.walk(to: 23 * 60) { _ in true }
        n.walk(to: 25 * 60) { _ in false }
        let was = n.sounds
        n.walk(to: 25 * 60 + 5) { _ in true }
        #expect(n.sounds == was)
    }

    /// It rang while the clock was 3 h ahead. Put right, the readings that this Mac then misses still count from that ring.
    @Test func aClockPutRightAfterTheRingHidesNoLaterStop() {
        let n = Night(from: 180)
        n.walk(to: 180) { _ in true }
        n.walk(to: 196) { _ in false }
        #expect(n.sounds == ["196 ended"])
        n.clock.set(forward: -3 * 3600)
        n.walk(to: 197) { _ in false }
        n.closed(until: 317)
        n.c.reading(Reading(t: Date(timeIntervalSince1970: TimeInterval(n.end + 80 * 60)), mgdl: 118))
        n.walk(to: 340) { _ in false }
        #expect(n.sounds.count == 2 && n.sounds.last?.hasSuffix("ended") == true, "\(n.sounds)")
    }

    /// The same, put right while Sukrara was closed. It then missed readings, cut off, that stopped 40 min after it opened.
    @Test func aClockPutRightWhileClosedHidesNoLaterStop() {
        let n = Night(from: 180)
        n.walk(to: 180) { _ in true }
        n.walk(to: 196) { _ in false }
        #expect(n.sounds == ["196 ended"])
        n.c.stop()
        n.clock.set(forward: -3 * 3600)
        n.closed(until: 200)
        n.walk(to: 260) { _ in false }
        #expect(n.sounds == ["196 ended"])
        n.c.reading(Reading(t: Date(timeIntervalSince1970: TimeInterval(n.end + 60 * 60)), mgdl: 118))
        n.walk(to: 300) { _ in false }
        #expect(n.sounds.count == 2 && n.sounds.last?.hasSuffix("ended") == true, "\(n.sounds)")
    }

    /// The clock goes back 3 h, and the readings keep the source's own time: they count as taken now, and age from there.
    @Test func aClockSetBackPutsNothingOff() {
        let n = Night(from: 300)
        n.walk(to: 310) { _ in true }
        n.clock.set(forward: -3 * 3600)
        n.walk(to: 500, ahead: 3 * 3600) { $0 <= 315 }
        #expect(n.sounds == ["331 ended"])
    }
}
