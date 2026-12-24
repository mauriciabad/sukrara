// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A glucose reading as the rules see it: when it was taken, mg/dL, its trend's rate in mg/dL/min (nil = no trend)
/// with its text `band` (the arrow the card shows), and `held`, the rate the fast alerts judge (contracts/trend: past
/// their threshold for 5 min; nil = can't tell).
public struct GlucoseSample: Codable, Equatable, Sendable, TrendSample {
    public var at: Date
    public var mgdl: Double
    public var rate: Double?
    public var band: Int?
    public var held: Double?

    public init(at: Date, mgdl: Double, rate: Double? = nil, band: Int? = nil, held: Double? = nil) {
        self.at = at
        self.mgdl = mgdl
        self.rate = rate
        self.band = band
        self.held = held
    }

    /// A reading as the rules see it: its trend's rate and held rate (`TrendRate.annotate` already ran).
    public init(_ r: Reading) {
        self.init(at: r.t, mgdl: Double(r.mgdl), rate: r.trend?.rate, band: r.trend?.band, held: r.trend?.held)
    }

    /// The sensor's LO (below what it measures): below every low threshold (SPEC §1).
    public var isLo: Bool { GlucoseRange.isLo(mgdl) }

    /// The sensor's HI (above what it measures): above every high threshold.
    public var isHi: Bool { GlucoseRange.isHi(mgdl) }
}

/// A logged treatment that can quiet alerts (deleted entries are never passed in).
public struct AlertTreatment: Hashable, Sendable {
    public var kind: TreatmentKind
    public var at: Date

    public init(kind: TreatmentKind, at: Date) {
        self.kind = kind
        self.at = at
    }
}

/// The current sensor's life (the live event's ss / se / sw): no `no_data` alert while it has ended or warms up. The
/// warm-up is the card's rule too (`SensorTiming`, contracts/sensor/life.json).
public struct SensorWindow: Codable, Equatable, Sendable {
    /// The warm-up state lasts until the first reading, at most this long past the warm-up's end.
    public static let warmupGrace = SensorTiming.warmupGrace

    /// What stands behind a sensor's end once it has passed (SPEC §1 "A source that must be asked").
    public enum Word: Codable, Equatable, Sendable {
        /// Whoever reads the sensor says so: nothing more is expected of it.
        case holds
        /// The source has to be asked, and last answered then (nil = not in this run): only that it still knows no other
        /// sensor keeps no data quiet, so its silence never passes for "no sensor".
        case asked(Date?)
    }

    public var start: Date
    public var end: Date
    public var warmupEnd: Date
    public var word: Word
    /// Another sensor is on, although nobody has said so: this end quiets nothing any more (`SensorEndedNotice.disproves`).
    public var disproved = false

    public init(start: Date, end: Date, warmupEnd: Date, word: Word = .holds) {
        self.start = start
        self.end = end
        self.warmupEnd = warmupEnd
        self.word = word
    }

    public func hasEnded(at t: Date) -> Bool { t >= end }

    /// Warming up: started, no reading of this sensor yet, and not more than the grace past the warm-up's end.
    public func isWarmingUp(at t: Date, latestReading: Date?) -> Bool {
        SensorTiming.warming(
            start: start.timeIntervalSince1970, warmupEnd: warmupEnd.timeIntervalSince1970,
            latest: latestReading?.timeIntervalSince1970, now: t.timeIntervalSince1970)
    }

    /// No reading is expected: the sensor has ended for sure, or is warming up.
    public func expectsNoReading(at t: Date, latestReading: Date?) -> Bool {
        (hasEnded(at: t) && word == .holds) || isWarmingUp(at: t, latestReading: latestReading)
    }

    /// A reading this long past the end (s) is another sensor's, which the source doesn't know of: none sends on for so long.
    public static let outlivedAfter: TimeInterval = 24 * 3600

