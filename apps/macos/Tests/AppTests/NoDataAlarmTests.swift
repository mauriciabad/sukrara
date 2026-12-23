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
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink])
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
        #expect(w.pass(30) == [20])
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
        #expect(notifier.posts.isEmpty)
        clock.advance(by: 20 * 60)
        if let at = wake.at, at <= clock.now { alerts.tick() }
        #expect(notifier.posts.count == 1)
    }

    // MARK: what must not ring

    @Test(arguments: Source.allCases)
    func aMacTurnedOnInTheMorningDoesNotRingBeforeTheAnswer(_ source: Source) async {
        let w = World(source)
        await w.working()
        await w.quit()
        w.clock.advance(by: 9 * 3600)
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(10).isEmpty)
        // the network is up: the first answer, and nothing rings
        w.now.set { $0.service = .answers }
        w.ask()
        await w.reads()
        #expect(w.pass(15).isEmpty && w.rings == 0)
        await w.quit()
    }

    @Test(arguments: Source.allCases)
    func nothingSetUpNeverRings(_ source: Source) async {
        let w = World(source)
        w.open(setUp: false)
        w.model.sourceKind = .sukrara
        #expect(w.pass(180).isEmpty)
        // an online source picked with nobody signed in: Connect is open, nothing to alert about
        if source == .libreLinkUp || source == .careLink {
            w.model.sourceKind = source.kind
            if source == .careLink { w.configure() }
            try? await Task.sleep(for: .milliseconds(100))
            #expect(w.pass(180).isEmpty)
        }
        await w.quit()
    }

    /// Signed out by the person, also while the service was not answering.
    @Test(arguments: [Source.libreLinkUp, .careLink], [World.Service.answers, .down])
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
        } else {
            w.model.signOutCareLink()
            await w.until { w.model.careLinkSnapshot.username.isEmpty }
        }
        try? await Task.sleep(for: .milliseconds(50))
        #expect(w.pass(180).isEmpty)
        await w.quit()
        // and not after the next start either
        w.open(setUp: source == .careLink)
        if source == .libreLinkUp { w.model.sourceKind = .libreLinkUp }
        try? await Task.sleep(for: .milliseconds(100))
        #expect(w.pass(180).isEmpty)
        await w.quit()
    }

    /// A sensor that ended before the restart, or that warms up: no reading is expected.
    @Test(arguments: [Source.libreLinkUp, .nightscout])
    func aSensorThatEndedKeepsQuietAfterARestart(_ source: Source) async {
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
        #expect(w.pass(180).isEmpty)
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
        // the sleep doesn't count, the minutes awake before it do
        #expect(w.pass(30) == [14])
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
        #expect(awake == [19])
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

    // MARK: the Keychain

    /// A Keychain that can't be read isn't a refused password: it says so, *No data* counts, and glucose comes back by
    /// itself once it can be read.
    @Test(arguments: [Source.libreLinkUp, .careLink])
    func aKeychainThatCannotBeReadSaysSoRingsAndIsTriedAgain(_ source: Source) async {
        let w = World(source)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        await w.quit()
        secrets.lock(true)
        w.open()
        let reason = NoDataReason.accountUnreadable(service: source == .careLink ? "CareLink" : "LibreLinkUp")
        await w.until { w.model.noDataReason == reason }
        #expect(w.model.noDataReason == reason)
        #expect(!w.model.libreLinkUpSnapshot.signInAgain && !w.model.careLinkSnapshot.signInAgain)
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
            http: FakeLibreLinkUpHTTP { _ in nil }, live: InMemoryReadingsStore(), graph: InMemoryReadingsStore(),
            state: JSONFileStore(url: w.dir.appending(path: "other.json")), secrets: secrets, clock: w.clock,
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
        #expect(notifier.posts.isEmpty && wake.at == clock.now.addingTimeInterval(20 * 60))
        clock.advance(by: 20 * 60)
        alerts.tick()
        #expect(notifier.posts.count == 1)
        // the Keychain answers: nobody is followed after all
        model.apply(FollowerSnapshot.empty)
        #expect(alerts.nextWake == nil)
    }

    // MARK: this Mac's clock

    /// A clock more than 5 minutes behind: the new readings are dropped, and it is the clock that is named, not a phone.
    @Test(arguments: [Source.libreLinkUp, .nightscout])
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
    @Test(arguments: [Source.libreLinkUp, .nightscout], [false, true])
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
