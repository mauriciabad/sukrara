// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// The Medtrum pump in the model (docs/54 I5): an EasyView account follows someone, and whether that is the person whose
/// glucose shows isn't known until somebody says so (contracts/sources/sources.json `pumps`: `account`): its pump reaches
/// neither the card nor the stores before that, and never with another person's glucose. Offline: no service, a fake clock, snapshots made here.
@Suite struct AppModelEasyViewTests {
    static let t: Int64 = 1_752_563_491

    static func update(_ t: Int64, iob: Double) -> PumpUpdate? {
        EasyViewPumpMap.update(
            ["updateTime": t, "status": 32, "iob": iob, "remainingDose": 67.8, "remainingTime": 930],
            memory: EasyViewPumpMemory()
        ).0
    }

    static func snapshot(_ name: String, _ uid: String, iob: Double, at time: Int64 = Self.t) -> EasyViewSnapshot {
        snapshot(name, uid, update(time, iob: iob))
    }

    static func snapshot(_ name: String, _ uid: String, _ update: PumpUpdate?) -> EasyViewSnapshot {
        EasyViewSnapshot(
            email: "me@example.com", picked: uid, name: name, health: .live, pump: update, pumpSeq: 1)
    }

    @MainActor static func model(_ store: (any PumpStoring)? = nil) -> AppModel {
        AppModel(
            plan: LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u"))),
            clock: FakeClock(Date(timeIntervalSince1970: TimeInterval(t + 60))), pumpStore: store)
    }

    static func scratch() -> URL {
        FileManager.default.temporaryDirectory.appending(path: "sukrara-easyview-\(UUID().uuidString)")
    }

    static func llu(_ patient: String) -> LibreLinkUpSnapshot {
        var s = LibreLinkUpSnapshot.off
        s.patient = patient
        return s
    }

    @MainActor func waits(_ model: AppModel, for units: Double?) async {
        for _ in 0..<500 where model.pump.status?.iob?.units != units { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.status?.iob?.units == units)
    }

    /// Said to be Ana's, it shows with Ana's glucose alone: gone at once with another person, another account, or a source
    /// that can't tell whose glucose it is, and never by the answer given for the one before.
    @MainActor @Test func itShowsOnlyWithThePersonItWasSaidToBe() async throws {
        let model = Self.model()
        var kept: [String: WhosePump] = [:]
        model.onPumpAnswers = { kept = $0 }
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("ana"))
        let lucia = Self.snapshot("Lucía", "70002", iob: 4.5)
        let id = try #require(lucia.pumpId)
        model.apply(easyView: lucia)
        #expect(model.pump == .none)
        #expect(PumpPerson.asks(id, model.pumpGlucose))
        model.answerPump(id, same: true)
        await waits(model, for: 4.5)
        #expect(kept[id]?.same == true)

        // LibreLinkUp reads another person now
        model.apply(libreLinkUp: Self.llu("leo"))
        #expect(model.pump == .none)
        #expect(PumpPerson.asks(id, model.pumpGlucose))
        model.apply(libreLinkUp: Self.llu("ana"))
        await waits(model, for: 4.5)

        // the account follows someone else now: their first answer is never shown by Ana's yes
        model.apply(easyView: Self.snapshot("Marc", "70003", iob: 9))
        #expect(model.pump == .none)
        try? await Task.sleep(for: .milliseconds(50))
        #expect(model.pump == .none)

