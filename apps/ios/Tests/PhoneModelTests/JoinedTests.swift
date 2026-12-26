// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import Testing

@testable import PhoneModel

/// How each kind of kept value joins what came while its file couldn't be read (#426). Done twice it is the same.
struct JoinedTests {
    private func joined<Value: Joinable & Equatable>(_ kept: Value, _ newer: Value) -> Value {
        let both = Value.joined(kept, newer)
        #expect(Value.joined(kept, both) == both)
        return both
    }

    @Test func settings() {
        var (kept, now) = (PenSettings(), PenSettings())
        kept.primeBelow += 1
        (kept.offer, now.offer) = (kept.offer + 1, now.offer + 2)
        let pens = joined(kept, now)
        #expect(pens.primeBelow == kept.primeBelow && pens.offer == now.offer)
        #expect(joined(RunningSettings(sayUnlooked: .h2), RunningSettings()).sayUnlooked == .h2)
        #expect(joined(RunningSettings(sayUnlooked: .h2), RunningSettings(sayUnlooked: .h8)).sayUnlooked == .h8)
    }

    @Test func infusionSets() {
        var (kept, now) = (KeptPumpCare(), KeptPumpCare())
        kept.sets = [MySet(id: "own-a", days: 3, name: "A"), MySet(id: "own-b", days: 2, name: "B")]
        kept.reminders.on = false
        now.sets = [MySet(id: "own-c", days: 3, name: "C"), MySet(id: "own-a", days: 2, name: "A")]
        now.clockPrompt = false
        let both = joined(kept, now)
        #expect(both.sets.map(\.id) == ["own-a", "own-b", "own-c"])
        #expect(both.sets.map(\.days) == [2, 2, 3])
        #expect(!both.reminders.on && !both.clockPrompt)
    }

    /// Nothing that was told, asked or answered comes again.
    @Test func whatIsRememberedOfAPump() {
        var kept = PumpCareMemory()
        (kept.siteStart, kept.lifeDays, kept.name) = (1000, 3, "A")
        (kept.reminded, kept.snooze, kept.planned) = (5000, 9000, [7000])
        (kept.refillAsked, kept.refillAnswered, kept.ringsTipClosed) = (4000, 4000, "tandem")
        kept.clock.seen = "1|2"
        #expect(joined(kept, PumpCareMemory()) == kept)
        var now = PumpCareMemory()
        (now.siteStart, now.lifeDays, now.refillAsked) = (1000, 3, 4000)
        now.clock.asked = "1|2"
        let same = joined(kept, now)
        #expect(same.reminded == 5000 && same.snooze == 9000 && same.pendingRefill(at: 4001) == nil)
        #expect(same.clock.asked.isEmpty && same.ringsTipClosed == "tandem")
        // another set since: what was put off was about the one before
        now.siteStart = 500_000
        let next = joined(kept, now)
        #expect(next.siteStart == 500_000 && next.snooze == 0 && next.reminded == 0)
    }

    @Test func timesAwake() {
        let at = Date(timeIntervalSince1970: 1_800_000_000)
        var (kept, now) = (Looks(), Looks())
        kept.looked(at: at)
        now.opened(at: at.addingTimeInterval(600))
        #expect(joined(kept, now).list.map(\.from) == [at, at.addingTimeInterval(600)])
    }

    /// Nothing of a history that they said is somebody else's comes back to go up (#402).
    @Test func ownHistories() {
        let at = Date(timeIntervalSince1970: 1_800_000_000)
        var (kept, now) = (OwnHistories(), OwnHistories())
        kept.reads("a", .libreLinkUp, site: nil, now: at)
        kept.reads("b", .dexcomShare, site: nil, now: at)
        #expect(joined(kept, now) == kept, "nothing was heard since")
        now.reads("c", .sensor, site: nil, now: at)
        #expect(joined(kept, now).before.map(\.id) == ["a", "b"] && joined(kept, now).open?.id == "c")
        now.disowns("b")
        var both = joined(kept, now)
        #expect(!both.has("b") && both.has("a"))
        both.reads("b", .dexcomShare, site: nil, now: at)
        #expect(joined(kept, both).open?.id == "b", "theirs after all")
    }

