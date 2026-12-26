// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// Every answer on an alert's notification, the way `PhoneAlerts` hands it on. Two things may not happen: that it ends an alarm nobody has
/// heard, for the notification beside that one is silent and then nothing rings; and that the one that was heard rings on.
@MainActor @Suite struct AlertAnswersTests {
    private nonisolated static let open = UNNotificationDefaultActionIdentifier
    private nonisolated static let mute = AlertNotificationIDs.muteAction
    private nonisolated static let less = AlertNotificationIDs.remindLessAction
    private nonisolated static let usual = AlertNotificationIDs.remindAsUsualAction
    private nonisolated static let unmute = AlertNotificationIDs.unmuteAction
    private nonisolated static let treatment = AlertNotificationIDs.treatmentAction

    /// Very low rings like an alarm, as set at first.
    private func low(_ settings: AlertSettings = AlertSettings()) async -> Pocket {
        #expect(settings[.veryLow].alarm)
        let p = await Pocket(settings)
        await p.read(50)
        p.sleep(10)
        #expect(p.ios.ringing.values.map(\.title) == ["Very low"])
        return p
    }

    private func rings(_ p: Pocket, _ titles: [String], _ line: SourceLocation = #_sourceLocation) {
        #expect(p.ios.ringing.values.map(\.title) == titles, "\(p.ios.sounded)", sourceLocation: line)
    }

    // MARK: what brings the rings back

    @Test func unmutedAtAVeryLowItRings() async {
        let p = await Pocket()
        await p.read(120)
        await p.wake { $0.perform(.mute(.low, minutes: 30)) }
        await p.read(50)
        p.sleep(5)
        rings(p, [])
        await p.presses(Self.unmute, at: .low)
        p.sleep(3)
        rings(p, ["Very low"])
        #expect(p.ios.sounded == ["alarm Very low"])
        #expect(p.shown == ["Very low"])
    }

    /// The same with somebody who is followed: what rings is an alert of theirs.
    @Test func unmutedAtAFollowedVeryLowItRings() async throws {
        let p = await Pocket()
        await p.wake { $0.setMirroring(true) }
        await p.read(50)
        await p.wake { $0.perform(.mute(.low, minutes: 30)) }
        let now = Int(p.clock.now.timeIntervalSince1970)
        let low = try AlertPayload.decode(
            #"{"v":\#(Wire.version),"type":"alert","id":"low-1","k":"very_low","state":"fire","at":\#(now),"t":\#(now),"sgv":50,"th":55}"#
        )
        await p.wake { $0.wearerAlert(low) }
        p.sleep(5)
        rings(p, [])
        await p.presses(Self.unmute, at: .low)
        p.sleep(3)
        rings(p, ["Very low"])
    }

    /// The last one rings still, or was stopped: one alarm, the new one.
    @Test(arguments: [true, false]) func aRepeatThatIsDueRingsWithRepeatAsUsual(isStopped: Bool) async throws {
        let p = await low()
        await p.presses(Self.less, at: .low)
        rings(p, [])
        // the one of 30 minutes later
        for _ in 0..<30 where p.ios.ringing.isEmpty {
            p.sleep(60)
            await p.read(50)
        }
        p.sleep(3)
        rings(p, ["Very low"])
        let last = try #require(p.ios.ringing.keys.first)
        if isStopped { await p.stopAlarm() }
        for _ in 0..<6 {
            p.sleep(60)
            await p.read(50)
        }
        let before = p.ios.sounded.count
        await p.presses(Self.usual, at: .low)
        rings(p, [])
        p.sleep(3)
        rings(p, ["Very low"])
        #expect(p.ios.ringing[last] == nil)
        #expect(p.ios.sounded.count == before + 1, "\(p.ios.sounded)")
    }

    /// No repeat is due: the alarm that was answered ends, and nothing begins before its time.
    @Test func withNoRepeatDueRepeatAsUsualOnlyEndsTheAlarm() async {
        let p = await low()
        await p.wake { $0.perform(.remindLess(.low)) }
        rings(p, ["Very low"])
        await p.presses(Self.usual, at: .low)
        rings(p, [])
        p.sleep(4 * 60)
        rings(p, [])
        #expect(p.ios.sounded.count == 1)
        p.sleep(60)
        #expect(p.ios.sounded.count == 2)
    }

    /// The Mute ran out a second ago with Sukrara awake: its alarm is with iOS and hasn't sounded.
    @Test func unmutedAsTheMuteEndsItRings() async {
        let p = await low()
        await p.presses(Self.mute, at: .low, typed: "30")
        let muted = p.note(.low)
        #expect(muted != nil && muted?.userInfo[Notifier.firingKey] == nil)
        for _ in 0..<29 {
            p.sleep(60)
            await p.read(50)
        }
        p.sleep(59)
        p.clock.advance(by: 1)
        await p.wake { $0.tick() }
        await p.presses(Self.unmute, at: .low, on: muted)
        p.sleep(3)
        rings(p, ["Very low"])
    }

