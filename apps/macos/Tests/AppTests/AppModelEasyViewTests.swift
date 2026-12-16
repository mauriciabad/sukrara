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
/// glucose shows isn't known (contracts/sources/sources.json `pumps`: `account`), so its pump reaches neither the card
/// nor the stores. Offline: no service, a fake clock, snapshots made here.
@Suite struct AppModelEasyViewTests {
    static let t: Int64 = 1_752_563_491

    static func update(_ t: Int64, iob: Double) -> PumpUpdate? {
        EasyViewPumpMap.update(
            ["updateTime": t, "status": 32, "iob": iob, "remainingDose": 67.8, "remainingTime": 930],
            memory: EasyViewPumpMemory()
        ).0
    }

    static func snapshot(_ name: String, _ uid: String, iob: Double, personSeq: Int = 0) -> EasyViewSnapshot {
        EasyViewSnapshot(
            email: "me@example.com", picked: uid, name: name, health: .live, pump: update(t, iob: iob), pumpSeq: 1,
            personSeq: personSeq)
    }

    @MainActor static func model(_ store: (any PumpStoring)? = nil) -> AppModel {
        AppModel(
            plan: LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u"))),
            clock: FakeClock(Date(timeIntervalSince1970: TimeInterval(t + 60))), pumpStore: store)
    }

    static func scratch() -> URL {
        FileManager.default.temporaryDirectory.appending(path: "sukrara-easyview-\(UUID().uuidString)")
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

    /// Rows an earlier version stored and left attached: not replayed on the card, and another person's account takes
    /// the one before's out.
    @MainActor @Test func storedRowsNeverShowAndGoWithTheirPerson() async throws {
        let dir = Self.scratch()
        defer { try? FileManager.default.removeItem(at: dir) }
        let id = EasyViewPumpMap.info.id
        let store = PumpFileStore(
            directory: dir, clock: FakeClock(Date(timeIntervalSince1970: TimeInterval(Self.t + 60))))
        try await store.attach(EasyViewPumpMap.info)
        try await store.store(EasyViewPumpMap.info, #require(Self.update(Self.t, iob: 0.5)))
        let model = Self.model(store)
        await model.openPump()
        #expect(model.pump == .none)
        model.apply(easyView: Self.snapshot("Marc", "70003", iob: 1.25, personSeq: 1))
        for _ in 0..<500 where try await store.rows(id) != nil { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(try await store.rows(id) == nil)
        #expect(model.pump == .none)
        await model.stop()
    }
}
