// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore
import SukraraGraph

/// How far an entry this Mac wrote has got (PROTOCOL-v2 "Treatments").
public enum TreatmentDeliveryState: Sendable, Equatable {
    case sending, sent, accepted
    /// No relay took it and the phone isn't near; Retry sends it again.
    case failed
}

/// What the treatment windows need from the follower runtime (`FollowerService.send` behind an adapter).
public protocol TreatmentActions: AnyObject {
    /// Signs and sends a new version of `treatment` (new entry, edit or tombstone). False = not allowed.
    func send(_ treatment: Treatment) async -> Bool
}

/// The Treatments window's state: entries newest first, delivery per entry, and edit / delete with undo (⌘Z or the
/// toast's Undo for 10 s).
@Observable
public final class TreatmentsModel {
    public static let undoSeconds: TimeInterval = 10

    public struct Row: Identifiable, Equatable, Sendable {
        public var treatment: Treatment
        /// nil for entries this Mac didn't write.
        public var delivery: TreatmentDeliveryState?
        public var id: String { treatment.id }
    }

    /// The last edit or delete, which the toast's Undo (⌘Z) takes back until `until`.
    public struct Undo: Equatable, Sendable {
        public enum Kind: Equatable, Sendable { case deleted, changed }
        public var kind: Kind
        /// The entry as it was before: Undo sends it again as a newer version.
        public var before: Row
        /// The entry the toast names (the deleted one, or the changed one as it is now).
        public var shown: Treatment
        public var until: Date
    }

    public private(set) var rows: [Row]
    /// Counts changes of the clock's look (24-hour time, time zone): the rows' times are drawn again.
    public var clockStyle = 0
    /// What the toast offers to take back, and when the offer ends.
    public private(set) var undo: Undo?
    /// The wearer allowed this Mac to add treatments.
    public var canWrite: Bool
    /// Her sets and the one a change records now: a *Set changed* entry's picker, and a custom set's name.
    @ObservationIgnored public var setChoice: () -> SetChoice = { SetChoice() }
    /// This Mac follows someone (else there is nobody to add treatments for).
    public var isFollowing = false
    /// The wearer's name as the follow shows it (nil = not following): the rows' "Logged on Ana's phone".
    public var wearer: String?
    /// The entries that came from the Nightscout site (read-only here: *From Nightscout · change it there*).
    public var pulled: Set<String> = []
    /// The pump's manual boluses and meals from CareLink (read-only: *From your pump*). Every treatment the pump hub's
    /// bolus details name is the pump's too (`pumpEntries`).
    public var fromPump: Set<String> = []
    /// THE pump hub's state (`AppModel.pump`): its bolus details (delivered of programmed, the extended part), its
    /// unconfirmed boluses and its automatic doses (docs/50 "Treatments").
    @ObservationIgnored public var pump: () -> PumpState = { .none }
    /// A line under the list about where the entries go (*This token can only read…*), nil = none.
    public var note: String?
    /// Where entries go: the follower runtime (the wearer's log) or this Mac's Nightscout log.
    @ObservationIgnored weak var actions: (any TreatmentActions)?
    @ObservationIgnored private let now: () -> Date

    public init(rows: [Row], canWrite: Bool, actions: (any TreatmentActions)?, now: @escaping () -> Date = Date.init) {
        self.rows = rows.sorted { $0.treatment.t > $1.treatment.t }
        self.canWrite = canWrite
        self.actions = actions
        self.now = now
    }

    /// How close in time a typed insulin entry and a pen entry of the same kind are taken for the same injection.
    public static let penWindow: Int64 = 45 * 60

    /// The newest pen entry of an insulin kind in `entries` within `penWindow` of it (Add Treatment asks first).
    public func penDuplicate(of entries: [Treatment]) -> Treatment? {
        let insulin = entries.filter { $0.k == .rapid || $0.k == .long }
        return
            rows
            .map(\.treatment)
            .filter { pen in
                pen.fromPen && !pen.del && insulin.contains { $0.k == pen.k && abs($0.t - pen.t) <= Self.penWindow }
            }
            .max { $0.t < $1.t }
    }

    /// This Mac wrote the entry: it has a delivery state (the runtime keeps one for every entry this Mac sent; they
    /// travel as `o: follower`, like every writer's). Never the phone's, a pen's or another follower's.
    public func isMine(_ row: Row) -> Bool { row.delivery != nil }

    /// Only the entries this Mac wrote can be edited or deleted, and only while the wearer allows it to write.
    public func canChange(_ row: Row) -> Bool { canWrite && isMine(row) }

