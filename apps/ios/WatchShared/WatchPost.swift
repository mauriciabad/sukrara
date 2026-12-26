// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

/// The way to the iPhone, for what was pressed.
protocol WatchCarrying: AnyObject {
    /// Straight there; nil = it isn't near, or didn't answer.
    func ask(_ parcel: Data) async -> Data?
    /// Left with iOS, which brings it once the iPhone is near, also with the watch app closed; nil = what still lies there goes.
    func leave(_ parcel: Data?)
}

/// What is pressed on the watch: on the disk before anything else, then on its way until the iPhone has answered. It starts no act by
/// itself and drops none.
@Observable
final class WatchPost {
    private(set) var box: WatchOutbox
    /// What the iPhone said last of the acts pressed since the app is open.
    private(set) var said: [String: WatchSaid.Outcome] = [:]
    /// The iPhone's Sukrara speaks another version.
    private(set) var other: Int?
    /// How the alerts stand, by the iPhone's newest word: its message or the answer to a *Mute*, whichever is newer.
    private(set) var bell: WatchBell?

    @ObservationIgnored private let file: WatchOutboxFile
    @ObservationIgnored private let line: (any WatchCarrying)?
    @ObservationIgnored private let now: () -> Date
    /// What waits changed: the complications show it too.
    @ObservationIgnored var changed: () -> Void = {}
    @ObservationIgnored private var isReadable: Bool
    @ObservationIgnored private var isSending = false
    /// The iPhone is near and hasn't answered yet.
    private(set) var isAsking = false
    @ObservationIgnored private var isAgain = false
    /// What lies with iOS.
    @ObservationIgnored private var left: [WatchAct] = []

    init(file: WatchOutboxFile, line: (any WatchCarrying)?, now: @escaping () -> Date = { .now }) {
        (self.file, self.line, self.now) = (file, line, now)
        let kept = file.read()
        box = kept ?? WatchOutbox()
        isReadable = kept != nil
    }

    #if DEBUG
        /// For a picture: nothing is kept and nothing goes out.
        init(example box: WatchOutbox, said: [String: WatchSaid.Outcome] = [:], bell: WatchBell? = nil) {
            (file, line, now) = (WatchOutboxFile(folder: nil), nil, { .now })
            (self.box, self.said, self.bell) = (box, said, bell)
            isReadable = true
        }
    #endif

    // MARK: pressed

    /// The act's id once it is on the disk; nil = it couldn't be kept, and isn't pressed.
    func press(_ what: WatchAct.What, whose: String?) -> String? {
        let act = WatchAct(at: box.theirs(now()), whose: whose, what: what)
        return change { $0.add(act) } ? act.id : nil
    }

    /// `press` for a dose: `ago` s before now.
    func log(_ kind: Treatment.Kind, _ amount: Double, ago: TimeInterval = 0, whose: String?) -> String? {
        let t = Int64(box.theirs(now()) - ago)
        return press(.log(.init(k: kind, a: amount, t: t)), whose: whose)
    }

    func undo(_ id: String, whose: String?) -> Bool {
        let isDone = change { $0.undo(id, whose: whose, now: now()) }
        if isDone { said[id] = nil }
        return isDone
    }
    /// Corrects a dose that still waits here; its new id.
    func replace(_ id: String, with entry: WatchAct.Entry) -> String? {
        var new: String?
        return change { new = $0.replace(id, with: entry, now: now()) } ? new : nil
    }

    /// What *Undo* does after a change.
    enum Back: Hashable, Sendable {
        case act(String)
        /// A dose that hadn't left the watch: it is set back, or logged again as another act.
        case set(String, from: WatchAct.Entry, to: WatchAct.Entry)
        case again(WatchAct.Entry)
    }

    /// Changes an entry of the log as the person saw it (`was`), or a dose that still waits here; nil = it couldn't be kept.
    func edit(_ id: String, was: WatchAct.Entry, to: WatchAct.Entry, whose: String?) -> (act: String, back: Back)? {
        if box.isWaitingDose(id) { return replace(id, with: to).map { ($0, .set($0, from: to, to: was)) } }
        return press(.edit(id, was: was, to: to), whose: whose).map { ($0, .act($0)) }
    }

