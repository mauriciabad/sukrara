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

/// This Mac's clock set back while somebody is followed (#396), the whole way: their phone's messages over a relay, the follower,
/// the app, its card and its alert rules.
@Suite struct FollowingClockTests {
    /// What the person sees and hears each minute of the same hour, with the clock right and set back: five readings, the clock,
    /// five more, a low, and nothing any more.
    @Test func theSameHourWhateverThisMacsClockSays() async throws {
        let right = try await hour(back: 0)
        #expect(right.firstIndex { $0.contains("low") } == 10)
        #expect(right.contains { $0.contains("no_data") })
        for back in [4, 30] {
            #expect(try await hour(back: back) == right, "\(back) min back")
        }
    }

    /// Whoever begins to follow with the app running has the same (it was the start of the app alone that handed the clock on).
    @Test func theSameHourForSomebodyJustFollowed() async throws {
        let right = try await hour(back: 0, joins: true)
        #expect(right.firstIndex { $0.contains("low") } == 10)
        #expect(try await hour(back: 30, joins: true) == right)
    }

    /// This Mac's clock is right all along, and the wearer's was ahead from minute 2 to 9: from their first reading of the right time
    /// on, the hour is the one it always was. The low is in minute 11. `relay`: whether one says what time it is (Bluetooth says none).
    @Test(arguments: [12, 40], [true, false])
    func theWearersPhoneAheadForAWhileLeavesNothingBehind(_ ahead: Int, relay: Bool) async throws {
        let right = try await hour(back: 0)
        let other = try await hour(back: 0, ahead: ahead, relay: relay)
        #expect(other.dropFirst(9) == right.dropFirst(9))
    }

    private func hour(back: Int, joins: Bool = false, ahead: Int = 0, relay: Bool = false) async throws -> [String] {
        let phone = try WearersPhone(followedBy: "Mac")
        let device = FakeClock(phone.start, steady: true)
        let clock = HeardClock(device)
        let secrets = InMemorySecretStore()
        if !joins { secrets.write(phone.follower, account: KeychainStore.followerAccount) }
        let home = FileManager.default.temporaryDirectory.appending(path: "following-clock-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: home) }
        let hub = phone.hub
        let follower = FollowerRuntime(
            secrets: secrets, stores: .files(SukraraPaths(home: home), clock: clock), crypto: NostrSDKCrypto(),
            clock: clock, me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in hub.connect() },
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        let (notifier, wake) = (RecordingNotifier(), RecordingWake())
        var settings = AlertSettings()
        settings.source = .own
        let alerts = AlertController(
            settings: settings, clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts, follower: follower)
        model.sourceKind = .sukrara
        model.run()
        if joins {
            try await follower.join(invite: phone.invite)
            await until { hub.relays.count == 1 }
            let state = try #require(secrets.read(account: KeychainStore.followerAccount))
            try await phone.letsIn(joined: state)
        } else {
            await until { hub.relays.count == 1 }
            await phone.letsIn()
        }
        await until { model.link.isFollowing && hub.relays.count == 2 }

        if relay { await hub.says(device.now) }

        var minutes: [String] = []
        for m in 1...60 {
            device.advance(by: 60)
            // the right time, whatever this Mac says
            let now = phone.start.addingTimeInterval(TimeInterval(m * 60))
            if m == 6 {
                device.set(forward: TimeInterval(-back * 60))
                model.systemTimeChanged()
            }
            if m <= 11 {
                let theirs = now.addingTimeInterval((2...9).contains(m) ? TimeInterval(ahead * 60) : 0)
                try await phone.reads(m == 11 ? 62 : 120, at: theirs)
                if relay, theirs != now {
                    try await Task.sleep(for: .milliseconds(50))  // refused, as ever
                } else {
                    await until { model.readings.last?.t == theirs }
                }
            }
            if let at = wake.at, at <= clock.now { alerts.tick() }
            model.systemTimeChanged()
            let posts = notifier.posts.compactMap { post -> String? in
                guard case .post(let kind, _, let rings, _) = post else { return nil }
                // (why there is no data comes by the connection's own timers, not by this clock: said again without sound)
                return !rings && kind == .noData ? nil : kind.rawValue + (rings ? "" : " silent")
            }
            notifier.calls = []
            let age = model.readings.last.map { Int(clock.now.timeIntervalSince($0.t) / 60) } ?? -1
            minutes.append("\(m): \(model.look.text ?? "-") \(model.look.state) \(age) min \(posts)")
        }
        if back > 5 { #expect(clock.behind == TimeInterval(back * 60)) }
        await model.stop()
        return minutes
    }

    /// Up to 10 s: the follower and the app work on tasks of their own.
    private func until(_ condition: () -> Bool) async {
        for _ in 0..<1000 where !condition() { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(condition())
    }

    /// Insulin logged as *Now* with this Mac's clock 40 min behind has the time that the alert rules go by: 40 minutes older, its quiet
    /// would end after 20 of its 60, and the high ask for a second dose. Every window that dates an entry by itself.
    @MainActor @Test func aDoseLoggedNowIsOfTheTimePutRight() {
        let app = AppModel(
            plan: LaunchPlan(
                mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp"))),
            clock: FakeClock())
        let list = TreatmentsModel(rows: [], canWrite: true, actions: nil)
        let dose = Treatment(id: "i", k: .rapid, a: 4, t: 0, u: 1, o: .mac)
        let right = Date().addingTimeInterval(40 * 60)
        HeardClock.shared.heard(right, live: true)
        // nothing else runs until it is over: the app's clock is everybody's
        defer { HeardClock.shared.forget() }
        let nows = [
            AddTreatmentView(focus: .rapid, save: { _, _ in }, cancel: {}).now(),
            TreatmentsView(model: list, add: {}).now(),
            EditTreatmentView(treatment: dose, save: { _, _, _, _ in true }, cancel: {}).now(),
            PumpPageModel(treatments: list, app: app).now(),
            InfusionSetModel(app: app, treatments: list, store: InMemorySettingsStore()).now(),
        ]
        for now in nows { #expect(abs(now.timeIntervalSince(right)) < 5) }
    }
}
