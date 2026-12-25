// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A Nightscout site's glucose entries (`GET /api/v1/entries/sgv.json`, newest first) as readings
/// (contracts/sources/nightscout/entries.json): glucose entries only, time from `date`, `mills` or `dateString`, a
/// numeric or text `sgv` rounded half up, the rate from Nightscout's 5-minute `delta`. Entries this install uploaded
/// (`device` is this install's name, alone or before " · ") are never read back; another Sukrara's are.
public enum NightscoutEntries {
    public struct Entry: Equatable, Sendable {
        /// Epoch seconds.
        public var t: TimeInterval
        public var mgdl: Int
        /// mg/dL per minute, nil without a delta.
        public var rate: Double?

        public init(t: TimeInterval, mgdl: Int, rate: Double?) {
            self.t = t
            self.mgdl = mgdl
            self.rate = rate
        }

        public var reading: Reading { Reading(t: Date(timeIntervalSince1970: t), mgdl: mgdl, sensorRate: rate) }
    }

    /// Below this an `sgv` is a sensor's error code (Nightscout's `errorcodes`: 1 to 12) or nothing, never a LO.
    static let firstGlucose = 13

    /// `body` (the decoded JSON array) → entries oldest first, one per time (the first in the body stays). nil = it can't be
    /// read (no list, or no entry in it has a time and a number): never that the site has none.
    public static func parse(_ body: Any, device: String?) -> [Entry]? {
        guard let list = body as? [Any] else { return nil }
        var seen = Set<TimeInterval>()
        var out: [Entry] = []
        var unread = false
        var read = false
        for any in list {
            let e = any as? [String: Any] ?? [:]
            // a finger stick or a calibration
            if let type = e["type"] as? String, type != "sgv" { continue }
            guard let t = time(e), let sgv = number(e["sgv"]) else {
                unread = true
                continue
            }
            read = true
            if let device, let d = e["device"] as? String, d == device || d.hasPrefix(device + " · ") { continue }
            let mgdl = Int(sgv.rounded(.toNearestOrAwayFromZero))
            guard mgdl >= firstGlucose, seen.insert(t).inserted else { continue }
            out.append(Entry(t: t, mgdl: mgdl, rate: AnswerNumber.of(e["delta"]).map { $0 / 5 }))
        }
        return unread && !read ? nil : out.sorted { $0.t < $1.t }
    }

    /// An entry's or treatment's time in epoch s: `date` (ms), else `mills` (ms), else `dateString` (ISO 8601).
    static func time(_ e: [String: Any]) -> TimeInterval? {
        if let ms = number(e["date"]) { return ms / 1000 }
        if let ms = number(e["mills"]) { return ms / 1000 }
        if let s = e["dateString"] as? String { return NightscoutTime.parse(s) }
        return nil
    }

    /// A JSON number, or a numeric string ("142.6"); nil for anything else (a Bool too).
    static func number(_ v: Any?) -> Double? {
        guard let s = v as? String else { return AnswerNumber.of(v) }
        return Double(s.trimmingCharacters(in: .whitespaces)).flatMap(AnswerNumber.sane)
    }
}

/// Nightscout's ISO 8601 times ("2026-10-14T17:46:40.000Z", "+02:00"), with or without milliseconds.
public enum NightscoutTime {
    public static func parse(_ s: String) -> TimeInterval? {
        if let d = try? Date.ISO8601FormatStyle(includingFractionalSeconds: true).parse(s) {
            return d.timeIntervalSince1970
        }
        return (try? Date.ISO8601FormatStyle().parse(s))?.timeIntervalSince1970
    }

    /// "2026-10-14T17:46:40.000Z" (UTC, milliseconds), as Nightscout stores `created_at`.
    public static func iso(_ t: TimeInterval) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        return f.string(from: Date(timeIntervalSince1970: t))
    }
}