    /// `act` nil = the iPhone never had it, or hears only of the undo.
    func delete(_ id: String, was: WatchAct.Entry, whose: String?) -> (act: String?, back: Back)? {
        if box.isWaitingDose(id) { return undo(id, whose: whose) ? (nil, .again(was)) : nil }
        return press(.delete(id, was: was), whose: whose).map { ($0, .act($0)) }
    }

    func takeBack(_ back: Back, whose: String?) -> Bool {
        switch back {
        case .act(let id): undo(id, whose: whose)
        case .set(let id, let from, let to): edit(id, was: from, to: to, whose: whose) != nil
        case .again(let entry): press(.log(entry), whose: whose) != nil
        }
    }

    func logAnyway(_ id: String) { _ = change { $0.logAnyway(id) } }
    func again(_ id: String) { _ = change { $0.again(id) } }
    func seen(_ id: String) { _ = change(sends: false) { $0.seen(id) } }

    private func change(sends: Bool = true, _ change: (inout WatchOutbox) -> Void) -> Bool {
        open()
        var new = box
        change(&new)
        guard keep(new) else { return false }
        if sends { Task { await send() } }
        return true
    }

    /// This watch wasn't unlocked yet when the app began: what it kept comes first.
    private func open() {
        guard !isReadable, let kept = file.read() else { return }
        (box, isReadable) = (kept, true)
    }

    private func keep(_ new: WatchOutbox) -> Bool {
        guard new != box else { return true }
        guard isReadable, file.keep(new) else { return false }
        box = new
        changed()
        return true
    }

    // MARK: sent

    /// Sends what waits. Also asked again and again while something does: on opening, once the iPhone is near, every some seconds.
    func send() async {
        guard let line else { return }
        guard !isSending else { return isAgain = true }
        isSending = true
        defer { isSending = false }
        open()
        var tries = 0
        repeat {
            isAgain = false
            var new = box
            // as tried on the disk before it leaves: an act that may have gone out is never only forgotten here
            let parcel = new.send(now: now())
            // also when nothing goes: what is too late by now is known as that
            guard keep(new), let parcel, let bytes = try? parcel.packed() else { break }
            if parcel.acts != left {
                line.leave(bytes)
                left = parcel.acts
            }
            // not heard: what was pressed meanwhile is still left with iOS
            isAsking = true
            let answer = await line.ask(bytes)
            isAsking = false
            guard let answer else { continue }
            if hear(answer, atOnce: true), tries == 0 {
                tries += 1
                isAgain = true
            }
        } while isAgain
        if box.waiting.isEmpty, !left.isEmpty {
            line.leave(nil)
            left = []
        }
    }

    // MARK: heard

    /// The iPhone's answer. `atOnce`: not through iOS's queue, so its clock is right. true = its clock goes otherwise: it wants all again.
    @discardableResult
    func hear(_ data: Data, atOnce: Bool) -> Bool {
        switch WatchBytes.read(data, as: WatchSaid.self) {
        case .other(let version):
            other = version
            return false
        case .unreadable: return false
        case .value(let answer):
            other = nil
            open()
            var new = box
            if atOnce { new.hear(clock: answer.now, now: now()) }
            for word in answer.words {
                // an older answer says nothing of what was taken back since
                if new[word.id] != nil { said[word.id] = word.outcome }
                if case .alerts(let stands) = word.outcome { hear(stands) }
                new.hear(word, at: answer.now)
            }
            _ = keep(new)
            return atOnce && answer.isOtherTime
        }
    }

    /// `isMessage`: the iPhone's newest card came with it, so it is about whoever that shows. An answer may be about the person before.
    func hear(_ stands: WatchBell?, isMessage: Bool = false) {
        guard let stands else { return }
        if let bell, isMessage && bell.whose != stands.whose ? false : stands.at < bell.at || stands.whose != bell.whose
        {
            return
        }
        bell = stands
    }

    /// The iPhone's message. `atOnce`: not through iOS's queue, so its clock is right.
    func hear(_ message: WatchMessage, atOnce: Bool) {
        open()
        var new = box
        if atOnce { new.hear(clock: message.sent, now: now()) }
        hear(message.bell, isMessage: true)
        let ids = Set((message.card?.data.marks ?? []).map(\.id))
        for id in new.hear(log: ids, whose: message.log?.whose, written: message.card?.writtenAt ?? message.sent) {
            said[id] = said[id] ?? .done
        }
        _ = keep(new)
    }
}
