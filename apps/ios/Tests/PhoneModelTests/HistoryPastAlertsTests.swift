// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// Settings › Alerts › Last 24 Hours: Android's *Lately*, with what iOS rang while Sukrara was closed.
struct HistoryPastAlertsTests {
    private func lines(_ world: LiveWorld) -> [String] {
        (world.logic.doors.history.pastAlerts?.lately(at: world.clock.now) ?? []).map { note in
            [note.what.rawValue, note.kind?.rawValue, note.mgdl.map { "\(Int($0))" }, note.minutes.map { "\($0) min" }]
                .compactMap(\.self).joined(separator: " ")
        }
    }

    /// iOS ends the app and starts it again.
    private func startAgain(_ world: LiveWorld, plansAhead: Bool = false) async {
        await world.logic.doors.history.pastAlerts?.settled()
        world.endAndMakeAgain()
        world.logic.alerts.plansAhead = plansAhead
        await world.start()
    }

    @Test func aLowItsMuteAndItsEndAreListedNewestFirst() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        await world.pass(minutes: 5)
        await world.reading(66)
        await world.pass(minutes: 5)
        await world.reading(50)
        // a repeat is no line
        await world.pass(minutes: 5)
        await world.reading(50)
        #expect(lines(world) == ["fired very_low 50", "fired low 66"])
        _ = await world.logic.mute(.low, minutes: 30)
        _ = await world.logic.unmute(.low)
        #expect(lines(world).prefix(2) == ["unmuted low", "muted low 30 min"])
        #expect(!lines(world).contains { $0.hasPrefix("cleared") })
        for _ in 0..<3 {
            await world.pass(minutes: 5)
            await world.reading(120)
        }
        #expect(lines(world).contains { $0.hasPrefix("cleared") })
        // and the next low has its line again
        for _ in 0..<8 {
            await world.pass(minutes: 5)
            await world.reading(120)
        }
        await world.pass(minutes: 5)
        await world.reading(65)
        #expect(lines(world).first == "fired low 65")
    }

    @Test func aMuteOfEverythingSaysItsLengthAndItsEndOnce() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        _ = await world.logic.muteAll(.until(world.clock.now.addingTimeInterval(3600)))
        #expect(lines(world) == ["allMuted 60 min"])
        world.clock.advance(by: 61 * 60)
        await world.reading(120)
        #expect(lines(world).filter { $0 == "allBack" }.count == 1)
        for _ in 0..<2 {
            await startAgain(world)
            #expect(lines(world).filter { $0 == "allBack" }.count == 1)
        }
        _ = await world.logic.muteAll(.untilTurnedOff)
        _ = await world.logic.unmuteAll()
        #expect(lines(world).prefix(2) == ["allUnmuted", "allMuted"])
    }

    /// It ran out with Sukrara closed: said at the next start, at its own time, and never again.
    @Test func whatHappenedWithSukraraClosedIsListedAtItsTime() async throws {
        let world = LiveWorld()
        world.logic.alerts.plansAhead = true
        await world.start()
        await world.reading(120)
        let last = world.clock.now
        _ = await world.logic.muteAll(.until(last.addingTimeInterval(10 * 60)))
        world.clock.advance(by: 90 * 60)
        for _ in 0..<2 {
            await startAgain(world, plansAhead: true)
            let notes = try #require(world.logic.doors.history.pastAlerts).lately(at: world.clock.now)
            #expect(notes.filter { $0.what == .allBack }.map(\.at) == [last.addingTimeInterval(10 * 60)])
            let silent = notes.filter { $0.kind == .noData && $0.what == .fired }
            #expect(silent.map { $0.at.timeIntervalSince(last) / 60 } == [20])
        }
    }

    @Test func itIsThereAfterARestartLeavesAfterADayAndIsOnePersons() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(60)
        await startAgain(world)
        #expect(lines(world) == ["fired low 60"])
        world.clock.advance(by: 25 * 3600)
        #expect(lines(world).isEmpty)
        // another low: the one before is over once the glucose has stayed in range
        for _ in 0..<8 {
            await world.reading(120)
            await world.pass(minutes: 5)
        }
        await world.reading(60)
        #expect(!lines(world).isEmpty)
        await world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await world.tell(.history("ana"))
        #expect(lines(world).isEmpty)
    }

    /// The followed person's alert is said to be theirs, also when this iPhone hears of it only at a later ring.
    @Test func theirsAreListedAsTheirs() {
        var lines = AlertNotes()
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        func firing(_ kind: AlertKind, _ n: Int) -> AlertFiring {
            AlertFiring(id: "\(n)", kind: kind, at: now, reading: nil, threshold: 70, n: n, treated: 0)
        }
        #expect(lines.fired(firing(.low, 3), at: now, isTheirs: true)?.isTheirs == true)
        #expect(lines.fired(firing(.low, 4), at: now, isTheirs: true) == nil)
        #expect(lines.theirsEnded(.low, at: now).what == .cleared)
        #expect(lines.fired(firing(.low, 1), at: now, isTheirs: true) != nil)
        #expect(lines.fired(firing(.veryLow, 2), at: now, escalated: true)?.what == .escalated)
        // of one's own a later ring without a first one is a repeat from before
        var own = AlertNotes()
        #expect(own.fired(firing(.low, 3), at: now) == nil)
    }

    @Test func aLineSaysItInThePersonsUnit() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let you = Followed(whose: .yours, name: nil)
        #expect(PastAlertWords.line(AlertNote(.fired, .low, at: now, mgdl: 66), .mgdl, you) == "Low · 66 mg/dL")
        #expect(PastAlertWords.line(AlertNote(.fired, .low, at: now, mgdl: 66), .mmol, you) == "Low · 3.7 mmol/L")
        #expect(PastAlertWords.line(AlertNote(.fired, .noData, at: now), .mgdl, you) == "No Readings")
        #expect(
            PastAlertWords.line(AlertNote(.muted, .low, at: now, minutes: 30), .mgdl, you) == "Lows muted for 30 min")
        let ana = Followed(whose: .theirs, name: "Ana")
        #expect(
            PastAlertWords.line(AlertNote(.answered, .veryLow, at: now, isTheirs: true), .mgdl, ana)
                == "Very Low: answered on Ana's phone")
    }
}
