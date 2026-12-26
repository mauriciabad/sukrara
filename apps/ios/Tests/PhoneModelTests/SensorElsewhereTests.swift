// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing
import UserNotifications

@testable import PhoneModel

/// The evening of 2026-12-25: the owner scanned the sensor back with their Android phone. It turned the iPhone away twice and
/// was silent from then on, so nothing woke Sukrara again, and *No data* rang every hour of the night without a word of why.
/// When it rings is as before; what it says, and how it is ended from there, is here.
@Suite struct SensorElsewhereTests {
    /// Notifications as iOS has them: what is up, and what waits.
    private final class Notes: NotificationPosting {
        var up: [String: UNNotificationContent] = [:]
        var ahead: [PlannedNote] = []
        /// What was posted with a sound.
        var rang = 0
        let timeSensitiveAllowed = true
        func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
            up[request.identifier] = request.content
            if request.content.sound != nil { rang += 1 }
            done(nil)
        }
        func removeDelivered(ids: [String]) { for id in ids { up[id] = nil } }
        func plan(_ notes: [PlannedNote]) { ahead = notes }
        var noData: UNNotificationContent? { up[AlertNotificationIDs.notificationID(.noData)] }
        var stopped: UNNotificationContent? { up[Notifier.monitoringStoppedID] }
    }

    private final class World {
        let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_000), steady: true)
        let notes = Notes()
        let desk = HandDesk()
        let wake = HandWake()
        let home = URL.temporaryDirectory.appending(path: "hub-" + UUID().uuidString, directoryHint: .isDirectory)
        private(set) var logic: LiveLogic!

        init() async {
            let clock = clock
            let notifier = Notifier(
                center: notes, sounds: nil, text: AlertText(language: .en), clock: clock,
                zone: { TimeZone(identifier: "UTC")! }, settings: { _ in AlertSettings() })
            logic = LiveLogic(
                desk: desk, files: LiveFiles(paths: SukraraPaths(home: home)), notifier: notifier, outside: nil,
                clock: clock, wake: wake, zone: { TimeZone(identifier: "UTC")! })
            logic.partsPatience = 60
            logic.alerts.plansAhead = true
            logic.start { _ in }
            await logic.settled()
            await tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
            await tell(.history("me"))
            await read(120)
        }
        isolated deinit { try? FileManager.default.removeItem(at: home) }

        func tell(_ news: SourceNews) async {
            desk.tell(news)
            await logic.settled()
        }
        func read(_ mgdl: Int) async {
            await tell(.answered(clock.now))
            await tell(.readings([Reading(t: clock.now, mgdl: mgdl)]))
        }
    }

    private static let maybe = "No data · another phone may have the sensor"

    @Test func whatRingsLaterSaysItAndRingsWhenItDid() async {
        let w = await World()
        let before = w.notes.ahead
        #expect(!before.isEmpty && before.allSatisfy { $0.content.title == "No data" })
        w.clock.advance(by: 120)
        await w.tell(.why(WhyFacts(isRefused: true)))
        let ahead = w.notes.ahead
        #expect(ahead.map(\.at) == before.map(\.at) && ahead.map(\.id) == before.map(\.id))
        for note in ahead {
            #expect(note.content.title == Self.maybe)
            #expect(note.content.body.hasSuffix("If not, open Sukrara near the sensor."))
            #expect(note.content.categoryIdentifier.hasSuffix(AlertNotificationIDs.forgetSuffix))
        }
        // it lets this iPhone in again: a glitch
        await w.tell(.why(WhyFacts()))
        #expect(w.notes.ahead.map(\.at) == before.map(\.at))
        #expect(w.notes.ahead.allSatisfy { $0.content.title == "No data" })
    }

    /// It rang already, and the sensor is heard only then: as at 5:45 PM.
    @Test func theOneThatIsUpSaysItWithoutASound() async {
        let w = await World()
        w.clock.advance(by: 21 * 60)
        w.wake.ring()
        await w.logic.settled()
        #expect(w.notes.noData?.title == "No data")
        let rang = w.notes.rang
        w.clock.advance(by: 60)
        await w.tell(.why(WhyFacts(state: .sensorQuiet, isRefused: true)))
        #expect(w.notes.noData?.title == Self.maybe && w.notes.noData?.sound == nil && w.notes.rang == rang)
        // six refusals, one a minute: certain
        await w.tell(.why(WhyFacts(state: .sensorTaken, isRefused: true)))
        #expect(w.notes.noData?.title == "No data · another phone has the sensor" && w.notes.rang == rang)
        #expect(w.notes.ahead.allSatisfy { $0.content.title == "No data · another phone has the sensor" })
        // swiped away it stays away
        w.logic.alerts.dismissed(.noData)
        w.notes.up = [:]
        await w.tell(.why(WhyFacts(state: .sensorQuiet, isRefused: true)))
        #expect(w.notes.noData == nil && w.notes.ahead.allSatisfy { $0.content.title == Self.maybe })
    }

    /// The sensor calls in the second in which No Readings is due, and refuses: the new words wait until it has rung out, for iOS
    /// ends the sound of a notification that another one replaces.
    @Test func theNewWordsDontCutTheRing() async {
        let w = await World()
        w.clock.advance(by: 20 * 60)
        w.wake.ring()
        await w.logic.settled()
        #expect(w.notes.noData?.title == "No data" && w.notes.noData?.sound != nil)
        w.clock.advance(by: 1)
        await w.tell(.why(WhyFacts(isRefused: true)))
        #expect(w.notes.noData?.title == "No data" && w.notes.noData?.sound != nil)
        // what rings later says it at once: nothing may wake Sukrara again
        #expect(!w.notes.ahead.isEmpty && w.notes.ahead.allSatisfy { $0.content.title == Self.maybe })
        #expect(w.wake.at.map { $0.timeIntervalSince(w.clock.now) <= AlertLiveValue.afterRing } == true)
        w.clock.advance(by: AlertLiveValue.afterRing)
        w.wake.ring()
        await w.logic.settled()
        #expect(w.notes.noData?.title == Self.maybe && w.notes.noData?.sound == nil && w.notes.rang == 1)
    }

    /// Taken without a word to this iPhone, or before Sukrara could remember a refusal: from an hour on what rings asks for it, and
    /// offers the way out. Rings and title are as ever.
    @Test func silentForAnHour() async {
        let w = await World()
        let forget = AlertNotificationIDs.forgetSuffix
        let last = w.clock.now
        for note in w.notes.ahead {
            let isLong = note.at.timeIntervalSince(last) >= 3600
            #expect(note.content.title == "No data" && note.content.categoryIdentifier.hasSuffix(forget) == isLong)
            #expect(note.content.body.contains("If another phone reads it now, forget it here.") == isLong)
            // swiped away nothing else tells the person what to do, from the first ring on
            #expect(note.content.body.hasSuffix("pen Sukrara near the sensor."))
            #expect(note.content.body.contains("Nothing here warns you of a low now.") != isLong)
        }
        #expect(w.notes.ahead.contains { $0.at.timeIntervalSince(last) >= 3600 })
        // Bluetooth is off: that is why
        await w.tell(.why(WhyFacts(state: .bluetoothOff)))
        #expect(w.notes.ahead.allSatisfy { !$0.content.categoryIdentifier.hasSuffix(forget) })
        // somebody else's phone reads theirs
        await w.tell(.source(SourceFacts(person: .theirs, kind: .sukrara)))
        await w.tell(.history("them"))
        await w.read(120)
        await w.tell(.why(WhyFacts()))
        #expect(w.notes.ahead.allSatisfy { !$0.content.categoryIdentifier.hasSuffix(forget) })
    }

    /// Bluetooth is off: what the sensor did before that isn't the reason any more.
    @Test func anotherReasonComesFirst() async {
        let w = await World()
        await w.tell(.why(WhyFacts(state: .bluetoothOff, isRefused: true)))
        #expect(!w.notes.ahead.isEmpty && w.notes.ahead.allSatisfy { $0.content.title == "No data" })
    }

    /// *Forget This Sensor* on the notification opens Sukrara, which asks. After the yes nothing rings any more, a note says
    /// what that means, and it goes once a sensor is read here again.
    @Test func forgottenNothingRingsAndANoteSaysSo() async {
        let w = await World()
        await w.tell(.why(WhyFacts(isRefused: true)))
        #expect(await w.logic.canForgetSensor())
        w.desk.forgets = { [desk = w.desk] in
            desk.tell(.source(SourceFacts(person: .yours, kind: .sensor)))
            desk.tell(.history(nil))
        }
        _ = await w.logic.forgetSensor()
        #expect(w.notes.ahead.isEmpty && w.notes.noData == nil)
        #expect(
            w.notes.stopped?.body
                == "This iPhone gets no readings, and nothing here warns you of a low, until you scan a sensor.")
        #expect(w.notes.stopped?.sound == nil)
        #expect(await !w.logic.canForgetSensor())
        await w.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        await w.tell(.history("me"))
        #expect(w.notes.stopped == nil)
    }

    /// Following somebody, there is no sensor to forget: an old notification asks nothing.
    @Test func whereNoSensorIsReadNothingIsAsked() async {
        let w = await World()
        await w.tell(.source(SourceFacts(person: .theirs, kind: .sukrara)))
        #expect(await !w.logic.canForgetSensor())
    }

    /// Another source goes on beside the sensor that is let go: nothing stopped.
    @Test func besideAnotherSourceNoNote() async {
        let w = await World()
        w.desk.forgets = { [desk = w.desk] in
            desk.tell(.source(SourceFacts(person: .yours, kind: .libreLinkUp)))
        }
        _ = await w.logic.forgetSensor()
        #expect(w.notes.stopped == nil)
    }
}
