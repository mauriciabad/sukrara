// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

/// What was pressed on the watch, done on the iPhone, each once. A treatment goes in by the same door as every other of this app
/// (`AppModel`): its limits, whose log it is and whether it may be added to, the pen's question, then the hub's log with the rules, the
/// uploads and the followers.
///
/// The watch asks again until it is answered, on two ways at once, so everything here can come twice, late or in the wrong order:
/// - what was done is written down with the act's id, and the same act gets the same answer;
/// - a treatment has the act's id as its own: the log itself knows it, should iOS end Sukrara before that was written;
/// - an act that was taken back before it came is never done.
final class WatchDesk {
    /// What Sukrara does for it.
    struct App {
        /// All that is kept has been read, and where the log is and whether it may be added to is known.
        var ready: () async -> Void
        /// Whose log it is, as the watch was told (`WatchOffer`).
        var whose: () -> String?
        var isSent: () -> Bool
        /// Why nothing can be added now, or `entry` not be changed.
        var lock: (Treatment?) -> LogLock?
        /// The log, deleted entries too.
        var log: () -> [Treatment]
        var pens: (Treatment, _ knows: [WatchAct.PenDose]) -> [Treatment]
        var alerts: () -> AlertFacts
        var add: ([Treatment]) async -> Result<LogChange, Problem.Error>
        var edit: (Treatment, Treatment) async -> Problem?
        var delete: (Treatment) async -> Problem?
        var undo: (LogChange) async -> Problem?
        /// The iPhone's own function for each answer to an alert, and how the alerts stand after it.
        var answer: (WristAnswer) async -> Problem?
        var bell: () -> WatchBell
        /// When the alerts of that side (nil = all) were last answered.
        var answered: (AlertSide?) -> Date?
        /// When the very same was last chosen, for an answer that has no end to tell it by.
        var chosen: (WatchAct.What) -> Date?
        /// Its alarm on this iPhone falls silent.
        var heard: (AlertSide) -> Void
    }

    /// An act that is over, for the ones that come again and for *Undo*.
    private struct Done: Codable {
        var id: String
        var at: Date
        var outcome: WatchSaid.Outcome
        /// Whose log it changed; nil = none.
        var whose: String?
        /// The entry as it was, and as the act left it.
        var before: Treatment?
        var after: Treatment?
        /// An answer to an alert: what it was.
        var what: WatchAct.What?
    }

    /// The watch keeps an act no longer than it takes to hear of it: then it is forgotten here.
    static let keeps: TimeInterval = 30 * 86_400
    /// A time from longer ago comes from a clock that was never set.
    static let oldest: TimeInterval = 7 * 86_400
    /// The watch's clock may go this much otherwise.
    static let sameClock: TimeInterval = 90
    /// Whoever pressed it is looking at the watch no more.
    static let looks: TimeInterval = 60
    /// What only waits is said later (s): a site that is away for a moment is no news.
    static let waits: TimeInterval = 600

    private let app: App
    private let clock: any TimeSource
    private let url: URL
    private let hold: () -> () -> Void
    private let patience: TimeInterval
    /// A silent notification, by its id; nil content = it goes.
    private let note: (String, UNMutableNotificationContent?) async -> Void
    private var done: [String: Done]
    private var turn: Task<Void, Never>?
    /// Doses that couldn't be saved yet: the watch asks again, but only while Sukrara is open there.
    private var late: [String: WatchAct] = [:]
    /// Those of them that were said.
    private var told: Set<String> = []
    /// When the watch's own answers were done here: they are no news to the ones that follow in the same parcel.
    private var own: [ClosedRange<Date>] = []

