// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import os

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `PensAsks` (Model/Logic+Pens.swift).

/// Insulin pens by NFC: in the hub. The pens' record is kept beside the log it belongs to (`KeptLog.pens`), so that a dose and what is known of
/// it are written together, and another person's log knows nothing of these pens. Where one's own glucose comes from changes nothing about one's
/// pens: what one's earlier histories know of them is known in the next one. No rule about a dose is here: `OpenPens` has Android's.
final class PensPart: HubPart, PensAsks {
    /// An open copy: the stored record, the log's insulin, the settings.
    typealias Open = @Sendable (String?, [Treatment], PenSettings) -> any OpenPens

    private unowned let hub: LiveLogic
    private let door: PensDoor
    private let file: JSONFileStore<PenSettings>
    /// nil = this build is without Android's rules, or without the pens (SUKRARA_PENS, Config/Shared.xcconfig). A test's own.
    var open: Open?

    /// The pens' record and the insulin of the open log, as a copy began with them: over nothing else is it written. What was typed meanwhile
    /// may be the same injection.
    private struct Began: Equatable {
        var pens: String?
        var insulin: Set<Treatment>

        init(_ log: KeptLog) { (pens, insulin) = (log.pens, Set(Self.insulin(of: log))) }

        /// Wherever it is kept: with an account as the source, what is typed is in the account's log. A deleted pen entry keeps its doses, the
        /// rules know them by it. Not what a pump gave: it is nobody's typed dose, and nothing here may change it.
        static func insulin(of log: KeptLog) -> [Treatment] {
            let facts = LiveLogic.facts(of: log)
            return facts.entries.filter {
                ($0.k == .rapid || $0.k == .long || $0.fromPen) && facts.locks[$0.id] == nil
            }
        }
    }

    private struct Copy {
        let pens: PenThread
        let history: String
        let began: Began
        /// A pen was read, with this source or an earlier one.
        let knowsOne: Bool
    }

    /// The read whose page is open.
    private var reading: Copy?
    private var look: Task<Void, Never>?
    private var wake: Task<Void, Never>?

    init(_ hub: LiveLogic, _ door: PensDoor) {
        (self.hub, self.door) = (hub, door)
        file = hub.files.store("pens", hub.clock)
        #if canImport(SukraraKotlin) && PENS_YES
            // never a dose or a serial number (Android's rules see to it)
            let log = Logger(subsystem: SukraraIDs.appBundleID, category: "pens")
            let clock = hub.clock
            open = {
                KotlinPens(
                    kept: $0, insulin: $1, settings: $2, clock: { clock.now },
                    log: { log.info("\($0, privacy: .public)") })
            }
        #endif
        door.hub = self
    }

    // MARK: what it hears

    func begin() async { door.settings = await file.load() ?? PenSettings() }

    func filesAgain() async {
        guard let was = await file.back() else { return }
        door.settings = .joined(was, door.settings)
        await file.taken()
    }

    func heard(_ fact: Fact) {
        switch fact {
        case .treatments, .source, .glucose: lookAgain()
        default: break
        }
    }

    func cameToFront() { lookAgain() }

    /// Why no pen can be read, but for NFC, which only the screens know of.
    private var block: PenBlock? {
        if open == nil { return .noLogic }
        let source = hub.state.source
        if source.person == .theirs { return .notYours }
        if source.kind == .sukrara { return .otherPhone }
        // the log goes to the site then, which keeps nothing of a pen
        if source.kind == .nightscout { return .site }
        return hub.goesOut ? nil : .noSource
    }

    /// The pens and what they ask, as the log is now. Together for everything that changed at once.
    private func lookAgain() {
        door.block = block
        look?.cancel()
        look = Task { [weak self, weak hub] in
            // not while a read is open: what it began with must still be there when it is saved
            guard let self, let hub, reading == nil, !Task.isCancelled else { return }
            defer { withExtendedLifetime(hub) {} }  // it is asked until the end
            let copy = block == nil ? await copy() : nil
            guard reading == nil, !Task.isCancelled else { return }
            // nobody has a pen: nothing to work out
            guard let copy, copy.knowsOne else {
                (door.pens, door.questions) = ([], [])
                return
            }
            let now = await copy.pens.ask { $0.now() }
            // small doses whose wait was over are asked about: that is kept, else they would be asked about anew each time
            if let changes = await copy.pens.ask({ $0.changes }), !Task.isCancelled, reading == nil {
                _ = await store(changes, over: copy)
            }
            guard !Task.isCancelled else { return }
            show(now)
        }
    }