    public var undoAvailable: Bool { undo.map { $0.until > now() } ?? false }

    /// False = not deleted: the entry came back.
    @discardableResult public func delete(_ row: Row) async -> Bool {
        guard canChange(row), let i = rows.firstIndex(of: row) else { return false }
        rows.remove(at: i)
        undo = Undo(
            kind: .deleted, before: row, shown: row.treatment, until: now().addingTimeInterval(Self.undoSeconds))
        var t = row.treatment
        t.del = true
        t.u = version(after: t)
        // Not sent = not deleted: the entry comes back (the phone still has it) instead of vanishing only here.
        if await actions?.send(t) != true {
            undo = nil
            insert(row)
            return false
        }
        return true
    }

    /// A set change from the quick actions window: new, or `stored` corrected. Waits until it is in the log, so the
    /// window never says logged what wasn't; refused, nothing changes here and it is still in the window to save.
    public func log(_ change: Treatment, correcting stored: Row? = nil) async -> Bool {
        var t = change
        if let stored {
            guard canChange(stored), let current = rows.first(where: { $0.id == stored.id }) else { return false }
            t.u = version(after: current.treatment)
        }
        guard await store(t) else { return false }
        if let stored {
            undo = Undo(kind: .changed, before: stored, shown: t, until: now().addingTimeInterval(Self.undoSeconds))
        }
        return true
    }

    /// Saves a changed amount (0 for a note), note text and time as a newer version of the entry; nothing happens
    /// when nothing changed. A send no relay took shows *Not sent* with Retry, like a new entry. False = this Mac
    /// couldn't store it: the entry stays as it was, and nothing says *Changed*.
    /// A *Set changed* entry's `set` (type, days) changes too (nil = kept).
    @discardableResult public func edit(
        _ row: Row, amount: Double, note: String, at t: Int64, set: (type: String, days: Int?)? = nil
    ) async -> Bool {
        guard canChange(row), let current = rows.first(where: { $0.id == row.id }) else { return false }
        var e = current.treatment
        e.a = amount
        e.n = Treatment.truncated(note)
        e.t = t
        if let set, e.k == .site {
            e.st = set.type
            e.sd = set.days
        }
        guard e != current.treatment else { return true }
        e.u = version(after: current.treatment)
        guard await store(e) else { return false }
        undo = Undo(kind: .changed, before: current, shown: e, until: now().addingTimeInterval(Self.undoSeconds))
        return true
    }

    /// Takes back the last edit or delete: the entry as it was, sent as a newer version (it wins over the tombstone
    /// or the change). False = this Mac couldn't store that: nothing came back, and it is offered again.
    @discardableResult public func undoLast() async -> Bool {
        guard undoAvailable, var u = undo else { return true }
        undo = nil
        var t = u.before.treatment
        t.del = false
        t.u = version(after: rows.first { $0.id == t.id }?.treatment ?? u.shown)
        guard await store(t) else {
            u.until = now().addingTimeInterval(Self.undoSeconds)
            undo = u
            return false
        }
        return true
    }

    /// Sends `t` and lists it once it is in the log; false = it isn't, and the list stays as it was.
    private func store(_ t: Treatment) async -> Bool {
        guard await actions?.send(t) ?? false else { return false }
        // the runtime may have listed it meanwhile, with how far it got
        if rows.first(where: { $0.id == t.id })?.treatment.u != t.u { insert(Row(treatment: t, delivery: .sending)) }
        return true
    }

    /// A version strictly newer than `t`'s (the clock's milliseconds, or one more when the clock hasn't moved on).
    private func version(after t: Treatment) -> Int64 { max(Self.millis(now()), t.u + 1) }

    public func add(_ treatments: [Treatment]) async {
        for t in treatments {
            insert(Row(treatment: t, delivery: .sending))
            await send(t)
        }
    }

    public func retry(_ row: Row) async {
        guard row.delivery == .failed else { return }
        set(row.id, .sending)
        await send(row.treatment)
    }

    /// The runtime reported a delivery change (relay OK, the phone's echo, or a timeout).
    public func set(_ id: String, _ state: TreatmentDeliveryState) {
        guard let i = rows.firstIndex(where: { $0.id == id }) else { return }
        noteAccepted(id, from: rows[i].delivery, to: state)
        rows[i].delivery = state
    }

    // MARK: what a row's delivery shows (status only when it says something)

    /// How long an entry the phone has just accepted shows its "On the phone" check before it fades out.
    public static let acceptedSeconds: TimeInterval = 3

