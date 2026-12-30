// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Testing

@testable import PhoneModel

/// What someone followed says, in the order the hub may hear it.
// the limit is for one that hangs: all tests share the main thread, and in the whole set each waits minutes for the others
@Suite(.timeLimit(.minutes(15))) struct FollowLiveTests {
    /// Their pump's alarm came before the app knew whose it is: another person's history ends every alert, so it is told
    /// after that.
    @Test func aPumpAlarmFromBeforeTheirNameIsToldAfterIt() async throws {
        let follower = HandFollower()
        let live = FollowLive(follower, clock: SystemClock(), known: { nil }, isOnline: { true })
        var told: [String] = []
        live.start(since: nil) { news in
            switch news {
            case .history(let id): told.append("history \(id ?? "nobody")")
            case .pumpAlarms(let now): told.append("alarms \(now.open.map(\.kind.rawValue))")
            default: break
            }
        }
        let now = Int64(Date.now.timeIntervalSince1970)
        let caps = PumpCaps(
            liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: true, sendsMax: true,
            liveBolus: true)
        let info = PumpSourceInfo(
            id: "minimed", model: nil, algorithm: .unknown, caps: caps, rank: .pump, everyS: 300, delayS: 0)
        func alarm(_ kind: AlarmKind) -> PumpUpdate {
            PumpUpdate(status: PumpStatus(t: now), alarms: [PumpAlarm(kind: kind, code: kind.rawValue, t: now)])
        }
        follower.pumpSays.yield(.source(info, alarm(.occlusion)))
        for _ in 0..<20 { await Task.yield() }
        try await Task.sleep(for: .milliseconds(50))
        #expect(told.isEmpty)

        var theirs = FollowerSnapshot.empty
        theirs.link = .following(wearer: "Ana", canWrite: true)
        theirs.identity = "ana"
        follower.says.yield(theirs)
        let theirHistory = "history \(KeptHistory.id(.sukrara, "ana"))"
        for _ in 0..<100 where told.count < 2 { try await Task.sleep(for: .milliseconds(20)) }
        #expect(told == [theirHistory, "alarms [\"occlusion\"]"])

        // from then on as it comes, and once each
        follower.pumpSays.yield(.update(alarm(.insulinEmpty)))
        follower.says.yield(theirs)
        for _ in 0..<100 where told.count < 3 { try await Task.sleep(for: .milliseconds(20)) }
        #expect(told.dropFirst(2) == ["alarms [\"\(AlarmKind.insulinEmpty.rawValue)\"]"])
        await live.stop()
    }
}

/// A follower whose every word is said by the test.
private struct HandFollower: FollowerService {
    private let snapshotsOut: AsyncStream<FollowerSnapshot>
    let says: AsyncStream<FollowerSnapshot>.Continuation
    private let pumpOut: AsyncStream<FollowerPump>
    let pumpSays: AsyncStream<FollowerPump>.Continuation

    init() {
        (snapshotsOut, says) = AsyncStream.makeStream()
        (pumpOut, pumpSays) = AsyncStream.makeStream()
    }

    func snapshots() async -> AsyncStream<FollowerSnapshot> { snapshotsOut }
    func pump() async -> AsyncStream<FollowerPump> { pumpOut }
    func alerts() async -> AsyncStream<AlertPayload> { AsyncStream { $0.finish() } }
    func readings(since: Date) async -> [Reading] { [] }
    func start() async {}
    func stop() async {}
    func reconnect() async {}
    func lookUp(link: String) async throws(FollowerJoinError) -> Invite { throw .invalidLink }
    func join(invite: Invite) async throws(FollowerJoinError) { throw .invalidLink }
    func cancelJoin() async {}
    func joinNearby(_ offer: NearbyOffer) async throws(FollowerJoinError) { throw .invalidLink }
    func confirmNearby(same: Bool) async -> Bool { false }
    func setProfile(name: String, avatar: Avatar?) async {}
    func searchNearby(_ on: Bool) async {}
    func unfollow(keepHistory: Bool) async {}
    func send(_ treatment: Treatment) async -> TreatmentSendResult { .notAllowed }
}
