// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

/// What the form is open for.
enum TreatmentJob: Identifiable, Hashable {
    /// `focus`: the field a pill asked for.
    case add(focus: Treatment.Kind?)
    case edit(Treatment)

    var id: String {
        switch self {
        case .add: "add"
        case .edit(let entry): entry.id
        }
    }
}

/// *When*'s menu.
enum Moment: Hashable {
    case now
    case ago(Int)
    case custom
}

/// What was typed on the treatment's side.
struct TypedAmounts: Equatable {
    var fields: TreatmentForm.Fields
    var moment: Moment
    var date: Date
    /// The fields as the form opened with them.
    let opened: TreatmentForm.Fields
    /// The entry that is corrected was given then.
    private let given: Int64?

    init(_ job: TreatmentJob) {
        switch job {
        case .add:
            opened = TreatmentForm.Fields()
            (moment, date, given) = (.now, PhoneClock().now, nil)
        case .edit(let entry):
            opened = TreatmentForm.Fields(entry, locale: AppLanguage.current.locale)
            (moment, date, given) = (.custom, Date(timeIntervalSince1970: TimeInterval(entry.t)), entry.t)
        }
        fields = opened
    }

    var isTouched: Bool { fields != opened }

    var when: TreatmentForm.When {
        switch moment {
        case .now: return TreatmentForm.When(.now)
        case .ago(let minutes): return TreatmentForm.When(.ago(minutes))
        case .custom:
            let parts = Calendar.current.dateComponents([.hour, .minute], from: date)
            let pick = TreatmentForm.When.Pick.at(
                TreatmentForm.Day(date), minute: (parts.hour ?? 0) * 60 + (parts.minute ?? 0))
            guard let given else { return TreatmentForm.When(pick) }
            var when = TreatmentForm.When(own: given)
            when.pick = pick
            return when
        }
    }
}

/// What was typed on the set's side.
struct TypedSet: Equatable {
    /// nil = now, as of the tap on the check mark.
    var at: Date?
    var type: String?
    var note: String
    private let opened: [String?]

    /// `reservoir`: the time of a new one, which a new change starts at; it is not theirs, so nothing was touched yet.
    init(_ entry: Treatment?, at reservoir: Int64?) {
        at = (entry?.t ?? reservoir).map { Date(timeIntervalSince1970: TimeInterval($0)) }
        (type, note) = (entry?.st, entry?.n ?? "")
        opened = [at.map { "\($0.timeIntervalSince1970)" }, type, note]
    }

    var isTouched: Bool { opened != [at.map { "\($0.timeIntervalSince1970)" }, type, note] }
}

/// **+**, *Edit* and *Log Change…*: what is typed on each side, and the only way to save it. **Nothing typed is ever logged twice:** a
/// side is emptied the moment it is saved, ✓ does nothing while a save runs, right after the side changed (the second tap of a
/// double one) or once all is saved, and what couldn't be saved goes again as the same entry.
@Observable
final class QuickForm {
    /// Seconds after a change of side in which a ✓ was meant for the side before.
    static let doubleTap: TimeInterval = 0.8

    /// The change that the set's side corrects and never logs twice, or the new reservoir's time that a new one starts at.
    typealias SetStart = (entry: Treatment?, reservoir: Int64?)

    let job: TreatmentJob
    /// Both sides, for who has a pump; else the form is the one of `side`.
    let hasSides: Bool
    var side: QuickSide { didSet { if side != oldValue { turned = clock() } } }
    var amounts: TypedAmounts { didSet { if amounts.fields != oldValue.fields { wantsMore = false } } }
    var set: TypedSet
    /// What the set's side corrects, and where a new one starts.
    private(set) var start: SetStart
    /// ✓ was pressed with something missing.
    private(set) var wantsMore = false
    /// What a pen logged near the insulin that was typed: asked about before any of it is saved.
    var pens: PenDoubles?
    var problem: Problem?
    private(set) var isSaving = false
    /// How often something was saved.
    private(set) var saved = 0
    /// All that was typed is saved: the form closes.
    private(set) var isOver = false

