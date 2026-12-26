// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What was pressed on the watch and is for the iPhone to do: treatments, and the answers to its alerts. Each has an id of its own,
/// made at the press, and the iPhone does each one once, however often and on whichever way it comes (`WatchDesk`).
///
/// A new sort of act is a case of `What`, what the iPhone does for it (`WatchDesk.perform`), and `lasts` when it may not come late.
nonisolated struct WatchAct: Codable, Equatable, Identifiable, Sendable {
    /// A treatment as the watch knows one.
    struct Entry: Codable, Hashable, Sendable {
        var k: Treatment.Kind
        var a: Double
        /// Epoch s, by the iPhone's clock.
        var t: Int64

        init(k: Treatment.Kind, a: Double, t: Int64) { (self.k, self.a, self.t) = (k, a, t) }
        init(_ entry: Treatment) { self.init(k: entry.k, a: entry.a, t: entry.t) }
    }

    /// A pen's dose that the person was asked about, as large as it was then.
    struct PenDose: Codable, Hashable, Sendable {
        var id: String
        var a: Double
        var t: Int64
    }

    enum What: Codable, Hashable, Sendable {
        /// A new treatment, with the act's id as its own. `pens`: those of a pen that the person knows of, and logs it all the same.
        case log(Entry, pens: [PenDose] = [])
        /// An entry of the log, as the person saw it (`was`) and as it is to be.
        case edit(String, was: Entry, to: Entry)
        case delete(String, was: Entry)
        /// Takes an act back by its id. One that hasn't come yet is never done.
        case undo(String)
        /// *Mute*, counted from the press. 0 min = until it is turned off, only for all of them.
        case mute(Side, minutes: Int)
        case unmute(Side)
        case repeatLess(Side)
        case repeatAsUsual(Side)
        /// An alert was opened on the wrist, or answered with a treatment: the iPhone's alarm for it falls silent, and nothing else
        /// changes. It repeats as ever.
        case heard(Side)

        /// The alerts it is about; nil = it is about the log.
        var side: Side? {
            switch self {
            case .log, .edit, .delete, .undo: nil
            case .mute(let side, _), .unmute(let side), .repeatLess(let side), .repeatAsUsual(let side),
                .heard(let side):
                side
            }
        }
        /// Two of these about the same alerts: the later one is what holds.
        fileprivate var topic: Int? {
            switch self {
            case .log, .edit, .delete, .undo: nil
            case .mute, .unmute: 0
            case .repeatLess, .repeatAsUsual: 1
            case .heard: 2
            }
        }
        /// The alerts ring less with it.
        var isQuieter: Bool {
            switch self {
            case .mute, .repeatLess: true
            default: false
            }
        }
        func replaces(_ old: What) -> Bool { topic != nil && topic == old.topic && side == old.side }
    }

    /// The alerts an answer is about: a side, by the names of the rules (`AlertSide`), or all of them.
    enum Side: String, Codable, CaseIterable, Sendable {
        case low, high
        case fallingFast = "falling_fast"
        case risingFast = "rising_fast"
        case noData = "no_data"
        case all
    }

    /// UUID v4, lowercase.
    var id = UUID().uuidString.lowercased()
    /// When it was pressed, by the iPhone's clock.
    var at: TimeInterval
    /// Whose log it was about (`WatchLogging.whose`).
    var whose: String?
    var what: What

    /// How long after the press the iPhone may still do it (s); nil = always. A dose stays true for ever; a mute doesn't.
    var lasts: TimeInterval? {
        switch what {
        case .log, .edit, .delete, .undo: nil
        case .mute, .unmute, .repeatLess, .repeatAsUsual: Self.answers
        // a later alarm is another one, which nobody has heard
        case .heard: 60
        }
    }
    /// Whoever pressed *Mute* and heard the alert ring on has looked elsewhere since: hours later a new low would be mute.
    static let answers: TimeInterval = 600
}

/// The acts that wait on the watch, as they go to the iPhone.
nonisolated struct WatchParcel: Codable, Equatable, Sendable {
    /// How WatchConnectivity carries it: one key, and the version's byte before the JSON, as the iPhone's own message.
    static let key = "acts"

    /// When this try left, by the iPhone's clock as far as the watch knows it.
    var sent: TimeInterval
    var acts: [WatchAct]

    func packed() throws -> Data { try WatchBytes.pack(self) }
}

