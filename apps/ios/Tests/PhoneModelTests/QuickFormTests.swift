// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// **+** and its two sides: whatever is tapped, and however often, nothing typed is logged twice (4u logged twice is a second
/// dose on every page, and in what Sukrara says is still active).
struct QuickFormTests {
    private final class Uptime { var now: TimeInterval = 100 }
    private let uptime = Uptime()

    private func world(_ source: SourceFacts = .init(person: .yours, kind: .careLink)) async -> (LiveWorld, AppModel) {
        let world = LiveWorld(at: Date(timeIntervalSince1970: 1_800_003_600))
        let model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
        await world.logic.settled()
        world.logic.cameToFront()
        await world.tell([.source(source), .history("me")])
        await world.reading(110)
        return (world, model)
    }

    /// Both sides, opened on the treatment's a while ago.
    private func form(_ model: AppModel) throws -> QuickForm {
        let form = QuickForm(
            .add(focus: .rapid), care: try #require(model.pumpCare), model: model, clock: { [uptime] in uptime.now })
        #expect(form.side == .treatment)
        return form
    }

    /// ✓, `times` in the same moment, then `later` seconds pass.
    private func tap(_ form: QuickForm, times: Int = 1, _ world: LiveWorld, later: TimeInterval = 5) async {
        for _ in 0..<times { form.yes() }
        for _ in 0..<1000 where form.isSaving { try? await Task.sleep(for: .milliseconds(5)) }
        await world.logic.settled()
        uptime.now += later
    }

    private func count(_ kind: Treatment.Kind, _ world: LiveWorld) -> Int {
        world.logic.log.entries.filter { $0.k == kind && !$0.del }.count
    }

    @Test func bothSidesFilledAndTappedAgainAndAgain() async throws {
        let (world, model) = await world()
        let form = try form(model)
        form.amounts.fields.rapid = "4"
        form.set.note = "left"
        await tap(form, world)
        #expect(form.side == .set && !form.isOver && !form.amounts.isTouched)
        #expect(count(.rapid, world) == 1 && count(.site, world) == 0)
        await tap(form, world)
        #expect(form.isOver && !form.set.isTouched)
        for _ in 0..<3 { await tap(form, world) }
        #expect(count(.rapid, world) == 1 && count(.site, world) == 1 && form.saved == 2)
    }

    /// The set first: the 4u that wait on the other side are logged once, by the ✓ there.
    @Test func theSetFirst() async throws {
        let (world, model) = await world()
        let form = try form(model)
        form.amounts.fields.rapid = "4"
        form.side = .set
        uptime.now += 5
        for _ in 0..<4 { await tap(form, world) }
        #expect(count(.rapid, world) == 1 && count(.site, world) == 1 && form.isOver)
    }

    /// The second tap of a double one comes while the first saves, or once the other side shows under the finger.
    @Test func aDoubleTapSavesOneSide() async throws {
        let (world, model) = await world()
        let form = try form(model)
        form.amounts.fields.rapid = "4"
        form.set.note = "left"
        await tap(form, times: 2, world, later: 0.3)
        #expect(form.side == .set)
        await tap(form, times: 2, world, later: 5)
        #expect(count(.rapid, world) == 1 && count(.site, world) == 0 && !form.isOver)
        await tap(form, times: 2, world, later: 0.3)
        await tap(form, world)
        #expect(count(.rapid, world) == 1 && count(.site, world) == 1)
    }

    /// The first answer of a pump or a site comes while something is typed: it stays in the same form, whose ✓ still closes it.
    @Test func aPumpThatShowsUpMeanwhileTakesNothingAway() async throws {
        let (world, model) = await world(.init(person: .yours, kind: .nightscout))
        #expect(try !#require(model.pumpCare).offersSet)
        let form = QuickForm.of(.add(focus: .rapid), model)
        form.amounts.fields.rapid = "4"
        world.logic.parts.pump.take(.init(isUsed: true, system: .tandem))
        await world.logic.settled()
        #expect(try #require(model.pumpCare).offersSet)
        #expect(!form.hasSides && form.amounts.fields.rapid == "4")
        await tap(form, world)
        #expect(count(.rapid, world) == 1 && form.isOver)
        // the next one has both sides
        #expect(QuickForm.of(.add(focus: nil), model).hasSides)
        // and the page is one sheet whatever is known of a pump: SwiftUI gives another one in its place a form of its own
        let page = URL(filePath: #filePath).appending(path: "../../../App/Pump/SetChangeSheet.swift").standardized
        let source = try String(contentsOf: page, encoding: .utf8)
        let editor = try #require(
            source.components(separatedBy: "struct TreatmentEditor: View {").last?.components(separatedBy: "\n}\n")
                .first)
        #expect(editor.contains("var body: some View { QuickSheet(QuickForm.of(job, model)) }"))
    }

    /// ✕ throws away what shows. What the other side holds is named first, and *Keep Editing* goes there.
    @Test func whatIsOutOfSightIsAskedAboutBeforeItGoes() async throws {
        let (_, model) = await world()
        let form = try form(model)
        var closed = 0
        form.amounts.fields.rapid = "4"
        form.side = .set
        form.close { closed += 1 }
        #expect(closed == 0 && form.asksToClose)
        #expect(PumpText.unsaved(form.unseen) == "Not saved yet: 4u rapid insulin")
        form.asksToClose = false
        form.turn()
        #expect(form.side == .treatment && form.amounts.fields.rapid == "4")
        // in sight it goes with ✕
        form.close { closed += 1 }
        #expect(closed == 1 && !form.asksToClose)
        form.set.note = "left"
        form.close { closed += 1 }
        #expect(closed == 1 && form.asksToClose)
        #expect(PumpText.unsaved(form.unseen) == "Not saved yet: set change")
        // an amount that can't be is still something that was typed
        form.side = .set
        form.amounts.fields.rapid = "400"
        #expect(form.otherHolds && PumpText.unsaved(form.unseen) == "Not saved yet: treatment")
    }

    /// Without a pump the form has one side: a tap while it closes saves nothing again.
    @Test func aFormAloneSavesOnce() async throws {
        let (world, model) = await world()
        let form = QuickForm(.add(focus: nil), model: model, clock: { [uptime] in uptime.now })
        form.yes()
        #expect(form.wantsMore && !form.isSaving)
        (form.amounts.fields.rapid, form.amounts.fields.carbs) = ("4", "30")
        #expect(!form.wantsMore)
        for _ in 0..<3 { await tap(form, times: 2, world) }
        #expect(form.isOver && count(.rapid, world) == 1 && count(.carbs, world) == 1)
    }

    /// A full disk: what was typed stays, the person is told, and the next ✓ logs it once.
    @Test func whatCouldNotBeSavedStays() async throws {
        let (world, model) = await world()
        let form = try form(model)
        form.amounts.fields.rapid = "4"
        try world.refuseWrites(in: world.readingsFolder, true)
        await tap(form, world)
        #expect(form.problem?.doing == .log && !form.isOver && form.saved == 0)
        #expect(form.side == .treatment && form.amounts.fields.rapid == "4" && count(.rapid, world) == 0)
        try world.refuseWrites(in: world.readingsFolder, false)
        form.problem = nil
        await tap(form, world)
        await tap(form, world)
        #expect(form.isOver && count(.rapid, world) == 1)
    }

    /// A site stored it and its answer was lost: the next ✓ sends the same entry, also corrected, so the site has it once.
    @Test func anAnswerThatWasLostIsNoSecondDose() async throws {
        let (world, model) = await world(SourceFacts(person: .yours, kind: .nightscout))
        let form = try form(model)
        form.amounts.fields.rapid = "4"
        world.desk.takes = .failure(.offline)
        await tap(form, world)
        form.problem = nil
        world.clock.advance(by: 60)
        form.amounts.fields.rapid = "5"
        world.desk.takes = .success(())
        await tap(form, world)
        let sent = world.desk.logged.map { $0.map(\.id) }
        #expect(sent.count == 2 && sent[0] == sent[1])
        let (first, second) = (
            try #require(world.desk.logged.first?.first), try #require(world.desk.logged.last?.first)
        )
        #expect(second.u > first.u && second.a == 5)
        // the next treatment is another one
        #expect(form.isOver)
    }

    /// The set was logged and the treatment is still open: back on the set's side ✓ corrects that change, and logs no other.
    @Test func theSetsSideAgainCorrectsWhatItLogged() async throws {
        let (world, model) = await world()
        let form = try form(model)
        form.amounts.fields.rapid = "4"
        form.side = .set
        uptime.now += 5
        await tap(form, world)
        #expect(form.side == .treatment && count(.site, world) == 1)
        form.side = .set
        uptime.now += 5
        #expect(form.start.entry != nil)
        form.set.note = "left"
        await tap(form, world)
        #expect(count(.site, world) == 1 && world.logic.log.entries.first { $0.k == .site }?.n == "left")
    }
}