    /// The entries that became accepted while this model watched, and until when their check shows.
    public private(set) var justAccepted: [String: Date] = [:]

    /// What a row's delivery shows: *Sending* while it travels, *Not sent* with Retry when it failed, and the "On the
    /// phone" check only for `acceptedSeconds` after the phone accepted it; nothing for an entry that has arrived
    /// (relay took it, the phone has it) or one this Mac didn't write.
    public enum Shown: Equatable, Sendable { case sending, failed, accepted }

    static func shown(_ delivery: TreatmentDeliveryState?, acceptedUntil: Date?, now: Date) -> Shown? {
        switch delivery {
        case .sending: .sending
        case .failed: .failed
        case .accepted: acceptedUntil.map { $0 > now ? .accepted : nil } ?? nil
        case .sent, nil: nil
        }
    }

    public func shown(_ row: Row) -> Shown? {
        Self.shown(row.delivery, acceptedUntil: justAccepted[row.id], now: now())
    }

    /// The check's time is over (the window fades it out).
    public func acceptedShown(_ id: String) { justAccepted[id] = nil }

    private func noteAccepted(_ id: String, from old: TreatmentDeliveryState?, to new: TreatmentDeliveryState?) {
        if new == .accepted, old != nil, old != .accepted {
            justAccepted[id] = now().addingTimeInterval(Self.acceptedSeconds)
        } else if new != .accepted, justAccepted[id] != nil {
            justAccepted[id] = nil
        }
    }

    // MARK: glucose then

    /// The readings (oldest first, each with its own trend: `AppModel.allReadings`) a row's glucose then comes from.
    @ObservationIgnored public var readings: () -> [Reading] = { [] }
    /// The unit the card writes values in.
    @ObservationIgnored public var unit: () -> GlucoseUnit = { .mgdl }
    /// How the card draws the trend arrow (`GraphConfig.arrows`).
    @ObservationIgnored public var arrows: () -> ArrowStyle = { .turning }

    /// How far from an entry's time a reading may be to be its glucose then.
    public static let glucoseThenWindow: TimeInterval = 5 * 60

