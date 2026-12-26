// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin) && PENS_YES
    import Foundation
    import SukraraCore
    import SukraraKotlin

    /// `OpenPens` by Android's own reading and rules (Kotlin/sharing PenBook.kt).
    nonisolated final class KotlinPens: OpenPens {
        private let book: PenBook

        /// `kept`: the pens' record as it is stored. `insulin`: the log's, deleted entries too.
        init(
            kept: String?, insulin: [Treatment], settings: PenSettings, clock: @escaping @Sendable () -> Date,
            log: @escaping @Sendable (String) -> Void
        ) {
            let entries = (try? JSONEncoder().encode(insulin)).map { String(decoding: $0, as: UTF8.self) } ?? "[]"
            book = PenBook(
                kept: kept, entries: entries,
                limits: PenLimits(
                    primeBelow: settings.primeBelow, cluster: Int32(settings.cluster),
                    primeBefore: Int32(settings.primeBefore), pending: Int32(settings.pending),
                    match: Int32(settings.match), matchUnits: settings.matchUnits,
                    matchShare: Int32(settings.matchShare), offer: Int32(settings.offer)),
                clock: Ticking(clock), note: { log($0) })
        }

        private nonisolated final class Ticking: NSObject, PenClock {
            private let now: @Sendable () -> Date
            init(_ now: @escaping @Sendable () -> Date) { self.now = now }
            func ms() -> Int64 { Int64((now().timeIntervalSince1970 * 1000).rounded()) }
        }

        private nonisolated final class Wire: NSObject, PenWire {
            private let line: any PenLine
            init(_ line: any PenLine) { self.line = line }
            func send(command: String) -> String? { line.send(command) }
            func answered() { line.answered() }
            func came(share: Double) { line.came(share) }
        }

        private static func of<T: Decodable>(_ json: String?) -> T? {
            json.flatMap { try? JSONDecoder().decode(T.self, from: Data($0.utf8)) }
        }

        func read(_ line: any PenLine) -> PenRead { Self.of(book.read(wire: Wire(line))) ?? PenRead(end: .brokeOff) }
        func again() -> PenRead { Self.of(book.again()) ?? PenRead(end: .lost) }
        func matches(_ serial: String, readAt: Int64) -> PenRead {
            Self.of(book.matches(serial: serial, readAt: readAt)) ?? PenRead(end: .lost)
        }
        func doesNotMatch(_ serial: String) -> Bool { book.doesNotMatch(serial: serial) }
        func takeOffer() -> Bool { book.takeOffer() }

        func answer(_ question: PenQuestion, _ answer: PenAnswer) -> Bool {
            switch answer {
            case .primed(let keys): book.answer(question: question.id, keys: question.keys, primed: Array(keys))
            case .same(let entry): book.answer(question: question.id, keys: question.keys, entry: entry)
            }
        }

        func now() -> PensNow { Self.of(book.now()) ?? PensNow() }
        func sessions(_ serial: String) -> [PenSession] { Self.of(book.sessions(serial: serial)) ?? [] }
        func entry(_ id: String) -> PenEntry? { Self.of(book.entry(id: id)) }
        func replaces(_ serial: String, at t: Int64, units: Double) -> PenTyped? {
            Self.of(book.replaces(serial: serial, at: t, units: units))
        }

        func rename(_ serial: String, _ name: String) -> Bool { book.rename(serial: serial, name: name) }
        func set(_ serial: String, kind: Treatment.Kind) -> Bool { book.setKind(serial: serial, kind: kind.rawValue) }
        func set(_ serial: String, look: PenLook) -> Bool { book.setLook(serial: serial, look: look.rawValue) }
        func forget(_ serial: String) -> Bool { book.forget(serial: serial) }
        func checkAgain(_ serial: String) -> Bool { book.checkAgain(serial: serial) }
        func undoBig(_ serial: String) -> Result<Void, PenTrouble> {
            book.undoBig(serial: serial) == "done" ? .success(()) : .failure(.changed)
        }
        func log(_ serial: String, _ doses: [PenDose], primed: Set<String>, into: String?) -> Bool {
            book.logDoses(serial: serial, keys: doses.map(\.key), primed: Array(primed), into: into)
        }
        func correct(_ entry: PenEntry, primed: Set<String>) -> Bool {
            book.correct(id: entry.id, version: entry.version, primed: Array(primed))
        }

        var changes: PenChanges? { Self.of(book.changes) }
    }
#endif