    /// The Mute ran out with Sukrara asleep, iOS rang by its plan and the note still says *Lows muted*: that alarm was heard.
    @Test(arguments: [unmute, open, treatment]) func anAnswerOnTheMutedNoteEndsWhatIOSRangMeanwhile(_ action: String)
        async
    {
        let p = await low()
        await p.presses(Self.mute, at: .low, typed: "5")
        let muted = p.note(.low)
        rings(p, [])
        p.sleep(5 * 60 + 10)
        rings(p, ["Very low"])
        let before = p.ios.sounded.count
        await p.presses(action, at: .low, on: muted)
        p.sleep(60)
        rings(p, [])
        #expect(p.ios.sounded.count == before)
    }

    // MARK: every other answer

    @Test(arguments: [open, treatment, less, mute]) func theAlarmThatWasAnsweredEnds(_ action: String) async {
        let p = await low()
        await p.presses(action, at: .low)
        rings(p, [])
        p.sleep(4 * 60)
        rings(p, [])
        #expect(p.ios.sounded.count == 1)
    }

    /// Also when it is answered before it sounds: whoever saw its own notification needs no alarm.
    @Test(arguments: [open, treatment, less, mute]) func answeredAtOnceItDoesntBegin(_ action: String) async {
        let p = await Pocket()
        await p.read(50)
        rings(p, [])
        await p.presses(action, at: .low)
        p.sleep(4 * 60)
        #expect(p.ios.sounded.isEmpty, "\(p.ios.sounded)")
    }

    /// No length can be read from it: the alert goes on, its alarm was heard.
    @Test func aMuteWithoutALengthEndsTheAlarm() async {
        let p = await low()
        await p.presses(Self.mute, at: .low, typed: "soon")
        rings(p, [])
        #expect(p.shown == ["Very low"])
        p.sleep(5 * 60)
        #expect(p.ios.sounded.count == 2)
    }

    /// iOS rang it by its plan, and starts Sukrara for the answer, or only wakes it. The real one is heard a turn later.
    @Test(
        arguments: [open, treatment, less, mute],
        [6, 12].flatMap { away in [(away, true, true), (away, true, false), (away, false, true), (away, false, false)] }
    )
    func whatIOSRangEndsWithTheAnswer(_ action: String, _ how: (Int, Bool, Bool)) async {
        let (away, isEnded, answersLater) = how
        let p = await low()
        p.ios.answersLater = answersLater
        await p.stopAlarm()
        // its repeats ring until No Readings takes the low's place
        p.sleep(away * 60)
        rings(p, ["Very low"])
        if isEnded { await p.launch() }
        await p.presses(action, at: .low)
        rings(p, [])
    }

    /// More than one alarm of the plan rings by now.
    @Test(arguments: [open, treatment, less, mute], [true, false])
    func allThatIOSRangEndWithTheAnswer(_ action: String, answersLater: Bool) async {
        var settings = AlertSettings()
        settings[.noData].alarm = true
        let p = await Pocket(settings)
        p.ios.answersLater = answersLater
        await p.read(120)
        p.sleep(2 * 60 * 60)
        #expect(p.ios.ringing.count > 1)
        await p.presses(action, at: .noData)
        rings(p, [])
        // the next one of the plan rings as ever, but for the mute
        p.sleep(2 * 60 * 60)
        #expect(!p.ios.ringing.isEmpty)
    }

    /// The same by *Stop* on the newest, and by *Forget This Sensor*.
    @Test(arguments: [true, false]) func allThatIOSRangEndWithStop(isForget: Bool) async throws {
        var settings = AlertSettings()
        settings[.noData].alarm = true
        let p = await Pocket(settings)
        await p.read(120)
        p.sleep(2 * 60 * 60)
        #expect(p.ios.ringing.count > 1)
        if isForget {
            await p.forgets()
        } else {
            let newest = try #require(p.ios.ringing.values.max { $0.at < $1.at }?.id)
            p.ios.ringing[newest] = nil
            await p.stopped(newest)
        }
        rings(p, [])
    }

    /// The low's notification is under a finger, or its field is typed in, when a very low comes: its alarm is with iOS and hasn't sounded.
    @Test(arguments: [open, treatment, less, "typed"]) func anAnswerToTheLowEndsNoVeryLowNobodyHeard(_ action: String)
        async
    {
        let p = await Pocket()
        await p.read(65)
        p.sleep(60)
        #expect(p.shown == ["Low"])
        let low = p.note(.low)
        await p.read(50)
        rings(p, [])
        if action == "typed" { await p.types(at: .low) } else { await p.presses(action, at: .low, on: low) }
        p.sleep(3)
        rings(p, ["Very low"])
    }

    /// With no data ringing like an alarm, *Sensor ended* does too: whoever opened it has heard it.
    @Test func sensorEndedOpenedIsSilent() async {
        var settings = AlertSettings()
        settings[.noData].alarm = true
        let p = await Pocket(settings)
        await p.read(120)
        let now = Int64(p.clock.now.timeIntervalSince1970)
        await p.wake { $0.sensorEnd(SensorEndNow(end: now + 60, start: now - 14 * 86400)) }
        for _ in 0..<40 where p.ios.ringing.isEmpty {
            p.sleep(60)
            await p.wake { $0.tick() }
        }
        rings(p, ["Sensor ended"])
        await p.answersSensorEnded(Self.open)
        rings(p, [])
    }
}
