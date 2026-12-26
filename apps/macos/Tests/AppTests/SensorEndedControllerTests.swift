// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// *Sensor ended* on this Mac (contracts/alerts/SPEC.md §10), following someone or used alone: told by the Mac's own
/// timer, and kept across a relaunch; the rules themselves are the scenarios' (`sensor-ended.txt`).
@Suite struct SensorEndedControllerTests {
    let clock = FakeClock()
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()
    let wake = RecordingWake()

    func controller(_ settings: AlertSettings = AlertSettings()) -> AlertController {
        AlertController(settings: settings, clock: clock, store: store, notifier: notifier, wake: wake)
    }

    var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    /// Past its end since a minute, long running unless `sourceStart`.
    func pastEnd(sourceStart: Int64? = nil) -> SensorEndNow {
        SensorEndNow(end: now - 60, sourceStart: sourceStart, start: now - 15 * 86400, id: "a")
    }

    func read(_ c: AlertController) { c.reading(Reading(t: clock.now, mgdl: 120)) }

    @Test func toldOnceByTheTimer15MinAfterTheLastReading() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        c.sensorEnd(pastEnd())
        #expect(notifier.endedCalls.isEmpty)
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [true])
        clock.advance(by: 6 * 3600)
        c.tick()
        #expect(notifier.endedCalls == [true])
        read(c)
        #expect(notifier.endedCalls == [true, nil])
    }

    /// Sukrara 0.26.0 there says it at the planned end, the sensor still sending.
    @Test func theWearersPhoneSayingItWaitsForTheReadingsToStop() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        clock.advance(by: 120)
        // it failed, days before its end
        c.sensorEnd(SensorEndNow(end: now + 5 * 86400, endedAt: now, start: now - 86400))
        #expect(notifier.endedCalls.isEmpty)
        clock.advance(by: 781)
        c.tick()
        #expect(notifier.endedCalls == [true])
    }

    @Test func aRelaunchWaitsForTheReadingsAndNeverTellsItTwice() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        let sensor = pastEnd()
        c.sensorEnd(sensor)
        clock.advance(by: 2400)
        // it had slept: its source has just started
        var back = sensor
        back.sourceStart = now
        let second = controller()
        second.sourceStarted("a")
        second.sensorEnd(back)
        second.tick()
        #expect(notifier.endedCalls.isEmpty)
        clock.advance(by: 901)
        second.tick()
        #expect(notifier.endedCalls == [true])
        let third = controller()
        #expect(notifier.endedCalls == [true, false])
        third.sensorEndedSeen()
        _ = controller()
        #expect(notifier.endedCalls == [true, false])
    }

    /// The timer that was due while the Mac slept fires on waking, before a source could answer.
    @Test func aMacThatSleptWaitsForTheReadingsFirst() {
        let c = controller()
        clock.sleep(for: 0)
        c.sourceStarted("a")
        read(c)
        c.sensorEnd(pastEnd())
        clock.sleep(for: 3 * 3600)
        c.tick()
        #expect(notifier.endedCalls.isEmpty)
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [true])
    }

    /// macOS wakes for some seconds by itself, and the source answers then: the readings get their 15 min from there, although
    /// the app has seen no waking.
    @Test func aShortWakingLeavesTheReadingsTheirTime() {
        let c = controller()
        clock.sleep(for: 0)
        c.sourceStarted("a")
        read(c)
        let sensor = pastEnd(sourceStart: now)
        c.sensorEnd(sensor)
        clock.sleep(for: 2 * 3600)
        c.tick()
        // the model's own start is from before the sleep
        var answered = sensor
        answered.saidAt = now
        c.sensorEnd(answered)
        #expect(notifier.endedCalls.isEmpty)
        clock.advance(by: 901)
        answered.saidAt = now
        c.sensorEnd(answered)
        #expect(notifier.endedCalls == [true])
    }

    /// Poor signal in a sensor's last hours: a reading back for a moment brings it back without sound, and the next stop
    /// rings, also after a relaunch.
    @Test func aMomentOfReadingsIsQuietAndTheNextStopRings() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        let sensor = pastEnd()
        c.sensorEnd(sensor)
        clock.advance(by: 901)
        c.tick()
        clock.advance(by: 60)
        read(c)
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [true, nil, false])
        read(c)
        let second = controller()
        second.sourceStarted("a")
        read(second)
        second.sensorEnd(sensor)
        clock.advance(by: 901)
        second.tick()
        #expect(notifier.endedCalls == [true, nil, false, nil, true])
        // the next one, which this Mac never saw running
        var next = sensor
        next.id = "b"
        second.sensorEnd(next)
        #expect(notifier.endedCalls == [true, nil, false, nil, true, true])
    }

    /// This Mac was cut off while a new sensor went on: *No data* rings, and this says nothing that isn't known.
    @Test func aSourceThatDoesntSaySoRingsNothingHere() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        var sensor = pastEnd()
        // it answered a minute after the last reading, and never again
        sensor.saidAt = now + 60
        c.sensorEnd(sensor)
        clock.advance(by: 1000)
        c.tick()
        sensor.saidAt = nil
        c.sensorEnd(sensor)
        c.tick()
        #expect(notifier.endedCalls.isEmpty)
        // it answers, and still knows no other sensor
        sensor.saidAt = now
        c.sensorEnd(sensor)
        #expect(notifier.endedCalls == [true])
        #expect(notifier.endedSure == [true])
    }

    /// A Nightscout site's start is typed in: it may be an old sensor's.
    @Test func aStartTypedInNeverSaysThatTheSensorEnded() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        var sensor = pastEnd()
        sensor.dated = false
        c.sensorEnd(sensor)
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [true])
        #expect(notifier.endedSure == [false])
    }

    /// Readings a day past the end are another sensor's: *No data* tells when they stop.
    @Test func aReadingADayPastTheEndProvesAnotherSensor() {
        let c = controller()
        c.sourceStarted("a")
        read(c)
        c.sensorEnd(SensorEndNow(end: now - 25 * 3600, start: now - 16 * 86400, id: "a"))
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls.isEmpty)
    }

    /// The clock an hour back (#355): the last reading isn't one of now until the clock has caught up, and a new one is.
    @Test func thisMacsClockSetBackChangesNothingOfIt() {
        let clock = FakeClock(steady: true)
        let c = AlertController(settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
        func now() -> Int64 { Int64(clock.now.timeIntervalSince1970) }
        c.sourceStarted("a")
        c.reading(Reading(t: clock.now, mgdl: 120))
        // two hours past its end: also by the clock set back it has ended
        c.sensorEnd(SensorEndNow(end: now() - 7200, start: now() - 15 * 86400, id: "a"))
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [true])
        clock.set(forward: -3600)
        c.tick()
        clock.advance(by: 60)
        c.tick()
        #expect(notifier.endedCalls == [true])
        c.reading(Reading(t: clock.now, mgdl: 118))
        #expect(notifier.endedCalls == [true, nil])
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [true, nil, false])
    }

    /// #362: only the night's rule has no data off. Shown without sound, it rings when the night ends, also after a relaunch.
    @Test func noDataOffOnlyAtNightRingsWhenTheNightEnds() {
        let parts = Calendar.current.dateComponents([.hour, .minute, .second], from: clock.now)
        let minute = parts.hour! * 60 + parts.minute!
        var s = AlertSettings()
        s.night.on = true
        s.night.from = (minute + 1440 - 60) % 1440
        s.night.to = (minute + 120) % 1440
        s.night[.noData].on = false
        let c = controller(s)
        c.sourceStarted("a")
        read(c)
        let sensor = pastEnd()
        c.sensorEnd(sensor)
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls == [false])
        let second = controller(s)
        second.sourceStarted("a")
        second.sensorEnd(sensor)
        #expect(notifier.endedCalls == [false, false])
        clock.advance(by: TimeInterval(7200 - 901 - parts.second!))
        second.tick()
        #expect(notifier.endedCalls == [false, false, true])
        clock.advance(by: 7200)
        second.tick()
        #expect(notifier.endedCalls == [false, false, true])
    }

    @Test func itsSwitchMuteAllAndAnotherPerson() {
        var s = AlertSettings()
        s.sensorEnded = false
        let c = controller(s)
        c.sourceStarted("a")
        read(c)
        c.sensorEnd(pastEnd())
        clock.advance(by: 901)
        c.tick()
        #expect(notifier.endedCalls.isEmpty)
        c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
        c.settings(AlertSettings())
        #expect(notifier.endedCalls.isEmpty)
        clock.advance(by: 601)
        c.tick()
        #expect(notifier.endedCalls == [true])
        c.resetMonitoring()
        #expect(notifier.endedCalls == [true, nil])
    }
}