    private func show(_ now: PensNow) {
        if door.pens != now.pens { door.pens = now.pens }
        if door.questions != now.questions { door.questions = now.questions }
        wake?.cancel()
        wake = now.wake.map { at in
            Task { [weak self] in
                let wait = TimeInterval(at) - (self?.hub.clock.now.timeIntervalSince1970 ?? 0)
                try? await Task.sleep(for: .seconds(max(wait, 1) + 1))
                if !Task.isCancelled { self?.lookAgain() }
            }
        }
    }

    /// What is open now is there to be asked, and nothing of it is changed.
    func settled() async { await look?.value }

    // MARK: the copy, and what comes of it

    private func copy() async -> Copy? {
        // what is known of the pens may be in a log that can't be read now: without it a known pen would be a new one, and its last
        // injection logged again. A pen keeps its doses, so it waits
        guard let earlier = await hub.parts.sending.earlier(), let mine = hub.history?.files.file, await !mine.isUnread,
            let open, let history = hub.history, block == nil
        else { return nil }
        let log = history.files.log
        var insulin = TreatmentLog()
        for one in earlier + [log] { insulin.merge(Began.insulin(of: one)) }
        // what a source before this one knew of the pens, until something is written here: with an empty record a known pen would be a new
        // one, and its last injection logged again
        let newest = ([log] + earlier).filter { $0.pens != nil }.max {
            $0.pensAt ?? .distantPast < $1.pensAt ?? .distantPast
        }
        return Copy(
            pens: PenThread(open(newest?.pens, Array(insulin.entries.values), door.settings)), history: history.id,
            began: Began(log), knowsOne: newest != nil)
    }

    /// The record and its entries in one write, and only over what they were made from. `carbs`: of the same meal, in that write too, so that
    /// nobody is left with a dose in the log and its carbs lost.
    private func store(_ changes: PenChanges, carbs: PenChoices.Carbs? = nil, over copy: Copy) async -> PenTrouble? {
        await hub.line.answer(.notStored) { [weak self] in
            guard let self, let open = hub.history, open.id == copy.history, block == nil else { return .notAllowed }
            let kept = open.files.log
            guard Began(kept) == copy.began else { return .changed }
            var entries = changes.entries.map {
                SharedEntry(treatment: $0, creator: kept.writers?[$0.id]?.creator)
            }
            if let carbs {
                let u = Int64(hub.clock.now.timeIntervalSince1970 * 1000)
                entries.append(
                    SharedEntry(treatment: Treatment(k: .carbs, a: carbs.grams, t: carbs.t, u: u, o: .phone)))
            }
            guard case .success = await hub.store(entries, pens: changes.ledger) else { return .notStored }
            return nil
        }
    }

    /// One change on its own: a copy, the change, its write. `work` says whether it went through.
    private func change(_ work: @escaping @Sendable (any OpenPens) -> Bool) async -> PenTrouble? {
        guard let copy = await copy() else { return .notAllowed }
        guard await copy.pens.ask(work) else { return .changed }
        guard let changes = await copy.pens.ask({ $0.changes }) else { return nil }
        let trouble = await store(changes, over: copy)
        lookAgain()
        await settled()
        return trouble
    }

    // MARK: a read

    func scan(by scanner: any PenScanning) async -> Result<PenRead, PenScanEnd> {
        guard let copy = await copy() else { return .failure(.other) }
        reading = copy
        let pens = copy.pens
        let result = await scanner.scan { line in
            nonisolated(unsafe) let line = line
            return pens.wait { $0.read(line) }
        }
        if case .failure = result { drop() }
        return result
    }

    func matches(_ pen: Pen) async -> PenRead {
        guard let reading, let readAt = pen.readAt else { return PenRead(end: .lost) }
        return await reading.pens.ask { $0.matches(pen.serial, readAt: readAt) }
    }

