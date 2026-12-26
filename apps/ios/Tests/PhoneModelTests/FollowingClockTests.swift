// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// This iPhone's clock set back while somebody is followed (#396), the whole way: their phone's messages over a relay, the follower,
/// the desk of the sources, the hub with its alert rules, the card and the rings planned ahead.
struct FollowingClockTests {
    /// What the person sees and hears each minute of the same hour, with the clock right and set back: five readings, the clock,
    /// five more, a low, and nothing any more.
    @Test func theSameHourWhateverThisIPhonesClockSays() async throws {
        let right = try await hour(back: 0)
        #expect(right.firstIndex { $0.contains("low") } == 10, "\(right.prefix(14))")
        #expect(right.contains { $0.contains("no_data") })
        for back in [4, 30] {
            #expect(try await hour(back: back) == right, "\(back) min back")
        }
    }

    private func hour(back: Int) async throws -> [String] {
        let phone = try WearersPhone(followedBy: "iPhone")
        let device = FakeClock(phone.start, steady: true)
        let clock = HeardClock(device)
        let secrets = InMemorySecretStore()
        secrets.write(phone.follower, account: KeychainStore.followerAccount)
        let home = URL.temporaryDirectory.appending(
            path: "following-clock-" + UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: home) }
        let hub = phone.hub
        var places = try #require(SourcePlaces.fake(host: "127.0.0.1", home: home, secrets: secrets))
        places.relays = { _, _ in hub.connect() }
        let choice = SourceChoice(
            current: SourceChoice.Read(person: .theirs, kind: .sukrara), follows: phone.identity)
        let folder = places.paths.appSupport
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try JSONEncoder().encode(choice).write(to: folder.appending(path: "source.json"))
        let desk = SourceDesk(places: places, sensor: nil, clock: clock)
        let files = LiveFiles(paths: places.paths)
        var own = AlertSettings()
        own.source = .own
        try files.save(own)
        let (rings, wake, seen) = (Rings(), HandWake(), Seen())
        let logic = LiveLogic(
            desk: desk, files: files, notifier: rings, outside: nil, clock: clock, wake: wake,
            zone: { TimeZone(identifier: "UTC")! })
        var newest: Date?
        logic.start {
            seen.take($0)
            if case .readings(let all) = $0 { newest = all.last.map { Date(timeIntervalSince1970: $0.t) } }
        }
        await logic.settled()
        logic.cameToFront()
        await until("a relay") { hub.relays.count == 1 }
        await phone.letsIn()
        await until("let in") { seen.link.state == .following }

        var minutes: [String] = []
        for m in 1...60 {
            device.advance(by: 60)
            // the right time, whatever this iPhone says
            let now = phone.start.addingTimeInterval(TimeInterval(m * 60))
            if m == 6 { device.set(forward: TimeInterval(-back * 60)) }
            if m <= 11 {
                try await phone.reads(m == 11 ? 62 : 120, at: now)
                await until("minute \(m)") { seen.values.count == m }
            }
            if let at = wake.at, at <= clock.now { wake.ring() }
            await logic.settled()
            let age = Int(clock.now.timeIntervalSince(newest ?? .distantPast) / 60)
            // what iOS rings by itself if Sukrara never runs again
            let ahead = rings.ahead.map { Int($0.at.timeIntervalSince(clock.now) / 60) }.min() ?? -1
            minutes.append("\(m): \(seen.values.last ?? 0) \(age) min \(rings.lines) next in \(ahead) min")
            rings.clearLines()
        }
        if back > 5 {
            #expect(clock.behind == TimeInterval(back * 60))
        }
        _ = await desk.stopFollowing()
        return minutes
    }

    /// Up to 3 s: the follower and the desk work on tasks of their own.
    private func until(_ what: String, _ condition: () -> Bool) async {
        for _ in 0..<300 where !condition() { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(condition(), "\(what)")
    }
}