    /// The reading nearest `t` within ±`glucoseThenWindow` in `readings` (oldest first), the earlier one on a tie;
    /// nil when none is that close.
    static func glucoseThen(_ readings: [Reading], at t: Date) -> Reading? {
        // first reading at or after t
        var lo = 0, hi = readings.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if readings[mid].t < t { lo = mid + 1 } else { hi = mid }
        }
        let before = lo > 0 ? readings[lo - 1] : nil
        let after = lo < readings.count ? readings[lo] : nil
        let best: Reading? =
            switch (before, after) {
            case (let b?, let a?): a.t.timeIntervalSince(t) < t.timeIntervalSince(b.t) ? a : b
            case (let b?, nil): b
            case (nil, let a?): a
            case (nil, nil): nil
            }
        guard let best, abs(best.t.timeIntervalSince(t)) <= glucoseThenWindow else { return nil }
        return best
    }

    /// The glucose then of `row`'s entry, from `readings`.
    public func glucoseThen(_ row: Row) -> Reading? {
        Self.glucoseThen(readings(), at: Date(timeIntervalSince1970: TimeInterval(row.treatment.t)))
    }

    /// The runtime's newest list (visible entries) and the delivery of each entry this Mac wrote. A row marked
    /// failed here stays failed while the runtime still holds it as sending (Retry is its exit); the entry just
    /// deleted (undo offered) stays hidden until the runtime's tombstone arrives.
    public func sync(_ treatments: [Treatment], deliveries: [String: TreatmentDeliveryState], canWrite: Bool) {
        self.canWrite = canWrite
        let failedRows = rows.filter { $0.delivery == .failed }
        let failed = Set(failedRows.map(\.id))
        let before = Dictionary(rows.map { ($0.id, $0.delivery) }, uniquingKeysWith: { a, _ in a })
        let hidden = undo?.kind == .deleted ? undo?.before.id : nil
        let synced = treatments.filter { !$0.del && $0.id != hidden }
            .map { t in
                let d = deliveries[t.id]
                return Row(treatment: t, delivery: failed.contains(t.id) && d == .sending ? .failed : d)
            }
        // an entry the runtime refused never reached it: keep it on screen with Retry instead of dropping it
        let ids = Set(synced.map(\.id))
        for row in synced where before[row.id] != nil {
            noteAccepted(row.id, from: before[row.id] ?? nil, to: row.delivery)
        }
        rows = (synced + failedRows.filter { !ids.contains($0.id) }).sorted { $0.treatment.t > $1.treatment.t }
    }

    public func dismissUndo() { undo = nil }

    private func send(_ t: Treatment) async {
        let ok = await actions?.send(t) ?? false
        if !ok { set(t.id, .failed) }
    }

    private func insert(_ row: Row) {
        rows.removeAll { $0.id == row.id }
        let i = rows.firstIndex { $0.treatment.t < row.treatment.t } ?? rows.endIndex
        rows.insert(row, at: i)
    }

    /// How far back the Treatments window lists entries: as Android's page and the chart (`ChartView.maxSpan`).
    public static let shownDays = 31

    /// One line of the list: her entry, the pump's unconfirmed bolus (the ball pile) or a run of automatic doses.
    public enum Item: Identifiable, Equatable, Sendable {
        case entry(Row)
        case pile(PumpPile)
        case run(PumpRun)

        public var id: String {
            switch self {
            case .entry(let r): r.id
            case .pile(let p): "pile-\(p.record)"
            case .run(let r): r.id
            }
        }

        /// When it happened (a run: its last dose).
        public var t: Int64 {
            switch self {
            case .entry(let r): r.treatment.t
            case .pile(let p): p.t
            case .run(let r): r.to
            }
        }
    }

    /// The entries the pump gave: CareLink's and every one the hub's bolus details name (read-only, the lock).
    public func pumpEntries(_ state: PumpState) -> Set<String> {
        fromPump.union(state.boluses.compactMap(\.treatment))
    }

    /// The pump gave the line `id`: one of `pumpEntries`, or a line of its own (an unconfirmed bolus, automatic doses).
    public func ofPump(_ id: String) -> Bool {
        pumpEntries(pump()).contains(id) || !rows.contains { $0.id == id }
    }

    /// The entry of the line `id` that this Mac may change (what Return edits and ⌫ deletes); nil for everything else.
    public func changeable(_ id: String?) -> Row? {
        guard let row = rows.first(where: { $0.id == id }), canChange(row), !ofPump(row.id) else { return nil }
        return row
    }

    /// The line to pick once `id` is gone, so ⌫ again goes on down the list: the one under it, or over the last.
    static func neighbour(of id: String, in days: [(day: Date, rows: [Item])]) -> String? {
        let lines = days.flatMap { $0.rows.map(\.id) }
        guard let i = lines.firstIndex(of: id) else { return nil }
        return lines.indices.contains(i + 1) ? lines[i + 1] : i > 0 ? lines[i - 1] : nil
    }

    /// The hub's bolus detail of a listed entry (how a pump bolus reads), nil = none.
    public static func bolus(_ t: Treatment, _ state: PumpState) -> BolusText? {
        guard t.k == .rapid, let d = state.boluses.first(where: { $0.treatment == t.id }) else { return nil }
        return PumpList.bolus(d)
    }

    /// `rows` and what the pump adds (`PumpList.rows`: its unconfirmed boluses, its automatic runs) from the last
    /// `shownDays` calendar days (today included), grouped by day, newest day and line first.
    static func byDay(
        _ rows: [Row], pump: PumpState = .none, now: Date, calendar: Calendar = .current
    ) -> [(day: Date, rows: [Item])] {
        let today = calendar.startOfDay(for: now)
        guard let from = calendar.date(byAdding: .day, value: -(shownDays - 1), to: today) else { return [] }
        let fromS = Int64(from.timeIntervalSince1970)
        let listed = rows.filter { $0.treatment.t >= fromS }
        var items = listed.map(Item.entry)
        if !pump.boluses.isEmpty || !pump.doses.isEmpty {
            let extra = PumpList.rows(
                entries: Dictionary(listed.map { ($0.id, $0.treatment.t) }, uniquingKeysWith: { a, _ in a }),
                boluses: pump.boluses, doses: pump.doses, zone: calendar.timeZone, from: fromS,
                to: Int64(now.timeIntervalSince1970) + 3600)
            items += extra.piles.map(Item.pile) + extra.runs.map(Item.run)
        }
        var out: [(day: Date, rows: [Item])] = []
        for item in items.sorted(by: { ($0.t, $1.id) > ($1.t, $0.id) }) {
            let day = calendar.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(item.t)))
            if out.last?.day == day { out[out.count - 1].rows.append(item) } else { out.append((day, [item])) }
        }
        return out
    }

    static func millis(_ d: Date) -> Int64 { Int64((d.timeIntervalSince1970 * 1000).rounded()) }
}
