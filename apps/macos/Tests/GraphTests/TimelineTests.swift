// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The widget's timeline: an entry at each moment its card changes without the app (WidgetTimeline).
@Suite struct TimelineTests {
    private let now = GraphFixtures.now
    private var nowDate: Date { Date(timeIntervalSince1970: now) }

    private func snapshot(readingAge: TimeInterval?, alerts: CardAlerts = .none, sensor: SensorInfo? = nil)
        -> WidgetSnapshot
    {
        let readings = readingAge.map { [GraphReading(t: now - $0, v: 112, rate: -1)] } ?? []
        return WidgetSnapshot(
            writtenAt: now, data: CardData(readings: readings, sensor: sensor, alerts: alerts, now: now),
            config: GraphConfig(), unit: .mgdl)
    }

    private func offsets(_ dates: [Date]) -> [TimeInterval] { dates.map { $0.timeIntervalSince1970 - now } }

    @Test func freshReadingGetsAnEntryAtEveryFreshnessStep() {
        let dates = WidgetTimeline.dates(snapshot(readingAge: 30), now: nowDate)
        // reading at now-30: late after 90 s, struck after 5 min, hidden after 20 min, no graph after 3 h, its time
        // with the day after 12 h (+1 s each); the date after 6 days is past the horizon
        #expect(offsets(dates) == [0, 61, 271, 1171, 10771, 43171])
        #expect(WidgetTimeline.reloadAfter(dates) == nowDate.addingTimeInterval(43172))
    }

    /// A pump card's own steps (docs/54 G7, `PumpCard.nextChangeAt`): the widget strikes old pump data and then says
    /// "no data" by its own age, and a pause's end turns it red, without the app.
    @Test func aPumpCardGetsAnEntryAtItsOwnSteps() {
        var snap = snapshot(readingAge: 30)
        let t = Int64(now) - 60
        snap.data.pump = PumpCard(
            t: t, iob: 2.4, rate: 0, flow: .paused, states: [PumpCard.State(.paused, since: t - 600, end: t + 240)],
            stale: 420, lost: 3600)
        let got = Set(offsets(WidgetTimeline.dates(snap, now: nowDate)))
        // the pause's end (180 s from now), old (360), lost (3540), beside the glucose's own steps
        #expect(got.isSuperset(of: [180, 360, 3540]))
        let faces = [180.0, 360, 3540].map { at -> String in
            let data = snap.data(at: nowDate.addingTimeInterval(at))
            let p = data.pump!
            return PumpFace.of(
                p, kind: .drop, now: Int64(data.now), full: nil,
                shown: Set(PumpSlots.of(p, now: Int64(data.now), unit: .mgdl, words: .en).map(\.kind)), words: .en)!
                .body.rawValue
        }
        #expect(faces == ["insulin", "old", "missing"])
    }

    @Test func eachEntryAgesTheSameSnapshot() {
        let snap = snapshot(readingAge: 30)
        let dates = WidgetTimeline.dates(snap, now: nowDate)
        let faces = dates.map { GlucoseCard.face(snap.data(at: $0), unit: .mgdl, surface: .widgetValue) }
        #expect(faces.map(\.state) == [.value, .value, .value, .noReadings, .noReadings, .noReadings])
        #expect(faces.map(\.strike) == [false, false, true, false, false, false])
        #expect(faces[0].text == "112")
        #expect(faces[3].text == nil)  // never a number after 20 min
    }

    @Test func aStaleSnapshotOnlyKeepsTheStepsStillAhead() {
        #expect(offsets(WidgetTimeline.dates(snapshot(readingAge: 600), now: nowDate)) == [0, 601, 10201, 42601])
        // 4 h old: only "No reading since 08:00" gaining its day at 12 h is ahead
        let gone = WidgetTimeline.dates(snapshot(readingAge: 4 * 3600), now: nowDate)
        #expect(offsets(gone) == [0, 28801])
        // a week old: nothing changes any more
        let old = WidgetTimeline.dates(snapshot(readingAge: 7 * 86400), now: nowDate)
        #expect(offsets(old) == [0])
        #expect(WidgetTimeline.reloadAfter(old) == nil)
    }

