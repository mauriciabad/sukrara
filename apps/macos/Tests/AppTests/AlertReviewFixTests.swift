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

/// Relaunch keeps the wearer's firing for Unmute, settings changes reach the rules, a relaunch
/// re-shows silently, the file log rotates.
@Suite struct AlertReviewFixTests {
    let clock = FakeClock()
    let store = MemoryAlertStore()
    let notifier = RecordingNotifier()
    let wake = RecordingWake()

    func controller() -> AlertController {
        AlertController(settings: AlertSettings(), clock: clock, store: store, notifier: notifier, wake: wake)
    }

    func lowPayload() throws -> AlertPayload {
        let at = Int(clock.now.timeIntervalSince1970)
        return try AlertPayload.decode(
            #"{"v":5,"type":"alert","k":"low","state":"fire","id":"w1","at":\#(at),"t":\#(at),"sgv":60,"th":70,"n":1}"#)
    }

    @Test func unmuteAfterARelaunchShowsTheWearersAlertStillUp() throws {
        let c = controller()
        c.setMirroring(true)
        c.perform(.mute(.low, minutes: 60))
        c.wearerAlert(try lowPayload())  // muted: not shown
        let relaunched = controller()
        relaunched.setMirroring(true)
        notifier.calls = []
        relaunched.perform(.unmute(.low))
        #expect(notifier.posts.contains { if case .post(.low, "w1", true, _) = $0 { true } else { false } })
    }

    @Test func turningAlertsOffStopsThemAtOnce() {
        let c = controller()
        var off = AlertSettings()
        off.on = false
        c.settings(off)
        notifier.calls = []
        c.reading(Reading(t: clock.now, mgdl: 55, sensorRate: -1))
        #expect(notifier.posts.isEmpty)
    }

    @Test func aRelaunchReshowsTheOpenAlertSilently() {
        let c = controller()
        c.reading(Reading(t: clock.now, mgdl: 60, sensorRate: -0.5))
        clock.advance(by: 30)
        notifier.calls = []
        _ = controller()
        #expect(notifier.posts.contains { if case .post(.low, _, false, _) = $0 { true } else { false } })
    }

    @Test func fileLogRotatesAtItsLimit() throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: "sukrara-log-\(UUID().uuidString)")
        let log = RotatingFileLog(directory: dir, limit: 200)
        for i in 0..<20 { log.write("event \(i)") }
        let current = try Data(contentsOf: log.current)
        #expect(current.count <= 200)
        #expect(FileManager.default.fileExists(atPath: log.previous.path))
    }

    /// An unreadable alert state starts fresh (alerts on, nothing muted) and is copied aside first.
    @Test func anUnreadableAlertStateIsKeptAside() throws {
        let home = FileManager.default.temporaryDirectory.appending(path: "sukrara-alerts-\(UUID().uuidString)")
        let file = AlertStateFile(paths: SukraraPaths(home: home))
        try FileManager.default.createDirectory(
            at: file.url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data("{not json".utf8).write(to: file.url)
        #expect(file.load(now: Date(timeIntervalSince1970: 1_800_000_000)) == nil)
        let kept = file.url.deletingLastPathComponent().appending(path: "alert-state.json.corrupt-1800000000")
        #expect(try String(contentsOf: kept, encoding: .utf8) == "{not json")
    }

    /// #426: what the alerts remember is there and can't be read: they start with alerts on and nothing muted, go on from what they
    /// keep then, and a Mute from before never comes back by itself.
    @Test func anAlertStateThatCantBeReadNowStays() throws {
        let home = FileManager.default.temporaryDirectory.appending(path: "sukrara-alerts-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: home) }
        func start(_ settings: AlertSettings = AlertSettings()) -> AlertController {
            AlertController(
                settings: settings, clock: clock, store: AlertStateFile(paths: SukraraPaths(home: home)),
                notifier: notifier, wake: wake)
        }
        let rings = { notifier.posts.contains { if case .post(.low, _, true, _) = $0 { true } else { false } } }
        start().perform(.mute(.low, minutes: 60))
        let url = AlertStateFile(paths: SukraraPaths(home: home)).url
        let was = try Data(contentsOf: url)
        func lock(_ on: Bool) throws {
            try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: url.path)
        }
        try lock(true)
        notifier.calls = []
        start().reading(Reading(t: clock.now, mgdl: 60))
        #expect(rings(), "nothing says it is muted")
        try lock(false)
        #expect(try Data(contentsOf: url) == was, "written over")

        // still so at the next start: it goes on from what was kept meanwhile, silently
        try lock(true)
        clock.advance(by: 30)
        notifier.calls = []
        _ = start()
        #expect(!notifier.posts.isEmpty && !rings())
        // and then it can be read
        try lock(false)
        clock.advance(by: 30)
        notifier.calls = []
        let last = start()
        #expect(!notifier.posts.isEmpty && !rings())
        #expect(last.engine.snapshot.snoozes[.low]?.until == nil, "the Mute of before is over")
        let left = try FileManager.default.contentsOfDirectory(atPath: url.deletingLastPathComponent().path)
        #expect(!left.contains { $0.contains(".meanwhile-") })
    }
}
