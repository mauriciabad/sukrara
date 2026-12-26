// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How the iPhone's alerts stand, for the bell's page on the watch: what is up, what is muted and until when, and what can be done
/// about each. The iPhone says it, the watch decides nothing.
nonisolated struct WatchBell: Codable, Equatable, Sendable {
    /// When it was so, by the iPhone's clock: the newer one holds.
    var at: TimeInterval
    /// Whose alerts, as `WatchLogging.whose`.
    var whose: String?
    /// false = every alert is off on the iPhone, where they are turned on.
    var isOn = true
    /// All of them are muted.
    var all: Muted?
    /// Those with something up, muted or repeating less.
    var sides: [Side] = []
    /// The night's rules hold until then.
    var night: TimeInterval?
    /// The lengths of *Mute*, for one side and for all (min; 0 = until it is turned off).
    var lengths: [Int] = [15, 30, 60, 120]
    var allLengths: [Int] = [30, 60, 120, 240, 480, 0]

    enum Muted: Codable, Equatable, Sendable {
        case until(TimeInterval)
        case untilTurnedOff

        func isOver(at now: TimeInterval) -> Bool {
            if case .until(let end) = self { end <= now } else { false }
        }
    }

    struct Side: Codable, Equatable, Identifiable, Sendable {
        /// Why it is quiet.
        enum Why: Codable, Equatable, Sendable {
            case muted(until: TimeInterval)
            case afterCarbs(until: TimeInterval)
            case afterInsulin(until: TimeInterval)
            /// On its way back into range: it has no end of its own.
            case comingBack

            func isOver(at now: TimeInterval) -> Bool {
                switch self {
                case .muted(let end), .afterCarbs(let end), .afterInsulin(let end): end <= now
                case .comingBack: false
                }
            }
        }

        var side: WatchAct.Side
        /// The alert that is up, by its name in the rules (`AlertKind`), or the side's own.
        var kind: String
        /// It is up now.
        var isUp = false
        var quiet: Why?
        /// It repeats each so many minutes; 0 = it rings once.
        var every = 0
        /// *Repeat Less* holds.
        var isLess = false
        /// *Repeat Less* would change something.
        var canLess = false

        var id: WatchAct.Side { side }

        func isQuiet(at now: TimeInterval) -> Bool { quiet.map { !$0.isOver(at: now) } ?? false }
    }

    func side(_ side: WatchAct.Side) -> Side? { sides.first { $0.side == side } }
    func isAllMuted(at now: TimeInterval) -> Bool { all.map { !$0.isOver(at: now) } ?? false }

    /// Nothing of `side` rings now, or of all of them: what is said of an answer, however late that comes.
    func isMuted(_ side: WatchAct.Side, at now: TimeInterval) -> Bool {
        side == .all ? isAllMuted(at: now) : self.side(side)?.isQuiet(at: now) ?? false
    }

    /// Since when nobody has said more; nil = the iPhone is there, and it is so now.
    func asOf(isNear: Bool) -> TimeInterval? { isNear ? nil : at }

    /// The bell is struck through.
    func isAnyMuted(at now: TimeInterval) -> Bool {
        !isOn || isAllMuted(at: now) || sides.contains { $0.isQuiet(at: now) }
    }

    /// The same whenever it was said: news for the watch is only what differs otherwise.
    var stand: WatchBell {
        var s = self
        s.at = 0
        return s
    }
}
