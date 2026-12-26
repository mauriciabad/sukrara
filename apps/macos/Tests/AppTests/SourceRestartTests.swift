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

/// What a source keeps from before Sukrara opened, or from the last time it was read, says nothing about now (#353): its
/// last reading rings no high or low, an ended sensor keeps nothing quiet in a source picked again, an account that is gone
/// is said and still counts, and a Keychain the person refused is asked again only by them.
@MainActor @Suite struct SourceRestartTests {
    typealias World = NoDataAlarmWorld
    typealias Source = NoDataAlarmWorld.Source

    // MARK: opening rings nothing by itself

    /// A high quieted by the insulin logged, Sukrara opens again and the service is down: at that moment the insulin isn't
    /// known yet. *No data* still counts from that reading, and names it.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink, .dexcomShare])
    func openingNeverRingsAQuietedHigh(_ source: Source) async {
        let w = World(source)
        await w.working()
        let now = w.clock.now
        let dose = Treatment(
            k: .rapid, a: 3, t: Int64(now.timeIntervalSince1970), u: Int64(now.timeIntervalSince1970 * 1000), o: .mac)
        let logged =
            switch source {
            case .libreLinkUp: await w.model.writeLibreLinkUp(dose)
            case .careLink: await w.model.writeCareLink(dose)
            case .dexcomShare: await w.model.writeDexcomShare(dose)
            default: await w.model.writeNightscout(dose)
            }
        #expect(logged)
        w.clock.advance(by: 300)
        w.now.set { $0.mgdl = 240 }
        w.ask()
        await w.until { w.model.readings.last?.mgdl == 240 }
        #expect(w.model.readings.last?.mgdl == 240 && w.otherRings == 0)
        await w.quit()
        w.clock.advance(by: 120)
        w.now.set { $0.service = .down }
        w.notifier.calls = []
        w.notifier.values = []
        w.open()
        await w.unanswered()
        let rang = w.pass(30)
        #expect(w.otherRings == 0, "\(w.notifier.calls)")
        #expect(rang == [17])
        #expect(w.notifier.values == [240], "No data names the last reading")
        await w.quit()
    }

