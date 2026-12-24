// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// How long a follower believes that the wearer's Dexcom app still shows the last reading's number (PROTOCOL-v2
/// "`dexcomSame` holds an alert back").
@Suite struct SameNumberBeliefTests {
    let t0 = 1_800_000_000
    func at(_ s: Int) -> Date { Date(timeIntervalSince1970: TimeInterval(t0 + s)) }
    func status(_ st: String, _ s: Int, every: Int = 300) -> WearerStatus {
        WearerStatus(src: "dexcomApp", st: st, every: every, at: t0 + s)
    }

    @Test func twelveMinutesFromTheStatusWhateverTheInterval() throws {
        var b = SameNumberBelief()
        #expect(!b.isKnown && b.until == nil)
        // it comes 40 s after the phone said it: counted from the phone's time
        b.hear(status("dexcomSame", 360, every: 3600), reading: at(0), now: at(400))
        #expect(b.isKnown && b.until == at(360 + 720))
        #expect(b.isBelieved(at: at(1079)) && !b.isBelieved(at: at(1080)))
        // the same status in the next snapshots moves nothing, a heartbeat does
        b.hear(status("dexcomSame", 360), reading: at(0), now: at(900))
        #expect(b.until == at(1080))
        b.hear(status("dexcomSame", 660), reading: at(0), now: at(900))
        #expect(b.until == at(660 + 720))
        // the phone's "still connected" ends at the same moment (contracts/sources/status.json): one story on every surface
        #expect(WearerStatus.connected(heardAt: t0 + 660, every: 300, now: t0 + 660 + 720))
        #expect(!WearerStatus.connected(heardAt: t0 + 660, every: 300, now: t0 + 660 + 721))
    }

    @Test func aPhoneWhoseClockIsAheadStretchesNothing() {
        var b = SameNumberBelief()
        b.hear(status("dexcomSame", 700), reading: at(0), now: at(500))
        #expect(b.until == at(500 + 720))
        b.hear(status("dexcomSame", 700), reading: at(0), now: at(690))
        #expect(b.until == at(500 + 720))
    }

    /// A reading from before the status can come after it (another way in): the status is about that one then.
    @Test func onlyANewerReadingEndsIt() {
        var b = SameNumberBelief()
        b.hear(status("dexcomSame", 360), reading: at(-300), now: at(362))
        b.hear(status("dexcomSame", 360), reading: at(0), now: at(363))
        #expect(b.until == at(1080))
        b.hear(status("dexcomSame", 360), reading: at(500), now: at(502))
        #expect(b.until == nil)
        // and the status from before it says nothing of the new number
        b.hear(status("dexcomSame", 360), reading: at(500), now: at(600))
        #expect(b.until == nil)
    }

    /// The source says why there is no glucose: over at once. It has a new number: a minute for the reading to come.
    @Test func whatEndsItAtOnceAndWhatInAMinute() {
        var b = SameNumberBelief()
        b.hear(status("dexcomSame", 360), reading: at(0), now: at(360))
        var gone = b
        gone.hear(status("dexcomQuiet", 500), reading: at(0), now: at(500))
        #expect(gone.until == nil && gone.isKnown)
        b.hear(status("live", 500), reading: at(0), now: at(503))
        #expect(b.until == at(563))
        b.hear(status("live", 500), reading: at(0), now: at(540))
        #expect(b.until == at(563))
        b.hear(status("live", 500), reading: at(498), now: at(541))
        #expect(b.until == nil)
        // never longer than it was believed
        var late = SameNumberBelief()
        late.hear(status("dexcomSame", 360), reading: at(0), now: at(360))
        late.hear(status("live", 1070), reading: at(0), now: at(1072))
        #expect(late.until == at(1080))
    }

    /// LOW, a slanted arrow, or a possible low nobody can date: believed as long, for a low's alert; no card calls it steady.
    @Test func aNumberThatCannotBeSteady() {
        for (st, shown) in [("dexcomOld", ShownNumber.old), ("dexcomUnsure", .held)] {
            var b = SameNumberBelief()
            b.hear(status(st, 360), reading: at(0), now: at(360))
            #expect(b.until == at(1080) && b.shown == shown && b.steadyUntil == nil)
            // the number changed, its reading is on its way: the same number a minute more
            b.hear(status("live", 500), reading: at(0), now: at(503))
            #expect(b.until == at(563) && b.shown == shown)
        }
        var steady = SameNumberBelief()
        steady.hear(status("dexcomSame", 360), reading: at(0), now: at(360))
        #expect(steady.steadyUntil == at(1080))
    }

    /// Every other source, and a phone that hasn't said anything yet.
    @Test func otherSourcesAreNeverBelieved() {
        var b = SameNumberBelief()
        b.hear(nil, reading: at(0), now: at(10))
        #expect(!b.isKnown)
        for (i, st) in WearerStatus.states.sorted().enumerated() where ShownNumber(status: st) == nil {
            b.hear(status(st, i), reading: at(0), now: at(i))
            #expect(b.until == nil && b.isKnown, "\(st)")
        }
    }
}