    @ObservationIgnored private let model: AppModel
    @ObservationIgnored private let starts: () -> SetStart
    /// Seconds that only go forward.
    @ObservationIgnored private let clock: () -> TimeInterval
    @ObservationIgnored private var turned = -TimeInterval.infinity
    /// What couldn't be saved, or whose answer was lost: a site or their phone may have it all the same.
    @ObservationIgnored private var tried: [QuickSide: [Treatment]] = [:]

    private init(
        _ job: TreatmentJob, _ side: QuickSide, hasSides: Bool, _ model: AppModel,
        _ clock: @escaping () -> TimeInterval,
        starts: @escaping () -> SetStart
    ) {
        (self.job, self.side, self.hasSides, self.model, self.clock, self.starts) = (
            job, side, hasSides, model, clock, starts
        )
        amounts = TypedAmounts(job)
        let now = starts()
        start = now
        set = TypedSet(now.entry, at: now.reservoir)
    }

    nonisolated static func uptime() -> TimeInterval { ProcessInfo.processInfo.systemUptime }

    /// A treatment alone.
    convenience init(_ job: TreatmentJob, model: AppModel, clock: @escaping () -> TimeInterval = uptime) {
        self.init(job, .treatment, hasSides: false, model, clock) { (nil, nil) }
    }

    /// A set change alone: a new one, or `entry` corrected.
    convenience init(set entry: Treatment?, model: AppModel, clock: @escaping () -> TimeInterval = uptime) {
        self.init(entry.map { .edit($0) } ?? .add(focus: nil), .set, hasSides: false, model, clock) { (entry, nil) }
    }

    /// Both, for who has a pump.
    convenience init(
        _ job: TreatmentJob, care: PumpCare, model: AppModel, clock: @escaping () -> TimeInterval = uptime
    ) {
        let starts = {
            let logged = care.correcting.flatMap { model.lock($0) == nil ? $0 : nil }
            return (entry: logged, reservoir: logged == nil ? care.refill : nil)
        }
        let isLow = model.readings.last.map { $0.v < model.alerts.rules[.low].threshold } ?? false
        var isForTreatment: Bool { if case .add(let focus) = job { focus != nil } else { true } }
        let side = PumpSets.opens(
            refill: care.refill != nil, correcting: starts().entry != nil, low: isLow, ringing: !model.ringing.isEmpty,
            treatment: isForTreatment)
        self.init(job, side, hasSides: true, model, clock, starts: starts)
    }

    /// What **+** and *Edit* open: with both sides for who has a pump now, a set change with its own, and everything else with one. Asked
    /// once, when the job begins: a pump that shows up later changes nothing of what is being typed.
    static func of(_ job: TreatmentJob, _ model: AppModel) -> QuickForm {
        switch job {
        case .edit(let entry) where entry.k == .site: QuickForm(set: entry, model: model)
        case .add:
            if let care = model.pumpCare, care.offersSet {
                QuickForm(job, care: care, model: model)
            } else {
                QuickForm(job, model: model)
            }
        case .edit: QuickForm(job, model: model)
        }
    }

    var isEditing: Bool { if case .edit = job { true } else { false } }

    /// The other side still holds something that isn't saved.
    var otherHolds: Bool { hasSides && (side == .set ? amounts.isTouched : set.isTouched) }

    // MARK: ✕

    /// ✕ was pressed, and what the other side holds would go with it.
    var asksToClose = false

    /// ✕. It throws away what shows; of what is out of sight it is asked first.
    func close(_ dismiss: () -> Void) { if otherHolds { asksToClose = true } else { dismiss() } }

    /// *Keep Editing*: what was asked about is in sight.
    func turn() { side = side == .set ? .treatment : .set }

    /// What the other side holds, as entries of the log: a set change as such, whatever was typed of it. Empty = an amount that can't be.
    var unseen: [Treatment] {
        guard side == .set else { return [Treatment(k: .site, a: 0, t: 0, u: 0, o: .phone)] }
        return model.made(amounts.fields.entries ?? [], at: 0)
    }

