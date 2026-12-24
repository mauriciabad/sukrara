// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// *Same Person* after the Nightscout site's address changed (#356), whatever answers there: the same site, a copy, a new site or
/// by mistake another person's. No dose that was given is lost, here or there, and what someone corrected or deleted on the
/// site stays so.
@Suite(.endsInTime) struct SamePersonTests {
    typealias Site = NightscoutSourceTests.Site

    static func iso(_ t: Int64) -> String { NightscoutTime.iso(TimeInterval(t)) }

    // MARK: - the same site at another address

    @Test func aCorrectionOnTheSiteStays() async throws {
        try await NightscoutWorld.run { w in
            let amount = try await w.dose(8)
            let hour = try await w.dose(5)
            let day = try await w.dose(3)
            let same = try await w.dose(1)
            try await w.later()
            let (hourAgo, weekAgo) = (w.now - 3600, w.now - 7 * 86_400)
            w.old.correct(amount.id, ["insulin": 4])
            w.old.correct(hour.id, ["created_at": Self.iso(hourAgo)])
            w.old.correct(day.id, ["created_at": Self.iso(weekAgo)])
            try await w.move()
            for _ in 0..<2 {
                #expect(w.old.units(amount.id) == [4])
                #expect(w.old.units(same.id) == [1])
                #expect(w.old.times(hour.id) == [Self.iso(hourAgo)])
                #expect(w.old.times(day.id) == [Self.iso(weekAgo)])
                #expect(await w.here(amount.id)?.a == 4)
                #expect(await w.here(same.id)?.a == 1)
                #expect(await w.here(hour.id)?.t == hourAgo)
                #expect(await w.here(day.id)?.t == weekAgo)
                try await w.later()
            }
        }
    }

    /// This Mac's and another app's, between two of this Mac's that are there.
    @Test func aDeletionOnTheSiteStaysAndReachesThisMac() async throws {
        try await NightscoutWorld.run { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            let loop = w.old.add(2, at: w.now)
            let dose = try await w.dose(8)
            try await w.dose(3)
            try await w.later()
            #expect(await w.amounts() == [1, 2, 3, 8])
            w.old.delete(dose.id)
            w.old.delete(loop)
            try await w.move()
            for _ in 0..<2 {
                #expect(w.old.treatments.count == 2)
                #expect(await w.amounts() == [1, 3])
                try await w.later()
            }
        }
    }

    /// The last dose is missing: deleted there, or logged after the site was copied. That can't be told, so it stays.
    @Test func theLastDoseIsSentAgain() async throws {
        try await NightscoutWorld.run { w in
            try await w.dose(1)
            let last = try await w.dose(8)
            try await w.later()
            w.old.delete(last.id)
            try await w.move()
            #expect(w.old.units(last.id) == [8])
            #expect(await w.amounts() == [1, 8])
        }
    }

    /// Read before the address changed: nothing is in doubt, also for the last dose.
    @Test func aDeletionThisMacHadReadStays() async throws {
        try await NightscoutWorld.run { w in
            try await w.dose(1)
            let last = try await w.dose(8)
            try await w.later()
            w.old.delete(last.id)
            try await w.later()
            try await w.move()
            for _ in 0..<2 {
                #expect(w.old.treatments.count == 1)
                #expect(await w.amounts() == [1])
                try await w.later()
            }
        }
    }

    /// An app that keeps what it deletes, marked: the site itself says so.
    @Test func aDeletionTheSiteSaysCounts() async throws {
        try await NightscoutWorld.run { w in
            try await w.dose(1)
            let dose = try await w.dose(8)
            w.clock.advance(by: 60)
            let loop = w.old.add(2, at: w.now)
            try await w.later()
            w.old.correct(dose.id, ["isValid": false])
            w.old.correct(loop, ["isValid": false])
            try await w.move()
            #expect(w.old.treatments.count == 3)
            #expect(await w.amounts() == [1])
        }
    }

    /// The earlier address no longer answered: what this Mac changed since reaches the site through the next one. An entry
    /// changed on both sides: this Mac's change goes up, as with an address that never changed.
    @Test func whatThisMacChangedMeanwhileGoesUp() async throws {
        try await NightscoutWorld.run { w in
            let deleted = try await w.dose(8)
            let both = try await w.dose(5)
            try await w.later()
            w.silent.insert(NightscoutWorld.first)
            w.clock.advance(by: 60)
            try await w.change(deleted) { $0.del = true }
            try await w.change(both) { $0.a = 6 }
            let new = try await w.dose(3)
            w.old.correct(both.id, ["insulin": 4])
            try await w.move()
            for _ in 0..<2 {
                #expect(w.old.units(deleted.id) == [])
                #expect(w.old.units(both.id) == [6])
                #expect(w.old.units(new.id) == [3])
                #expect(await w.amounts() == [3, 6])
                try await w.later()
            }
        }
    }

