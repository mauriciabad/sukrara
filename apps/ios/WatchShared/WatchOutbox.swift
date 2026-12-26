// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What was pressed on the watch and isn't done yet, as the iPhone has said it. Pure: `WatchPost` keeps it on the disk and sends it.
///
/// An act leaves only with the iPhone's word on it, or taken back before it ever went out. iOS's own queue only carries copies.
nonisolated struct WatchOutbox: Codable, Equatable, Sendable {
    struct Item: Codable, Equatable, Identifiable, Sendable {
        var act: WatchAct
        /// It may have reached the iPhone, whatever came back.
        var isTried = false
        /// Not done, and it doesn't go again before the person has said what to do.
        var trouble: Trouble?
        /// It takes back an answer to an alert, and is none of the log.
        var isOfAlert = false

        var id: String { act.id }
        func isOver(at now: TimeInterval) -> Bool { act.lasts.map { now - act.at > $0 } ?? false }
    }

    enum Trouble: Codable, Equatable, Sendable {
        case pens([WatchAct.PenDose])
        case refused(WatchSaid.Refusal)
    }

    /// The iPhone has done it, and what it showed last doesn't know that yet.
    struct Settled: Codable, Equatable, Sendable {
        /// What was logged is as the iPhone's log has it.
        var act: WatchAct
        /// By the iPhone's clock.
        var at: TimeInterval
    }

    private(set) var items: [Item] = []
    /// Stays in the day's entries until the iPhone's next word on them: a dose that is saved never seems gone meanwhile, as if it had
    /// to be logged again.
    private(set) var settled: [Settled] = []
    /// The iPhone's clock minus this watch's (s).
    private(set) var lead: TimeInterval = 0
    /// Something that was kept here couldn't be read any more, and nobody has seen that yet.
    private(set) var hasUnread = false
    /// false = something was just found that can't be read: not on the disk any more once this is written over it.
    fileprivate(set) var isWhole = true

    private enum CodingKeys: CodingKey { case items, settled, lead, hasUnread }

    init() {}

    /// Act by act: one that can't be read takes no other with it.
    init(from decoder: any Decoder) throws {
        struct One<Value: Decodable>: Decodable {
            var it: Value?
            init(from decoder: any Decoder) throws { it = try? Value(from: decoder) }
        }
        let box = try decoder.container(keyedBy: CodingKeys.self)
        let items = try box.decode([One<Item>].self, forKey: .items)
        let settled = (try? box.decode([One<Settled>].self, forKey: .settled)) ?? []
        self.items = items.compactMap(\.it)
        // the iPhone has these, and its next card says so
        self.settled = settled.compactMap(\.it)
        lead = (try? box.decode(TimeInterval.self, forKey: .lead)) ?? 0
        isWhole = self.items.count == items.count
        hasUnread = !isWhole || (try? box.decode(Bool.self, forKey: .hasUnread)) ?? false
    }

    /// In the place of one of which nothing can be read.
    fileprivate static var unread: WatchOutbox {
        var box = WatchOutbox()
        (box.hasUnread, box.isWhole) = (true, false)
        return box
    }
    mutating func sawUnread() { hasUnread = false }

    var waiting: [Item] { items.filter { $0.trouble == nil } }
    var troubles: [Item] { items.filter { $0.trouble != nil } }
    /// Of the log alone: an answer to an alert has its own page, and the bell says it (`answers`).
    var logWaiting: [Item] { waiting.filter { $0.act.what.side == nil && !$0.isOfAlert } }
    var logTroubles: [Item] { troubles.filter { $0.act.what.side == nil } }

    /// Of the log, and not on the iPhone though that had time to answer: it may be near, and unable to save. `isNear` false = it is known
    /// to be away, so there is nothing to wait for.
    func late(now: Date, isNear: Bool = true) -> [Item] {
        logWaiting.filter { !isNear || theirs(now) - $0.act.at > Self.patience }
    }
    static let patience: TimeInterval = 10

    /// `now` by the iPhone's clock.
    func theirs(_ now: Date) -> TimeInterval { now.timeIntervalSince1970 + lead }

    subscript(id: String) -> Item? { items.first { $0.id == id } }

    // MARK: pressed

    mutating func add(_ act: WatchAct) {
        guard self[act.id] == nil else { return }
        // an answer to the same alerts that never went out, or came to nothing, is out of date. One that may have arrived goes first
        items.removeAll { act.what.replaces($0.act.what) && (!$0.isTried || $0.trouble != nil) }
        items.append(Item(act: act))
    }

    /// An answer that comes too late changes nothing on the iPhone: it isn't sent any more, and the person hears of it.
    mutating func expire(now: Date) {
        let now = theirs(now)
        items.removeAll {
            if case .heard = $0.act.what { $0.isOver(at: now) } else { false }
        }
        var back: [Item] = []
        for i in items.indices where items[i].trouble == nil && items[i].isOver(at: now) {
            items[i].trouble = .refused(.tooLate)
            // the iPhone may have done it, and its answer was lost: then it takes it back, so that what is said here is true. Not what
            // makes the alerts ring as ever: that is never taken back unasked
            guard items[i].isTried, items[i].act.what.isQuieter else { continue }
            let undo = WatchAct(at: now, whose: items[i].act.whose, what: .undo(items[i].id))
            back.append(Item(act: undo, isOfAlert: true))
        }
        items += back.filter { new in !items.contains { $0.act.what == new.act.what } }
    }

    /// The iPhone never said what became of `id`, and is still to hear that it isn't wanted.
    func isBeingTakenBack(_ id: String) -> Bool { waiting.contains { $0.act.what == .undo(id) } }

    /// The answers to alerts that the iPhone hasn't confirmed, or that came to nothing.
    var answers: [Item] {
        items.filter {
            if case .heard = $0.act.what { false } else { $0.act.what.side != nil }
        }
    }

    /// Takes back the act `id`, done or not. One that never went out is only forgotten; of any other the iPhone hears that it isn't
    /// wanted, and never does it should it still come.
    mutating func undo(_ id: String, whose: String?, now: Date) {
        let old = self[id]
        items.removeAll { $0.id == id }
        settled.removeAll { $0.act.id == id }
        if let old, !old.isTried { return }
        guard !items.contains(where: { $0.act.what == .undo(id) }) else { return }
        items.append(
            Item(
                act: WatchAct(at: theirs(now), whose: old?.act.whose ?? whose, what: .undo(id)),
                isOfAlert: old?.act.what.side != nil))
    }

    /// A dose that goes to the iPhone by itself.
    func isWaitingDose(_ id: String) -> Bool {
        if let item = self[id], item.trouble == nil, case .log = item.act.what { true } else { false }
    }

    /// A dose that the iPhone doesn't have yet is corrected: the old one is taken back, and the new one is another act.
    mutating func replace(_ id: String, with entry: WatchAct.Entry, now: Date) -> String? {
        guard let old = self[id], case .log = old.act.what else { return nil }
        undo(id, whose: old.act.whose, now: now)
        let new = WatchAct(at: theirs(now), whose: old.act.whose, what: .log(entry))
        items.append(Item(act: new))
        return new.id
    }

    /// The person was asked about the pen's doses, and it is another one: the same act again, which knows of them.
    mutating func logAnyway(_ id: String) {
        guard let i = items.firstIndex(where: { $0.id == id }), case .pens(let doses)? = items[i].trouble,
            case .log(let entry, _) = items[i].act.what
        else { return }
        items[i].act.what = .log(entry, pens: doses)
        items[i].trouble = nil
    }

    /// Asks once more for what was refused.
    mutating func again(_ id: String) {
        if let i = items.firstIndex(where: { $0.id == id }) { items[i].trouble = nil }
    }

    /// What couldn't be taken back, changed or deleted is seen: it goes. A dose never goes this way.
    mutating func seen(_ id: String) {
        items.removeAll {
            guard $0.id == id, $0.trouble != nil else { return false }
            if case .log = $0.act.what { return false }
            return true
        }
    }

    // MARK: sent and answered

    /// What goes to the iPhone now, as tried from here on; nil = nothing waits.
    mutating func send(now: Date) -> WatchParcel? {
        expire(now: now)
        for i in items.indices where items[i].trouble == nil { items[i].isTried = true }
        let acts = waiting.map(\.act)
        return acts.isEmpty ? nil : WatchParcel(sent: theirs(now), acts: acts)
    }

    /// The iPhone's clock, heard at once and not through a queue. What waits was pressed by the clock as it was known then, and
    /// moves along; a time that the person picked for an entry of the log stays.
    mutating func hear(clock theirs: TimeInterval, now: Date) {
        let new = (theirs - now.timeIntervalSince1970).rounded()
        // some seconds are the way here
        let lead = abs(new) <= Self.sameClock ? 0 : new
        guard abs(lead - self.lead) > Self.sameClock else { return }
        let by = lead - self.lead
        self.lead = lead
        for i in items.indices {
            items[i].act.at += by
            if case .log(var entry, let pens) = items[i].act.what {
                entry.t += Int64(by)
                items[i].act.what = .log(entry, pens: pens)
            }
        }
    }
    static let sameClock: TimeInterval = 10

    /// The iPhone's word on an act, said `at` that time of its clock. Of one that isn't here any more there is nothing to do.
    mutating func hear(_ word: WatchSaid.Word, at: TimeInterval) {
        guard let i = items.firstIndex(where: { $0.id == word.id }) else { return }
        switch word.outcome {
        case .saved(let entry, _, _):
            var act = items.remove(at: i).act
            act.what = .log(entry)
            settled.append(Settled(act: act, at: at))
        case .done:
            let act = items.remove(at: i).act
            // an answer to an alert is on no list
            if act.what.side == nil { settled.append(Settled(act: act, at: at)) }
        case .gone, .alerts: items.remove(at: i)
        case .pens(let doses):
            // of an older try, which didn't know them yet
            if case .log(_, let known) = items[i].act.what, !known.isEmpty, Set(doses).isSubset(of: Set(known)) {
                return
            }
            items[i].trouble = .pens(doses)
        case .refused(let why):
            // how the alerts stand after all is at the bell
            if case .heard = items[i].act.what {
                items.remove(at: i)
            } else if items[i].isOfAlert {
                items.remove(at: i)
            } else {
                items[i].trouble = .refused(why)
            }
        case .later: break
        }
    }

    /// The iPhone's log as its message has it, `written` at that time of its clock: what is there was saved, though its answer never came.
    mutating func hear(log ids: Set<String>, whose: String?, written: TimeInterval) -> [String] {
        settled.removeAll {
            if $0.act.whose != whose || written > $0.at + Self.known { return true }
            return switch $0.act.what {
            case .log: ids.contains($0.act.id)
            case .delete(let id, _), .undo(let id): !ids.contains(id)
            case .edit: false
            case .mute, .unmute, .repeatLess, .repeatAsUsual, .heard: true
            }
        }
        let there = items.filter {
            guard case .log = $0.act.what else { return false }
            return $0.isTried && ids.contains($0.id)
        }.map(\.id)
        items.removeAll { there.contains($0.id) }
        return there
    }
    /// What the iPhone writes this long after it did an act knows of it.
    static let known: TimeInterval = 60

    // MARK: shown

    /// The day's entries of the log `whose`, with what waits here already in them. What isn't saved isn't among them.
    func shown(on marks: [GraphMark], whose: String?) -> [GraphMark] {
        var all = marks
        for act in settled.map(\.act) + waiting.map(\.act) where act.whose == whose {
            switch act.what {
            case .log(let entry, _):
                if !all.contains(where: { $0.id == act.id }) {
                    all.append(GraphMark(t: TimeInterval(entry.t), k: entry.k.rawValue, a: entry.a, id: act.id))
                }
            case .edit(let id, _, let to):
                for i in all.indices where all[i].id == id { (all[i].t, all[i].a) = (TimeInterval(to.t), to.a) }
            case .delete(let id, _), .undo(let id): all.removeAll { $0.id == id }
            case .mute, .unmute, .repeatLess, .repeatAsUsual, .heard: break
            }
        }
        return all.sorted { $0.t < $1.t }
    }

    /// The entries of `shown` that these are about.
    static func pending(_ items: [Item]) -> Set<String> {
        Set(
            items.compactMap {
                switch $0.act.what {
                case .log: $0.id
                case .edit(let id, _, _): id
                case .delete, .undo, .mute, .unmute, .repeatLess, .repeatAsUsual, .heard: nil
                }
            })
    }
}

/// The outbox in the App Group's folder of this watch: the app writes it, the complications read it.
nonisolated struct WatchOutboxFile: Sendable {
    let folder: URL?

    private var file: URL? { folder?.appending(path: "watch.outbox", directoryHint: .notDirectory) }

    /// For whoever only shows it: a complication.
    func look() -> WatchOutbox? {
        file.flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(WatchOutbox.self, from: $0) }
    }

    /// nil = there is one that can't be read now (this watch wasn't unlocked yet): nothing may be written over it.
    func read() -> WatchOutbox? {
        guard let file, FileManager.default.fileExists(atPath: file.path) else { return WatchOutbox() }
        guard let data = try? Data(contentsOf: file) else { return nil }
        var box = (try? JSONDecoder().decode(WatchOutbox.self, from: data)) ?? .unread
        if box.isWhole { return box }
        _ = StoreFiles.quarantine(file, now: .now)
        box.isWhole = true
        _ = keep(box)
        return box
    }

    /// false = it isn't on the disk, and nobody may say that it is kept.
    func keep(_ box: WatchOutbox) -> Bool {
        guard let file else { return false }
        do {
            try JSONEncoder().encode(box).write(
                to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return true
        } catch { return false }
    }
}