    // MARK: ✓

    /// The check mark. `knows`: the doses of a pen that the person was asked about, and typed another one all the same.
    func yes(knows: [Treatment] = []) {
        guard takesYes else { return }
        switch side {
        case .treatment: saveAmounts(knows)
        case .set: saveSet()
        }
    }

    private var takesYes: Bool { !isSaving && !isOver && clock() - turned >= Self.doubleTap }

    private func saveAmounts(_ knows: [Treatment]) {
        let now = Int64(model.now.timeIntervalSince1970)
        guard let at = amounts.when.resolve(now: now) else { return wantsMore = true }
        if case .edit(let old) = job {
            guard let new = amounts.fields.changed(old, at: at) else { return wantsMore = true }
            return save(.treatment) { await $0.edit(old, to: new) }
        }
        guard let entries = amounts.fields.entries, !entries.isEmpty else { return wantsMore = true }
        pens = PenDoubles(
            of: entries.map(\.kind), at: at, in: model.treatments, within: model.doors.pens.settings.match,
            knows: knows)
        guard pens == nil else { return }
        let new = again(.treatment, model.made(entries, at: at))
        save(.treatment, trying: new) {
            if case .failure(let failure) = await $0.add(new) { failure.problem } else { nil }
        }
    }

    /// The set picked, else the one that goes in next.
    func chosen(_ care: PumpCare) -> String? { set.type ?? (start.entry == nil ? care.choice.next : nil) }

    /// The same set keeps the days it was logged with.
    func days(_ care: PumpCare, _ type: String?) -> Int? {
        type == start.entry?.st ? start.entry?.sd ?? care.choice.days(type) : care.choice.days(type)
    }

    private func saveSet() {
        guard let care = model.pumpCare else { return }
        let entry = start.entry
        // nothing changed: there is nothing to store
        if entry != nil, !set.isTouched { return done(with: .set) }
        let type = chosen(care)
        var new = care.change(at: set.at.map { Int64($0.timeIntervalSince1970) }, set: type, days: days(care, type))
        new.n = Treatment.truncated(set.note.trimmingCharacters(in: .whitespacesAndNewlines))
        if var same = entry {
            (same.t, same.st, same.sd, same.n) = (new.t, type, new.sd, new.n)
            new = same
        } else {
            new = again(.set, [new])[0]
        }
        save(.set, trying: entry == nil ? [new] : []) { [new] in await $0.log(set: new, instead: entry) }
    }

    /// *Delete Set Change*.
    func delete(_ entry: Treatment) {
        guard takesYes else { return }
        save(.set) { await $0.delete(entry) }
    }

    /// What was tried before goes again as the same entries, newer when it was changed meanwhile: whoever got it the first time
    /// has it once.
    private func again(_ mine: QuickSide, _ new: [Treatment]) -> [Treatment] {
        new.map { one in
            guard let old = tried[mine]?.first(where: { $0.k == one.k }) else { return one }
            var same = one
            same.id = old.id
            same.u = max(one.u, old.u + 1)
            return same
        }
    }

    private func save(
        _ mine: QuickSide, trying new: [Treatment] = [], _ ask: @escaping (AppModel) async -> Problem?
    ) {
        isSaving = true
        Task {
            let problem = await ask(model)
            isSaving = false
            if let problem {
                tried[mine] = new
                self.problem = problem
                return
            }
            saved += 1
            done(with: mine)
        }
    }

    /// `mine` holds nothing more to save: the other side is next while it still does.
    func done(with mine: QuickSide) {
        tried[mine] = nil
        if hasSides {
            switch mine {
            case .treatment: amounts = TypedAmounts(.add(focus: nil))
            case .set:
                start = starts()
                set = TypedSet(start.entry, at: start.reservoir)
            }
        }
        let other: QuickSide = mine == .set ? .treatment : .set
        guard hasSides, other == .set ? set.isTouched : amounts.isTouched else { return isOver = true }
        side = other
    }
}
