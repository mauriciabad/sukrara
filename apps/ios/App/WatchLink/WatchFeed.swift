// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// Which way the next message goes to the watch, and whether there is one to send. Pure: `WatchLink` asks iOS and does it.
nonisolated struct WatchFeed: Sendable {
    /// What the watch shows, but for the reading: when one of it changes, that is news.
    struct Stand: Equatable, Sendable {
        /// How many of the ranges' edges the newest reading is past; nil = none.
        var range: Int?
        var alerts: Set<AlertKind> = []
        /// What the pill says: what is asked for, what is muted and until when.
        var status = AlertStatus.none
        var logged: String?
        /// Whose glucose, in which unit: at once, not the next time.
        var whose = ""
        /// Whether something can be logged, and in whose log.
        var log = ""
        /// How the alerts stand, whenever it was said.
        var bell: WatchBell?
        /// The first page chosen on this iPhone: a watch that is away has it as soon as it is back.
        var opensOn: WatchOpensOn?
    }

    /// How the watch stands, as iOS says it.
    struct Link: Equatable, Sendable {
        /// The watch app is open and near.
        var isInFront = false
        /// One of our complications is on the face in use.
        var isOnFace = false
        /// The sure updates left today.
        var left = 0
    }

    enum Way: Hashable, Sendable {
        /// At once, to the open app.
        case message
        /// One of the 50 a day.
        case face
        /// When iOS likes; only the newest waits.
        case queue
    }

    static let queueEvery: TimeInterval = 300

    private(set) var pace = WatchPace()
    private var stand: Stand?
    private var reading: TimeInterval?
    /// What the open app was told last.
    private var told: (stand: Stand, reading: TimeInterval?)?
    private var queued: Date?

    /// The ways for what stands now; empty = the watch has it already, or it can wait.
    mutating func ways(
        _ new: Stand, reading newest: TimeInterval?, _ link: Link, now: Date, night: (from: Int, to: Int),
        calendar: Calendar = .current
    ) -> Set<Way> {
        var ways: Set<Way> = []
        if link.isInFront, told?.stand != new || told?.reading != newest {
            ways.insert(.message)
            told = (new, newest)
        }
        let reason: WatchPace.Reason? =
            if stand?.alerts ?? [] != new.alerts {
                .alert
            } else if stand != new {
                .change
            } else {
                newest != reading ? .even : nil
            }
        guard let reason else { return ways }
        if link.isOnFace, pace.isDue(reason, left: link.left, now: now, night: night, calendar: calendar) {
            ways.insert(.face)
            pace.sent(at: now)
        } else if reason > .even
            || queued.map({ now.timeIntervalSince($0) >= Self.queueEvery - 30 || $0 > now }) ?? true
        {
            ways.insert(.queue)
        } else {
            // neither yet: the next reading asks again
            return ways
        }
        (stand, reading, queued) = (new, newest, now)
        return ways
    }

    /// The watch asked, and has now what stands.
    mutating func answered(_ new: Stand, reading newest: TimeInterval?) { told = (new, newest) }
}

extension WatchFeed.Stand {
    nonisolated init(_ card: WidgetSnapshot?, alerts: AlertFacts) {
        guard let card else { return }
        let b = card.config.bands
        range = card.data.latest.map { r in
            [b.veryLow, b.low - 1, b.high - 1, b.veryHigh - 1, b.extremelyHigh - 1].filter { r.sgv > $0 }.count
        }
        self.alerts = Set(alerts.active.map(\.kind))
        status = card.data.alerts.status
        logged = card.data.marks.max { $0.t < $1.t }.map { "\($0.id) \($0.a) \($0.t)" }
        whose = "\(card.name ?? "") \(card.unit)"
    }
}