    init(
        app: App, clock: any TimeSource, paths: SukraraPaths, hold: @escaping () -> () -> Void = { {} },
        patience: TimeInterval = 15, note: @escaping (String, UNMutableNotificationContent?) async -> Void = { _, _ in }
    ) {
        (self.app, self.clock, self.hold, self.patience, self.note) = (app, clock, hold, patience, note)
        url = paths.appSupport.appending(path: "watch-acts.json", directoryHint: .notDirectory)
        let kept = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode([Done].self, from: $0) } ?? []
        done = Dictionary(kept.map { ($0.id, $0) }, uniquingKeysWith: { $1 })
    }

    private var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    /// A parcel of the watch, and the answer to it; nil = it can't be read. `atOnce`: it didn't lie in iOS's queue, so its clock can
    /// be compared. One after the other: the same act may come on both ways in the same moment.
    func take(_ data: Data, atOnce: Bool) async -> Data? {
        let parcel: WatchParcel
        switch WatchBytes.read(data, as: WatchParcel.self) {
        case .value(let it): parcel = it
        case .other: return WatchBytes.version
        case .unreadable: return nil
        }
        let before = turn
        let mine = Task {
            await before?.value
            return await take(parcel, atOnce: atOnce)
        }
        turn = Task { _ = await mine.value }
        return try? await mine.value.packed()
    }

    private func take(_ parcel: WatchParcel, atOnce: Bool) async -> WatchSaid {
        let release = hold()
        defer { release() }
        var said = WatchSaid(now: clock.now.timeIntervalSince1970)
        if atOnce, abs(parcel.sent - said.now) > Self.sameClock {
            said.isOtherTime = true
            return said
        }
        let isReady =
            await atMost(patience) { [app] in
                await app.ready()
                return true
            } ?? false
        for act in parcel.acts {
            let outcome = isReady ? await self.outcome(act) : .later
            said.words.append(.init(id: act.id, outcome: outcome))
            await tell(outcome, of: act)
        }
        said.now = clock.now.timeIntervalSince1970
        return said
    }

    private func outcome(_ act: WatchAct) async -> WatchSaid.Outcome {
        if let over = done[act.id] {
            // saved, and deleted on the iPhone before the watch heard of it
            if case .saved = over.outcome, app.log().contains(where: { $0.id == act.id && $0.del }) { return .gone }
            // how the alerts stand now, not how they stood back then
            if case .alerts = over.outcome, over.whose == app.whose() { return .alerts(app.bell()) }
            return over.outcome
        }
        guard UUID(uuidString: act.id)?.uuidString.lowercased() == act.id else { return .refused(.notPossible) }
        if let lasts = act.lasts {
            let age = clock.now.timeIntervalSince1970 - act.at
            // one from the future comes from a clock that goes ahead: hours old, it would pass for new
            if age > lasts || age < -Self.sameClock { return .refused(.tooLate) }
        }
        return await perform(act)
    }

    /// THE place where an act becomes something: each case answers for itself, and writes down what it did (`over`).
    private func perform(_ act: WatchAct) async -> WatchSaid.Outcome {
        switch act.what {
        case .log(let entry, let pens): return await log(entry, knows: pens, act)
        case .edit(let id, let was, let to): return await edit(id, was, to, act)
        case .delete(let id, let was): return await delete(id, was, act)
        case .undo(let id): return await undo(id, act)
        case .mute, .unmute, .repeatLess, .repeatAsUsual: return await answer(act)
        case .heard(let side):
            if isTheirs(act), let side = AlertSide(rawValue: side.rawValue) { app.heard(side) }
            return over(act, .done)
        }
    }

    // MARK: each act

    private func log(_ entry: WatchAct.Entry, knows: [WatchAct.PenDose], _ act: WatchAct) async -> WatchSaid.Outcome {
        // iOS ended Sukrara after the log had it
        if let there = app.log().first(where: { $0.id == act.id }) {
            return over(act, there.del ? .gone : saved(there), after: there)
        }
        if let why = refusal(act, nil) { return .refused(why) }
        guard let t = possible(entry) else {
            // ahead of this iPhone: the watch learns the right time when they talk to each other
            return entry.t > now + Int64(Self.sameClock) ? .later : .refused(.notPossible)
        }
        let new = Treatment(id: act.id, k: entry.k, a: entry.a, t: t, u: now * 1000, o: .phone)
        let near = app.pens(new, knows)
        guard near.isEmpty else { return .pens(near.map { .init(id: $0.id, a: $0.a, t: $0.t) }) }
        switch await app.add([new]) {
        case .failure(let failure): return Self.said(failure.problem)
        case .success(let change):
            let after = change.entries.first ?? new
            return over(act, saved(after), after: after)
        }
    }

    private func edit(_ id: String, _ was: WatchAct.Entry, _ to: WatchAct.Entry, _ act: WatchAct) async
        -> WatchSaid.Outcome
    {
        guard let there = app.log().first(where: { $0.id == id && !$0.del }) else {
            return .refused(isTheirs(act) ? .changed : .otherLog)
        }
        // done, and iOS ended Sukrara before that was written down
        if .init(there) == to { return over(act, .done, before: there, after: there) }
        if let why = refusal(act, there) { return .refused(why) }
        guard WatchAct.Entry(there) == was, to.k == was.k else { return .refused(.changed) }
        guard to.t == was.t || possible(to) == to.t, isAmount(to) else { return .refused(.notPossible) }
        var new = there
        (new.a, new.t) = (to.a, to.t)
        if let problem = await app.edit(there, new) { return Self.said(problem) }
        return over(act, .done, before: there, after: new)
    }

    private func delete(_ id: String, _ was: WatchAct.Entry, _ act: WatchAct) async -> WatchSaid.Outcome {
        guard let there = app.log().first(where: { $0.id == id }) else {
            return .refused(isTheirs(act) ? .changed : .otherLog)
        }
        if there.del { return over(act, .done, after: there) }
        if let why = refusal(act, there) { return .refused(why) }
        guard WatchAct.Entry(there) == was else { return .refused(.changed) }
        if let problem = await app.delete(there) { return Self.said(problem) }
        var gone = there
        gone.del = true
        return over(act, .done, before: there, after: gone)
    }

    /// An answer to an alert, by the iPhone's own function for it. The alerts of another person, or ones that were answered on the iPhone
    /// after this was pressed, stay as they are.
    private func answer(_ act: WatchAct) async -> WatchSaid.Outcome {
        guard isTheirs(act) else { return .refused(.otherLog) }
        if case .mute(_, let minutes) = act.what, minutes > 0,
            act.at + TimeInterval(minutes) * 60 <= clock.now.timeIntervalSince1970
        {
            return .refused(.tooLate)
        }
        guard let answer = WristAnswer(act.what, at: act.at, now: clock.now.timeIntervalSince1970) else {
            return .refused(.notPossible)
        }
        if let since = app.answered(answer.side), since.timeIntervalSince1970 > act.at + Self.sameMoment,
            !own.contains(where: { $0.contains(since) })
        {
            return .refused(.changed)
        }
        if let problem = await done(answer) { return Self.said(problem) }
        let bell = app.bell()
        done[act.id] = Done(id: act.id, at: clock.now, outcome: .alerts(bell), whose: app.whose(), what: act.what)
        _ = keep()
        return .alerts(bell)
    }
    /// The two clocks agree to some seconds.
    static let sameMoment: TimeInterval = 5

    private func done(_ answer: WristAnswer) async -> Problem? {
        let from = clock.now
        switch answer {
        // whoever answers an alert has heard it: before it is done, for *Unmute* may ring at once, and that one nobody has heard
        case .mute(let side, _), .repeatLess(let side): app.heard(side)
        case .muteAll, .unmute, .unmuteAll, .repeatAsUsual: break
        }
        if let problem = await app.answer(answer) { return problem }
        own = own.suffix(7) + [from...max(from, clock.now)]
        return nil
    }

    /// Takes an answer back while it still holds. What was chosen on the iPhone since stays, also when it is the same again.
    private func undo(_ old: Done, _ what: WatchAct.What, _ act: WatchAct) async -> WatchSaid.Outcome {
        guard old.whose == app.whose() else { return .refused(.otherLog) }
        let before: WatchBell? = if case .alerts(let bell) = old.outcome { bell } else { nil }
        let isChosenAnew = app.chosen(what).map { since in
            since > old.at.addingTimeInterval(Self.sameMoment) && !own.contains { $0.contains(since) }
        }
        if isChosenAnew != true, WristAnswer.holds(what, app.bell(), before: before),
            let back = WristAnswer.opposite(what),
            let answer = WristAnswer(back, at: act.at, now: clock.now.timeIntervalSince1970),
            let problem = await done(answer)
        {
            return Self.said(problem)
        }
        forget(old)
        return over(act, .alerts(app.bell()))
    }

    /// Takes the act `id` back, and nothing that is another one by now.
    private func undo(_ id: String, _ act: WatchAct) async -> WatchSaid.Outcome {
        guard
            let old = done[id]
                ?? app.log().first(where: { $0.id == id }).map({
                    Done(id: id, at: clock.now, outcome: .done, whose: app.whose(), after: $0)
                })
        else {
            // it hasn't come yet, or never will: it isn't done any more. On the disk first, for the watch forgets it with this answer
            done[id] = Done(id: id, at: clock.now, outcome: .gone)
            guard keep() else {
                done[id] = nil
                return .later
            }
            return over(act, .done)
        }
        if let what = old.what { return await undo(old, what, act) }
        guard let after = old.after else { return over(act, .done) }
        let there = app.log().first { $0.id == after.id }
        if old.before == nil, there?.del ?? false {
            forget(old)
            return over(act, .done)
        }
        guard old.whose == app.whose() else { return .refused(.otherLog) }
        if let there {
            guard there.del == after.del, after.del || WatchAct.Entry(there) == WatchAct.Entry(after) else {
                return .refused(.changed)
            }
            if let why = refusal(act, there) { return .refused(why) }
        } else if let why = app.lock(nil) {
            return .refused(Self.said(why))
        }
        // `there`: with its own version, which what takes it back must be newer than
        let change =
            old.before.map { was in
                var back = was
                back.u = max(was.u, there?.u ?? after.u)
                return LogChange(after.del ? .deleted : .edited, [back])
            } ?? LogChange(.added, [there ?? after])
        if let problem = await app.undo(change) { return Self.said(problem) }
        forget(old)
        return over(act, .done)
    }

    // MARK: what holds for all

    private func isTheirs(_ act: WatchAct) -> Bool { act.whose == app.whose() }

    private func refusal(_ act: WatchAct, _ entry: Treatment?) -> WatchSaid.Refusal? {
        isTheirs(act) ? app.lock(entry).map(Self.said) : .otherLog
    }

    /// The form's own limits: the amount as the form would keep it.
    private func isAmount(_ entry: WatchAct.Entry) -> Bool {
        guard [.rapid, .long, .carbs].contains(entry.k), entry.a.isFinite else { return false }
        return TreatmentForm.parse("\(entry.a)", grams: entry.k == .carbs) == .value(entry.a)
    }

    /// When it was, never later than now; nil = it can't be.
    private func possible(_ entry: WatchAct.Entry) -> Int64? {
        guard isAmount(entry), entry.t <= now + Int64(Self.sameClock), entry.t >= now - Int64(Self.oldest) else {
            return nil
        }
        return min(entry.t, now)
    }

    private func saved(_ entry: Treatment) -> WatchSaid.Outcome {
        .saved(.init(entry), isSent: app.isSent(), quiet: quiet(entry))
    }

    private func quiet(_ entry: Treatment) -> WatchSaid.Quiet? {
        let alerts = app.alerts()
        guard alerts.rules.on, !alerts.mirroring else { return nil }
        func end(_ rule: QuietRule) -> TimeInterval? {
            let end = entry.t + Int64(rule.min) * 60
            return rule.on && end > now ? TimeInterval(end) : nil
        }
        switch entry.k {
        case .rapid: return end(alerts.rules.muteAfterInsulin).map { .init(highs: $0) }
        case .carbs: return end(alerts.rules.muteAfterCarbs).map { .init(lows: $0) }
        case .long, .note, .site: return nil
        }
    }

    private static func said(_ lock: LogLock) -> WatchSaid.Refusal {
        switch lock {
        case .noLogic, .noSensor: .noSource
        case .notAllowed(let who): .notAllowed(name: who.name)
        case .entry: .notAllowed(name: nil)
        }
    }

    /// What a site or a phone couldn't take now may be there at the next try, and is one entry all the same.
    private static func said(_ problem: Problem) -> WatchSaid.Outcome {
        switch problem.why {
        case .offline, .notStored: .later
        case .notAllowed: .refused(.notAllowed(name: nil))
        case .noLogic: .refused(.noSource)
        default: .refused(.failed)
        }
    }

    // MARK: what was done

    private func over(
        _ act: WatchAct, _ outcome: WatchSaid.Outcome, before: Treatment? = nil, after: Treatment? = nil
    ) -> WatchSaid.Outcome {
        done[act.id] = Done(
            id: act.id, at: clock.now, outcome: outcome, whose: after == nil ? nil : app.whose(), before: before,
            after: after)
        _ = keep()
        return outcome
    }

    /// Taken back: should it come once more, it is in no log.
    private func forget(_ old: Done) { done[old.id] = Done(id: old.id, at: clock.now, outcome: .gone) }

    private func keep() -> Bool {
        let from = clock.now.addingTimeInterval(-Self.keeps)
        done = done.filter { $0.value.at > from }
        return (try? StoreFiles.write(JSONEncoder().encode(Array(done.values)), to: url)) != nil
    }

    // MARK: whoever isn't looking any more

    nonisolated static let id = "app.mauri.sukrara.watch"

    /// A dose that was pressed long ago and isn't saved is said, silently: the person believes it is.
    private func tell(_ outcome: WatchSaid.Outcome, of act: WatchAct) async {
        guard case .log(let entry, _) = act.what else {
            if case .undo(let id) = act.what {
                late[id] = nil
                await note(Self.id + "." + id, nil)
            }
            return
        }
        late[act.id] = nil
        switch outcome {
        case .pens, .refused:
            guard clock.now.timeIntervalSince1970 - act.at > Self.looks else { return }
            let title = QuickWords.notSaved(Self.treatment(entry))
            await note(Self.id + "." + act.id, content(title, QuickWords.answerOnWatch))
        case .saved, .done, .gone, .alerts: await note(Self.id + "." + act.id, nil)
        case .later:
            guard !told.contains(act.id) else { return }
            late[act.id] = act
            await remind()
        }
    }

    /// Those that still wait after a while. Also asked with each reading, for the watch app is closed by then.
    func remind() async {
        for (id, act) in late where clock.now.timeIntervalSince1970 - act.at > Self.waits {
            // it was saved while iOS took the note of the one before
            guard late.removeValue(forKey: id) != nil, case .log(let entry, _) = act.what else { continue }
            told.insert(id)
            await note(Self.id + "." + id, content(QuickWords.waits([Self.treatment(entry)]), QuickWords.waitsOnWatch))
        }
    }

    private static func treatment(_ entry: WatchAct.Entry) -> Treatment {
        Treatment(k: entry.k, a: entry.a, t: entry.t, u: 0, o: .phone)
    }

    private func content(_ title: String, _ body: String) -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = nil
        content.interruptionLevel = .active
        content.threadIdentifier = Self.id
        return content
    }
}

