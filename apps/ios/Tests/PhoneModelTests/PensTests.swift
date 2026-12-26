// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// Insulin pens in the hub: nothing of a read is in the log before it is saved, and then all of it is, with what is known of the pen.
@MainActor struct PensTests {
    private let now: Int64 = 1_800_000_000

    private var dose: Treatment {
        Treatment(
            id: "dose", k: .rapid, a: 8.5, t: now - 60, u: now * 1000, o: .phone, pr: 1, pen: "P",
            pd: [.init(t: now - 60, a: 8.5)])
    }

    private func world(_ source: SourceFacts = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)) async
        -> LiveWorld
    {
        let world = LiveWorld()
        write(world)
        await world.start(source)
        await world.logic.parts.pens.settled()
        return world
    }

    private func write(_ world: LiveWorld) {
        let dose = dose
        world.logic.parts.pens.open = { kept, _, _ in WrittenPens(kept, dose) }
    }

    @Test func aReadIsLoggedOnlyOnceItIsSaved() async throws {
        let world = await world(), pens = world.logic.parts.pens, door = world.logic.doors.pens
        #expect(door.block == nil)
        let scanner = HandScanner(try RecordedPen())
        _ = try await pens.scan(by: scanner).get()
        await world.logic.settled()
        #expect(world.seen.log.entries.isEmpty)
        pens.drop()
        await pens.settled()
        #expect(world.seen.log.entries.isEmpty && door.pens.isEmpty)

        _ = try await pens.scan(by: scanner).get()
        #expect(await pens.save(PenChoices()) == nil)
        await pens.settled()
        #expect(world.seen.log.entries == [dose])
        #expect(door.pens.map(\.serial) == ["P"])
        // saved once: the page is over
        #expect(await pens.save(PenChoices()) == .changed)

        // iOS ends the app: the dose and what is known of its pen are both there
        world.endAndMakeAgain()
        write(world)
        await world.start()
        await world.logic.parts.pens.settled()
        #expect(world.seen.log.entries == [dose])
        #expect(world.logic.doors.pens.pens.map(\.serial) == ["P"])
    }

    /// The dose and the carbs of its meal are one write: both are in the log, or neither is, and the page says that nothing was.
    @Test func theCarbsAreLoggedWithTheDoseOrNotAtAll() async throws {
        let world = await world(), pens = world.logic.parts.pens
        let choices = PenChoices(carbs: .init(grams: 40, t: now - 60))
        _ = try await pens.scan(by: HandScanner(try RecordedPen())).get()
        try world.refuseWrites(in: world.readingsFolder, true)
        let refused = await pens.save(choices)
        try world.refuseWrites(in: world.readingsFolder, false)
        #expect(refused == .notStored)
        #expect(world.seen.log.entries.isEmpty)
        world.endAndMakeAgain()
        write(world)
        await world.start()
        await world.logic.parts.pens.settled()
        #expect(world.seen.log.entries.isEmpty && world.logic.history?.files.log.pens == nil, "nor on the disk")

        let again = world.logic.parts.pens
        _ = try await again.scan(by: HandScanner(try RecordedPen())).get()
        #expect(await again.save(choices) == nil)
        await again.settled()
        #expect(world.seen.log.entries.first { $0.k == .rapid } == dose)
        let carbs = world.seen.log.entries.filter { $0.k == .carbs }
        #expect(carbs.map(\.a) == [40] && carbs.first?.t == now - 60 && world.seen.log.entries.count == 2)
    }

    @Test func aLogThatChangedMeanwhileIsNotWrittenOver() async throws {
        let world = await world(), pens = world.logic.parts.pens
        _ = try await pens.scan(by: HandScanner(try RecordedPen())).get()
        var other = dose
        (other.a, other.pen) = (3, nil)
        #expect((try? await world.logic.log([other]).get()) != nil)
        #expect(await pens.save(PenChoices()) == .changed)
        #expect(world.seen.log.entries == [other])
        #expect(world.logic.history?.files.log.pens == nil)
    }

    @Test func anotherPersonsLogKnowsNothingOfThePens() async throws {
        let world = await world(), pens = world.logic.parts.pens, door = world.logic.doors.pens
        _ = try await pens.scan(by: HandScanner(try RecordedPen())).get()
        #expect(await pens.save(PenChoices()) == nil)

        await world.tell([.source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("them")])
        await pens.settled()
        #expect(door.block == .notYours && door.pens.isEmpty)
        #expect(await pens.scan(by: HandScanner(try RecordedPen())) == .failure(.other))
        #expect(world.seen.log.entries.isEmpty)
    }

    @Test(arguments: [
        (PhoneModel.SourceKind.sukrara, PenBlock.otherPhone), (.nightscout, .site),
    ]) func whereTheLogIsKeptElsewhereNoPenIsRead(kind: PhoneModel.SourceKind, why: PenBlock) async {
        let world = await world(SourceFacts(person: .yours, kind: kind))
        #expect(world.logic.doors.pens.block == why)
    }

    // MARK: a dose typed again

    @Test func aTypedDoseNearThePensIsAskedAbout() {
        var long = dose
        (long.id, long.k) = ("long", .long)
        var later = dose
        (later.id, later.t) = ("later", now + 600)
        let log = [later, long, dose]
        #expect(PenDoubles(of: [.carbs], at: now, in: log, within: 45) == nil)
        #expect(PenDoubles(of: [.rapid], at: now + 7200, in: log, within: 45) == nil)
        let asked = PenDoubles(of: [.rapid, .carbs], at: now, in: log, within: 45)
        // every one it could be, the oldest first, and never the other insulin
        #expect(asked?.doses.map(\.id) == ["dose", "later"])
        #expect(asked?.isMore == false)
        // *Log Anyway*: not again about the same ones, but about one that came or grew
        #expect(PenDoubles(of: [.rapid], at: now, in: log, within: 45, knows: [dose, later]) == nil)
        let more = PenDoubles(of: [.rapid], at: now, in: log, within: 45, knows: [dose])
        #expect(more?.doses.count == 2 && more?.isMore == true)
        var typed = dose
        typed.pen = nil
        #expect(PenDoubles(of: [.rapid], at: now, in: [typed], within: 45) == nil)
    }
}

