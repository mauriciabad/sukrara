// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraApp

/// *No data* counts for every source that is set up, whether or not it has answered yet (#353; contracts/alerts/SPEC.md §1
/// "The source's start"): through the real source, the app model and the alert rules, on a virtual clock.
@MainActor @Suite struct NoDataAlarmTests {
    typealias World = NoDataAlarmWorld
    typealias Source = NoDataAlarmWorld.Source

    // MARK: the three ways into silence

    /// Way 1: the Mac worked, Sukrara starts again and the service gives nothing.
    @Test(arguments: Source.allCases, [World.Service.down, .refuses])
    func aRestartWithoutAnAnswerRings(_ source: Source, _ service: World.Service) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.now.set { $0.service = service }
        w.open()
        await w.unanswered()
        let rang = w.pass(30)
        #expect(rang.count == 1 && (15...20).contains(rang.first ?? 0), "\(rang)")
        await w.quit()
    }

    /// Way 2: back to a source used before, which gives nothing now.
    @Test(arguments: Source.allCases)
    func goingBackToASourceThatDoesNotAnswerRings(_ source: Source) async {
        let w = World(source)
        await w.working()
        w.leave()
        await w.until { w.model.readings.isEmpty }
        w.now.set { $0.service = .down }
        #expect(w.pass(60).isEmpty, "nothing set up")
        w.pick()
        await w.unanswered()
        #expect(w.pass(30) == [20])
        await w.quit()
    }

    /// Way 3: another person picked, another site, another account. It counts from the new one's start, never from the
    /// last reading of the person before.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink, .dexcomShare])
    func anotherPersonWhoseSourceDoesNotAnswerRingsFromTheirStart(_ source: Source) async {
        let w = World(source)
        await w.working()
        #expect(w.pass(15).isEmpty)
        if source == .careLink {
            w.now.set {
                $0.account = "leo_g"
                $0.service = .signsIn
            }
            await w.signIn()
            await w.until { w.model.careLinkSnapshot.username == "leo_g" }
        } else if source == .dexcomShare {
            // signed in without glucose, used anyway
            w.now.set { $0.service = .empty }
            await w.another()
            w.now.set { $0.service = .down }
            w.ask()
        } else {
            w.now.set { $0.service = .down }
            w.configure(leo: true)
        }
        await w.unanswered()
        #expect(w.model.readings.isEmpty, "the person before's readings are gone")
        #expect(w.pass(30) == [20])
        await w.quit()
    }

    /// The service answers and has nothing: the same silence, after a restart and with no reading of the last day.
    @Test(arguments: Source.allCases)
    func aServiceThatAnswersWithNothingRings(_ source: Source) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.clock.advance(by: 30 * 3600)
        w.now.set { $0.service = .empty }
        w.open()
        try? await Task.sleep(for: .milliseconds(200))
        // it was asked at the opening, 30 h after its last reading
        #expect(w.pass(30) == [2])
        await w.quit()
    }

    /// Following a Sukrara: the wearer's last reading is more than a day old, so nothing of it comes back.
    @Test func aFollowersMacStartedAgainAfterADayRings() {
        let clock = FakeClock(), kept = MemoryAlertStore(), notifier = RecordingNotifier(), wake = RecordingWake()
        func open() -> (AppModel, AlertController) {
            let alerts = AlertController(
                settings: AlertSettings(), clock: clock, store: kept, notifier: notifier, wake: wake)
            let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
            let model = AppModel(plan: plan, clock: clock, alerts: alerts)
            model.sourceKind = .sukrara
            return (model, alerts)
        }
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        open().0.apply(snapshot)
        clock.advance(by: 30 * 3600)
        snapshot.readings = []
        let (model, alerts) = open()
        model.apply(snapshot)
        clock.advance(by: 119)
        alerts.tick()
        #expect(notifier.posts.isEmpty && wake.at == clock.now.addingTimeInterval(1))
        clock.advance(by: 1)
        alerts.tick()
        #expect(notifier.posts.count == 1)
    }

    // MARK: what must not ring

    /// The owner's decision of 23 December 2026: Sukrara opened after a long time asks first, and rings 2 minutes later.
    @Test(arguments: Source.allCases)
    func aMacTurnedOnInTheMorningDoesNotRingBeforeTheAnswer(_ source: Source) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.clock.advance(by: 9 * 3600)
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(1).isEmpty)
        // the network is up: the first answer, and nothing rings
        w.now.set { $0.service = .answers }
        w.ask()
        await w.reads()
        #expect(w.pass(15).isEmpty && w.rings == 0)
        await w.quit()
        // the next morning nothing comes
        w.clock.advance(by: 9 * 3600)
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(30) == [2])
        await w.quit()
    }

    @Test(arguments: Source.allCases)
    func nothingSetUpNeverRings(_ source: Source) async {
        let w = World(source)
        w.open(setUp: false)
        w.model.sourceKind = .sukrara
        #expect(w.pass(180).isEmpty)
        // an online source picked with nobody signed in: Connect is open, nothing to alert about
        if source.secret != nil {
            w.model.sourceKind = source.kind
            if source == .careLink { w.configure() }
            await w.nobody()
            #expect(w.pass(180).isEmpty)
        }
        await w.quit()
    }

    /// Signed out by the person, also while the service was not answering.
    @Test(arguments: [Source.libreLinkUp, .careLink, .dexcomShare], [World.Service.answers, .down])
    func signedOutNeverRings(_ source: Source, _ service: World.Service) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.now.set { $0.service = service }
        w.open()
        if service == .down { await w.unanswered() } else { await w.reads() }
        if source == .libreLinkUp {
            w.model.libreLinkUpConfig = nil
            w.model.signOutLibreLinkUp()
            await w.until { w.model.libreLinkUpSnapshot.email.isEmpty }
        } else if source == .dexcomShare {
            w.model.dexcomShareConfig = nil
            w.model.signOutDexcomShare()
            await w.until { w.model.dexcomShareSnapshot.name.isEmpty }
        } else {
            w.model.signOutCareLink()
            await w.until { w.model.careLinkSnapshot.username.isEmpty }
        }
        try? await Task.sleep(for: .milliseconds(50))
        #expect(w.pass(180).isEmpty)
        await w.quit()
        // and not after the next start either
        w.open(setUp: source == .careLink)
        if source != .careLink { w.model.sourceKind = source.kind }
        await w.nobody()
        #expect(w.pass(180).isEmpty)
        await w.quit()
    }

    /// A sensor that ended before the restart, and the source doesn't answer: a new one may be on, so it rings, 20 minutes
    /// after the last reading (the owner's decision of 23 December 2026 in #351; before it, this was quiet).
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink, .dexcomShare])
    func aSensorThatEndedRingsAfterARestartUnlessTheSourceSaysSo(_ source: Source) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 300
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        await w.quit()
        w.clock.advance(by: 600)
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(40) == [9])
        // it answers, and knows of no other sensor: that is its word, and what rang goes
        w.now.set {
            $0.service = .answers
            $0.age = 60 * 60
        }
        w.ask()
        await w.until { w.alerts.ui.active[.noData] == nil }
        #expect(w.alerts.ui.active[.noData] == nil)
        await w.quit()
    }

    /// The same with Sukrara running: quiet while the source answers, and 20 minutes after its last answer it rings.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink, .dexcomShare])
    func aSensorThatEndedIsQuietOnlyWhileTheSourceSaysSo(_ source: Source) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 300
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        for _ in 0..<4 {
            #expect(w.pass(15).isEmpty)
            w.now.set { $0.age += 15 * 60 }
            let asked = w.clock.now
            w.ask()
            await w.until { w.answered == asked }
            #expect(w.answered == asked)
        }
        w.now.set { $0.service = .down }
        w.ask()
        await w.unanswered()
        #expect(w.pass(40) == [20])
        await w.quit()
    }

    /// The source knows only a sensor that ended three days ago, and its readings went on: they are another one's. When they
    /// stop, it rings, although the source answers.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare])
    func aSensorThatReadingsHaveOutlivedHidesNothing(_ source: Source) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) - 3 * 86_400
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        #expect(w.model.sensor != nil)
        #expect(w.pass(15).isEmpty)
        w.now.set { $0.age += 15 * 60 }
        let asked = w.clock.now
        w.ask()
        await w.until { w.answered == asked }
        #expect(w.answered == asked)
        #expect(w.pass(15) == [4])
        await w.quit()
    }

    /// A weekend: the sensor ended on Saturday with the Mac asleep, a new one was put on, and on Monday the service is down.
    /// It has the 20 minutes any silence has, not the 2 of a waking: someone may be between two sensors.
    @Test(arguments: Source.allCases, [false, true])
    func aNewSensorPutOnWhileTheMacWasOffDoesNotHideNoData(_ source: Source, _ closed: Bool) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 86_400
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        #expect(source == .juggluco || w.model.sensor != nil)
        if closed { await w.quit() }
        w.now.set { $0.service = .down }
        if closed {
            w.clock.advance(by: 60 * 3600)
            w.open()
        } else {
            w.clock.sleep(for: 60 * 3600)
            w.alerts.tick()
            w.model.didWake()
        }
        await w.unanswered()
        // Juggluco named no sensor here: 2 minutes, as after any sleep
        #expect(w.pass(40) == [source == .juggluco ? 2 : 20])
        await w.quit()
    }

    /// Crashes in a row never put the alert off for long: the count goes on over each new start.
    @Test func restartsInARowDoNotPutTheAlertOff() async {
        let w = World(.libreLinkUp)
        await w.working()
        await w.quit()
        w.now.set { $0.service = .down }
        var rang: [Int] = []
        for run in 0..<5 {
            w.open()
            await w.unanswered()
            rang += w.pass(9).map { run * 9 + $0 }
            await w.quit()
        }
        #expect(rang == [19])
    }

    /// *No data* that was up is still up after a restart: it shows again, and doesn't ring again before its repeat.
    @Test func anAlertAlreadyUpGoesOnOverARestart() async {
        let w = World(.nightscout)
        await w.working()
        w.now.set { $0.service = .down }
        #expect(w.pass(25) == [19])
        await w.quit()
        // the source switched off by the quit still says so: nothing ends by it
        w.model.apply(nightscout: .off)
        w.notifier.calls = []
        w.open()
        await w.unanswered()
        #expect(w.rings == 0)
        guard case .post(.noData, _, false, _)? = w.notifier.calls.last else {
            Issue.record("not shown again: \(w.notifier.calls)")
            return
        }
        #expect(w.pass(60) == [54])
        await w.quit()
    }

    /// It worked, the Mac slept, and the network comes back with it: the source is asked first, and *No data* rings 2
    /// minutes after the waking if nothing came (the owner's decision of 23 December 2026). An answer in between, and
    /// nothing rings.
    @Test(arguments: Source.allCases, [false, true])
    func aMacThatWakesAsksItsSourceFirst(_ source: Source, _ answers: Bool) async {
        let w = World(source)
        await w.working()
        w.now.set { $0.service = .down }
        w.clock.sleep(for: 8 * 3600)
        w.alerts.tick()
        w.model.didWake()
        await w.unanswered()
        #expect(w.rings == 0 && w.pass(1).isEmpty)
        if answers {
            w.now.set { $0.service = .answers }
            w.ask()
            await w.reads()
            #expect(w.pass(15).isEmpty)
        } else {
            #expect(w.pass(30) == [1])
        }
        await w.quit()
    }

    /// The same on a follower's Mac, whose link hands the wearer's last stored reading on again as it reconnects.
    @Test func aFollowersMacThatWakesAsksFirst() {
        let clock = FakeClock(steady: true), notifier = RecordingNotifier(), wake = RecordingWake()
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        model.sourceKind = .sukrara
        func rang() -> Int {
            notifier.posts.filter { if case .post(.noData, _, true, _) = $0 { true } else { false } }.count
        }
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        model.apply(snapshot)
        for (night, comes) in [(1, true), (2, false)] {
            clock.sleep(for: 8 * 3600)
            alerts.tick()
            model.didWake()
            model.apply(snapshot)
            #expect(rang() == 0, "night \(night)")
            clock.advance(by: 60)
            alerts.tick()
            model.apply(snapshot)
            #expect(rang() == 0)
            if comes {
                // what was missed comes in pieces, the oldest first
                snapshot.readings.append(Reading(t: clock.now.addingTimeInterval(-3 * 3600), mgdl: 108, sensorRate: 0))
                model.apply(snapshot)
                #expect(rang() == 0)
                snapshot.readings.append(Reading(t: clock.now, mgdl: 109, sensorRate: 0))
                model.apply(snapshot)
            }
            clock.advance(by: 60)
            alerts.tick()
            #expect(rang() == (comes ? 0 : 1))
        }
    }

    /// Past the end of the wearer's sensor, a follower's Mac is quiet while their phone is there, whatever it says; not when
    /// the phone has been silent since before the end, nor for good after it said *ended* and went silent.
    @Test(arguments: ["ended", "noSensor", "connecting", nil])
    func aFollowedSensorsEndIsThePhonesToSay(_ said: String?) {
        let clock = FakeClock(steady: true), notifier = RecordingNotifier(), wake = RecordingWake()
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        model.sourceKind = .sukrara
        let now = Int(clock.now.timeIntervalSince1970)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        snapshot.sensor = WearerSensor(start: now + 300 - 15 * 86_400, end: now + 300, warmupEnd: now - 14 * 86_400)
        model.apply(snapshot)
        var rang: [Int] = []
        for minute in 1...40 {
            clock.advance(by: 60)
            // its sign of life every 5 minutes, the last one at 10
            if let said, minute == 5 || minute == 10 {
                snapshot.wearerStatus = WearerStatus(src: "sensor", st: said, at: now + minute * 60)
                model.apply(snapshot)
            }
            let before = notifier.posts.count
            if let at = wake.at, at <= clock.now { alerts.tick() }
            if notifier.posts.count > before { rang.append(minute) }
        }
        #expect(rang == [said == nil ? 20 : 30])
    }

    /// The wearer's phone said that its sensor ended, and the Mac slept or was off since: what it said then is no word
    /// about now (the status is kept over a restart).
    @Test(arguments: ["ended", "noSensor"], [false, true])
    func whatAPhoneSaidBeforeTheNightIsNoWordForTheMorning(_ said: String, _ reopened: Bool) {
        let clock = FakeClock(steady: true), notifier = RecordingNotifier(), wake = RecordingWake()
        let kept = MemoryAlertStore()
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        func open() -> (AppModel, AlertController) {
            let alerts = AlertController(
                settings: AlertSettings(), clock: clock, store: kept, notifier: notifier, wake: wake)
            let model = AppModel(plan: plan, clock: clock, alerts: alerts)
            model.sourceKind = .sukrara
            return (model, alerts)
        }
        let now = Int(clock.now.timeIntervalSince1970)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        snapshot.sensor = WearerSensor(start: now + 60 - 15 * 86_400, end: now + 60, warmupEnd: now - 14 * 86_400)
        var (model, alerts) = open()
        model.apply(snapshot)
        clock.advance(by: 300)
        snapshot.wearerStatus = WearerStatus(src: "sensor", st: said, at: now + 300)
        model.apply(snapshot)
        if reopened {
            alerts.stop()
            clock.advance(by: 9 * 3600)
            (model, alerts) = open()
        } else {
            clock.sleep(for: 9 * 3600)
            alerts.tick()
            model.didWake()
        }
        model.apply(snapshot)
        var rang: [Int] = []
        for minute in 1...40 {
            clock.advance(by: 60)
            let before = notifier.posts.count
            if let at = wake.at, at <= clock.now { alerts.tick() }
            if notifier.posts.count > before { rang.append(minute) }
        }
        #expect(rang == [20])
    }

    /// The Mac slept while the source had never answered: the network comes back with the Mac, so it is asked first.
    @Test(arguments: Source.allCases)
    func aMacThatJustWokeDoesNotRingBeforeItAsked(_ source: Source) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(5).isEmpty)
        w.clock.sleep(for: 8 * 3600)
        // the timer that fell due meanwhile can come before the wake notice
        w.alerts.tick()
        w.model.didWake()
        #expect(w.rings == 0)
        #expect(w.pass(30) == [2])
        await w.quit()
    }

    /// A laptop used a few minutes at a time never puts the alert off for good: the minutes awake add up.
    @Test(arguments: Source.allCases)
    func napsDoNotPutTheAlertOff(_ source: Source) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        var awake: [Int] = []
        for nap in 0..<4 {
            awake += w.pass(6).map { nap * 6 + $0 }
            w.clock.sleep(for: 1800)
            let before = w.rings
            w.alerts.tick()
            w.model.didWake()
            #expect(w.rings == before, "never at the waking itself")
        }
        // 2 minutes after the first waking that found it due, and its repeat after an hour the same
        #expect(awake == [8, 20])
        await w.quit()
    }

    /// Awake for a minute at a time, with Sukrara running or opened anew: the second minute rings.
    @Test(arguments: Source.allCases, [false, true])
    func aMinuteAtATimeStillRings(_ source: Source, _ reopened: Bool) async {
        let w = World(source)
        await w.working()
        w.now.set { $0.service = .down }
        var awake: [Int] = []
        for minute in 1...4 {
            if reopened {
                await w.quit()
                w.clock.advance(by: 3600)
                w.open()
                await w.unanswered()
            } else {
                w.clock.sleep(for: 1800)
                w.alerts.tick()
                w.model.didWake()
            }
            if w.pass(1) == [1] { awake.append(minute) }
        }
        #expect(awake.first == 2, "\(awake)")
        await w.quit()
    }

    /// What one person's alerts were told (a Mute all) never silences the next one's.
    @Test func anotherPersonStartsWithoutTheMutesOfTheOneBefore() async {
        let w = World(.libreLinkUp)
        await w.working()
        w.alerts.perform(.muteAll(until: w.clock.now.addingTimeInterval(8 * 3600)))
        w.now.set { $0.service = .down }
        w.configure(leo: true)
        #expect(w.alerts.ui.muteAllUntil == nil)
        await w.unanswered()
        #expect(w.pass(30) == [20])
        await w.quit()
    }

    // MARK: *No data* and *Sensor ended*

    /// Past a sensor's end one of the two tells: *Sensor ended* once while the source stands behind it, *No data* when it
    /// falls silent. The Mac slept through the end and the 12 hours after it, or was closed.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare], [false, true])
    func anEndSleptThroughIsToldInTheMorning(_ source: Source, _ closed: Bool) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 600
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        let night: TimeInterval = 14 * 3600
        w.now.set { $0.age += night }
        if closed {
            await w.quit()
            w.clock.advance(by: night)
            w.open()
        } else {
            w.clock.sleep(for: night)
            w.alerts.tick()
            w.model.didWake()
        }
        var told: Int?
        for minute in 0..<60 {
            // the source answers every minute, and still knows no other sensor
            let asked = w.clock.now
            w.ask()
            await w.until { w.answered == asked }
            if told == nil, w.notifier.endedCalls.last == true { told = minute }
            #expect(w.pass(1).isEmpty)
            w.now.set { $0.age += 60 }
        }
        #expect(told.map { (15...17).contains($0) } == true, "\(String(describing: told))")
        #expect(w.notifier.endedCalls.filter { $0 == true }.count == 1)
        // it falls silent
        w.now.set { $0.service = .down }
        w.ask()
        await w.unanswered()
        let rang = w.pass(30)
        #expect(rang.count == 1 && (19...20).contains(rang.first ?? 0), "\(rang)")
        await w.quit()
    }

    /// The site's new sensor, which nobody logged, reads for hours after *Sensor ended* rang, and stops in the night: the site
    /// answers on and still names the old one, so only *No data* can tell (SPEC §1 "A disproved end").
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare], [false, true])
    func readingsThatComeBackForAnHourMakeNoDataCountAgain(_ source: Source, _ closed: Bool) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 60
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        /// The source is asked every five minutes: with a new reading each time (`reads`), or with the last one again.
        func go(_ minutes: Int, reads: Bool) async -> [Int] {
            var rang: [Int] = []
            for i in 0..<minutes / 5 {
                rang += w.pass(5).map { i * 5 + $0 }
                w.now.set { $0.age = reads ? 60 : $0.age + 300 }
                let asked = w.clock.now
                w.ask()
                await w.until { w.answered == asked }
            }
            return rang
        }
        #expect(await go(20, reads: false).isEmpty)
        #expect(w.notifier.endedCalls == [true])
        #expect(await go(75, reads: true).isEmpty)
        #expect(w.notifier.endedCalls == [true, nil])
        if closed {
            await w.quit()
            w.open()
            await w.until { w.answered == w.clock.now }
        }
        let rang = await go(30, reads: false)
        #expect(rang.count == 1 && (19...20).contains(rang.first ?? 0), "\(rang)")
        #expect(w.notifier.endedCalls == [true, nil])
        await w.quit()
    }

    /// A sensor past its end goes on sending, and the internet is away for 25 minutes. The first answer brings the readings and
    /// the source's word together: nothing has ended. The real end rings.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare])
    func theAnswerThatBringsReadingsNeverSaysThatTheyStopped(_ source: Source) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 60
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        #expect(w.pass(5).isEmpty)
        w.now.set { $0.age = 60 }
        let first = w.clock.now
        w.ask()
        await w.until { w.answered == first }
        w.now.set { $0.service = .down }
        w.ask()
        await w.unanswered()
        // short of the 20 minutes of *No data*
        #expect(w.pass(17).isEmpty)
        w.now.set { $0.service = .answers }
        let back = w.clock.now
        w.ask()
        await w.until { w.answered == back }
        #expect(w.answered == back && w.notifier.endedCalls.isEmpty)
        w.now.set { $0.age += 16 * 60 }
        #expect(w.pass(16).isEmpty)
        let asked = w.clock.now
        w.ask()
        await w.until { w.answered == asked }
        #expect(w.notifier.endedCalls == [true])
        await w.quit()
    }

    /// Between two sensors, with someone else's Juggluco on the network that waits for the person's answer: theirs still
    /// answers there, so *Sensor ended* tells it and *No data* stays quiet, until theirs has gone.
    @Test func anotherJugglucoThatWaitsForAnAnswerDoesNotMakeBothRing() async {
        let w = World(.juggluco)
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        // from here on the network says what this does
        let now = Int(w.clock.now.timeIntervalSince1970)
        var lan = LanSnapshot(
            state: .connected("192.168.1.50"), readings: [Reading(t: w.clock.now, mgdl: 112, sensorRate: 0)],
            monitoring: true,
            sensor: WearerSensor(start: now + 60 - 15 * 86_400, end: now + 60, warmupEnd: now - 14 * 86_400))
        w.model.apply(lan: lan)
        var rang: [Int] = []
        for minute in 1...120 {
            rang += w.pass(1).map { _ in minute }
            if minute >= 16 { lan.state = .another("192.168.1.77") }
            // the network is looked at every minute; theirs leaves it after an hour and a half
            if minute >= 16, minute <= 90 { lan.theirsAnswered = w.clock.now }
            w.model.apply(lan: lan)
        }
        #expect(w.notifier.endedCalls == [true])
        #expect(rang == [110], "\(rang)")
        await w.quit()
    }

    /// Whatever happens to a Mac that has read a sensor (its end passes, the source answers or not, another sensor's
    /// readings come and go, sleeps, new starts): 45 minutes awake without a reading, and one of the two has sounded since the
    /// last one, or *No data* in the last hour (its repeat). But for what SPEC §10 leaves silent: it rang, and readings came
    /// back for less than 15 min. Some come while the Mac is off, and it gets the last one on opening. Android walks the
    /// same (`SensorEndedRuntimeTest`).
    @Test func noDataAndSensorEndedAreNeverBothQuiet() {
        for seed in 1...150 {
            var rng = Steps(state: UInt64(seed))
            let clock = FakeClock(steady: true), kept = MemoryAlertStore(), notifier = RecordingNotifier()
            let wake = RecordingWake()
            func now() -> Int64 { Int64(clock.now.timeIntervalSince1970) }
            let end = now() + Int64(rng.pick(20)) * 1800
            var c = AlertController(
                settings: AlertSettings(), clock: clock, store: kept, notifier: notifier, wake: wake)
            var started = now(), said: Date?, told = false, quiet = 0
            // the last reading, when *Sensor ended* last rang, and the first reading back since (nil = none)
            var last = now(), rang: Int64?, back: Int64?, missed = false
            var (ended, posts, noDataAt) = (0, 0, Int64(0))
            var log: [String] = []
            func says() {
                c.sensor(
                    SensorWindow(
                        start: Date(timeIntervalSince1970: TimeInterval(end - 15 * 86_400)),
                        end: Date(timeIntervalSince1970: TimeInterval(end)),
                        warmupEnd: Date(timeIntervalSince1970: TimeInterval(end - 14 * 86_400)), word: .asked(said)))
                c.sensorEnd(
                    SensorEndNow(
                        end: end, sourceStart: started, start: end - 15 * 86_400, id: "a",
                        saidAt: said.map { Int64($0.timeIntervalSince1970) }))
            }
            c.sourceStarted("a")
            c.reading(Reading(t: clock.now, mgdl: 120))
            says()
            for _ in 0..<60 {
                let (reads, answers) = (rng.pick(4) == 0, rng.pick(3) > 0)
                switch rng.pick(6) {
                case 0:
                    let slept = TimeInterval(rng.pick(20) * 3600 + 600)
                    log.append("sleep \(Int(slept / 60))")
                    clock.sleep(for: slept)
                    c.tick()
                    (started, quiet) = (now(), 0)
                case 1:
                    log.append("new start")
                    c.stop()
                    let closed = Int64(rng.pick(16) * 3600 + 5), from = now()
                    clock.advance(by: TimeInterval(closed))
                    c = AlertController(
                        settings: AlertSettings(), clock: clock, store: kept, notifier: notifier, wake: wake)
                    (started, said, quiet) = (now(), nil, 0)
                    says()
                    c.sourceStarted("a")
                    if rng.pick(3) == 0 {
                        // until it sees one come, how long they were back counts from the ring
                        let ago = Int64(rng.pick(Int(closed)))
                        last = from + closed - ago
                        log.append("missed until \((last - end) / 60)")
                        if back == nil || missed { (back, missed) = ago > 900 ? (rang, true) : (last, false) }
                        told = false
                        c.reading(Reading(t: Date(timeIntervalSince1970: TimeInterval(last)), mgdl: 120))
                    }
                default: break
                }
                let minutes = rng.pick(70) + 1
                log.append(
                    "\(minutes) min\(reads ? ", reads" : "")\(answers ? ", answers" : "") (\((now() - end) / 60))")
                for _ in 0..<minutes {
                    clock.advance(by: 60)
                    quiet += 1
                    if answers || reads { said = clock.now }
                    if reads {
                        if back == nil || missed { (back, missed) = (now(), false) }
                        last = now()
                        c.reading(Reading(t: clock.now, mgdl: 120))
                        (quiet, told) = (0, false)
                    }
                    says()
                    if let at = wake.at, at <= clock.now { c.tick() }
                    // only what sounds has told
                    if notifier.endedCalls[ended...].contains(true) {
                        (rang, back, missed, told) = (now(), nil, false, true)
                    }
                    ended = notifier.endedCalls.count
                    for case .post(.noData, _, true, _) in notifier.posts[posts...] { noDataAt = now() }
                    posts = notifier.posts.count
                    if now() - noDataAt < 3600 { told = true }
                    let short = rang != nil && back.map { last - $0 < 900 } == true && last - end <= 86_400
                    guard quiet < 45 || told || short else {
                        Issue.record("both quiet, seed \(seed): \(log.suffix(8))")
                        return
                    }
                }
            }
        }
    }

    struct Steps {
        var state: UInt64
        /// 0 to `n` - 1 (SplitMix64).
        mutating func pick(_ n: Int) -> Int {
            state &+= 0x9E37_79B9_7F4A_7C15
            var z = state
            z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
            z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
            return Int((z ^ (z >> 31)) % UInt64(n))
        }
    }

    // MARK: the Keychain

    /// A Keychain that can't be read isn't a refused password: it says so, *No data* counts, and glucose comes back by
    /// itself once it can be read.
    @Test(arguments: [Source.libreLinkUp, .careLink, .dexcomShare])
    func aKeychainThatCannotBeReadSaysSoRingsAndIsTriedAgain(_ source: Source) async {
        let w = World(source)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        await w.quit()
        secrets.lock(true)
        w.open()
        let reason = NoDataReason.accountUnreadable(service: source.service)
        await w.until { w.model.noDataReason == reason }
        #expect(w.model.noDataReason == reason)
        #expect(!w.model.libreLinkUpSnapshot.signInAgain && !w.model.careLinkSnapshot.signInAgain)
        #expect(!w.model.dexcomShareSnapshot.signInAgain)
        #expect(w.pass(30) == [19])
        secrets.lock(false)
        w.ask()
        await w.reads()
        #expect(w.model.noDataReason == nil)
        #expect(w.pass(15).isEmpty)
        await w.quit()
    }

    /// It is read again without anyone asking: after 5 s, then 10 s…
    @Test func theAccountIsReadAgainByItself() async throws {
        let secrets = LockableSecretStore()
        let w = World(.libreLinkUp)
        w.secrets = secrets
        await w.working()
        await w.quit()
        secrets.lock(true)
        let waits = Waits(), reads = secrets.reads
        let source = LibreLinkUpSource(
            http: FakeLibreLinkUpHTTP { _ in nil }, directory: w.dir.appending(path: "other"),
            kept: w.dir.appending(path: "other-kept"), secrets: secrets, clock: w.clock,
            sleep: { s in
                if waits.add(s) == 3 { secrets.lock(false) }
                if waits.all.count > 3 { try await Task.sleep(for: .seconds(3600)) }
            })
        await source.set(LibreLinkUpConfig(patient: World.ana))
        await w.until { waits.all.count > 3 }
        #expect(Array(waits.all.prefix(4)) == [5, 10, 20, 60])
        // once a round: macOS may ask the person each time
        #expect(secrets.reads - reads == 4)
        await source.set(nil)
    }

    nonisolated final class Waits: Sendable {
        private let box = Mutex<[Double]>([])
        var all: [Double] { box.withLock { $0 } }
        func add(_ s: Double) -> Int {
            box.withLock {
                $0.append(s)
                return $0.count
            }
        }
    }

    /// Nightscout's token is the app's to read: while it can't, the site isn't asked without it.
    @Test func aTokenThatCannotBeReadIsNotSentEmptyAndIsReadAgain() async throws {
        let secrets = LockableSecretStore()
        try secrets.write(Data("sukrara-0123456789abcdef".utf8), account: MacSettings.nightscoutSecretAccount)
        secrets.lock(true)
        let token = KeptSecret(sleep: { _ in try await Task.sleep(for: .seconds(3600)) }) {
            try NightscoutModel.readSecret(secrets)
        }
        #expect(token.unreadable && token.value.isEmpty)
        let w = World(.nightscout)
        w.open(setUp: false)
        w.model.sourceKind = .nightscout
        let configure = {
            w.model.nightscoutConfig = NightscoutConfig(
                site: "https://ana.example.org", secret: token.value, unreadable: token.unreadable,
                refused: token.refused)
        }
        token.onChange = configure
        w.model.readSecrets = { token.readNow(byPerson: $0) }
        configure()
        await w.until { w.model.noDataReason == .accountUnreadable(service: "Nightscout") }
        #expect(w.model.noDataReason == .accountUnreadable(service: "Nightscout"))
        #expect(w.model.nightscoutSnapshot.outcome == nil)
        #expect(w.pass(30) == [20])
        secrets.lock(false)
        w.ask()
        #expect(!token.unreadable && token.value == "sukrara-0123456789abcdef")
        await w.reads()
        #expect(w.model.noDataReason == nil)
        await w.quit()
    }

    /// A follow whose key can't be read, with none of the wearer's readings of the last day left.
    @Test func aFollowWhoseKeyCannotBeReadStillCounts() {
        let clock = FakeClock(), kept = MemoryAlertStore(), notifier = RecordingNotifier(), wake = RecordingWake()
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        func open() -> (AppModel, AlertController) {
            let alerts = AlertController(
                settings: AlertSettings(), clock: clock, store: kept, notifier: notifier, wake: wake)
            let model = AppModel(plan: plan, clock: clock, alerts: alerts)
            model.sourceKind = .sukrara
            return (model, alerts)
        }
        var unreadable = FollowerSnapshot.empty
        unreadable.link = .broken(.keyUnreadable)
        unreadable.keychainUnreadable = true
        // never followed anyone: nothing to count for
        open().0.apply(unreadable)
        #expect(wake.at == nil)
        var following = FollowerSnapshot.empty
        following.link = .following(wearer: "Ana", canWrite: false)
        following.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        open().0.apply(following)
        clock.advance(by: 30 * 3600)
        let (model, alerts) = open()
        model.apply(unreadable)
        model.apply(unreadable)
        clock.advance(by: 119)
        alerts.tick()
        #expect(notifier.posts.isEmpty && wake.at == clock.now.addingTimeInterval(1))
        clock.advance(by: 1)
        alerts.tick()
        #expect(notifier.posts.count == 1)
        // the Keychain answers: nobody is followed after all
        model.apply(FollowerSnapshot.empty)
        #expect(alerts.nextWake == nil)
    }

    // MARK: this Mac's clock

    /// The clock set back half an hour while a source is read (#396): what is new is taken in, a low rings, and the person is told.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare, .careLink])
    func aLowRingsWithTheClockSetBack(_ source: Source) async {
        let w = World(source, putRight: true)
        await w.working()
        w.now.set { $0.behind = 30 * 60 }
        w.clock.set(forward: -30 * 60)
        w.model.systemTimeChanged()
        w.clock.advance(by: 360)
        w.now.set { $0.mgdl = 55 }
        w.ask()
        await w.until { w.model.readings.last?.mgdl == 55 && !w.notifier.posts.isEmpty }
        #expect(w.model.readings.last?.mgdl == 55)
        #expect(w.notifier.posts.count == 1)
        #expect(w.model.noDataReason == .clockBehind(minutes: 30))
        // set right: nothing more to say
        w.now.set { $0.behind = 0 }
        w.clock.set(forward: 30 * 60)
        w.clock.advance(by: 60)
        w.ask()
        await w.until { w.model.noDataReason == nil }
        #expect(w.model.noDataReason == nil)
    }

    /// The clock set back and nothing new comes any more: the value turns old and No data rings when they would have.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare, .careLink], [12, 30])
    func theLastReadingKeepsItsAgeWithTheClockSetBack(_ source: Source, back: Int) async {
        var rang: [[Int]] = []
        for off in [0, back] {
            let w = World(source, putRight: true)
            await w.working()
            w.clock.set(forward: TimeInterval(-off * 60))
            w.model.systemTimeChanged()
            rang.append(w.pass(45))
            w.model.systemTimeChanged()
            #expect(w.model.look.state == .noReadings)
        }
        #expect(!rang[0].isEmpty && rang[0] == rang[1])
    }

    /// A clock more than 5 minutes behind: the new readings are dropped, and it is the clock that is named, not a phone.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare])
    func aClockBehindIsNamed(_ source: Source) async {
        let w = World(source)
        await w.working()
        #expect(w.model.noDataReason == nil)
        w.now.set { $0.behind = 12 * 60 }
        w.ask()
        await w.until { w.model.noDataReason != nil }
        #expect(w.model.noDataReason == .clockBehind(minutes: 12))
        #expect(NoDataReason.clockBehind(minutes: 12).action == .clock)
        // the last value still shows, with why nothing newer comes
        #expect(w.model.notMonitoringReason == nil)
        // a small correction (NTP) says nothing; set right, the message goes at once, also with the service down
        w.clock.set(forward: 1)
        w.model.systemTimeChanged()
        try? await Task.sleep(for: .milliseconds(50))
        #expect(w.model.noDataReason != nil)
        w.now.set {
            $0.behind = 0
            $0.service = .down
        }
        w.clock.set(forward: 12 * 60 - 1)
        w.model.systemTimeChanged()
        await w.until { w.behind == nil }
        #expect(w.behind == nil)
        // and it asks at once for what it dropped
        await w.unanswered()
        w.now.set { $0.service = .answers }
        w.ask()
        await w.reads()
        #expect(w.model.noDataReason == nil)
        await w.quit()
    }

    /// The Mac's clock is right, and the readings are dated ahead: one entry with a wrong date beside a current one, or an
    /// uploader or phone whose own clock is fast.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .dexcomShare], [false, true])
    func aRightClockIsNeverBlamed(_ source: Source, _ stray: Bool) async {
        guard source == .nightscout || !stray else { return }
        let w = World(source)
        await w.working()
        w.clock.advance(by: 60)
        let asked = w.clock.now
        w.now.set { if stray { $0.stray = 3 * 3600 } else { $0.age = -12 * 60 } }
        w.ask()
        await w.until { w.lastAnswer == asked }
        #expect(w.lastAnswer == asked)
        #expect(w.behind == nil && w.model.noDataReason == nil)
        await w.quit()
    }

    @Test func theClockIsBehindOnlyWhenTheServiceSaysSo() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        func behind(_ ahead: TimeInterval?, _ newest: TimeInterval?) -> TimeInterval? {
            SourceClock.behind(ahead: ahead, newest: newest.map { now.addingTimeInterval($0) }, now: now)
        }
        #expect(behind(720, 660) == 720)
        #expect(behind(720, nil) == nil && behind(720, 300) == nil, "nothing is dropped")
        #expect(behind(0, 660) == nil && behind(300, 660) == nil, "this Mac's clock is right")
        #expect(behind(nil, 660) == nil, "nobody said the time")
        // the clock moved meanwhile, against the one that never jumps
        let seen = SourceClock.Seen(behind: 720, now: now, monotonic: 50)
        #expect(seen.left(now: now.addingTimeInterval(60), monotonic: 110) == 720)
        #expect(seen.left(now: now.addingTimeInterval(180), monotonic: 110) == 600)
        #expect(seen.left(now: now.addingTimeInterval(780), monotonic: 110) == nil)
        #expect(NightscoutApi.ahead(["date": "Fri, 15 Jan 2027 08:12:00 GMT"], now: now) == 720)
        #expect(NightscoutApi.ahead([:], now: now) == nil)
    }
}
