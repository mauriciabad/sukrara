// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// The start of the app runs the one-time step that carries 0.23.0's histories over (#323, `OldHistories`; this test goes
/// with it) before anything reads a history.
@MainActor @Suite struct OldHistoriesStartTests {
    @Test func theAppCarriesThemOverAsItStarts() async throws {
        let home = FileManager.default.temporaryDirectory.appending(path: "old-start-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: home) }
        let paths = SukraraPaths(home: home)
        let old = paths.appSupport.appending(path: "nightscout")
        let t = Int64(Date().timeIntervalSince1970) - 600
        try await ReadingsFileStore(directory: old).merge([
            Reading(t: Date(timeIntervalSince1970: TimeInterval(t)), mgdl: 131)
        ])
        let site = "https://ana.example.org"
        let state = NightscoutState(
            site: site, entries: ["n1": Treatment(id: "n1", k: .carbs, a: 30, t: t, u: t * 1000, o: .mac)])
        try StoreFiles.write(JSONEncoder().encode(state), to: old.appending(path: KeptHistory.stateFile))
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: home))
        let model = AppServices(plan: plan).model()
        // the site isn't read now: it is listed at once, with everything it had
        let kept = try #require(model.keptNotShown().first)
        #expect(kept.id == KeptHistory.id(.nightscout, site) && kept.name == "ana.example.org")
        #expect(await KeptHistory.readings(kept.id, in: paths.kept).map(\.mgdl) == [131])
        #expect(await KeptHistory.treatments(kept, in: paths.kept).map(\.id) == ["n1"])
        #expect(!FileManager.default.fileExists(atPath: old.path))
    }

    /// The line has a number and no names: the log goes in reports.
    @Test func theLogSaysHowManyFilesWereSetAside() {
        #expect(AlertLog.setAside(1) == "Update: 1 saved file couldn't be read, kept beside the history")
        #expect(AlertLog.setAside(3) == "Update: 3 saved files couldn't be read, kept beside the history")
    }
}
