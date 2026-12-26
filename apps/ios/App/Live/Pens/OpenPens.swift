// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A copy of the pens' record and of the log's insulin, with Android's rules over it (`KotlinPens`). What is read and answered changes only the
/// copy, until `changes` is written. One question at a time, never on the main thread; `read` waits for the pen.
nonisolated protocol OpenPens: AnyObject {
    func read(_ line: any PenLine) -> PenRead
    /// What the read shows after something in it was answered.
    func again() -> PenRead
    /// The untested pen's display shows the newest dose of the read made at `readAt`.
    func matches(_ serial: String, readAt: Int64) -> PenRead
    func doesNotMatch(_ serial: String) -> Bool
    func takeOffer() -> Bool
    func answer(_ question: PenQuestion, _ answer: PenAnswer) -> Bool

    /// Small doses whose wait is over are asked about from here on.
    func now() -> PensNow
    func sessions(_ serial: String) -> [PenSession]
    func entry(_ id: String) -> PenEntry?
    /// The typed entry that logging `units` at `t` would replace, if it is just one.
    func replaces(_ serial: String, at t: Int64, units: Double) -> PenTyped?

    func rename(_ serial: String, _ name: String) -> Bool
    func set(_ serial: String, kind: Treatment.Kind) -> Bool
    func set(_ serial: String, look: PenLook) -> Bool
    func forget(_ serial: String) -> Bool
    func checkAgain(_ serial: String) -> Bool
    /// The last big read taken back; `changed` = an entry of it was changed since, and nothing is.
    func undoBig(_ serial: String) -> Result<Void, PenTrouble>
    /// Doses of a session that isn't logged; `into`: the entry they belong to.
    func log(_ serial: String, _ doses: [PenDose], primed: Set<String>, into: String?) -> Bool
    /// `entry`'s doses again: these are priming. All of them = it leaves the log.
    func correct(_ entry: PenEntry, primed: Set<String>) -> Bool

    /// nil = nothing changed.
    var changes: PenChanges? { get }
}

/// The pen held to the iPhone: a command and its answer with the two status bytes, in hex; nil = it is gone.
nonisolated protocol PenLine: AnyObject {
    func send(_ command: String) -> String?
    /// It is a pen.
    func answered()
    /// How much of its doses has come, 0 to 1.
    func came(_ share: Double)
}

/// iOS's sheet for a scan (`PenTagReader`), or a test's. `read` is done with every touch until one brings a whole read.
protocol PenScanning: AnyObject {
    func scan(_ read: @escaping @Sendable (any PenLine) -> PenRead) async -> Result<PenRead, PenScanEnd>
}

/// An open copy on a thread of its own: reading a pen waits for it, and years of doses take a moment.
nonisolated final class PenThread: @unchecked Sendable {
    private let pens: any OpenPens
    private let queue = DispatchQueue(label: "app.mauri.sukrara.pens", qos: .userInitiated)

    /// `open` is called there too.
    init(_ pens: any OpenPens) { self.pens = pens }

    func ask<T: Sendable>(_ question: @escaping @Sendable (any OpenPens) -> T) async -> T {
        await withCheckedContinuation { done in
            queue.async { [pens] in done.resume(returning: question(pens)) }
        }
    }

    /// For who waits on a thread of its own already.
    func wait<T: Sendable>(_ question: @escaping @Sendable (any OpenPens) -> T) -> T { queue.sync { question(pens) } }
}
