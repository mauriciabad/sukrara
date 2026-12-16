// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import SukraraApp

/// The set side of the quick actions window (#315): what it records, what it corrects, and its words.
@Suite struct QuickActionsTests {
    /// Wednesday.
    private let now = ISO8601DateFormatter().date(from: "2026-12-16T11:54:00Z")!
    private var nowS: Int64 { Int64(now.timeIntervalSince1970) }
    private static let utc = TimeZone(identifier: "UTC")!

    private func quick(_ types: [String], next: String?, days: Int? = 2) -> QuickActions {
        QuickActions(now: {
            SetNow(
                offer: SetChoice(
                    sets: types.compactMap(PumpSets.set).map { MySet(id: $0.id, days: $0.days) }, next: next),
                part: days.map { PumpCard.Part(kind: .site, look: .set, days: $0) }, zone: Self.utc)
        })
    }

    @Test func aNewChangeRecordsTheSetUsedLast() throws {
        let q = quick(["minimed-quick-set", "minimed-extended"], next: "minimed-extended")
        q.start()
        #expect(q.canSave && !q.touched)
        let e = try #require(q.entry(at: now))
        #expect(e.k == .site && e.t == nowS && e.st == "minimed-extended" && e.sd == 7 && e.n == "")
        q.type = "minimed-quick-set"
        q.note = "  left arm "
        q.when.pick = .ago(30)
        #expect(q.touched)
        let other = try #require(q.entry(at: now))
        #expect(other.st == "minimed-quick-set" && other.sd == 3 && other.n == "left arm" && other.t == nowS - 1800)
    }

    /// No set added: the change saves without one, and there's no badge to count from.
    @Test func noSetAdded() throws {
        let q = quick([], next: nil, days: nil)
        q.start()
        #expect(q.canSave && q.now().part == nil)
        let e = try #require(q.entry(at: now))
        #expect(e.st == nil && e.sd == nil)
    }

    /// The change just logged keeps its id, its length and its time until each is changed.
    @Test func theChangeJustLoggedIsCorrected() throws {
        let logged = Treatment(
            id: "s", k: .site, a: 0, t: nowS - 3605, n: "arm", u: 1, o: .mac, st: "minimed-extended", sd: 8)
        let q = quick(["minimed-quick-set", "minimed-extended"], next: "minimed-extended")
        q.start(stored: logged, reservoir: nowS - 100)
        #expect(!q.canSave && q.reservoir == nil)
        q.note = "belly"
        #expect(q.canSave)
        let e = try #require(q.entry(at: now))
        #expect(e.id == "s" && e.t == logged.t && e.sd == 8 && e.n == "belly")
        // *Now* moves it off its own day
        #expect(q.when.own == logged.t)
        q.when.pick = .now
        #expect(q.entry(at: now)?.t == nowS)
    }

    @Test func aNewReservoirGivesItsTime() {
        let q = quick(["minimed-extended"], next: "minimed-extended")
        q.start(reservoir: nowS - 1320)
        #expect(!q.touched, "its time alone isn't something she typed")
        #expect(q.entry(at: now)?.t == nowS - 1320)
        #expect(SetChangeText.line(q, q.now(), now: now)?.hasPrefix("With the new reservoir · next ") == true)
        q.when.pick = .now
        #expect(SetChangeText.line(q, q.now(), now: now)?.hasPrefix("Next change ") == true)
    }

    /// A change logged late: any past day, and the next change follows it; later than now it can't be saved.
    @Test func aChangeOfAnotherDay() throws {
        let q = quick(["minimed-extended"], next: "minimed-extended")
        q.start()
        let today = TreatmentForm.Day(now)
        q.when.pick = .at(today.adding(-3), minute: 20 * 60)
        #expect(q.touched)
        let e = try #require(q.entry(at: now))
        #expect(TreatmentForm.Day(Date(timeIntervalSince1970: TimeInterval(e.t))) == today.adding(-3))
        #expect(SetChangeText.line(q, q.now(), now: now) == "Next change \(SetChangeText.day(20_807))")
        q.when.pick = .at(today.adding(1), minute: 0)
        #expect(q.entry(at: now) == nil)
    }

    /// Not stored: the window says so with the set's word, and what she chose stays.
    @Test func aChangeThatCantBeStoredStays() async throws {
        let q = QuickActions(
            now: {
                SetNow(
                    offer: SetChoice(sets: [MySet(id: "minimed-extended", days: 7)], next: "minimed-extended"),
                    part: nil)
            },
            save: { _, _ in false })
        q.start()
        q.note = "left arm"
        let entry = try #require(q.entry(at: now))
        #expect(await !q.save(q.stored, entry))
        q.problem = .notSaved
        #expect(q.note == "left arm" && q.canSave)
        #expect(SetChangeText.problem(.notSaved, .set) == "Set change not saved. Try again.")
        #expect(SetChangeText.problem(.notDeleted, .pod) == "Pod change not deleted. Try again.")
        q.start()
        #expect(q.problem == nil)
    }

    @Test func spokenInFull() {
        #expect(SetChangeText.spoken(.set, left: 0) == "Set Change, due today")
        #expect(SetChangeText.spoken(.set, left: 2) == "Set Change, 2 days left")
        #expect(SetChangeText.spoken(.pod, left: -1) == "Pod Change, 1 day late")
        #expect(SetChangeText.spoken(.patch, left: nil) == "Patch Change")
    }

    /// *Add a Set…* from the window: back from the list, the set that is new is the one that went in.
    @Test func aSetAddedFromHereIsChosen() {
        var sets = [MySet(id: "minimed-quick-set", days: 3)]
        var asked = 0
        let q = QuickActions(
            now: { SetNow(offer: SetChoice(sets: sets, next: sets[0].id), part: nil) }, addSet: { asked += 1 })
        q.start()
        sets.append(MySet(id: "minimed-mio", days: 3))
        q.setsChanged(sets.map(\.id))
        #expect(q.type == nil, "added somewhere else: hers stays")
        q.add()
        sets.append(MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "pod"))
        q.setsChanged(sets.map(\.id))
        #expect(asked == 1 && q.set.type == "own-1a2b3c4d" && q.set.days == 4)
        sets.removeLast()
        q.setsChanged(sets.map(\.id))
        #expect(q.set.type == "minimed-quick-set")
    }

    /// The change's own set keeps a card with the days it was logged with, on her list or not.
    @Test func theLoggedSetKeepsItsCard() {
        let q = quick(["minimed-quick-set", "minimed-extended"], next: "minimed-extended")
        let logged = { (st: String) in
            Treatment(id: "s", k: .site, a: 0, t: self.nowS - 60, u: 1, o: .mac, st: st, sd: 5)
        }
        q.start(stored: logged("minimed-sure-t"))
        #expect(q.options.map(\.id) == ["minimed-sure-t", "minimed-quick-set", "minimed-extended"])
        #expect(q.options[0].days == 5)
        q.start(stored: logged("minimed-quick-set"))
        #expect(q.options.map(\.days) == [5, 7])
    }
}