    func doesNotMatch(_ pen: Pen) async -> PenTrouble? {
        guard let reading else { return .changed }
        guard await reading.pens.ask({ $0.doesNotMatch(pen.serial) }) else { return .changed }
        return await save(PenChoices())
    }

    func save(_ choices: PenChoices) async -> PenTrouble? {
        guard let reading else { return .changed }
        let isDone = await reading.pens.ask { pens in
            let read = pens.again()
            guard let pen = read.pen else { return false }
            if read.isNew {
                // its insulin was asked about, and nothing of it is logged as one that nobody chose
                guard let kind = choices.kind, kind == pen.kind || pens.set(pen.serial, kind: kind) else {
                    return false
                }
            }
            if choices.takesOffer, read.offer != nil, !pens.takeOffer() { return false }
            for question in read.questions {
                if let answer = choices.answers[question.id], !pens.answer(question, answer) { return false }
            }
            if let primed = choices.waiting, !read.waiting.isEmpty {
                return pens.log(pen.serial, read.waiting, primed: primed, into: nil)
            }
            return true
        }
        // what was answered is in the copy now: a second try begins with another scan
        defer { drop() }
        guard isDone else { return .changed }
        // carbs come with a dose that is logged: without one the page showed another log
        guard let changes = await reading.pens.ask({ $0.changes }) else { return choices.carbs == nil ? nil : .changed }
        return await store(changes, carbs: choices.carbs, over: reading)
    }

    func choose(_ kind: Treatment.Kind, for pen: Pen) async -> PenRead? {
        guard let reading, await reading.pens.ask({ $0.set(pen.serial, kind: kind) }) else { return nil }
        return await reading.pens.ask { $0.again() }
    }

    func drop() {
        guard reading != nil else { return }
        reading = nil
        lookAgain()
    }

    // MARK: what is known

    func answer(_ question: PenQuestion, _ answer: PenAnswer) async -> PenTrouble? {
        await change { $0.answer(question, answer) }
    }

    func sessions(_ serial: String) async -> [PenSession] {
        guard let copy = await copy() else { return [] }
        return await copy.pens.ask { $0.sessions(serial) }
    }

    func entry(_ id: String) async -> PenEntry? {
        guard let copy = await copy() else { return nil }
        return await copy.pens.ask { $0.entry(id) }
    }

    func replaces(_ session: PenSession) async -> PenTyped? {
        guard let copy = await copy() else { return nil }
        return await copy.pens.ask { $0.replaces(session.serial, at: session.t, units: session.units) }
    }

    func log(_ session: PenSession, primed: Set<String>) async -> PenTrouble? {
        await change { $0.log(session.serial, session.doses, primed: primed, into: session.joins?.id) }
    }

    func correct(_ entry: PenEntry, primed: Set<String>) async -> PenTrouble? {
        await change { $0.correct(entry, primed: primed) }
    }

    func rename(_ serial: String, _ name: String) async -> PenTrouble? { await change { $0.rename(serial, name) } }
    func set(_ serial: String, kind: Treatment.Kind) async -> PenTrouble? {
        await change { $0.set(serial, kind: kind) }
    }
    func set(_ serial: String, look: PenLook) async -> PenTrouble? { await change { $0.set(serial, look: look) } }
    func forget(_ serial: String) async -> PenTrouble? { await change { $0.forget(serial) } }
    func checkAgain(_ serial: String) async -> PenTrouble? { await change { $0.checkAgain(serial) } }
    func undoBig(_ serial: String) async -> PenTrouble? {
        await change { if case .success = $0.undoBig(serial) { true } else { false } }
    }

    /// For doses read from now on.
    func set(_ settings: PenSettings) async -> PenTrouble? {
        do { try await file.save(settings) } catch { return .notStored }
        door.settings = settings
        return nil
    }

    // MARK: for others

    /// Until when an entry isn't sent to a site or a clinic: a dose that still joins the injection would go up as a change right after it.
    func isOpen(_ entry: Treatment) -> Bool {
        guard entry.fromPen, let last = entry.pd?.map(\.t).max() else { return false }
        return hub.clock.now.timeIntervalSince1970 < TimeInterval(last) + door.settings.cluster * 60
    }
}
