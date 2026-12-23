// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How Sukrara for Mac ended, as the kernel says it.
public enum AppEnd: Equatable, Sendable {
    /// Quit: the menu, a log out, a restart of the Mac, an update.
    case quit
    /// Ended from outside without Sukrara's own quit: *Force Quit*, `kill`. Someone wanted it closed.
    case closed
    /// Its own fault, or macOS ended it (no memory left, its files replaced while it ran): nobody asked for it.
    case fault

    /// - Parameters:
    ///   - status: the process's exit status, as `wait` gives it.
    ///   - saidQuit: Sukrara said it was quitting (whatever happens after that is part of quitting).
    ///   - byMacOS: macOS ended it (`AppStop.macOS`), with the signal *Force Quit* uses.
    public init(status: Int32, saidQuit: Bool, byMacOS: Bool = false) {
        let signal = status & 0x7f
        self =
            if saidQuit || status == 0 {
                .quit
            } else if [SIGTERM, SIGKILL, SIGINT, SIGHUP, SIGQUIT].contains(signal) && !byMacOS {
                .closed
            } else {
                .fault
            }
    }
}

/// THE decision of what happens after Sukrara for Mac ended (#321): start it again, how soon, or stop trying and say
/// so. Pure; `SukraraRestart` (the helper that outlives the app) does what it says.
public enum RestartRule {
    public enum Step: Equatable, Sendable {
        /// Nothing to do: it was closed on purpose.
        case stay
        case restart(after: TimeInterval)
        /// It stopped too many times in a row: say that nobody is monitoring, and leave it to the person.
        case giveUp
    }

    /// How long to wait before each start in a row. The first comes at once (a second, so that macOS has let the old
    /// process go), the last after a network or a service that caused it has had time to change.
    public static let waits: [TimeInterval] = [1, 10, 60, 300]

    /// A run this long worked: what stops it afterwards is a new problem, not the same loop.
    public static let worked: TimeInterval = 600

    /// - Parameters:
    ///   - before: how many times in a row it had stopped before this run (0 = the person opened it).
    ///   - ran: how long this run lasted.
    /// - Returns: the step, and how many times in a row it has stopped now.
    public static func next(after end: AppEnd, before: Int, ran: TimeInterval) -> (step: Step, inARow: Int) {
        guard end == .fault else { return (.stay, 0) }
        let inARow = (ran >= worked ? 0 : max(0, before)) + 1
        return (inARow <= waits.count ? .restart(after: waits[inARow - 1]) : .giveUp, inARow)
    }
}

/// What the helper writes down when Sukrara ended without quitting, for the next start.
public struct AppStop: Codable, Equatable, Sendable {
    /// When it ended.
    public var at: Date
    /// When the first stop of this row was (`at` for a first one).
    public var first: Date
    /// How many in a row; 0 = closed from outside.
    public var inARow: Int
    /// What the kernel said: "signal 5", "exit 1", "memory", "signature".
    public var reason: String
    /// The helper starts it again: the next run goes on counting.
    public var restarts: Bool

    public init(at: Date, first: Date, inARow: Int, reason: String, restarts: Bool) {
        self.at = at
        self.first = first
        self.inARow = inARow
        self.reason = reason
        self.restarts = restarts
    }

    public var isFault: Bool { inARow > 0 }

    /// Why macOS itself ended it, from the bits the kernel adds to the exit status (`NOTE_EXIT_DETAIL`); nil = it didn't.
    public static func macOS(_ detail: Int32) -> String? {
        if detail & NOTE_EXIT_MEMORY != 0 { return "memory" }
        return detail & (NOTE_EXIT_CSERROR | NOTE_EXIT_DECRYPTFAIL) != 0 ? "signature" : nil
    }

    public static func reason(status: Int32) -> String {
        let signal = status & 0x7f
        return signal != 0 ? "signal \(signal)" : "exit \(status >> 8 & 0xff)"
    }
}

/// What the helper needs to know, given to it at its start.
public struct RestartOrder: Codable, Equatable, Sendable {
    public var pid: Int32
    public var app: URL
    public var bundleID: String
    /// Where it writes `AppStop` (`StopFiles`).
    public var directory: URL
    /// How many times in a row Sukrara had stopped before this run, and when the first was.
    public var inARow: Int
    public var first: Date?
    /// What it says when it gives up, in the app's language.
    public var words: Words

    public struct Words: Codable, Equatable, Sendable {
        /// After the last try; and when macOS couldn't open Sukrara.
        public var title, text, cannotOpenTitle, cannotOpenText: String
        public var open, close: String

        public init(
            title: String, text: String, cannotOpenTitle: String, cannotOpenText: String, open: String, close: String
        ) {
            self.title = title
            self.text = text
            self.cannotOpenTitle = cannotOpenTitle
            self.cannotOpenText = cannotOpenText
            self.open = open
            self.close = close
        }
    }

    public init(
        pid: Int32, app: URL, bundleID: String, directory: URL, inARow: Int, first: Date?, words: Words
    ) {
        self.pid = pid
        self.app = app
        self.bundleID = bundleID
        self.directory = directory
        self.inARow = inARow
        self.first = first
        self.words = words
    }

    /// The byte Sukrara sends the helper when it quits.
    public static let quitting = UInt8(ascii: "q")
}