    @Test func noSnapshotIsOneEntryAndNoReload() {
        let dates = WidgetTimeline.dates(nil, now: nowDate)
        #expect(dates == [nowDate])
        #expect(WidgetTimeline.reloadAfter(dates) == nil)
    }

    @Test func aMuteCountsDownAndEnds() {
        let alerts = CardAlerts(status: .paused(.high, until: now + 5400))
        let o = offsets(WidgetTimeline.dates(snapshot(readingAge: nil, alerts: alerts), now: nowDate))
        #expect(o.contains(5400))
        // each minute of the last 15, every 5 min of the hour before, nothing earlier
        #expect((1...15).allSatisfy { o.contains(5400 - Double($0 * 60)) })
        #expect(o.contains(5400 - 1200) && !o.contains(5400 - 960) && o.contains(5400 - 3600))
        #expect(!o.contains(5400 - 3660))
        #expect(o.count == 1 + 1 + 15 + 9)
        // Mute all without an end never adds entries
        let forever = CardAlerts(status: .muted(until: AlertStatus.never))
        #expect(offsets(WidgetTimeline.dates(snapshot(readingAge: nil, alerts: forever), now: nowDate)) == [0])
    }

    @Test func sensorEndAndWarmupEndAreEntries() {
        let sensor = SensorInfo(start: now - 600, end: now + 7200, warmupEnd: now + 3000)
        let o = offsets(WidgetTimeline.dates(snapshot(readingAge: nil, sensor: sensor), now: nowDate))
        // #226: no readings in a warm-up, so its figure counts down: each minute of its last 15, every 5 min before;
        // then the give-up 15 min after
        #expect(
            o == [0] + stride(from: 300.0, through: 1800, by: 300) + stride(from: 2100.0, through: 3000, by: 60) + [
                3900, 7200,
            ])
        // a reading since the start ends the warm-up: only the sensor's own ends
        let read = offsets(WidgetTimeline.dates(snapshot(readingAge: 30, sensor: sensor), now: nowDate))
        #expect(!read.contains(2940) && read.contains(3000) && read.contains(7200))
    }

    /// #343: past its end without a new reading: each minute of the badge, then *Sensor ended* 15 min after the last reading.
    @Test func aSensorPastItsEndThenEndedAreEntries() {
        let sensor = SensorInfo(start: now - 15 * 86_400, end: now - 120, warmupEnd: now - 14 * 86_400)
        let o = offsets(WidgetTimeline.dates(snapshot(readingAge: 30, sensor: sensor), now: nowDate))
        #expect(o.contains(60) && o.contains(120) && o.contains(871))
        #expect(!offsets(WidgetTimeline.dates(snapshot(readingAge: 1200, sensor: sensor), now: nowDate)).contains(60))
        // its source has just started: *Sensor ended* waits for the readings from there
        var started = sensor
        started.sourceStart = now - 100
        #expect(offsets(WidgetTimeline.dates(snapshot(readingAge: 1200, sensor: started), now: nowDate)).contains(801))
    }

    /// #277: an entry a minute through a warm-up made a timeline of 99 full pictures, which the Mac's chronod refused
    /// to archive: the widget stayed blank the whole warm-up, every size. The countdown fits the budget and is never
    /// low; the rest of the warm-up comes with the next timeline.
    @Test func aWarmupFitsTheTimelineBudgetAndNeverCountsLow() {
        let sensor = SensorInfo(start: now - 60, end: now + 14 * 86400, warmupEnd: now + 2 * 3600)
        let snap = snapshot(readingAge: nil, sensor: sensor)
        let dates = WidgetTimeline.dates(snap, now: nowDate)
        #expect(dates.count == 30)
        // the next timeline comes just after the last entry, which still counts down; until then, at every second
        // minute the entry on show says no fewer minutes than are left, at most 4 more
        let last = dates.last!.timeIntervalSince1970
        #expect(last > now + 3600 && last < sensor.warmupEnd)
        #expect(WidgetTimeline.reloadAfter(dates) == dates.last!.addingTimeInterval(1))
        for t in stride(from: now, to: last + 60, by: 120) {
            let shown = dates.last { $0.timeIntervalSince1970 <= t }!.timeIntervalSince1970
            let left = { (at: TimeInterval) in Int(((sensor.warmupEnd - at) / 60).rounded(.up)) }
            #expect(left(shown) >= left(t) && left(shown) - left(t) <= 4)
        }
    }

    @Test func entriesAreBoundedAndAscending() {
        var ends: [String: TimeInterval] = [:]
        for k in 0..<20 { ends["t\(k)"] = now + 600 + TimeInterval(k * 17 * 60) }
        let dates = WidgetTimeline.dates(snapshot(readingAge: 30, alerts: CardAlerts(muteEnds: ends)), now: nowDate)
        #expect(dates.count == 30)
        #expect(dates == dates.sorted())
        #expect(dates.first == nowDate)
        #expect(dates.last! <= nowDate.addingTimeInterval(24 * 3600))
    }

    /// *6u 12m* beside a dose: with the app asleep it must go on, or an old dose looks like one just taken.
    @Test func theTimeSinceADoseGoesOnWithoutTheApp() {
        var snap = snapshot(readingAge: 30)
        snap.data.marks = [GraphMark(t: now - 720, k: "rapid", a: 6, id: "a")]
        let dates = WidgetTimeline.dates(snap, now: nowDate)
        let o = offsets(dates)
        // never more than 5 min behind in the first hour, 10 min until the graph goes
        #expect(zip(o, o.dropFirst()).allSatisfy { $0 >= 3600 || $1 - $0 <= 300 })
        #expect(zip(o, o.dropFirst()).allSatisfy { $0 >= 10771 || $1 - $0 <= 600 })
        #expect(Set(o).isSuperset(of: [61, 271, 1171, 10771]) && dates.count <= WidgetTimeline.maxEntries)
        // a dose from before the graph's hours isn't written
        snap.data.marks[0].t = now - 13 * 3600
        #expect(offsets(WidgetTimeline.dates(snap, now: nowDate)) == [0, 61, 271, 1171, 10771, 43171])
    }

    /// What the iPhone's widgets read: a day of readings, with the longer rings as counted over all of them.
    @Test func aLightSnapshotDrawsTheSameCard() throws {
        var snap = snapshot(readingAge: 30)
        // high until yesterday, in range since
        snap.data.readings = stride(from: 20.0 * 86_400, through: 0, by: -60).map {
            GraphReading(t: now - $0, v: $0 > 86_400 ? 220 : 110)
        }
        let light = snap.light()
        #expect(light.data.readings.count <= 25 * 60 + 1 && light.data.latest == snap.data.latest)
        for spec in GraphConfig.defaultSlots {
            let (all, few) = (snap.data.metrics(spec, Bands()), light.data.metrics(spec, Bands()))
            #expect(abs(all.mean - few.mean) < 0.5, "\(spec.window)")
        }
        #expect(try light.encoded().count < 120_000)
        // the last reading stays, however old
        let old = snapshot(readingAge: 3 * 86_400)
        #expect(old.light().data.latest == old.data.latest)
    }

    /// A picture that may stand for hours says nothing that goes on counting.
    @Test func aStandingSnapshotHasNothingThatAges() {
        var snap = snapshot(readingAge: 600, alerts: CardAlerts(status: .muted(until: now + 3600)))
        snap.data.marks = [GraphMark(t: now - 720, k: "rapid", a: 6, id: "a")]
        snap.data.pump = PumpCard(t: Int64(now), iob: 2.4, rate: 0, flow: .flowing, states: [], stale: 420, lost: 3600)
        let still = snap.standing()
        #expect(still.data.alerts == .none && still.data.pump == nil && still.data.marks == snap.data.marks)
        #expect(!still.config.lastOn && !still.config.sensorTime)
        #expect(MarkShow.kinds.allSatisfy { !still.config.marks.has($0, MarkShow.time) })
        #expect(still.config.marks.has("rapid", MarkShow.amount))
    }

    @Test func theValuesColourIsTheCards() {
        let colour = { (age: Double, v: Double) in
            GlucoseCard.valueColor(
                CardData(readings: [GraphReading(t: self.now - age, v: v)], now: self.now), config: GraphConfig(),
                dark: true)
        }
        #expect(colour(30, 60) == Band.low.color(dark: true) && colour(30, 112) == Band.tight.color(dark: true))
        #expect(colour(400, 60) == nil && colour(4000, 60) == nil)
    }
}