    /// Deleted on this Mac, and the site has it on another day: the day's read doesn't show it, and it is deleted there all the
    /// same. `sent`: the earlier address had been told, and the next one is a copy from before that.
    @Test(arguments: [true, false]) func aDeletionHereReachesWhatTheReadDoesNotShow(sent: Bool) async throws {
        try await NightscoutWorld.run(new: sent ? Site() : nil) { w in
            let dose = try await w.dose(8)
            try await w.later()
            if sent { w.new.copy(w.old) } else { w.silent.insert(NightscoutWorld.first) }
            w.clock.advance(by: 60)
            try await w.change(dose) { $0.del = true }
            w.new.correct(dose.id, ["created_at": Self.iso(w.now - 7 * 86_400)])
            try await w.move()
            #expect(w.new.treatments.isEmpty)
            #expect(await w.amounts() == [])
        }
    }

    /// The next address doesn't answer yet, and Sukrara is closed and opened meanwhile: nothing is decided until it does.
    @Test func nothingIsDecidedUntilTheSiteAnswers() async throws {
        try await NightscoutWorld.run { w in
            let corrected = try await w.dose(8)
            let deleted = try await w.dose(5)
            try await w.dose(1)
            try await w.later()
            w.old.correct(corrected.id, ["insulin": 4])
            w.old.delete(deleted.id)
            w.silent.insert(NightscoutWorld.next)
            try await w.move()
            #expect(await w.amounts() == [1, 5, 8])
            let again = try await w.reopened(at: NightscoutWorld.next)
            #expect(await again.amounts() == [1, 5, 8])
            #expect(w.old.units(corrected.id) == [4])
            w.silent.remove(NightscoutWorld.next)
            try await again.later()
            #expect(await again.amounts() == [1, 4])
            #expect(w.old.units(corrected.id) == [4])
            #expect(w.old.units(deleted.id) == [])
            await again.source.set(nil)
        }
    }

    /// After three days nothing is compared any more: nothing is waiting to go up either.
    @Test(arguments: [36_000, 3 * 86_400.0]) func aMacThatSleptUndoesNothing(_ seconds: TimeInterval) async throws {
        try await NightscoutWorld.run { w in
            let corrected = try await w.dose(8)
            let deleted = try await w.dose(5)
            try await w.dose(1)
            try await w.later()
            w.old.correct(corrected.id, ["insulin": 4])
            w.old.delete(deleted.id)
            w.clock.sleep(for: seconds)
            w.measure([w.old])
            try await w.move()
            try await w.later()
            #expect(w.old.treatments.count == 2)
            #expect(w.old.units(corrected.id) == [4])
            #expect(await w.snapshot()?.unsent == 0)
        }
    }

    @Test func thereAndBackEachCorrectionStays() async throws {
        try await NightscoutWorld.run { w in
            let dose = try await w.dose(8)
            try await w.later()
            let addresses = [NightscoutWorld.first, NightscoutWorld.next]
            for n in 1...4 {
                w.old.correct(dose.id, ["insulin": Double(n)])
                try await w.move(to: addresses[n % 2], from: addresses[(n + 1) % 2])
                #expect(w.old.units(dose.id) == [Double(n)])
                #expect(await w.here(dose.id)?.a == Double(n))
            }
        }
    }

    // MARK: - a wrong clock, or a dose dated ahead, at the first answer

    /// The hours this Mac's clock is ahead at one read: some or all of the day's doses aren't in its day, or are weeks old.
    static let hoursAhead = [30.0, 22, -1, -12, 40 * 24]