    /// A low with nothing logged, opened again before the service answers: nothing; its first answer is judged as ever.
    @Test func theFirstAnswerIsWhatRings() async {
        let w = World(.nightscout)
        w.now.set { $0.mgdl = 65 }
        await w.working()
        #expect(w.otherRings == 1)
        await w.quit()
        w.clock.advance(by: 360)
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(2).isEmpty && w.otherRings == 1)
        w.now.set { $0.service = .answers }
        w.ask()
        await w.reads()
        await w.until { w.otherRings == 2 }
        #expect(w.otherRings == 2)
        await w.quit()
    }

    /// A low that was up when Sukrara closed is still up when it opens, without a sound, while the service is down; the
    /// first answer decides.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink, .dexcomShare])
    func aLowThatWasUpStaysUpOverARestart(_ source: Source) async {
        let w = World(source)
        w.now.set { $0.mgdl = 62 }
        await w.working()
        #expect(w.otherRings == 1)
        await w.quit()
        w.clock.advance(by: 120)
        w.now.set { $0.service = .down }
        w.notifier.calls = []
        w.open()
        await w.unanswered()
        w.pass(5)
        #expect(w.alerts.ui.active[.level]?.kind == .low && w.alerts.ui.isAlerting)
        #expect(w.otherRings == 0 && !w.notifier.calls.contains(.clear(.level)), "\(w.notifier.calls)")
        w.now.set {
            $0.service = .answers
            $0.mgdl = 112
        }
        w.ask()
        await w.reads()
        await w.until { w.alerts.ui.active[.level] == nil }
        #expect(w.alerts.ui.active[.level] == nil && w.otherRings == 0)
        await w.quit()
    }

    /// The same on a follower's Mac with its own rules, which gets the wearer's stored readings as it opens.
    @Test func aFollowersLowStaysUpOverARestart() {
        let clock = FakeClock(), kept = MemoryAlertStore(), notifier = RecordingNotifier(), wake = RecordingWake()
        var settings = AlertSettings()
        settings.source = .own
        func open() -> (AppModel, AlertController) {
            let alerts = AlertController(
                settings: settings, clock: clock, store: kept, notifier: notifier, wake: wake)
            let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
            let model = AppModel(plan: plan, clock: clock, alerts: alerts)
            model.sourceKind = .sukrara
            return (model, alerts)
        }
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 62, sensorRate: 0)]
        open().0.apply(snapshot)
        #expect(notifier.posts.count == 1)
        clock.advance(by: 6 * 60)
        notifier.calls = []
        let (model, alerts) = open()
        model.apply(snapshot)
        alerts.tick()
        #expect(alerts.ui.active[.level]?.kind == .low && !notifier.calls.contains(.clear(.level)))
        #expect(!notifier.posts.contains { if case .post(_, _, true, _) = $0 { true } else { false } })
        snapshot.readings.append(Reading(t: clock.now, mgdl: 104, sensorRate: 0))
        model.apply(snapshot)
        #expect(alerts.ui.active[.level] == nil && notifier.calls.contains(.clear(.level)))
    }

    /// A follower's Mac shows the wearer's stored readings before it has heard them: neither with the wearer's alerts (the
    /// default) nor with its own do they ring; a new reading does.
    @Test(arguments: [AlertSource.wearer, .own])
    func openingAFollowersMacNeverRingsTheStoredReading(_ rules: AlertSource) {
        let clock = FakeClock(), kept = MemoryAlertStore(), notifier = RecordingNotifier(), wake = RecordingWake()
        var settings = AlertSettings()
        settings.source = rules
        func open() -> (AppModel, AlertController) {
            let alerts = AlertController(
                settings: settings, clock: clock, store: kept, notifier: notifier, wake: wake)
            let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
            let model = AppModel(plan: plan, clock: clock, alerts: alerts)
            model.sourceKind = .sukrara
            return (model, alerts)
        }
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 260, sensorRate: 0)]
        open().0.apply(snapshot)
        notifier.calls = []
        clock.advance(by: 11 * 60)  // its 10 min repeat is due
        let (model, alerts) = open()
        model.apply(snapshot)
        model.apply(snapshot)
        alerts.tick()
        #expect(!notifier.posts.contains { if case .post(_, _, true, _) = $0 { true } else { false } })
        // no data counts from the stored reading, as before
        #expect(wake.at.map { $0 <= clock.now.addingTimeInterval(9 * 60) } ?? false)
        snapshot.readings.append(Reading(t: clock.now, mgdl: 262, sensorRate: 0))
        model.apply(snapshot)
        #expect(
            notifier.posts.contains { if case .post(.veryHigh, _, true, _) = $0 { true } else { false } }
                == (rules == .own))
    }

    nonisolated enum Change: CaseIterable, Sendable { case closed, opened, running }

    /// This Mac's clock set back an hour while Sukrara was closed, just after it opened, or in one run: the wearer's last
    /// reading keeps its own time and is handed on again and again. It never counts as taken now, so it rings no high after
    /// the opening and doesn't put *No data* off; a new one rings.
    @Test(arguments: Change.allCases)
    func aStoredReadingIsNoNewsAfterTheClockIsSetBack(_ change: Change) {
        let clock = FakeClock(), kept = MemoryAlertStore(), notifier = RecordingNotifier(), wake = RecordingWake()
        var settings = AlertSettings()
        settings.source = .own
        func open() -> (AppModel, AlertController) {
            let alerts = AlertController(
                settings: settings, clock: clock, store: kept, notifier: notifier, wake: wake)
            let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
            let model = AppModel(plan: plan, clock: clock, alerts: alerts)
            model.sourceKind = .sukrara
            return (model, alerts)
        }
        func rang() -> [AlertKind] {
            notifier.posts.compactMap { if case .post(let kind, _, true, _) = $0 { kind } else { nil } }
        }
        let start = clock.now
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: start, mgdl: 260, sensorRate: 0)]
        var (model, alerts) = open()
        model.apply(snapshot)
        #expect(rang() == [.veryHigh])
        notifier.calls = []
        clock.advance(by: 120)
        if change == .closed { clock.set(forward: -3600) }
        if change != .running {
            (model, alerts) = open()
            model.apply(snapshot)
        }
        if change != .closed {
            alerts.tick()
            clock.set(forward: -3600)
            alerts.tick()
        }
        for _ in 0..<25 {
            clock.advance(by: 60)
            model.apply(snapshot)
            alerts.tick()
        }
        // in one run the high's repeat at 10 min is the usual one: its reading isn't 15 min old yet
        #expect(rang() == (change == .running ? [.veryHigh, .noData] : [.noData]))
        notifier.calls = []
        snapshot.readings.append(Reading(t: start.addingTimeInterval(27 * 60), mgdl: 262, sensorRate: 0))
        model.apply(snapshot)
        #expect(rang() == [.veryHigh])
    }

    // MARK: a sensor kept from the last time

    /// Back in a source whose sensor ended while another one was read: nothing comes, so it rings; also when Sukrara opens
    /// again meanwhile.
    @Test(arguments: [Source.libreLinkUp, .nightscout, .careLink, .dexcomShare], [false, true])
    func backInASourceWhoseSensorEndedRings(_ source: Source, _ reopened: Bool) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 3600
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        #expect(w.model.sensor != nil)
        w.leave()
        await w.until { w.model.readings.isEmpty }
        w.clock.advance(by: 21 * 86_400)
        w.now.set { $0.service = .down }
        w.pick()
        await w.unanswered()
        var rang = w.pass(8)
        if reopened {
            await w.quit()
            w.open()
            await w.unanswered()
        }
        rang += w.pass(30).map { 8 + $0 }
        #expect(rang == [20])
        await w.quit()
    }

    /// It answers, with neither a reading nor a sensor: that says nothing about the sensor kept from three weeks ago either.
    @Test(arguments: [Source.libreLinkUp, .careLink], [false, true])
    func anEmptyAnswerDoesNotMakeAnEndedSensorCount(_ source: Source, _ reopened: Bool) async {
        let w = World(source)
        let end = Int(w.clock.now.timeIntervalSince1970) + 3600
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        await w.until { w.model.sensor != nil }
        #expect(w.model.sensor != nil)
        w.leave()
        await w.until { !w.model.libreLinkUpSnapshot.monitoring && !w.model.careLinkSnapshot.monitoring }
        w.clock.advance(by: 21 * 86_400)
        w.now.set {
            $0.service = .empty
            $0.sensorStart = nil
        }
        func answered() async {
            func outcome() -> SourceHealth.Outcome? {
                source == .careLink ? w.model.careLinkSnapshot.outcome : w.model.libreLinkUpSnapshot.outcome
            }
            await w.until { outcome() == .ok }
            #expect(outcome() == .ok)
            try? await Task.sleep(for: .milliseconds(20))
        }
        w.pick()
        await answered()
        var rang = w.pass(8)
        if reopened {
            await w.quit()
            w.open()
            await answered()
        }
        rang += w.pass(30).map { 8 + $0 }
        #expect(rang == [20])
        await w.quit()
    }

    /// The source answers and says that sensor: it is now's, and ended: quiet while it goes on saying so. After the next
    /// start it has 20 minutes to say it again (the owner's decision of 23 December 2026).
    @Test func anEndedSensorTheSourceSaysAgainIsQuiet() async {
        let w = World(.libreLinkUp)
        let end = Int(w.clock.now.timeIntervalSince1970) + 3600
        w.now.set { $0.sensorStart = end - 15 * 86_400 }
        await w.working()
        w.leave()
        await w.until { w.model.readings.isEmpty }
        w.clock.advance(by: 21 * 86_400)
        w.now.set { $0.age = 21 * 86_400 - 3600 }
        w.pick()
        await w.until { w.model.libreLinkUpSnapshot.outcome == .ok }
        try? await Task.sleep(for: .milliseconds(20))
        for _ in 0..<4 {
            #expect(w.pass(15).isEmpty)
            let asked = w.clock.now
            w.ask()
            await w.until { w.answered == asked }
            #expect(w.answered == asked)
        }
        await w.quit()
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        #expect(w.pass(60) == [20])
        await w.quit()
    }

    // MARK: an account that is gone

    /// The saved account is missing or damaged (an update that reads another format): someone was being read, so it counts,
    /// the panel says what is wrong, and signing in again reads on.
    @Test(arguments: [Source.libreLinkUp, .careLink, .dexcomShare], [false, true])
    func anAccountThatIsGoneCountsAndSaysSo(_ source: Source, _ damaged: Bool) async throws {
        let w = World(source)
        await w.working()
        await w.quit()
        let item = try #require(source.secret)
        if damaged {
            try w.secrets.write(Data(#"{"v":9}"#.utf8), account: item)
        } else {
            try w.secrets.delete(account: item)
        }
        w.open()
        let reason = NoDataReason.accountLost(service: source.service)
        await w.until { w.model.noDataReason == reason }
        #expect(w.model.noDataReason == reason && reason.action == .source)
        #expect(w.pass(30) == [19])
        await w.signIn()
        w.ask()
        await w.reads()
        #expect(w.model.noDataReason == nil)
        await w.quit()
    }

    /// The first start of this version: nothing it reads says who was signed in to CareLink before. The settings say that
    /// MiniMed is the source, so an account that macOS doesn't give, or that is damaged, counts all the same.
    @Test(arguments: [false, true])
    func careLinkCountsWithoutKnowingWhoseItWas(_ damaged: Bool) async throws {
        let w = World(.careLink)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        await w.quit()
        try FileManager.default.removeItem(at: w.dir.appending(path: "reads.json"))
        if damaged {
            try secrets.write(Data(#"{"v":9}"#.utf8), account: MacSettings.careLinkSecretAccount)
        } else {
            secrets.refuse()
        }
        w.open()
        let reason: NoDataReason =
            damaged ? .accountLost(service: "CareLink") : .accountRefused(service: "CareLink")
        await w.until { w.model.noDataReason == reason }
        #expect(w.model.noDataReason == reason && w.model.careLinkSnapshot.username.isEmpty)
        #expect(w.pass(30) == [19])
        secrets.lock(false)
        if damaged { await w.signIn() }
        w.ask()
        await w.reads()
        #expect(w.model.noDataReason == nil)
        await w.quit()
    }

    /// The same mutes hold while whose account it is isn't known and once it is: it's the same person. Another person's
    /// account signed in instead starts without them.
    @Test(arguments: [false, true])
    func theMutesWaitForWhoseAccountItIs(_ another: Bool) async throws {
        let w = World(.careLink)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        w.alerts.perform(.muteAll(until: w.clock.now.addingTimeInterval(8 * 3600)))
        await w.quit()
        try FileManager.default.removeItem(at: w.dir.appending(path: "reads.json"))
        secrets.refuse()
        w.open()
        await w.until { w.model.careLinkSnapshot.keychainRefused }
        #expect(w.alerts.ui.muteAllUntil != nil)
        secrets.lock(false)
        if another {
            w.now.set { $0.account = "leo_g" }
            await w.signIn()
        } else {
            w.ask()
        }
        await w.reads()
        #expect((w.alerts.ui.muteAllUntil == nil) == another)
        await w.quit()
    }

    /// macOS asks about the Keychain and nobody answers: CareLink's source is held up and never says a word.
    @Test func careLinkCountsBeforeItsSourceSaysAnything() {
        let clock = FakeClock(), notifier = RecordingNotifier(), wake = RecordingWake()
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts, careLink: AppModelCareLinkTests.Silent())
        model.sourceKind = .miniMed
        model.careLinkConfig = CareLinkConfig(patient: "")
        clock.advance(by: 20 * 60)
        if let at = wake.at, at <= clock.now { alerts.tick() }
        #expect(notifier.posts.contains { if case .post(.noData, _, true, _) = $0 { true } else { false } })
        // it says that nobody is signed in: nothing to alert about
        var nobody = CareLinkSnapshot.off
        nobody.nobody = true
        model.apply(careLink: nobody)
        #expect(wake.at == nil)
    }

    /// Nothing counted since Sukrara opened, and another person is picked: nothing of the one before is theirs.
    @Test func thePersonPickedFirstAfterOpeningInheritsNothing() async {
        let w = World(.libreLinkUp)
        await w.working()
        w.alerts.perform(.muteAll(until: w.clock.now.addingTimeInterval(8 * 3600)))
        await w.quit()
        w.now.set { $0.service = .down }
        w.notifier.values = []
        w.open(setUp: false)
        w.model.sourceKind = .libreLinkUp
        #expect(w.alerts.ui.muteAllUntil != nil)
        w.configure(leo: true)
        #expect(w.alerts.ui.muteAllUntil == nil)
        await w.unanswered()
        #expect(w.pass(30) == [20])
        #expect(w.notifier.values == [nil], "never the last reading of the person before")
        await w.quit()
    }

    /// The same person keeps their mutes over a restart.
    @Test(arguments: Source.allCases)
    func theSamePersonKeepsTheirMutesOverARestart(_ source: Source) async {
        let w = World(source)
        await w.working()
        w.alerts.perform(.muteAll(until: w.clock.now.addingTimeInterval(8 * 3600)))
        await w.quit()
        w.open()
        await w.reads()
        #expect(w.alerts.ui.muteAllUntil != nil)
        await w.quit()
    }

    // MARK: the Keychain refused

    /// *Deny*: asked once at the start, never again by itself (the network, the Mac waking); *Try Again* asks, and a yes
    /// brings the glucose back. It says so meanwhile, and *No data* counts.
    @Test(arguments: [Source.libreLinkUp, .careLink, .dexcomShare], [Int32(-128), -25293])
    func aRefusedKeychainIsAskedAgainOnlyByThePerson(_ source: Source, _ status: Int32) async {
        let w = World(source)
        let secrets = LockableSecretStore()
        w.secrets = secrets
        await w.working()
        await w.quit()
        secrets.refuse(status)
        let reads = secrets.reads
        w.open()
        let reason = NoDataReason.accountRefused(service: source.service)
        await w.until { w.model.noDataReason == reason }
        #expect(w.model.noDataReason == reason && reason.action == .retry)
        #expect(secrets.reads - reads == 1)
        w.model.didWake()
        w.model.network(online: false)
        w.model.network(online: true)
        w.model.networkCameBack()
        try? await Task.sleep(for: .milliseconds(100))
        #expect(secrets.reads - reads == 1)
        #expect(w.model.noDataReason == reason)
        #expect(w.pass(30) == [19])
        w.model.retrySource()
        await w.until { secrets.reads - reads == 2 }
        try? await Task.sleep(for: .milliseconds(50))
        #expect(secrets.reads - reads == 2 && w.model.noDataReason == reason)
        secrets.lock(false)
        w.model.retrySource()
        await w.reads()
        #expect(w.model.noDataReason == nil)
        await w.quit()
    }

    /// The secrets the app holds (Nightscout's token): the same.
    @Test func aRefusedTokenIsAskedAgainOnlyByThePerson() async {
        let secrets = LockableSecretStore()
        secrets.refuse()
        let waits = NoDataAlarmTests.Waits()
        var changes = 0
        let token = KeptSecret(sleep: { _ = waits.add($0) }) { try NightscoutModel.readSecret(secrets) }
        token.onChange = { changes += 1 }
        try? await Task.sleep(for: .milliseconds(50))
        #expect(token.unreadable && token.refused && secrets.reads == 1 && waits.all.isEmpty)
        token.readNow(byPerson: false)
        #expect(secrets.reads == 1)
        token.readNow(byPerson: true)
        #expect(secrets.reads == 2 && changes == 0)
        secrets.lock(false)
        token.readNow(byPerson: true)
        #expect(!token.unreadable && !token.refused && changes == 1)
        var config = NightscoutSnapshot.off
        config.keychainUnreadable = true
        config.keychainRefused = true
        #expect(SourceTrouble.of(config) == .accountRefused(service: "Nightscout"))
        #expect(NightscoutStatus.of(config, now: Date()).action == .tryAgain)
    }
}
