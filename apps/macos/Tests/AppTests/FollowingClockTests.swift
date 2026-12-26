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

    private func hour(back: Int) async throws -> [String] {
        let phone = try WearersPhone(followedBy: "Mac")
        let device = FakeClock(phone.start, steady: true)
        let clock = HeardClock(device)
        let secrets = InMemorySecretStore()
        secrets.write(phone.follower, account: KeychainStore.followerAccount)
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
        await until { hub.relays.count == 1 }
        await phone.letsIn()
        await until { model.link.isFollowing && hub.relays.count == 2 }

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
                try await phone.reads(m == 11 ? 62 : 120, at: now)
                await until { model.readings.last?.t == now }
            }
            if let at = wake.at, at <= clock.now { alerts.tick() }
            model.systemTimeChanged()
            let posts = notifier.posts.compactMap { post -> String? in
                guard case .post(let kind, _, let rings, _) = post else { return nil }
                return kind.rawValue + (rings ? "" : " silent")
            }
            notifier.calls = []
            let age = model.readings.last.map { Int(clock.now.timeIntervalSince($0.t) / 60) } ?? -1
            minutes.append("\(m): \(model.look.text ?? "-") \(model.look.state) \(age) min \(posts)")
        }
        if back > 5 { #expect(clock.behind == TimeInterval(back * 60)) }
        await model.stop()
        return minutes
    }

    /// Up to 3 s: the follower and the app work on tasks of their own.
    private func until(_ condition: () -> Bool) async {
        for _ in 0..<300 where !condition() { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(condition())
    }
}
