// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// Something is typed at an alert: over the real rules, notifier and center, what iOS holds afterwards. **An alert goes quiet only by
/// a treatment that was saved.**
@MainActor struct SiriAlertTests {
    private func quick(_ world: Evening) -> QuickLog {
        QuickLog(
            app: QuickLog.App(
                ready: { await world.settled() }, lock: { nil }, treatments: { world.seen.log.entries },
                alerts: { world.seen.alerts },
                whose: { LogOwner(history: "me", followed: Followed(whose: .yours, name: nil)) },
                add: { doses in
                    let entries = doses.map {
                        Treatment(k: $0.kind, a: $0.amount, t: $0.at, u: $0.at * 1000, o: .phone)
                    }
                    _ = await world.logic.log(entries)
                    return .success(LogChange(.added, entries))
                },
                undo: { _ in nil }, pens: { _ in [] }, openForm: { _ in }, openEntry: { _ in }),
            system: world.ios, clock: world.clock, paths: world.paths, languages: { ["en"] })
    }

    /// As `PhoneAlerts.didReceive` does it. iOS takes the notification that was answered away.
    private func type(_ text: String, at side: AlertSide, _ world: Evening) async {
        world.ios.delivered[AlertNotificationIDs.notificationID(side.mainKind.group)] = nil
        world.center.typed(at: side, by: world.logic.alerts)
        await quick(world).take(QuickLog.Answer(action: QuickLog.typedAction, typed: text, side: side, note: nil))
        await world.settled()
    }

    private func shown(_ side: AlertSide, _ world: Evening) -> UNNotificationContent? {
        world.ios.delivered[AlertNotificationIDs.notificationID(side.mainKind.group)]
    }

    /// Nothing was saved, for the text says nothing or insulin waits for its yes.
    @Test(arguments: [(65, AlertSide.low, "fifteen"), (65, .low, ""), (200, .high, "4"), (200, .high, "4 rapid")])
    func nothingSavedAndTheAlertRingsOn(_ mgdl: Int, _ side: AlertSide, _ text: String) async {
        let world = await Evening()
        await world.set { $0[side == .low ? .low : .high].alarm = true }
        let title = side == .low ? "Low" : "High"
        await world.read(mgdl)
        world.pass(minutes: 1)
        #expect(world.ios.ringing.values.map(\.title) == [title])
        let next = world.planned(title)
        #expect(!next.isEmpty)
        await type(text, at: side, world)
        #expect(world.seen.log.entries.isEmpty)
        // the alarm that was answered is over; its alert is back, without a sound, and what is to come still comes
        #expect(world.ios.ringing.isEmpty)
        #expect(shown(side, world)?.title == title)
        #expect(shown(side, world)?.sound == nil)
        #expect(world.planned(title) == next)
        let before = world.ios.sounded.count
        world.pass(minutes: Double(next.first ?? 0) + 1)
        #expect(world.ios.sounded.count > before, "\(world.ios.sounded)")
    }

    /// Sukrara slept while iOS rang the next one by itself.
    @Test func whatIOSRangMeanwhileEndsWithTheAnswerAndTheNextOneComes() async {
        let world = await Evening()
        await world.set { $0[.veryLow].alarm = true }
        await world.read(50)
        world.pass(minutes: 1)
        await world.center.alarmAnswered()
        await world.settled()
        let next = world.planned("Very low")
        #expect(next.count > 1)
        world.pass(minutes: Double(next[0]) + 0.5)
        #expect(!world.ios.ringing.isEmpty)
        await type("nothing yet", at: .low, world)
        #expect(world.ios.ringing.isEmpty)
        #expect(shown(.low, world) != nil)
        #expect(!world.planned("Very low").isEmpty)
        let before = world.ios.sounded.count
        world.pass(minutes: 6)
        #expect(world.ios.sounded.count > before)
    }

    /// A high's notification is answered after a low took its place: the low rings on, and is there with its value and its field.
    @Test func anotherAlertsAlarmRingsOn() async {
        let world = await Evening()
        await world.set { $0[.low].alarm = true }
        await world.read(65)
        world.pass(minutes: 1)
        let next = world.planned("Low")
        #expect(!next.isEmpty)
        await type("4", at: .high, world)
        #expect(world.ios.ringing.values.map(\.title) == ["Low"])
        #expect(shown(.low, world)?.title == "Low")
        #expect(shown(.low, world)?.sound == nil)
        #expect(world.planned("Low") == next)
        // answered itself, it ends
        await type("nothing yet", at: .low, world)
        #expect(world.ios.ringing.isEmpty)
    }