extension WatchDesk.App {
    /// The real app's.
    init(_ logic: LiveLogic, _ model: AppModel, heard: @escaping (AlertSide) -> Void = { _ in }) {
        self.init(
            ready: { [weak logic] in await logic?.begun() },
            whose: { [weak model] in WatchOffer.whose(model?.glucose.history) },
            isSent: { [weak model] in model?.source.isLinked ?? false },
            lock: { [weak model] entry in
                guard let model else { return .noLogic }
                return entry.map(model.lock) ?? model.logLock
            },
            log: { [weak logic] in logic?.log.entries ?? [] },
            pens: { [weak model] new, knows in
                guard let model else { return [] }
                return PenDoubles(
                    of: [new.k], at: new.t, in: model.treatments, within: model.doors.pens.settings.match,
                    knows: knows.map { Treatment(id: $0.id, k: new.k, a: $0.a, t: $0.t, u: 0, o: .phone) })?.doses ?? []
            },
            alerts: { [weak model] in model?.alerts ?? AlertFacts() },
            add: { [weak model] in
                await model?.add(quick: $0) ?? .failure(Problem.Error(problem: Problem(doing: .log, why: .notStored)))
            },
            edit: { [weak model] in
                guard let model else { return Problem(doing: .log, why: .notStored) }
                return await model.edit($0, to: $1)
            },
            delete: { [weak model] in
                guard let model else { return Problem(doing: .log, why: .notStored) }
                return await model.delete($0)
            },
            undo: { [weak model] in
                guard let model else { return Problem(doing: .undo, why: .notStored) }
                return await model.undo($0)
            },
            answer: { [weak model] in
                guard let model else { return Problem(doing: .mute, why: .notStored) }
                return await model.take($0)
            },
            bell: { [weak model] in model.map { WatchBell($0) } ?? WatchBell(at: 0) },
            answered: { [weak model] in model?.answered($0) },
            chosen: { [weak model] in model?.chosen($0) },
            heard: heard)
    }
}