    /// Put right, the clock has them in its day again: they go to the new site, and none counts as deleted there.
    @Test(arguments: hoursAhead) func aWrongClockAtTheFirstAnswerLosesNoDose(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            var doses: [Treatment] = []
            for units in [1.0, 2, 3, 4] {
                w.clock.advance(by: 3600)
                doses.append(try await w.dose(units))
            }
            w.old.add(6, at: w.now)
            try await w.later()
            w.jump(hours * 3600)
            try await w.move()
            try await w.later(on: [w.new])
            #expect(await w.amounts() == [1, 2, 3, 4, 6])
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                try await w.later(on: [w.new])
                #expect(await w.amounts() == [1, 2, 3, 4, 6])
                #expect(doses.map { w.new.units($0.id) } == [[1], [2], [3], [4]])
                #expect(w.new.treatments.count == 4)
            }
            #expect(await w.snapshot()?.unsent == 0)
        }
    }

    /// The same site at another address, and what someone corrected and deleted there stays so.
    @Test(arguments: hoursAhead) func aWrongClockAtTheFirstAnswerUndoesNothing(_ hours: Double) async throws {
        try await NightscoutWorld.run { w in
            let corrected = try await w.dose(8)
            let changed = try await w.dose(5)
            let deletedHere = try await w.dose(7)
            try await w.dose(1)
            try await w.later()
            w.old.correct(corrected.id, ["insulin": 4])
            w.silent.insert(NightscoutWorld.first)
            try await w.change(changed) { $0.a = 2.5 }
            try await w.change(deletedHere) { $0.del = true }
            w.jump(hours * 3600)
            try await w.move()
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.amounts() == [1, 2.5, 4])
                #expect(w.old.units(corrected.id) == [4])
                #expect(w.old.units(changed.id) == [2.5])
                #expect(w.old.units(deletedHere.id) == [])
            }
        }
    }

    /// An older copy: what was changed and deleted here since goes there once the clock is right.
    @Test(arguments: hoursAhead) func aWrongClockAtAnOlderCopyForgetsNothing(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let changed = try await w.dose(8)
            let deleted = try await w.dose(7)
            try await w.dose(1)
            try await w.later()
            w.new.copy(w.old)
            try await w.change(changed) { $0.a = 2.5 }
            try await w.change(deleted) { $0.del = true }
            try await w.later()
            w.jump(hours * 3600)
            try await w.move()
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                try await w.later(on: [w.new])
                #expect(await w.amounts() == [1, 2.5])
                #expect(w.new.units(changed.id) == [2.5])
                #expect(w.new.units(deleted.id) == [])
            }
        }
    }

    /// Another app sends its dose to both sites, each with its own id: it counts once here, whatever the clock says.
    @Test(arguments: hoursAhead) func aWrongClockCountsAnotherAppsDoseOnce(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let at = w.now
            w.old.add(2, at: at)
            try await w.later()
            w.new.add(2, at: at)
            w.jump(hours * 3600)
            try await w.move()
            #expect(await w.amounts() == [2])
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                try await w.later(on: [w.new])
                #expect(await w.amounts() == [2])
            }
            #expect(w.new.treatments.count == 1)
        }
    }

    /// A dose given a later time on the first site (AM for PM), and another app's carbs for later: when their time comes, the new
    /// site that never had them hasn't deleted them.
    @Test func whatIsDatedAheadStaysWhenItsTimeComes() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let dose = try await w.dose(8)
            try await w.later()
            let ahead = w.now + 4 * 3600
            w.old.correct(dose.id, ["created_at": Self.iso(ahead)])
            w.old.add(2, at: w.now + 1800)
            try await w.later()
            #expect(await w.here(dose.id)?.t == ahead)
            try await w.move()
            #expect(await w.amounts() == [2, 8])
            for seconds in [1800, 4 * 3600.0, 300] {
                try await w.later(seconds, on: [w.new])
                #expect(await w.amounts() == [2, 8])
            }
            #expect(w.new.units(dose.id) == [8] && w.new.times(dose.id) == [Self.iso(ahead)])
            #expect(w.new.treatments.count == 1)
        }
    }

    /// Dated ahead by mistake, and then put on its right day on the site, of a week ago, before the address changed.
    @Test(arguments: hoursAhead + [0]) func aDoseDatedAheadAndPutRightStaysRight(_ hours: Double) async throws {
        try await NightscoutWorld.run { w in
            let dose = try await w.dose(8)
            try await w.later()
            w.old.correct(dose.id, ["created_at": Self.iso(w.now + 4 * 3600)])
            try await w.later()
            let right = w.now - 7 * 86_400
            w.old.correct(dose.id, ["created_at": Self.iso(right)])
            w.jump(hours * 3600)
            try await w.move()
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                // also once the wrong time has come
                try await w.later(3 * 3600)
                #expect(await w.here(dose.id)?.t == right)
                #expect(w.old.times(dose.id) == [Self.iso(right)])
            }
        }
    }

    // MARK: - a wrong clock before or after that

    /// One read of the address that is read now, with this Mac's clock `hours` ahead; then put right.
    func read(_ w: NightscoutWorld, hoursAhead hours: Double) async throws {
        w.jump(hours * 3600)
        try await w.later(on: w.old === w.new ? [w.old] : [w.old, w.new])
        w.jump(-hours * 3600)
    }

    /// The clock is wrong at one read of the first address, and right again before the move: what was corrected and deleted here
    /// goes to a copy from before that, and what was deleted on the copy goes here.
    @Test(arguments: hoursAhead) func aWrongClockBeforeTheMoveForgetsNothing(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            let corrected = try await w.dose(8)
            let deletedHere = try await w.dose(6)
            let deletedThere = try await w.dose(5)
            try await w.dose(3)
            try await w.later()
            w.new.copy(w.old)
            try await w.change(corrected) { $0.a = 2.5 }
            try await w.change(deletedHere) { $0.del = true }
            try await w.later()
            w.new.delete(deletedThere.id)
            try await read(w, hoursAhead: hours)
            try await w.move()
            for _ in 0..<2 {
                #expect(await w.amounts() == [1, 2.5, 3])
                #expect(w.new.units() == [1, 2.5, 3])
                try await w.later(on: [w.new])
            }
        }
    }

    /// The same before a new site: what was deleted here goes there as little as it comes back.
    @Test(arguments: hoursAhead) func aWrongClockBeforeTheMoveBringsNothingBack(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            let deleted = try await w.dose(8)
            try await w.dose(3)
            try await w.later()
            try await w.change(deleted) { $0.del = true }
            try await w.later()
            try await read(w, hoursAhead: hours)
            try await w.move()
            for _ in 0..<2 {
                #expect(await w.amounts() == [1, 3])
                #expect(w.new.units() == [1, 3])
                try await w.later(on: [w.new])
            }
        }
    }

    /// Deleted here the day before the move. After it the clock is behind at one read, which has the dose in its day again.
    @Test func aClockBehindAfterTheMoveBringsNothingBack() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let deleted = try await w.dose(8)
            try await w.later()
            try await w.change(deleted) { $0.del = true }
            try await w.later(26 * 3600)
            w.measure([w.new])
            try await w.move()
            try await w.later(on: [w.new])
            try await read(w, hoursAhead: -3)
            for _ in 0..<2 {
                try await w.later(on: [w.new])
                #expect(await w.amounts() == [])
                #expect(w.new.treatments.isEmpty)
            }
        }
    }

    /// A deletion taken back is none: the dose goes to a copy from while it was deleted, whatever the clock said meanwhile.
    @Test(arguments: hoursAhead) func aDeletionTakenBackIsNone(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            let dose = try await w.dose(8)
            try await w.later()
            try await w.change(dose) { $0.del = true }
            try await w.later()
            w.new.copy(w.old)
            try await read(w, hoursAhead: hours)
            try await w.change(dose) { $0.del = false }
            try await w.later()
            try await read(w, hoursAhead: hours)
            try await w.move()
            for _ in 0..<2 {
                #expect(await w.amounts() == [1, 8])
                #expect(w.new.units() == [1, 8])
                try await w.later(on: [w.new])
            }
        }
    }

    /// This Mac's dose and another app's are deleted on the first site while the second is read. On the way back the clock is
    /// wrong; once it is right they go here too, and don't come back there.
    @Test(arguments: hoursAhead) func aDeletionBeforeTheWayBackStays(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            let loop = w.old.add(2, at: w.now)
            let deleted = try await w.dose(5)
            try await w.dose(3)
            try await w.later()
            w.measure([w.new])
            try await w.move()
            try await w.later(on: [w.old, w.new])
            #expect(await w.amounts() == [1, 2, 3, 5])
            w.old.delete(loop)
            w.old.delete(deleted.id)
            w.jump(hours * 3600)
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            try await w.later()
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.amounts() == [1, 3])
                #expect(w.old.units() == [1, 3])
            }
        }
    }

    /// Deleted on the first site, which this Mac read. The second never answers with a right clock: back at the first it stays so.
    @Test(arguments: [30.0, 40 * 24]) func whatTheFirstSiteDeletedStaysThere(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let deleted = try await w.dose(8)
            try await w.later()
            w.old.delete(deleted.id)
            try await w.later()
            #expect(await w.amounts() == [])
            w.jump(hours * 3600)
            try await w.move()
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            w.jump(-hours * 3600)
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.amounts() == [])
                #expect(w.old.treatments.isEmpty)
            }
        }
    }

    /// Another person's site deletes the doses, and the clock is wrong at a read of it half a day later. Back, they are back.
    @Test(arguments: hoursAhead + [13]) func aWrongClockRemembersWhichSiteDeletedADose(_ hours: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            try await w.later()
            w.measure([w.new])
            try await w.move()
            try await w.dose(5)
            try await w.later(on: [w.new])
            w.new.treatments = []
            try await w.later(on: [w.new])
            #expect(await w.amounts() == [])
            w.clock.advance(by: 12 * 3600)
            try await read(w, hoursAhead: hours)
            w.measure([w.old])
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(await w.amounts() == [1, 5])
                #expect(w.old.units() == [1, 5])
                try await w.later()
            }
        }
    }

    /// A dose logged here while the clock is weeks ahead: the others stay whose they are, and what was deleted stays so.
    @Test func aDoseLoggedWeeksAheadChangesNoOther() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            w.old.add(2, at: w.now)
            let deleted = try await w.dose(8)
            try await w.later()
            w.new.copy(w.old)
            try await w.change(deleted) { $0.del = true }
            try await w.later()
            w.jump(40 * 86_400)
            try await w.dose(3)
            try await w.later()
            w.jump(-40 * 86_400)
            for _ in 0..<2 {
                try await w.later()
                #expect(await w.amounts() == [1, 2, 3])
                #expect(w.old.units() == [1, 2, 3])
            }
            try await w.move()
            for _ in 0..<2 {
                #expect(await w.amounts() == [1, 2, 3])
                // the last one is of forty days later, and goes there then
                #expect(w.new.units() == [1, 2])
                try await w.later(on: [w.new])
            }
        }
    }

    /// The documents of the last entries are remembered whatever the clock says, and not those of every entry there ever was. Who
    /// deleted an entry is, as long as the entry.
    @Test func whatIsRememberedOfOldEntries() {
        var state = NightscoutState(site: NightscoutWorld.first)
        let start: Int64 = 1_800_000_000
        let doses = (0..<Int64(310)).map { n in
            Treatment(k: .rapid, a: 1, t: start + n * 60, u: (start + n * 60) * 1000, o: .mac)
        }
        for dose in doses { state.write(dose) }
        let there = doses.map {
            NightscoutTreatments.document($0, device: state.device).merging(["_id": "of \($0.id)"]) { $1 }
        }
        state.saw(there, window: start...(start + 86_400))
        #expect(state.documents?[NightscoutWorld.first]?.count == 310)
        var deleted = doses[0]
        deleted.del = true
        deleted.u += 1
        state.write(deleted)
        state.saw([], window: (start + 40 * 86_400)...(start + 41 * 86_400))
        let remembered = state.documents?[NightscoutWorld.first]?.keys.sorted()
        #expect(remembered == doses.suffix(300).map(\.id).sorted())
        #expect(state.deletions?[deleted.id]?.u == deleted.u)
    }

    /// Two logs of one site become one (`OldHistories`): what one of them still had to settle is settled in the joined one, and a
    /// dose that the site never got goes up.
    @Test func whatAJoinedLogHadToSettleIsSettled() {
        var newer = NightscoutState(site: NightscoutWorld.next)
        let dose = Treatment(k: .rapid, a: 8, t: 1_800_000_000, u: 1_800_000_000_000, o: .mac)
        newer.write(dose)
        newer.ledger.pushed[dose.id] = dose.u
        newer.unsettled = [dose.id]
        var log = NightscoutState(site: NightscoutWorld.next)
        log.join(newer: newer)
        let window = (dose.t - 60)...(dose.t + 60)
        log.arrive([], window: window, at: dose.u)
        #expect(log.plan([], window: window).push == [dose.id])
        #expect(log.plan([], window: window).delete.isEmpty)
    }

    // MARK: - a new site, or a copy

    /// A new site with nothing of the earlier one: what was logged here goes up, sent before or not; what came from the
    /// earlier one stays here, once, also when its app sends it to the new one under another id.
    @Test func aNewSiteGetsWhatThisMacLogged() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let at = w.now - 60
            w.old.add(2, at: at)
            let sent = try await w.dose(8)
            let set = try await w.log(Treatment(k: .site, a: 0, t: w.now, u: w.now * 1000, o: .mac, sd: 3))
            try await w.later()
            w.silent.insert(NightscoutWorld.first)
            let unsent = try await w.dose(3)
            w.measure([w.new])
            try await w.move()
            for _ in 0..<2 {
                #expect(w.new.units(sent.id) == [8] && w.new.units(unsent.id) == [3])
                #expect(w.new.times(set.id).count == 1 && w.new.treatments.count == 3)
                #expect(await w.amounts() == [0, 2, 3, 8])
                try await w.later(on: [w.new])
            }
            w.new.add(2, at: at)
            try await w.later(on: [w.new])
            #expect(await w.amounts() == [0, 2, 3, 8])
        }
    }

    /// A tool brought the readings to the new site, each still the same document, and not the treatments, or not yet: every dose
    /// stays here and goes up. The same on the way back.
    @Test func aCopyOfOnlyTheReadingsHasEveryDoseToGet() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            w.old.add(2, at: w.now)
            try await w.dose(8)
            try await w.dose(3)
            try await w.later()
            w.new.entries = w.old.entries
            try await w.move()
            for _ in 0..<2 {
                #expect(w.new.treatments.count == 3)
                #expect(await w.amounts() == [1, 2, 3, 8])
                try await w.later(on: [w.new])
            }
            // the tool gets to the treatments
            w.new.treatments += w.old.treatments
            try await w.later(on: [w.new])
            #expect(await w.amounts() == [1, 2, 3, 8])
            let there = try await w.dose(7)
            try await w.dose(6)
            try await w.later(on: [w.new])
            w.old.entries = w.new.entries
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(w.old.units(there.id) == [7])
                #expect(w.old.treatments.count == 6)
                #expect(await w.amounts() == [1, 2, 3, 6, 7, 8])
                try await w.later()
            }
        }
    }

    /// The new site was copied from the earlier one some time before this Mac moved: what this Mac did since is done there too.
    /// What someone did on the copy is right, and a deletion on the earlier one isn't carried to it.
    @Test func aSiteCopiedEarlierGetsWhatItMissed() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            let changedHere = try await w.dose(8)
            let deletedHere = try await w.dose(7)
            let corrected = try await w.dose(6)
            let deleted = try await w.dose(5)
            let correctedOnTheCopy = try await w.dose(4)
            let deletedOnTheCopy = try await w.dose(2)
            let anotherDay = try await w.dose(10)
            let changedThenDeleted = try await w.dose(11)
            try await w.dose(9)
            try await w.later()
            w.new.copy(w.old)
            try await w.later()
            w.old.correct(corrected.id, ["insulin": 1.5])
            w.old.delete(deleted.id)
            let weekAgo = Self.iso(w.now - 7 * 86_400)
            w.old.correct(anotherDay.id, ["created_at": weekAgo])
            try await w.change(changedHere) { $0.a = 2.5 }
            try await w.change(deletedHere) { $0.del = true }
            try await w.change(changedThenDeleted) { $0.a = 11.5 }
            w.old.delete(changedThenDeleted.id)
            let after = try await w.dose(3)
            try await w.later()
            w.new.correct(correctedOnTheCopy.id, ["insulin": 0.5])
            w.new.delete(deletedOnTheCopy.id)
            try await w.move()
            for _ in 0..<2 {
                #expect(w.new.units(changedHere.id) == [2.5])
                #expect(w.new.units(deletedHere.id) == [])
                #expect(w.new.units(corrected.id) == [1.5])
                #expect(w.new.units(deleted.id) == [5])
                #expect(w.new.units(correctedOnTheCopy.id) == [0.5])
                #expect(w.new.units(deletedOnTheCopy.id) == [])
                #expect(w.new.times(anotherDay.id) == [weekAgo])
                #expect(w.new.units(changedThenDeleted.id) == [11.5])
                #expect(w.new.units(after.id) == [3])
                #expect(await w.amounts() == [0.5, 1, 1.5, 2.5, 3, 5, 9, 10, 11.5])
                try await w.later(on: [w.new])
            }
        }
    }

    /// A tool keeps the new site up to date with what has a later date than the last it has: a correction and a dose logged with
    /// an earlier time never get there. From 15.0.7 a site gives this Mac's documents ids of its own; before, it keeps them.
    @Test(arguments: [true, false]) func aLiveCopyGetsWhatItCanNotSee(keepsIds: Bool) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            func bring() {
                w.new.entries = w.old.entries
                let known = Set(w.new.treatments.compactMap { $0["identifier"] as? String })
                let newest = w.new.treatments.compactMap { $0["created_at"] as? String }.max() ?? ""
                w.new.treatments += w.old.treatments.filter {
                    ($0["created_at"] as? String ?? "") > newest && !known.contains($0["identifier"] as? String ?? "")
                }.map { keepsIds ? $0 : $0.merging(["_id": w.new.objectId()]) { $1 } }
            }
            let first = try await w.dose(1)
            let corrected = try await w.dose(8)
            bring()
            w.clock.advance(by: 60)
            try await w.change(corrected) { $0.a = 2.5 }
            let late = try await w.log(Treatment(k: .rapid, a: 3, t: w.now - 3600, u: w.now * 1000, o: .mac))
            let last = try await w.dose(4)
            try await w.later()
            bring()
            #expect(w.new.treatments.count == 3 && w.new.units(corrected.id) == [8])
            try await w.move()
            for _ in 0..<2 {
                #expect(w.new.units(first.id) == [1] && w.new.units(last.id) == [4])
                #expect(w.new.units(corrected.id) == [2.5])
                #expect(w.new.units(late.id) == [3])
                #expect(await w.amounts() == [1, 2.5, 3, 4])
                try await w.later(on: [w.new])
            }
        }
    }

    /// Only the newest were copied, or the copy is still under way.
    @Test func aCopyOfOnlyTheNewestGetsTheOthers() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let first = try await w.dose(8)
            try await w.dose(1)
            try await w.dose(3)
            try await w.later()
            w.new.treatments = w.old.treatments.filter { $0["identifier"] as? String != first.id }
            try await w.move()
            #expect(w.new.units(first.id) == [8])
            #expect(await w.amounts() == [1, 3, 8])
        }
    }

    /// Both sites get another app's doses from the same place, each with the same id on both: neither is a copy of the other.
    @Test func anotherAppsDosesOnBothSitesProveNothing() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            w.old.add(1, at: w.now)
            let dose = try await w.dose(8)
            w.clock.advance(by: 60)
            w.old.add(2, at: w.now)
            w.new.treatments = w.old.treatments.filter { $0["identifier"] == nil }
            try await w.later()
            try await w.move()
            #expect(w.new.units(dose.id) == [8])
            #expect(await w.amounts() == [1, 2, 8])
        }
    }

    /// A server whose ids don't say when they were made.
    @Test func idsOfAnotherKindProveNothing() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            let dose = try await w.dose(8)
            try await w.dose(3)
            w.old.treatments = w.old.treatments.map {
                $0.merging(["_id": "\($0["_id"] as? String ?? "")-0000"]) { $1 }
            }
            try await w.later()
            w.new.treatments = w.old.treatments.filter { $0["identifier"] as? String != dose.id }
            try await w.move()
            #expect(w.new.units(dose.id) == [8])
            #expect(await w.amounts() == [1, 3, 8])
        }
    }

    // MARK: - an answer taken back

    /// *Same Person* about another person's site, who deletes what they never gave, then again about the first: this Mac's doses
    /// are back, on the first as they are there, the one logged meanwhile too. What someone did on the first stays.
    @Test func anAnswerTakenBackLosesNothing() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let first = try await w.dose(1)
            w.clock.advance(by: 60)
            let loop = w.old.add(2, at: w.now)
            let corrected = try await w.dose(8)
            let deleted = try await w.dose(5)
            let untouched = try await w.dose(6)
            let last = try await w.dose(3)
            try await w.later()
            w.measure([w.new])
            try await w.move()
            #expect(w.new.treatments.count == 5)
            let meanwhile = try await w.dose(7)
            try await w.later(on: [w.old, w.new])
            w.new.treatments = []
            w.old.correct(corrected.id, ["insulin": 4])
            w.old.delete(deleted.id)
            w.old.delete(loop)
            try await w.later(on: [w.old, w.new])
            #expect(await w.amounts() == [2])
            let after = try await w.dose(9)
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(w.old.units(first.id) == [1] && w.old.units(last.id) == [3])
                #expect(w.old.units(corrected.id) == [4])
                #expect(w.old.units(deleted.id) == [])
                #expect(w.old.units(untouched.id) == [6])
                #expect(w.old.units(meanwhile.id) == [7] && w.old.units(after.id) == [9])
                #expect(await w.amounts() == [1, 3, 4, 6, 7, 9])
                try await w.later()
            }
        }
    }

    /// The same, and Sukrara was updated in between: the version before didn't remember who deleted the doses. None is deleted on
    /// the first site for that, and they are back here.
    @Test func anAnswerTakenBackAfterTheUpdateLosesNothing() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let first = try await w.dose(1)
            let dose = try await w.dose(8)
            let last = try await w.dose(3)
            try await w.later()
            w.measure([w.new])
            try await w.move()
            let meanwhile = try await w.dose(7)
            try await w.later(on: [w.old, w.new])
            w.new.treatments = []
            try await w.later(on: [w.old, w.new])
            #expect(await w.amounts() == [])
            let updated = try await w.updated(at: NightscoutWorld.next)
            #expect(await updated.amounts() == [])
            try await updated.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(w.old.units(first.id) == [1] && w.old.units(dose.id) == [8])
                #expect(w.old.units(last.id) == [3] && w.old.units(meanwhile.id) == [7])
                #expect(await updated.amounts() == [1, 3, 7, 8])
                try await updated.later()
            }
            await updated.source.set(nil)
        }
    }

    /// Deleted here before the update, and the site knew: it stays deleted at the site's new address.
    @Test func whatWasDeletedBeforeTheUpdateStaysDeleted() async throws {
        try await NightscoutWorld.run { w in
            try await w.dose(1)
            let dose = try await w.dose(8)
            try await w.dose(3)
            try await w.later()
            try await w.change(dose) { $0.del = true }
            #expect(w.old.units(dose.id) == [])
            let updated = try await w.updated(at: NightscoutWorld.first)
            try await updated.move()
            for _ in 0..<2 {
                #expect(w.old.treatments.count == 2)
                #expect(await updated.amounts() == [1, 3])
                try await updated.later()
            }
            await updated.source.set(nil)
        }
    }

    /// Deleted here before the update, and the site didn't know yet: only the person's own deletions wait, so it is sent.
    @Test func aDeletionThatWaitedForTheUpdateIsSent() async throws {
        try await NightscoutWorld.run { w in
            try await w.dose(1)
            let dose = try await w.dose(8)
            try await w.later()
            w.silent.insert(NightscoutWorld.first)
            w.clock.advance(by: 60)
            try await w.change(dose) { $0.del = true }
            let updated = try await w.updated(at: NightscoutWorld.first)
            #expect(w.old.units(dose.id) == [8])
            try await updated.move()
            for _ in 0..<2 {
                #expect(w.old.units(dose.id) == [])
                #expect(await updated.amounts() == [1])
                try await updated.later()
            }
            await updated.source.set(nil)
        }
    }

    /// The phone's app sent its doses to the next address already, and the first one's were brought there. On the way back that
    /// looks like a gap in the first, which never had them: they stay here.
    @Test func whatOnlyTheNextAddressHadStaysOnTheWayBack() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            w.new.add(2, at: w.now)
            try await w.dose(3)
            try await w.later()
            w.new.treatments += w.old.treatments
            w.measure([w.new])
            try await w.move()
            #expect(await w.amounts() == [1, 2, 3])
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(await w.amounts() == [1, 2, 3])
                #expect(w.old.treatments.count == 2)
                try await w.later()
            }
        }
    }

    /// Another app sends its dose to both sites, each with its own id: it counts once there and here, also on the way back.
    @Test func anotherAppsDoseOnBothSitesCountsOnce() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            let at = w.now
            w.old.add(2, at: at)
            try await w.later()
            w.measure([w.new])
            try await w.move()
            w.new.add(2, at: at)
            try await w.later(on: [w.old, w.new])
            #expect(await w.amounts() == [1, 2])
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<3 {
                #expect(w.old.treatments.count == 2)
                #expect(await w.amounts() == [1, 2])
                try await w.later()
            }
        }
    }

    /// The phone's *Nightscout upload* sent another app's dose on to the next address, under the id that it has here too: it stays
    /// here once, as it is there. No such document has this Mac's name: it uploads nowhere.
    @Test(arguments: [2, 1.5]) func whatThePhoneSentOnCountsOnce(there: Double) async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let id = NightscoutTreatments.id(w.old.add(2, at: w.now), "insulin")
            try await w.later()
            let loop = try #require(await w.here(id))
            var sent = NightscoutTreatments.document(loop, device: "Sukrara-0f1e2d")
            sent["_id"] = w.new.objectId()
            sent["insulin"] = there
            w.new.treatments = [sent]
            w.measure([w.new])
            try await w.move()
            for _ in 0..<2 {
                #expect(w.new.units() == [there])
                #expect(await w.amounts() == [there])
                try await w.later(on: [w.new])
            }
        }
    }

    /// Deleted on the other site, then corrected and deleted by the person here (a window was still open with it): that deletion
    /// is theirs, and goes everywhere.
    @Test func whatThePersonDeletesHereIsDeletedOnBoth() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let dose = try await w.dose(8)
            try await w.later()
            w.measure([w.new])
            try await w.move()
            w.new.delete(dose.id)
            try await w.later(on: [w.new])
            #expect(await w.amounts() == [])
            w.clock.advance(by: 60)
            try await w.change(dose) { $0.a = 2 }
            #expect(await w.amounts() == [2])
            w.clock.advance(by: 60)
            try await w.change(dose) { $0.del = true }
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            #expect(w.new.units(dose.id) == [])
            #expect(w.old.units(dose.id) == [])
            #expect(await w.amounts() == [])
        }
    }

    /// *Someone Else* about the next address (the same site, or another), then *Same Person* about the first: what was deleted
    /// there meanwhile goes here too, and what was logged at the other goes up once.
    @Test(arguments: [true, false]) func backAtTheFirstWhatItDeletedGoesHereToo(sameSite: Bool) async throws {
        try await NightscoutWorld.run(new: sameSite ? nil : Site()) { w in
            try await w.dose(1)
            w.clock.advance(by: 60)
            let loop = w.old.add(2, at: w.now)
            let deleted = try await w.dose(8)
            let corrected = try await w.dose(5)
            try await w.dose(6)
            try await w.later()
            w.measure([w.new])
            try await w.move(same: false)
            let logged = try await w.dose(3)
            try await w.later(on: sameSite ? [w.old] : [w.old, w.new])
            w.old.delete(deleted.id)
            w.old.delete(loop)
            w.old.correct(corrected.id, ["insulin": 4])
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(w.old.treatments.count == 4)
                #expect(w.old.units(corrected.id) == [4] && w.old.units(logged.id) == [3])
                #expect(await w.amounts() == [1, 3, 4, 6])
                try await w.later()
            }
        }
    }

    /// The same way back, and meanwhile the first site was put back to an earlier copy: it gets what was changed and deleted
    /// here since, and the dose it had deleted is there, so it is here.
    @Test func backAtTheFirstPutBackToAnEarlierCopy() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            let changed = try await w.dose(8)
            let deleted = try await w.dose(5)
            let deletedHere = try await w.dose(7)
            try await w.dose(1)
            try await w.later()
            let backup = Site()
            backup.copy(w.old)
            w.old.delete(deleted.id)
            try await w.later()
            try await w.change(changed) { $0.a = 2.5 }
            try await w.change(deletedHere) { $0.del = true }
            try await w.later()
            #expect(await w.amounts() == [1, 2.5])
            w.measure([w.new])
            try await w.move(same: false)
            w.old.copy(backup)
            w.measure([w.old])
            try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
            for _ in 0..<2 {
                #expect(w.old.units(changed.id) == [2.5])
                #expect(w.old.units(deleted.id) == [5])
                #expect(w.old.units(deletedHere.id) == [])
                #expect(await w.amounts() == [1, 2.5, 5])
                try await w.later()
            }
        }
    }

    /// The first site was put back to an earlier copy while this Mac read the other. Back at it, another app's dose that it lacks
    /// stays here, and also at a later return, when this Mac's dose from after it is there again.
    @Test func whatASitePutBackLacksStaysAtEachReturn() async throws {
        try await NightscoutWorld.run(new: Site()) { w in
            try await w.dose(1)
            try await w.later()
            let backup = Site()
            backup.copy(w.old)
            w.clock.advance(by: 60)
            w.old.add(2, at: w.now)
            try await w.dose(3)
            try await w.later()
            #expect(await w.amounts() == [1, 2, 3])
            w.measure([w.new])
            try await w.move()
            w.old.copy(backup)
            for _ in 0..<3 {
                w.measure([w.old])
                try await w.move(to: NightscoutWorld.first, from: NightscoutWorld.next)
                try await w.later()
                #expect(await w.amounts() == [1, 2, 3])
                // this Mac's went up again; the other app's is the site's to have
                #expect(w.old.treatments.compactMap { ($0["insulin"] as? NSNumber)?.doubleValue }.sorted() == [1, 3])
                w.measure([w.new])
                try await w.move()
                try await w.later(on: [w.new])
            }
        }
    }

    /// What is remembered of a deletion is about that version of the entry: one deleted since by nobody knows whom counts as a
    /// site's, and is back when the site has it.
    @Test func aRememberedDeletionIsAboutItsOwnVersion() {
        var state = NightscoutState(site: NightscoutWorld.first)
        var dose = Treatment(k: .rapid, a: 8, t: 1_800_000_000, u: 1, o: .mac)
        let there = [NightscoutTreatments.document(dose, device: state.device)]
        let window = (dose.t - 60)...(dose.t + 60)
        state.write(dose)
        dose.del = true
        dose.u = 2
        state.write(dose)
        #expect(state.plan(there, window: window).upsert.isEmpty)
        state.entries[dose.id]?.u = 3
        #expect(state.plan(there, window: window).upsert.map(\.id) == [dose.id])
    }
}