    /// The same for every other answer (*Mute*, *Remind Less*, a tap, swiped away): `PhoneAlerts` ends the alarm with these two.
    @Test func anAnswerToTheHighEndsNoLowsAlarm() async {
        let world = await Evening()
        await world.set { $0[.low].alarm = true }
        await world.read(65)
        world.pass(minutes: 1)
        for side in AlertSide.allCases where side != .low {
            world.ios.delivered[AlertNotificationIDs.notificationID(side.mainKind.group)] = nil
            world.center.showAgain(besides: side, by: world.logic.alerts)
            world.center.alarmAnswered(of: side)
            await world.settled()
            #expect(world.ios.ringing.values.map(\.title) == ["Low"], "\(side)")
            #expect(shown(.low, world)?.title == "Low", "\(side)")
        }
        world.center.alarmAnswered(of: .low)
        await world.settled()
        #expect(world.ios.ringing.isEmpty)
    }

    /// Saved: that is what quiets it, for as long as the rules say, and then it is back.
    @Test func savedCarbsQuietItUntilTheirTimeIsOver() async {
        let world = await Evening()
        await world.set { $0[.low].alarm = true }
        await world.read(65)
        world.pass(minutes: 1)
        await type("15", at: .low, world)
        #expect(world.seen.log.entries.map(\.a) == [15])
        #expect(world.ios.ringing.isEmpty)
        #expect(shown(.low, world) == nil)
        let before = world.ios.sounded.count
        world.pass(minutes: 10)
        #expect(world.ios.sounded.count == before)
        for _ in 0..<3 {
            await world.read(62)
            world.pass(minutes: 5)
        }
        #expect(world.ios.sounded.count > before, "still low once the carbs had their time")
    }

    // MARK: what iOS is given

    /// The text field changes which buttons an alert has, and nothing else of it: not its sound, nor how it breaks through.
    @Test func theFieldChangesNothingButTheButtons() throws {
        for side in AlertSide.allCases {
            for (category, isWaiting) in [
                (AlertNotificationIDs.alertCategory, false), (AlertNotificationIDs.alertRelaxedCategory, true),
            ] {
                let content = UNMutableNotificationContent()
                content.title = "Low"
                content.subtitle = "a"
                content.body = "62"
                content.sound = UNNotificationSound(named: UNNotificationSoundName("alert.caf"))
                content.interruptionLevel = .timeSensitive
                content.relevanceScore = 1
                content.threadIdentifier = "alerts"
                content.userInfo = [
                    Notifier.sideKey: side.rawValue, Notifier.firingKey: "f1", Notifier.alarmKey: "low",
                    PhoneCenter.besideKey: true,
                ]
                content.categoryIdentifier = category + AlertNotificationIDs.treatmentSuffix
                let trigger = isWaiting ? UNTimeIntervalNotificationTrigger(timeInterval: 60, repeats: false) : nil
                let before = UNNotificationRequest(identifier: "one", content: content, trigger: trigger)
                let after = QuickLog.withField(before)
                #expect(after.identifier == before.identifier)
                #expect(after.trigger == before.trigger)
                let (a, b) = (after.content, before.content)
                #expect([a.title, a.subtitle, a.body, a.threadIdentifier] == ["Low", "a", "62", "alerts"])
                #expect(a.sound == b.sound && a.sound != nil)
                #expect(a.interruptionLevel == .timeSensitive)
                #expect(a.relevanceScore == b.relevanceScore)
                #expect(NSDictionary(dictionary: a.userInfo) == NSDictionary(dictionary: b.userInfo))
            }
        }
    }

    /// Those that wait in iOS and ring without Sukrara have the field too.
    @Test func aRingToComeHasTheFieldAndItsSound() async {
        let world = await Evening()
        world.logic.alerts.canLog = { true }
        await world.read(65)
        let low = world.ios.toCome.values.map(\.request.content).filter { $0.title.hasPrefix("Low") }
        #expect(!low.isEmpty)
        #expect(low.allSatisfy { $0.sound != nil && $0.categoryIdentifier.hasSuffix(".carbs") })
    }
}