/// The whole way with Android's own reading and rules, where they are built in (`SUKRARA_KOTLIN=1`), over the recorded exchange with a pen.
@MainActor struct PensWholeWayTests {
    private let now: Int64 = 1_800_000_000

    private func world() async -> LiveWorld {
        let world = LiveWorld()
        await world.start()
        await world.logic.parts.pens.settled()
        return world
    }

    private static let hasRules = LiveWorld().logic.parts.pens.open != nil

    @Test(.enabled { await hasRules }) func fromThePenIntoTheLog() async throws {
        let world = await world(), pens = world.logic.parts.pens, door = world.logic.doors.pens
        // typed by hand five minutes ago: the pen's own takes its place and keeps the note
        let typed = Treatment(id: "typed", k: .rapid, a: 3, t: now - 300, n: "Dinner", u: (now - 300) * 1000, o: .phone)
        #expect((try? await world.logic.log([typed]).get()) != nil)

        // no half unit among its doses: it may be a NovoPen 6, which nobody has tried
        let read = try await pens.scan(by: HandScanner(try RecordedPen())).get()
        let pen = try #require(read.pen)
        #expect(read.needsCheck && pen.serial == RecordedPen.serial)
        #expect(pen.shows?.units == 3 && pen.shows?.t == now - 66)

        let added = await pens.matches(pen)
        #expect(added.isFirst && added.older == 2 && added.injections.isEmpty)
        #expect(added.offer?.units == 3 && added.offer?.replaced?.id == "typed")
        #expect(world.seen.log.entries == [typed])

        #expect(await pens.save(PenChoices(kind: .rapid, takesOffer: true)) == nil)
        await pens.settled()
        let entry = try #require(world.seen.log.entries.first)
        #expect(world.seen.log.entries.count == 1)
        #expect(entry.id == "typed" && entry.n == "Dinner" && entry.a == 3 && entry.t == now - 66)
        #expect(entry.pen == RecordedPen.serial)
        #expect(door.pens.first?.check == .ok)

        // read again: nothing twice
        world.clock.advance(by: 60)
        let again = try await pens.scan(by: HandScanner(try RecordedPen())).get()
        #expect(again.injections.isEmpty && again.last?.units == 3)
        pens.drop()

        // its one dose was priming after all: it leaves the log
        let known = try #require(await pens.entry("typed"))
        #expect(known.replacedUnits == 3)
        let all = Set(known.doses.map(\.key))
        #expect(await pens.correct(known, primed: all) == nil)
        #expect(world.seen.log.entries.filter { !$0.del }.isEmpty)
        #expect(await pens.sessions(RecordedPen.serial).contains { $0.status == .priming })
    }

    @Test(.enabled { await hasRules }) func whatBrokeOffLeavesNothing() async throws {
        let world = await world(), pens = world.logic.parts.pens
        let whole = try RecordedPen()
        _ = await pens.scan(by: HandScanner(whole))
        pens.drop()
        for after in [3, whole.commands / 2, whole.commands - 8] {
            #expect(await pens.scan(by: HandScanner(try RecordedPen(failsAfter: after))) == .failure(.brokeOff))
        }
        await pens.settled()
        #expect(world.seen.log.entries.isEmpty && world.logic.doors.pens.pens.isEmpty)
        #expect(world.logic.history?.files.log.pens == nil)
    }

    @Test(.enabled { await hasRules }) func aPenThatDoesNotMatchItsDisplayIsNeverLogged() async throws {
        let world = await world(), pens = world.logic.parts.pens
        let read = try await pens.scan(by: HandScanner(try RecordedPen())).get()
        #expect(await pens.doesNotMatch(try #require(read.pen)) == nil)
        await pens.settled()
        #expect(world.logic.doors.pens.pens.first?.check == .failed)
        #expect(try await pens.scan(by: HandScanner(try RecordedPen())).get().notUsable)
        #expect(await pens.save(PenChoices()) == nil)
        #expect(world.seen.log.entries.isEmpty)
        // the way out
        #expect(await pens.checkAgain(RecordedPen.serial) == nil)
        #expect(try await pens.scan(by: HandScanner(try RecordedPen())).get().needsCheck)
    }
}
