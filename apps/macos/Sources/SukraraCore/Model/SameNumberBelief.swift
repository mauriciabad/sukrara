// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Which number a source that can't date its glucose still shows (contracts/sources/dexcom-app/health.json `shown`).
public enum ShownNumber: String, Codable, Sendable {
    /// The last reading's, and it can be a steady glucose: no data waits.
    case steady
    /// The last reading's, and it can't be steady: LOW, HIGH, a slanted arrow.
    case old
    /// The newest one of unknown age.
    case held

    /// The wearer's status that says it (contracts/sources/status.json), nil = another one.
    public init?(status st: String) {
        switch st {
        case WearerStatus.sameNumber: self = .steady
        case WearerStatus.oldNumber: self = .old
        case WearerStatus.unsureNumber: self = .held
        default: return nil
        }
    }
}

/// How long this follower believes the wearer's phone that its Dexcom app still shows a number that brings no reading
/// (contracts/alerts/SPEC.md §1 "The same number", "A low that lasts", PROTOCOL-v2 "Source status"): a low's alert goes on
/// meanwhile, and with the last reading's number that can be a steady one no data only says so without sound, and the card
/// says *Same number since* instead of *No reading since*. From the newest status alone, whatever the *Upload interval*;
/// with any other status nothing is believed.
public struct SameNumberBelief: Equatable, Sendable {
    /// From the status's `created_at`: two heartbeats of 5 min and 2 min more, so one may be lost.
    public static let lasts: TimeInterval = 12 * 60
    /// The phone says it has a new number (`live`) and the reading isn't here yet: it comes with the next message.
    public static let readingDue: TimeInterval = 60

    /// Believed until then; nil = not.
    public private(set) var until: Date?
    /// Which number it is.
    public private(set) var shown = ShownNumber.steady
    /// Until when it can be a steady glucose: the card's words. nil = it can't, or nothing is believed.
    public var steadyUntil: Date? { shown == .steady ? until : nil }
    /// A status was heard: `until` is the phone's word, also when nil. Before, nothing is known (a relaunch).
    public var isKnown: Bool { status != nil }

    private var status: WearerStatus?
    /// The reading the number belongs to.
    private var reading: Date?

    public init() {}

    public func isBelieved(at t: Date) -> Bool { until.map { t < $0 } ?? false }

    /// The newest status and the newest reading's time, as known at `now` (every snapshot brings both again: the same
    /// status never moves the end).
    public mutating func hear(_ status: WearerStatus?, reading: Date?, now: Date) {
        guard let status else { return }
        let news = status.st != self.status?.st || status.at != self.status?.at
        self.status = status
        let said = Date(timeIntervalSince1970: TimeInterval(status.at))
        if let what = ShownNumber(status: status.st) { shown = what }
        switch status.st {
        case WearerStatus.sameNumber, WearerStatus.oldNumber, WearerStatus.unsureNumber:
            if let reading, reading > said {
                until = nil  // a newer reading came: it isn't that number any more
            } else if news {
                // never later than now: a clock ahead must not stretch it
                until = min(said, now).addingTimeInterval(Self.lasts)
            }
        case "live":
            if reading != self.reading {
                until = nil
            } else if news, let u = until {
                until = min(u, now.addingTimeInterval(Self.readingDue))
            }
        default: until = nil
        }
        self.reading = reading
    }
}
