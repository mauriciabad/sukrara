// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// What the alerts keep over a restart (`alert-state.json`), with each of its numbers out of all sense: Sukrara starts on it
/// and goes on judging.
@Suite(.serialized) struct OddAlertStateTests {
    static let start = Date(timeIntervalSince1970: OddSourcesTests.now)

    static func controller(_ clock: FakeClock, _ store: MemoryAlertStore) -> AlertController {
        let c = AlertController(
            settings: AlertSettings(), clock: clock, store: store, notifier: RecordingNotifier(), wake: RecordingWake())
        c.setPumpFollowing(true)
        return c
    }

    /// Every part of it: a low that rang and is muted, all muted, the wearer's alert, the pump's, the sensor's end.
    static func full() throws -> AlertState {
        let clock = FakeClock(start.addingTimeInterval(-3600)), store = MemoryAlertStore()
        let c = controller(clock, store)
        for _ in 0..<12 {
            clock.advance(by: 300)
            c.reading(Reading(t: clock.now, mgdl: 60))
            c.tick()
        }
        let now = Int(clock.now.timeIntervalSince1970)
        c.wearerAlert(
            try AlertPayload.decode(
                #"{"v":5,"type":"alert","k":"low","state":"fire","id":"a","at":\#(now),"t":\#(now),"sgv":60,"th":70,"n":1}"#
            ))
        c.pumpAlarms(
            PumpAlarmsNow(t: Int64(now), staleS: 300, open: [PumpAlarm(kind: .insulinLow, t: Int64(now) - 60)]))
        c.sensorEnd(SensorEndNow(end: Int64(now) - 60, start: Int64(now) - 1_209_600, id: "s"))
        c.perform(.mute(.low, minutes: 30))
        c.perform(.muteAll(until: clock.now.addingTimeInterval(3600)))
        c.tick()
        var state = try #require(store.state)
        var check = HighCheck.State()
        (check.asked, check.up, check.askedAt) = (true, true, clock.now)
        check.recent = [GlucoseSample(at: clock.now, mgdl: 260)]
        state.highCheck = check
        state.fence = clock.now.addingTimeInterval(-7200)
        state.anew = state.anew ?? clock.now
        state.heard = state.heard ?? GlucoseSample(at: clock.now, mgdl: 60)
        state.sensorEnded = state.sensorEnded ?? SensorEndedNotice.State(end: Int64(now) - 60, rang: true)
        state.ahead = [AlertState.Ahead(at: clock.now, engine: state.engine, sensorEnded: state.sensorEnded)]
        return state
    }

    @Test func anAbsurdNumberInItNeverEndsTheApp() throws {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .secondsSince1970
        #expect(StoreFiles.makesSense(try encoder.encode(Self.full())))
        let good = try JSONSerialization.jsonObject(with: encoder.encode(Self.full()))
        var n = 0
        let home = FileManager.default.temporaryDirectory.appending(path: "odd-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: home) }
        let file = AlertStateFile(paths: SukraraPaths(home: home))
        try FileManager.default.createDirectory(
            at: file.url.deletingLastPathComponent(), withIntermediateDirectories: true)
        for v in OddNumbers.variants(good, texts: false) {
            try JSONSerialization.data(withJSONObject: v.message).write(to: file.url)
            // one that can't be true isn't taken: alerts on, nothing muted
            let state = file.load(now: Self.start)
            for hours in OddNumbers.hours {
                let what = "alert state, \(hours) h: \(v.what)"
                if OddNumbersTests.skips("alert state", v.what) { continue }
                OddNumbers.running(what)
                let clock = FakeClock(Self.start.addingTimeInterval(hours * 3600)), store = MemoryAlertStore()
                store.state = state
                let c = Self.controller(clock, store)
                let now = Int64(clock.now.timeIntervalSince1970)
                c.tick()
                c.pumpAlarms(PumpAlarmsNow(t: now, staleS: 300, open: [PumpAlarm(kind: .insulinLow, t: now - 60)]))
                c.sensorEnd(SensorEndNow(end: now - 60, start: now - 1_209_600, id: "s"))
                c.reading(Reading(t: clock.now, mgdl: 60))
                c.sourceAnswered()
                clock.advance(by: 600)
                c.reading(Reading(t: clock.now, mgdl: 270))
                c.perform(.unmuteAll)
                c.tick()
                n += 1
            }
        }
        print("alert state: \(n) numbers")
        #expect(n > 500)
    }
}