    /// Its end is over as a reason for quiet: disproved, or the newest `reading` is another sensor's.
    public func isOutlived(by reading: Date?) -> Bool {
        disproved || reading.map { $0.timeIntervalSince(end) > Self.outlivedAfter } ?? false
    }

    /// The sensor has ended by its time, and that is the source's to confirm.
    func mustAsk(at t: Date) -> Bool { hasEnded(at: t) && word != .holds }

    /// When the source last said that it has ended (nil = not since its end).
    var saidEnded: Date? {
        guard case .asked(let at?) = word, at >= end else { return nil }
        return at
    }
}

/// What an alert can't be sure of, said in its words: only with a source that shows a glucose without saying when it was
/// measured (the Dexcom app's notification, SPEC §1 "The same number", "A number of unknown age", "A low that lasts").
public enum AlertDoubt: String, Codable, Sendable {
    /// No data waits: the source still shows the last reading's number. A silent notice, not the alarm.
    case sameNumber
    /// The firing's `reading` is a number of unknown age (its time is the post's), not a reading.
    case ageUnknown
    /// The firing's `reading`, a reading's number or one of unknown age, is over 15 min old and the source still shows it
    /// (SPEC §1 "A low that lasts"): said as an old number.
    case stillShown
}

/// One firing of an alert (SPEC §4 fields): `id` random per firing; a clear repeats the id of the firing it ends.
public struct AlertFiring: Codable, Equatable, Sendable {
    public var id: String
    public var kind: AlertKind
    public var at: Date
    /// The reading that triggered it (`no_data`: the last reading, may be nil).
    public var reading: GlucoseSample?
    /// The threshold that matched (mg/dL, mg/dL/min, or minutes for `no_data`).
    public var threshold: Double
    /// 1 for the first firing of the episode, 2… for the next ones.
    public var n: Int
    /// Answering treatments acknowledged in the headline: 0, 1, or 2 for two or more.
    public var treated: Int
    /// What its words say isn't known; nil = nothing (every other source).
    public var doubt: AlertDoubt?

    public init(
        id: String, kind: AlertKind, at: Date, reading: GlucoseSample?, threshold: Double, n: Int, treated: Int,
        doubt: AlertDoubt? = nil
    ) {
        self.id = id
        self.kind = kind
        self.at = at
        self.reading = reading
        self.threshold = threshold
        self.n = n
        self.treated = treated
        self.doubt = doubt
    }

    public var headline: String { kind.headline(treated: treated) }

    /// 16 lowercase hex characters (SPEC §4).
    static func newID(using rng: inout some RandomNumberGenerator) -> String {
        let v = UInt64.random(in: .min ... .max, using: &rng)
        let hex = String(v, radix: 16)
        return String(repeating: "0", count: 16 - hex.count) + hex
    }
}

/// The source still shows a number (SPEC §1 "The same number", "A low that lasts").
public struct SameNumber: Codable, Equatable, Sendable {
    /// Believed until then.
    public var until: Date
    /// The reading, or the held number, it is; nil = none known when the source said it.
    public var of: GlucoseSample?
    public var shown: ShownNumber

    public init(until: Date, of: GlucoseSample?, shown: ShownNumber = .steady) {
        self.until = until
        self.of = of
        self.shown = shown
    }
}

/// Why an episode is quiet now (the UI words it with `MuteCopy`).
public enum QuietReason: Codable, Equatable, Sendable {
    /// A treatment logged at `at` quiets it until `until`.
    case treatment(TreatmentKind, at: Date, until: Date)
    /// Falling back below the high threshold within the falling rule's window; no end of its own.
    case fallingBack(inMinutes: Int)
    /// Rising back into range within the rising rule's window (#193); no end of its own.
    case risingBack(inMinutes: Int)
    /// This device's Mute of the side.
    case sideMuted(until: Date)
    /// This device's Mute all (`muteAllForever` = until turned off).
    case allMuted(until: Date)
}