        // Juggluco on the network can't say whose it is: nothing is asked, nothing said is kept
        model.sourceKind = .lanJuggluco
        let before = model.pumpAnswers
        model.answerPump(id, same: true)
        #expect(model.pumpAnswers == before)
        #expect(model.pump == .none)
        await model.stop()
    }

    /// EasyView reads Lucía's pump, and LibreLinkUp is changed to Marc: Settings asks if it is his, and the true answer is
    /// *Someone Else's*. Nothing of hers shows with his glucose, also at the next start, and nothing of it is deleted: with her
    /// glucose again and a yes, it is all there.
    @MainActor @Test func saidToBeSomeoneElsesItLeavesAndItsRowsStay() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = Self.store(dir)
        let model = Self.model(store)
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("lucia"))
        let lucia = Self.snapshot("Lucía", "70002", iob: 4.5)
        let id = try #require(lucia.pumpId)
        model.apply(easyView: lucia)
        model.answerPump(id, same: true)
        await waits(model, for: 4.5)
        try await stored([4.5], of: id, in: store)

        model.apply(libreLinkUp: Self.llu("marc"))
        #expect(PumpPerson.asks(id, model.pumpGlucose))
        model.answerPump(id, same: false)
        #expect(model.pump == .none)
        #expect(!PumpPerson.asks(id, model.pumpGlucose))
        for _ in 0..<500 where try await !store.attached().isEmpty { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(try await store.attached().isEmpty)
        #expect(try await store.rows(id)?.iob.map(\.units) == [4.5])
        let answers = model.pumpAnswers
        await model.stop()

        let next = Self.model(store)
        next.sourceKind = .libreLinkUp
        next.apply(libreLinkUp: Self.llu("marc"))
        next.pumpAnswers = answers
        await next.openPump()
        next.apply(easyView: lucia)
        #expect(next.pump == .none)
        next.apply(libreLinkUp: Self.llu("lucia"))
        #expect(next.pump == .none)
        next.answerPump(id, same: true)
        await waits(next, for: 4.5)
        #expect(next.pump.iob.map(\.units) == [4.5])
        await next.stop()
    }

    /// The same child read through the other parent's account: another pump to the Mac, so it is asked about and starts empty,
    /// and what the first account brought is there when that one is read again.
    @MainActor @Test func theSamePersonThroughAnotherAccountLosesNothing() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = Self.store(dir)
        let model = Self.model(store)
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("lucia"))
        let first = Self.snapshot("Lucía", "70002", iob: 4.5, at: Self.t - 600)
        let id = try #require(first.pumpId)
        model.apply(easyView: first)
        model.answerPump(id, same: true)
        await waits(model, for: 4.5)
        try await stored([4.5], of: id, in: store)

        var other = Self.snapshot("Lucía", "70002", iob: 1.25, at: Self.t - 300)
        other.email = "mum@example.com"
        let otherId = try #require(other.pumpId)
        #expect(otherId != id)
        model.apply(easyView: other)
        #expect(model.pump == .none)
        #expect(PumpPerson.asks(otherId, model.pumpGlucose))
        model.answerPump(otherId, same: true)
        await waits(model, for: 1.25)
        #expect(model.pump.iob.map(\.units) == [1.25])
        #expect(try await store.rows(id)?.iob.map(\.units) == [4.5])

        model.apply(easyView: Self.snapshot("Lucía", "70002", iob: 4))
        await waits(model, for: 4)
        #expect(model.pump.iob.map(\.units) == [4.5, 4])
        await model.stop()
    }

    /// Whatever the Mac reads: a parent following their child, LibreLinkUp, a site, CareLink, nothing yet.
    @MainActor @Test func anEasyViewPumpReachesNobodysCard() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = PumpFileStore(directory: dir)
        let model = Self.model(store)
        for kind in [SourceKind.sukrara, .libreLinkUp, .nightscout, .miniMed, .lanJuggluco, nil] {
            model.sourceKind = kind
            model.apply(easyView: Self.snapshot("Lucía", "70002", iob: 4.5))
            try? await Task.sleep(for: .milliseconds(50))
            #expect(model.pump == .none, "\(String(describing: kind))")
            #expect(model.cardData.pump == nil)
        }
        #expect(try await store.rows(EasyViewPumpMap.info.id) == nil)
        await model.stop()
    }

    /// The child's relayed pump shows; the parent's EasyView pump, which outranks it, never takes its place.
    @MainActor @Test func theFollowedChildsPumpStaysTheirs() async {
        let model = Self.model()
        model.apply(easyView: Self.snapshot("Dad", "70002", iob: 4.5))
        model.apply(pump: .source(FollowerPumpTests.info(), FollowerPumpTests.update(Self.t, iob: 0.4)))
        for _ in 0..<500 where model.pump.status == nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.pump.source?.id == FollowerPumpFeed.sourceId)
        #expect(model.pump.status?.iob?.units == 0.4)
        #expect(model.pump.attached == [FollowerPumpFeed.sourceId])
        await model.stop()
    }

    /// Rows an earlier version stored without saying whose, and left attached: never on the card, also once a person's
    /// pump is read, and still there.
    @MainActor @Test func storedRowsOfNobodyNeverShow() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let id = EasyViewPumpMap.info.id
        let store = Self.store(dir)
        try await store.attach(EasyViewPumpMap.info)
        try await store.store(EasyViewPumpMap.info, #require(Self.update(Self.t, iob: 0.5)))
        let model = Self.model(store)
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("ana"))
        await model.openPump()
        #expect(model.pump == .none)
        let marc = Self.snapshot("Marc", "70003", iob: 1.25)
        model.apply(easyView: marc)
        #expect(model.pump == .none)
        model.answerPump(try #require(marc.pumpId), same: true)
        await waits(model, for: 1.25)
        #expect(model.pump.iob.map(\.units) == [1.25])
        #expect(try await store.rows(id)?.iob.map(\.units) == [0.5])
        await model.stop()
    }

    static func store(_ dir: URL) -> PumpFileStore {
        PumpFileStore(directory: dir, clock: FakeClock(Date(timeIntervalSince1970: TimeInterval(t + 60))))
    }

    /// Waits until the stores have `units` as `id`'s active insulin, oldest first.
    func stored(_ units: [Double], of id: String, in store: PumpFileStore) async throws {
        for _ in 0..<500 where try await store.rows(id)?.iob.map(\.units) != units {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(try await store.rows(id)?.iob.map(\.units) == units)
    }

    /// Two children whose parent reads one and then the other, in EasyView and in LibreLinkUp: each one's rows stay theirs,
    /// nothing of one is with the other's, and they are there again when the first is read again.
    @MainActor @Test func eachPersonsRowsStayTheirOwnAndComeBack() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = Self.store(dir)
        let model = Self.model(store)
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("lucia"))
        let lucia = Self.snapshot("Lucía", "70002", iob: 4.5, at: Self.t - 600)
        let hers = try #require(lucia.pumpId)
        model.apply(easyView: lucia)
        model.answerPump(hers, same: true)
        await waits(model, for: 4.5)
        try await stored([4.5], of: hers, in: store)

        model.apply(libreLinkUp: Self.llu("marc"))
        let marc = Self.snapshot("Marc", "70003", iob: 1.25, at: Self.t - 300)
        let his = try #require(marc.pumpId)
        model.apply(easyView: marc)
        #expect(model.pump == .none)
        model.answerPump(his, same: true)
        await waits(model, for: 1.25)
        try await stored([1.25], of: his, in: store)
        #expect(model.pump.iob.map(\.units) == [1.25])
        #expect(!model.pump.attached.contains(hers))
        #expect(try await store.rows(hers)?.iob.map(\.units) == [4.5])

        // her glucose again, while EasyView still reads his pump: nothing
        model.apply(libreLinkUp: Self.llu("lucia"))
        #expect(model.pump == .none)
        // and hers again: the yes given for her holds, and what she had is there
        model.apply(easyView: Self.snapshot("Lucía", "70002", iob: 4))
        await waits(model, for: 4)
        #expect(model.pump.iob.map(\.units) == [4.5, 4])
        #expect(!model.pump.attached.contains(his))
        try await stored([4.5, 4], of: hers, in: store)
        #expect(try await store.rows(his)?.iob.map(\.units) == [1.25])
        await model.stop()
    }

    /// The app ended as EasyView went from Lucía's pump to Marc's, before hers was marked as gone: at the next start hers never
    /// shows as his, whether the stores or EasyView speak first, and it is there when she is read again.
    @MainActor @Test(arguments: [false, true])
    func anAppThatEndedAtTheChangeShowsNothingOfTheOneBefore(easyViewFirst: Bool) async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = Self.store(dir)
        let marc = Self.snapshot("Marc", "70003", iob: 1.25, at: Self.t - 300)
        let his = try #require(marc.pumpId)
        let back = Self.snapshot("Lucía", "70002", iob: 4)
        let hers = try #require(back.pumpId)
        var info = EasyViewPumpMap.info
        info.id = hers
        try await store.attach(info)
        try await store.store(info, #require(Self.update(Self.t - 600, iob: 4.5)))

        let model = Self.model(store)
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("ana"))
        // both were said to be the one's shown: only what the account reads tells them apart
        model.answerPump(hers, same: true)
        model.answerPump(his, same: true)
        if easyViewFirst {
            model.apply(easyView: marc)
            await model.openPump()
        } else {
            await model.openPump()
            #expect(model.pump.status?.iob?.units == 4.5)
            model.apply(easyView: marc)
        }
        #expect(!model.pump.attached.contains(hers))
        await waits(model, for: 1.25)
        #expect(model.pump.iob.map(\.units) == [1.25])
        // the start after this one doesn't replay hers either
        for _ in 0..<500 where try await store.attached().contains(where: { $0.id == hers }) {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(try await store.attached().map(\.id) == [his])
        #expect(try await store.rows(hers)?.iob.map(\.units) == [4.5])

        model.apply(easyView: back)
        await waits(model, for: 4)
        #expect(model.pump.iob.map(\.units) == [4.5, 4])
        await model.stop()
    }

    /// Lucía's pump was on a pause when EasyView went on to Marc's: his isn't, hers still is, and it ends at her next answer.
    @MainActor @Test func aPauseStaysWithItsOwnPump() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = Self.store(dir)
        let model = Self.model(store)
        model.sourceKind = .libreLinkUp
        model.apply(libreLinkUp: Self.llu("ana"))
        let (paused, memory) = EasyViewPumpMap.update(
            ["updateTime": Self.t - 600, "status": 69, "iob": 4.5], memory: EasyViewPumpMemory())
        let lucia = Self.snapshot("Lucía", "70002", paused)
        let hers = try #require(lucia.pumpId)
        model.apply(easyView: lucia)
        model.answerPump(hers, same: true)
        await waits(model, for: 4.5)
        #expect(model.pump.modes.map(\.kind) == [.pause])
        try await stored([4.5], of: hers, in: store)

        let marc = Self.snapshot("Marc", "70003", iob: 1.25, at: Self.t - 300)
        model.apply(easyView: marc)
        model.answerPump(try #require(marc.pumpId), same: true)
        await waits(model, for: 1.25)
        #expect(model.pump.modes.isEmpty)
        let left = try await store.rows(hers)
        #expect(left?.modes.map(\.kind) == [.pause])
        #expect(left?.modes.first?.end == nil)

        let (again, _) = EasyViewPumpMap.update(["updateTime": Self.t, "status": 32, "iob": 4], memory: memory)
        model.apply(easyView: Self.snapshot("Lucía", "70002", again))
        await waits(model, for: 4)
        #expect(model.pump.modes.map(\.start) == [Self.t - 600])
        #expect(model.pump.modes.map(\.end) == [Self.t])
        await model.stop()
    }
}
