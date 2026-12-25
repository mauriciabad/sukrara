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

/// contracts/protocol/sync/first-hours.json `runs`: the hours of the last day as somebody is let in, in one order and another, through
/// the follower, the app and its alert rules. The first hour is what *No data* counts from (contracts/alerts/SPEC.md "The source's
/// start"), so the wearer's phone sends the newest first (Android `FirstHoursTest`, which has the sender too).
@Suite struct FirstHoursTests {
    @Test func theFirstHourDecidesWhatNoDataCountsFrom() async throws {
        let data = try Data(contentsOf: Contracts.url("protocol/sync/first-hours.json"))
        let fixture = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let keys = try #require(fixture["keys"] as? [String: [String: String]])
        let events = try #require(fixture["events"] as? [String: Any])
        let now = try #require(fixture["now"] as? Int)
        for run in try #require(fixture["runs"] as? [[String: Any]]) {
            let name = try #require(run["name"] as? String)
            var state = FollowerState(
                follower: try #require(SecretKeyHex(keys["F"]!["sec"]!)), identity: keys["I"]!["pub"]!, token: "t",
                code: "0000", pair: nil, me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
            state.status = .requested
            let secrets = InMemorySecretStore()
            secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
            let clock = FakeClock(Date(timeIntervalSince1970: Double(now)))
            let home = FileManager.default.temporaryDirectory.appending(path: "first-hours-\(UUID().uuidString)")
            defer { try? FileManager.default.removeItem(at: home) }
            let hub = FakeRelayHub()
            let follower = FollowerRuntime(
                secrets: secrets, stores: .files(SukraraPaths(home: home), clock: clock), crypto: NostrSDKCrypto(),
                clock: clock, me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in hub.connect() },
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
            let notifier = RecordingNotifier()
            let alerts = AlertController(
                settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier,
                wake: RecordingWake())
            let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
            let model = AppModel(plan: plan, clock: clock, alerts: alerts, follower: follower)
            model.sourceKind = .sukrara
            model.run()
            await until { hub.relays.count == 1 }

            for step in try #require(run["order"] as? [String]) {
                let had = model.readings(since: .distantPast).count
                await hub.push(try #require(SignedEvent.decode(json: JSONText.encode(events[step]!))))
                switch step {
                // the key names other relays: the follower connects there
                case "key": await until { model.link.isFollowing && hub.relays.count == 2 }
                case "roster": continue
                // the app has seen each hour before the next one comes, as when they come one by one
                default: await until { model.readings(since: .distantPast).count > had }
                }
            }
            let rang = notifier.posts.compactMap {
                if case .post(let kind, _, true, _) = $0 { kind.rawValue } else { nil }
            }
            #expect(rang == run["rings"] as? [String], "\(name)")
            await model.stop()
        }
    }

    /// Up to 3 s: the follower and the app work on tasks of their own.
    private func until(_ condition: () -> Bool) async {
        for _ in 0..<300 where !condition() { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(condition())
    }
}
