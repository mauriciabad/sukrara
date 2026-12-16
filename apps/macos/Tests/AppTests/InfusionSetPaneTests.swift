// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import SwiftUI
import Testing

@testable import SukraraApp

/// Settings › Infusion Set (#315): her list, the set she wears and its words.
@Suite struct InfusionSetPaneTests {
    static let t0: Int64 = 1_790_000_000
    static let extended = MySet(id: "minimed-extended", days: 7)

    @MainActor private func model(_ rows: [Treatment] = [], canWrite: Bool = true) -> (InfusionSetModel, AppModel) {
        let app = AppModel(
            plan: LaunchPlan(
                mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp"))),
            clock: FakeClock(Date(timeIntervalSince1970: TimeInterval(Self.t0))))
        let tm = TreatmentsModel(
            rows: rows.map { .init(treatment: $0, delivery: nil) }, canWrite: canWrite, actions: nil)
        let sets = InfusionSetModel(app: app, treatments: tm, store: InMemorySettingsStore())
        sets.now = { Date(timeIntervalSince1970: TimeInterval(Self.t0)) }
        return (sets, app)
    }

    @MainActor @Test func herListKeepsItsOrderAndComesBackWithUndo() async throws {
        let (sets, app) = model()
        await sets.put(Self.extended)
        await sets.toggle(try #require(PumpSets.set("minimed-sure-t")))
        #expect(sets.mine.map(\.id) == ["minimed-extended", "minimed-sure-t"])
        #expect(SetConfig(store: sets.store).sets == sets.mine)
        // her own days, in the same place
        await sets.put(MySet(id: "minimed-extended", days: 6))
        #expect(sets.mine.first == MySet(id: "minimed-extended", days: 6))
        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        await sets.remove("minimed-extended", undo: undo)
        undo.endUndoGrouping()
        #expect(sets.mine.map(\.id) == ["minimed-sure-t"])
        undo.undo()
        #expect(sets.mine.map(\.id) == ["minimed-extended", "minimed-sure-t"] && app.setConfig.sets.count == 2)
        // a second click on a set of the list takes it out
        await sets.toggle(try #require(PumpSets.set("minimed-sure-t")))
        #expect(sets.mine.map(\.id) == ["minimed-extended"])
    }

    /// The Insulin Pump pane's row, and the words of the days left.
    @Test func theDaysLeftInWords() {
        #expect(
            [5, 1, 0, -1, -2].map(SetWords.left) == [
                "5 days left", "1 day left", "change today", "1 day late", "2 days late",
            ])
        #expect(SetWords.sentence(SetWords.left(0)) == "Change today")
        #expect(
            SetWords.pumps(["minimed_780g", "minimed_flex", "minimed_770g", "twiist"])
                == "MiniMed 780G, Flex, 770G, twiist")
    }

    /// Every kind and every custom look has its words.
    @Test func everyKindAndLookIsNamed() {
        #expect(SetKind.allCases.allSatisfy { !SetWords.kind($0).isEmpty && !SetWords.type($0).isEmpty })
        #expect(Set(SetCatalog.customLooks.map(SetWords.look)).count == SetCatalog.customLooks.count)
    }
}
