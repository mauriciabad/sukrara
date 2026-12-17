// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// Settings › Source through the app's own wiring (`WindowCoordinator` over a real `AppModel`; nothing made up for a scene): the
/// pump, the source and the one question about a pump. Offline: no service, a fake clock, snapshots made here.
@MainActor @Suite struct SourcePaneTests {
    private struct App {
        let model: AppModel
        let windows: WindowCoordinator
        let store: InMemorySettingsStore
        var settings: SettingsModel { windows.settings }
    }

    private func app(_ kind: SourceKind? = nil, pump: String = "") -> App {
        let store = InMemorySettingsStore()
        if let kind { SourceSpec(kind: kind).store(in: store) }
        store.set(pump, for: MacSettings.sourcePump)
        let model = AppModelEasyViewTests.model()
        let windows = WindowCoordinator(model: model, store: store) { false }
        model.sourceKind = kind
        return App(model: model, windows: windows, store: store)
    }

    private static func person(_ id: String, _ name: String) -> LibreLinkUpSnapshot {
        var s = AppModelEasyViewTests.llu(id)
        s.name = name
        return s
    }

    private func settle() async { try? await Task.sleep(for: .milliseconds(50)) }

    private func waits(_ app: App, for units: Double?) async {
        for _ in 0..<500 where app.settings.pumpState().status?.iob?.units != units {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(app.settings.pumpState().status?.iob?.units == units)
    }

    /// The stops that reach Sukrara whole.
    private func arrive(_ app: App) -> Set<FlowPlace> {
        let p = FlowMap.of(app.settings.sourceNow().flow(AppModelEasyViewTests.t + 60))
        return Set(p.ways.filter { $0.to == .sukrara && $0.now == .works }.map(\.from))
    }

    /// The followed phone's pump reaches the panes: none of them greys what needs a pump.
    @Test func theRealPumpReachesTheSettings() async {
        let a = app(.sukrara)
        #expect(a.settings.pumpNeeds?.fix != nil)
        a.model.apply(
            pump: .source(FollowerPumpTests.info(), FollowerPumpTests.update(AppModelEasyViewTests.t, iob: 0.4)))
        await waits(a, for: 0.4)
        let now = a.settings.sourceNow()
        #expect(now.pump == .sukrara && now.together && now.pumpAt == AppModelEasyViewTests.t)
        #expect(a.settings.hasPump && a.settings.pumpNeeds == nil && a.settings.insulinNeeds == nil)
        #expect(a.settings.pumpName == "MiniMed 780G")
        await a.model.stop()
    }

    /// EasyView's pump shows only after the answer, and only beside that person: asked by name, shown after the yes, gone at once
    /// with *No pump*, and asked again about the next person, whom no earlier answer reaches.
    @Test func anEasyViewPumpIsAskedAboutByName() async throws {
        let a = app(.libreLinkUp)
        a.model.apply(libreLinkUp: Self.person("ana", "Ana"))
        #expect(a.settings.pumpQuestion(asking: false) == nil)
        a.model.apply(easyView: AppModelEasyViewTests.snapshot("Lucía", "70002", iob: 4.5))
        // signed in: that is the pump they use, and nothing of it shows
        #expect(a.store.pumpSystem == .medtrum)
        await settle()
        #expect(a.settings.pumpState() == .none && a.settings.sourceNow().held == .notSaid)
        #expect(!arrive(a).contains(.easyView))
        let ana = try #require(a.settings.pumpQuestion(asking: false))
        let words = PumpQuestion(ana)
        #expect(words.title == "Is this Ana's pump?" && words.same == "It's Ana's")
        #expect(words.text.contains("This EasyView account follows Lucía."))

        // closed without an answer: hidden, not asked again by itself, still there to ask
        a.settings.pumpNotNow = ana
        #expect(a.settings.pumpQuestion(asking: false) == nil && a.settings.pumpQuestion(asking: true) == ana)
        #expect(a.settings.pumpState() == .none)

        a.settings.answerPump(ana, true)
        await waits(a, for: 4.5)
        #expect(a.settings.sourceNow().held == nil && arrive(a).contains(.easyView))
        #expect(a.store.pumpAnswers[ana.id]?.same == true)

        // no pump: off at once, and its Undo needs no new answer
        a.settings.pickPump(nil)
        #expect(a.settings.pumpState() == .none && a.settings.removedPump == .medtrum)
        #expect(a.settings.pumpQuestion(asking: false) == nil)
        a.model.apply(easyView: AppModelEasyViewTests.snapshot("Lucía", "70002", iob: 4.5))
        await settle()
        #expect(a.settings.pumpState() == .none && a.store.value(MacSettings.sourcePump) == PumpSystem.none)
        a.settings.undoRemovedPump()
        await waits(a, for: 4.5)

        // another person's glucose: hidden and asked again, and the question that was on screen answers nothing
        a.model.apply(libreLinkUp: Self.person("leo", "Leo"))
        #expect(a.settings.pumpState() == .none)
        let leo = try #require(a.settings.pumpQuestion(asking: false))
        #expect(PumpQuestion(leo).title == "Is this Leo's pump?")
        a.settings.answerPump(ana, true)
        await settle()
        #expect(a.settings.pumpState() == .none && a.settings.pumpQuestion(asking: false) == leo)
        await a.model.stop()
    }

    /// Juggluco on the network doesn't say whose glucose it sends: nothing is asked, no answer is taken, the pump is hidden.
    @Test func whereNobodyCanTellNothingIsAsked() async throws {
        let a = app(.lanJuggluco, pump: "medtrum")
        a.model.apply(easyView: AppModelEasyViewTests.snapshot("Lucía", "70002", iob: 4.5))
        let now = a.settings.sourceNow()
        #expect(now.held == .cantTell)
        #expect(a.settings.pumpQuestion(asking: false) == nil && a.settings.pumpQuestion(asking: true) == nil)
        a.settings.answerPump(try #require(now.account), true)
        await settle()
        #expect(a.settings.pumpState() == .none && a.store.pumpAnswers.isEmpty)
        #expect(SourceWords.pump(now, at: Date()).text == "Not shown: Juggluco doesn't say whose glucose it sends")
        await a.model.stop()
    }

    /// Another pump chosen: what was said of EasyView's is kept and shows nothing, also after a relaunch.
    @Test func anotherPumpChosenHidesIt() async throws {
        let a = app(.libreLinkUp)
        a.model.apply(libreLinkUp: Self.person("ana", "Ana"))
        a.model.apply(easyView: AppModelEasyViewTests.snapshot("Lucía", "70002", iob: 4.5))
        a.settings.answerPump(try #require(a.settings.pumpQuestion(asking: false)), true)
        await waits(a, for: 4.5)
        a.settings.pickPump(.tandem)
        #expect(a.settings.pumpState() == .none && a.store.pumpSystem == .tandem)
        a.model.apply(easyView: AppModelEasyViewTests.snapshot("Lucía", "70002", iob: 4.5))
        await settle()
        #expect(a.settings.pumpState() == .none)
        await a.model.stop()

        let again = AppModelEasyViewTests.model()
        let windows = WindowCoordinator(model: again, store: a.store) { false }
        again.sourceKind = .libreLinkUp
        again.apply(libreLinkUp: Self.person("ana", "Ana"))
        again.apply(easyView: AppModelEasyViewTests.snapshot("Lucía", "70002", iob: 4.5))
        await settle()
        #expect(windows.settings.pumpState() == .none)
        #expect(windows.settings.sourceNow().pump == .tandem)
        await again.stop()
    }

    /// Taking off the pump that brings the glucose asks for the new source first; nothing changes until that connects, then
    /// both do, and leaving half-way changes nothing.
    @Test func aPumpThatBringsTheGlucoseStaysUntilTheNextSource() {
        let a = app(.miniMed, pump: "miniMed")
        let s = a.settings
        func unchanged() {
            #expect(a.store.value(MacSettings.sourceKind) == "miniMed" && a.store.pumpSystem == .miniMed)
        }
        s.pickPump(nil)
        #expect(s.chooser == .source && s.leaving == .miniMed)
        unchanged()
        s.stopChoosing()
        #expect(s.source.pendingPump == nil)
        s.pickPump(.other)
        s.pickSource(.libreLinkUp)
        #expect(s.pages == [.connect(.libreLinkUp)] && s.source.pending == .libreLinkUp)
        unchanged()
        // back: what waited is dropped
        s.back()
        #expect(s.source.pending == nil && s.source.pendingPump == nil)
        unchanged()
        s.pickPump(.other)
        s.pickSource(.libreLinkUp)
        s.pendingConnected()
        #expect(a.store.value(MacSettings.sourceKind) == "libreLinkUp" && a.store.pumpSystem == .other)
        #expect(s.source.pendingPump == nil)
    }

    /// Choosing a pump with a glucose of its own never moves today's glucose, and *Cancel* changes nothing.
    @Test func aPumpApartLeavesTheGlucose() {
        let a = app(.libreLinkUp)
        a.settings.choose(.pump)
        a.settings.stopChoosing()
        #expect(a.store.value(MacSettings.sourcePump).isEmpty)
        a.settings.pickPump(.tandemMobi)
        #expect(a.store.pumpSystem == .tandemMobi && a.store.value(MacSettings.sourceKind) == "libreLinkUp")
        // Medtrum is the pump once somebody signs in
        a.settings.pickPump(.medtrum)
        #expect(a.settings.pages == [.medtrum] && a.store.pumpSystem == .tandemMobi)
        a.settings.back()
        a.settings.signedInToEasyView()
        #expect(a.store.pumpSystem == .tandemMobi)
        a.settings.pickPump(.medtrum)
        a.settings.signedInToEasyView()
        #expect(a.store.pumpSystem == .medtrum)
        // the one the glucose comes from opens its page
        a.settings.pickSource(.libreLinkUp)
        #expect(a.settings.pages == [.service(.libreLinkUp)])
    }

    /// *Your pump* rings the alarms was said of one pump (contracts/alerts/SPEC.md §2 "Alert sources"): another one picked in
    /// *Choose Pump…*, or none, ends it, so every alert rings as set and the panel asks again. One that brings the glucose ends
    /// it only with the new source: until then it still rings. Its *Undo* brings the pump back, never the answer.
    @Test func aPumpPickedEndsWhereTheAlarmsRang() {
        func answered(_ kind: SourceKind, _ pump: PumpSystem) -> App {
            let a = app(kind, pump: pump.rawValue)
            a.model.ringsTipClosed = true
            a.store.set(true, for: MacSettings.alertRingsTipClosed)
            a.settings.alerts.update { $0.rings = [.pump] }
            #expect(a.settings.alerts.settings.ringsPump == pump.rawValue)
            return a
        }
        func ended(_ a: App) -> Bool {
            let s = a.settings.alerts.settings
            return s.rings.isEmpty && s.ringsPump.isEmpty && !a.model.ringsTipClosed
                && !a.store.value(MacSettings.alertRingsTipClosed)
        }
        for next in [PumpSystem.tandem, .other, nil] {
            let a = answered(.libreLinkUp, .tandemMobi)
            a.settings.choose(.pump)
            a.settings.pickPump(.tandemMobi)
            #expect(a.settings.alerts.settings.rings == [.pump], "the same pump again")
            a.settings.choose(.pump)
            a.settings.pickPump(next)
            #expect(ended(a) && a.store.pumpSystem == next)
            if next == nil {
                a.settings.undoRemovedPump()
                #expect(a.store.pumpSystem == .tandemMobi && ended(a))
            }
        }
        let a = answered(.miniMed, .miniMed)
        a.settings.choose(.pump)
        a.settings.pickPump(.tandem)
        a.settings.pickSource(.libreLinkUp)
        #expect(a.settings.alerts.settings.rings == [.pump], "still the pump in use")
        a.settings.pendingConnected()
        #expect(a.store.pumpSystem == .tandem && ended(a))
    }

    /// The question without a name is the one question of the app, by the site when it is known.
    @Test func theQuestionWithoutAName() {
        let site = PumpQuestion(AccountPump(id: "medtrum:1", shown: "p", site: "ana.example.org"))
        #expect(site.title == "Is it the same person?" && site.same == "Same Person")
        #expect(site.text.contains("This EasyView account follows someone.") && site.text.contains("ana.example.org"))
    }
}