/// The iPhone's answer to a parcel.
nonisolated struct WatchSaid: Codable, Equatable, Sendable {
    static let key = "said"

    /// The iPhone's clock.
    var now: TimeInterval
    /// The watch's clock goes otherwise: nothing was done, and it comes again with the right time.
    var isOtherTime = false
    var words: [Word] = []

    struct Word: Codable, Equatable, Sendable {
        /// The act's.
        var id: String
        var outcome: Outcome
    }

    enum Outcome: Codable, Equatable, Sendable {
        /// It is in the log, as `Entry`. `isSent`: another phone keeps the log, and hasn't said that it has it.
        case saved(WatchAct.Entry, isSent: Bool, quiet: Quiet?)
        /// Changed, deleted or taken back, as asked.
        case done
        /// An answer to an alert is done, and this holds now.
        case alerts(WatchBell)
        /// It was taken back, or deleted since: it is in no log and never will be.
        case gone
        /// Nothing saved yet: these doses of a pen could be the same one.
        case pens([WatchAct.PenDose])
        /// Nothing was done.
        case refused(Refusal)
        /// Not yet: the watch keeps it and asks again.
        case later
    }

    enum Refusal: Codable, Equatable, Sendable {
        /// The iPhone shows another person's log by now.
        case otherLog
        /// They don't let this iPhone add or change treatments.
        case notAllowed(name: String?)
        /// No sensor and no source is chosen.
        case noSource
        /// An amount or a time that can't be.
        case notPossible
        /// The entry is another one by now, or these alerts were answered on the iPhone since.
        case changed
        /// It came too late to be done (`WatchAct.lasts`).
        case tooLate
        /// The place that keeps the log said no.
        case failed

        /// Of an answer to an alert: whether pressing it once more can help. Another person's alerts are never answered in its place.
        var canTryAgain: Bool { self != .otherLog }
    }

    /// Until when a treatment mutes each side, by the iPhone's rules.
    struct Quiet: Codable, Equatable, Sendable {
        var highs: TimeInterval?
        var lows: TimeInterval?
    }

    func packed() throws -> Data { try WatchBytes.pack(self) }
}

/// Both ways alike: the version's byte, which never moves, then JSON.
nonisolated enum WatchBytes {
    enum Read<Value: Sendable>: Sendable {
        case value(Value)
        case other(version: Int)
        case unreadable
    }

    static func pack(_ value: some Encodable) throws -> Data {
        try Data([UInt8(WatchMessage.version)]) + JSONEncoder().encode(value)
    }

    static func read<Value: Decodable & Sendable>(_ data: Data, as type: Value.Type = Value.self) -> Read<Value> {
        guard let first = data.first else { return .unreadable }
        guard first == UInt8(WatchMessage.version) else { return .other(version: Int(first)) }
        return (try? JSONDecoder().decode(type, from: data.dropFirst())).map(Read.value) ?? .unreadable
    }

    /// The answer to another version: only which one this is.
    static var version: Data { Data([UInt8(WatchMessage.version)]) }
}

/// What logging on the watch needs from the iPhone, in each message.
nonisolated struct WatchLogging: Codable, Equatable, Sendable {
    enum No: Codable, Equatable, Sendable {
        case notAllowed(name: String?)
        case noSource
    }

    struct Kind: Codable, Equatable, Sendable {
        var k: Treatment.Kind
        /// The newest one of the last 30 days.
        var last: WatchAct.Entry?
        /// Up to three amounts, those logged most often in these days, the smallest first.
        var usual: [Double] = []
    }

    /// Whose log it is: only to compare.
    var whose: String?
    /// Why nothing can be logged; nil = it can.
    var no: No?
    /// In the order in which they are offered.
    var kinds: [Kind] = []
    /// Carbs in one tap at a low: only one's own.
    var inOneTap = false
    /// How long *Undo* stands in their place (min).
    var oneTapMin = 15
    /// The entries of the day that can't be changed here.
    var fixed: [String] = []
}
