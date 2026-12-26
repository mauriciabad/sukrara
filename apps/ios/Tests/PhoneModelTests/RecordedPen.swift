// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting

@testable import PhoneModel

/// A pen held to the iPhone: the recorded exchange of Android's tests (`Transcripts.kt`: 3u injected 66 s before the read, 2u long before), played by
/// an NFC Forum Type 4 tag as Android's `FakePen` is. `failsAfter`: that many commands, then it is gone.
nonisolated final class RecordedPen: PenLine, @unchecked Sendable {
    static let serial = "EGDO2U"

    private let words: [String: [UInt8]]
    private var answers: [[UInt8]]
    private let failsAfter: Int
    private(set) var commands = 0
    private var next = 0
    private var sequence = 0
    private var selected: [UInt8] = []
    private var file = [UInt8](repeating: 0, count: 1024)
    private let container: [UInt8] = [0, 15, 0x20, 0, 0xff, 0, 0xff, 4, 6, 0xe1, 4, 4, 0, 0, 0]

    init(failsAfter: Int = .max) throws {
        words = try Self.transcripts()
        self.failsAfter = failsAfter
        answers = ["C_REPORT", "", "D_INFO", "S_INFO", "T_XFER_OK", "SEG_DATA_3", "RLRQ"].map { [words] in
            words[$0] ?? []
        }
        load(words["A_REQUEST"]!)
    }

    private static func transcripts() throws -> [String: [UInt8]] {
        let android = Contracts.url("pens/pens.json").deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().appending(
                path: "apps/android/pen/src/test/kotlin/app/mauri/sukrara/pen/opennov")
        let text = try String(contentsOf: android.appending(path: "Transcripts.kt"), encoding: .utf8)
        var words: [String: [UInt8]] = [:]
        for part in text.components(separatedBy: "const val ").dropFirst() {
            let name = String(part.prefix { $0 != " " })
            let code = part.components(separatedBy: "/**")[0]
            let hex = code.split(separator: "\"", omittingEmptySubsequences: false).enumerated().filter {
                $0.offset % 2 == 1
            }
            words[name] = Data(hexDigits: hex.map(\.element).joined().filter { !$0.isWhitespace }).map(Array.init)
        }
        return words
    }

    /// The pen's next message, as an NDEF record of the type PHD.
    private func load(_ inner: [UInt8]) {
        let record: [UInt8] = [0xd1, 3, UInt8(inner.count + 1)] + Array("PHD".utf8) + [UInt8(sequence) | 0x80] + inner
        sequence = (sequence + 2) & 15
        file = [UInt8](repeating: 0, count: 1024)
        file.replaceSubrange(0..<2, with: [UInt8(record.count >> 8), UInt8(record.count & 0xff)])
        file.replaceSubrange(2..<(2 + record.count), with: record)
    }

    func send(_ command: String) -> String? {
        commands += 1
        guard commands <= failsAfter, let c = Data(hexDigits: command).map(Array.init) else { return nil }
        let at = Int(c[2]) << 8 | Int(c[3]), length = Int(c[4])
        let answer: [UInt8]
        switch c[1] {
        case 0xa4:
            selected = Array(c[5..<(5 + length)])
            answer = []
        case 0xb0: answer = Array((selected == [0xe1, 3] ? container : file)[at..<(at + length)])
        case 0xd6:
            file.replaceSubrange(at..<(at + length), with: c[5..<(5 + length)])
            let size = Int(file[0]) << 8 | Int(file[1])
            if at == 0, size > 0 { received(Array(file[2..<(2 + size)])) }
            answer = []
        default: return "6D00"
        }
        return (answer + [0x90, 0]).map { String(format: "%02X", $0) }.joined()
    }

    private func received(_ message: [UInt8]) {
        // the ack of the pen's last record
        if message == [0xd0, 0, 0] { return }
        let inner = message.dropFirst(7)
        if inner.first == 0xe4 { return load(words["RLRE"]!) }
        defer { next += 1 }
        load(next < answers.count ? answers[next] : [])
    }

    func answered() {}
    func came(_ share: Double) {}
}