    @Test func setUp() {
        let at = Date(timeIntervalSince1970: 1_800_000_000)
        var (kept, now) = (KeptSettings(), KeptSettings())
        (kept.levelsConfirmed, kept.closed) = (at, ["night"])
        kept.searched("low")
        now.closed = ["widget"]
        now.searched("high")
        let both = joined(kept, now)
        #expect(both.levelsConfirmed == at && both.closed == ["night", "widget"] && both.searches == ["high", "low"])
    }

    @Test func sensor() {
        let (one, two) = (
            SensorInfo(start: 100, end: 900, warmupEnd: 160), SensorInfo(start: 500, end: 1300, warmupEnd: 560)
        )
        var (kept, now) = (SensorChoices(), SensorChoices())
        kept.hear(one, of: "ana")
        kept.set(wear: 14 * 1440, for: .nightscout)
        kept.set(start: Date(timeIntervalSince1970: 100))
        now.hear(two, of: "ana")
        let same = joined(kept, now)
        #expect(same.said == two && same.manualStart == 100 && same.wear(.nightscout) == kept.wear(.nightscout))
        now.hear(two, of: "leo")
        let other = joined(kept, now)
        #expect(other.of == "leo" && other.manualStart == nil && other.wear(.nightscout) == kept.wear(.nightscout))
    }

    /// What either wrote is in Health, and can be changed and deleted there; the switch is the person's last word.
    @Test func health() {
        var (kept, now) = (KeptHealth(), KeptHealth())
        (kept.isOn, kept.isSaid, kept.history, kept.version) = (true, true, "a", 9)
        kept.written.add([1, 2, 3])
        kept.owed.add([2, 3])
        #expect(joined(kept, now) == kept, "nobody said anything since")
        (now.isOn, now.isSaid, now.history) = (true, true, "b")
        now.written.add([3, 4])
        let both = joined(kept, now)
        #expect(both.written.minutes == [1, 2, 3, 4] && both.others.minutes == [1, 2, 3])
        #expect(both.owed.minutes == [2] && both.version == 9 && both.history == "b")
        now.isOn = false
        #expect(!joined(kept, now).isOn)
        var (had, log) = (KeptHealthLog(), KeptHealthLog())
        had.entries = [
            "a": .init(kind: .carbs, version: 5, amount: 10, t: 1),
            "b": .init(kind: .carbs, version: 5, amount: 20, t: 1),
        ]
        log.entries = ["a": .init(kind: .carbs, version: 8, amount: 12, t: 1)]
        #expect(joined(had, log).entries.mapValues(\.amount) == ["a": 12, "b": 20])
    }

    @Test func pumpAndCalendarAndAlerts() {
        let (one, two) = (WhosePump(shown: "ana", same: true), WhosePump(shown: "leo", same: false))
        let both = joined(PumpChoice(pump: "tandem", whose: ["x": one]), PumpChoice(pump: "", whose: ["y": two]))
        #expect(both.pump == "tandem" && both.whose == ["x": one, "y": two])
        let events = joined(
            SensorCalendar.Kept(on: true, added: [.init(start: 0, end: 9)]),
            SensorCalendar.Kept(on: false, added: [.init(start: 60, end: 9), .init(start: 90_000, end: 99_000)]))
        #expect(events.on && events.added.map(\.start) == [60, 90_000])
        #expect(joined(PastAlerts.Kept(of: "ana"), PastAlerts.Kept(of: "leo")).of == "leo")
        #expect(joined(PastAlerts.Kept(of: "ana"), PastAlerts.Kept()).of == "ana")
    }

    @Test func pensInTheLog() {
        var (kept, now) = (KeptLog(), KeptLog())
        (kept.pens, kept.pensAt) = ("{}", Date(timeIntervalSince1970: 5))
        now.name = "Ana"
        let both = KeptLog.joined(kept, now)
        #expect(both.pens == "{}" && both.pensAt != nil && both.name == "Ana")
    }
}
