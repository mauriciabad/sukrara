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
/// it are written together, and another person's log knows nothing of these pens. No rule about a dose is here: `OpenPens` has Android's.
final class PensPart: HubPart, PensAsks {
    /// An open copy: the stored record, the log's insulin, the settings.
    typealias Open = @Sendable (String?, [Treatment], PenSettings) -> any OpenPens

    private unowned let hub: LiveLogic
    private let door: PensDoor
    private let file: JSONFileStore<PenSettings>
    /// nil = this build is without Android's rules. A test's own.
    var open: Open?

    /// The read whose page is open.
    private var reading: (pens: PenThread, history: String)?
    private var look: Task<Void, Never>?
    private var wake: Task<Void, Never>?

    init(_ hub: LiveLogic, _ door: PensDoor) {
        (self.hub, self.door) = (hub, door)
        file = hub.files.store("pens", hub.clock)
        #if canImport(SukraraKotlin)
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
        look = Task { [weak self] in
            // not while a read is open: what it began with must still be there when it is saved
            guard let self, reading == nil, !Task.isCancelled else { return }
            guard block == nil, let copy = copy() else {
                (door.pens, door.questions) = ([], [])
                return
            }
            // nobody has a pen: nothing to work out
            guard hub.history?.files.log.pens != nil else {
                (door.pens, door.questions) = ([], [])
                return
            }
            let now = await copy.pens.ask { $0.now() }
            // small doses whose wait was over are asked about: that is kept, else they would be asked about anew each time
            if let changes = await copy.pens.ask({ $0.changes }), !Task.isCancelled, reading == nil {
                _ = await store(changes, in: copy.history)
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

    private func copy() -> (pens: PenThread, history: String)? {
        guard let open, let history = hub.history else { return nil }
        let log = history.files.log
        // a pen entry that was deleted keeps its doses: the rules know them by it
        let insulin = log.own.entries.values.filter { $0.k == .rapid || $0.k == .long || $0.fromPen }
        return (PenThread(open(log.pens, Array(insulin), door.settings)), history.id)
    }

    /// The record and its entries in one write, and only over what they were made from. `carbs`: of the same meal, in that write too, so that
    /// nobody is left with a dose in the log and its carbs lost.
    private func store(_ changes: PenChanges, carbs: PenChoices.Carbs? = nil, in history: String) async -> PenTrouble? {
        await hub.line.answer(.notStored) { [weak self] in
            guard let self, let open = hub.history, open.id == history, block == nil else { return .notAllowed }
            let kept = open.files.log
            guard kept.pens == changes.was,
                changes.entries.allSatisfy({ kept.own.entries[$0.id]?.u == changes.versions[$0.id] })
            else { return .changed }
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
        guard block == nil, let copy = copy() else { return .notAllowed }
        guard await copy.pens.ask(work) else { return .changed }
        guard let changes = await copy.pens.ask({ $0.changes }) else { return nil }
        let trouble = await store(changes, in: copy.history)
        lookAgain()
        await settled()
        return trouble
    }

    // MARK: a read

    func scan(by scanner: any PenScanning) async -> Result<PenRead, PenScanEnd> {
        guard block == nil, let copy = copy() else { return .failure(.other) }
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
            if read.isFirst, let kind = choices.kind, kind != pen.kind, !pens.set(pen.serial, kind: kind) {
                return false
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
        return await store(changes, carbs: choices.carbs, in: reading.history)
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
        guard let copy = copy() else { return [] }
        return await copy.pens.ask { $0.sessions(serial) }
    }

    func entry(_ id: String) async -> PenEntry? {
        guard let copy = copy() else { return nil }
        return await copy.pens.ask { $0.entry(id) }
    }

    func replaces(_ session: PenSession) async -> PenTyped? {
        guard let copy = copy() else { return nil }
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