/// iOS's sheet with that pen held to it once.
final class HandScanner: PenScanning {
    let pen: RecordedPen
    init(_ pen: RecordedPen) { self.pen = pen }

    func scan(_ read: @escaping @Sendable (any PenLine) -> PenRead) async -> Result<PenRead, PenScanEnd> {
        let pen = pen
        let now = await Task.detached { read(pen) }.value
        return switch now.end {
        case .read: .success(now)
        case .notAPen: .failure(.notAPen)
        case .lost, .brokeOff: .failure(.brokeOff)
        }
    }
}

/// What a scan brings, written down: for the hub alone, without Android's rules. Of those only what the hub needs: a dose typed near the pen's
/// is the same one.
nonisolated final class WrittenPens: OpenPens, @unchecked Sendable {
    private let kept: String?
    private var dose: Treatment
    private let insulin: [String: Treatment]
    private var corrected: Treatment?
    private var kind: Treatment.Kind
    /// It asks which insulin is in it.
    private let isNew: Bool

    init(_ kept: String?, _ dose: Treatment, _ insulin: [Treatment], isNew: Bool = false) {
        (self.kept, self.dose, self.isNew, kind) = (kept, dose, isNew && kept == nil, dose.k)
        self.insulin = Dictionary(uniqueKeysWithValues: insulin.map { ($0.id, $0) })
        let typed = insulin.first {
            !$0.del && !$0.fromPen && $0.k == dose.k && $0.a == dose.a && abs($0.t - dose.t) <= 45 * 60
        }
        if let typed { (self.dose.id, self.dose.u) = (typed.id, max(dose.u, typed.u + 1)) }
    }

    private var pen: Pen { Pen(serial: "P", name: "Pen", model: "Pen", kind: kind, since: 0, lastScan: 0) }

    func read(_ line: any PenLine) -> PenRead { again() }
    func again() -> PenRead { PenRead(end: .read, pen: pen, isFirst: isNew) }
    func matches(_ serial: String, readAt: Int64) -> PenRead { again() }
    func doesNotMatch(_ serial: String) -> Bool { true }
    func takeOffer() -> Bool { true }
    func answer(_ question: PenQuestion, _ answer: PenAnswer) -> Bool { true }
    func now() -> PensNow { PensNow(pens: kept == nil ? [] : [pen]) }
    func sessions(_ serial: String) -> [PenSession] { [] }
    func entry(_ id: String) -> PenEntry? {
        guard let one = insulin[id], one.fromPen else { return nil }
        return PenEntry(
            id: id, pen: "Pen", kind: one.k, units: one.a, primed: 0, t: one.t, note: one.n, doses: [], version: one.u)
    }
    func replaces(_ serial: String, at t: Int64, units: Double) -> PenTyped? { nil }
    func rename(_ serial: String, _ name: String) -> Bool { true }
    func set(_ serial: String, kind: Treatment.Kind) -> Bool {
        (self.kind, dose.k) = (kind, kind)
        return true
    }
    func set(_ serial: String, look: PenLook) -> Bool { true }
    func forget(_ serial: String) -> Bool { true }
    func checkAgain(_ serial: String) -> Bool { true }
    func undoBig(_ serial: String) -> Result<Void, PenTrouble> { .success(()) }
    func log(_ serial: String, _ doses: [PenDose], primed: Set<String>, into: String?) -> Bool { true }
    /// Half of it was priming.
    func correct(_ entry: PenEntry, primed: Set<String>) -> Bool {
        guard var one = insulin[entry.id], one.u == entry.version else { return false }
        (one.a, one.u) = (one.a / 2, one.u + 1)
        corrected = one
        return true
    }
    /// The dose is new when nothing was kept.
    var changes: PenChanges? {
        if let corrected { return PenChanges(ledger: "corrected", entries: [corrected]) }
        return kept == nil ? PenChanges(ledger: "known", entries: [dose]) : nil
    }
}
