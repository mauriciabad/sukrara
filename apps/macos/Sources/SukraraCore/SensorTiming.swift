// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// THE sensor-life numbers on the Mac: the card's badge and warm-up (SukraraGraph `SensorLife`) and the alert engine's
/// quiet `no_data` (SukraraAlerts `SensorWindow`) decide with these, so the badge and the alerts never disagree about a
/// warm-up. Android's `:core:model` SensorTiming has the same numbers; both apps' tests check them against
/// contracts/sensor/life.json.
public enum SensorTiming {
    /// The warm-up state lasts until the first reading, at most this long past the warm-up's end.
    public static let warmupGrace: TimeInterval = 15 * 60

    /// The warm-up when the sensor doesn't say.
    public static let defaultWarmup: TimeInterval = 60 * 60

    /// The wear length when the sensor doesn't say: 15 days.
    public static let defaultWear: TimeInterval = 15 * 86400

    /// Warming up at `now` (unix s): the sensor started (`start`), no reading since its start (`latest` = the newest
    /// reading's time, nil = none) and not more than `warmupGrace` past the warm-up's end (`warmupEnd`).
    public static func warming(start: TimeInterval, warmupEnd: TimeInterval, latest: TimeInterval?, now: TimeInterval)
        -> Bool
    {
        now >= start && now < warmupEnd + warmupGrace && (latest.map { $0 < start } ?? true)
    }

    /// A sensor past its end has ended once its newest reading is older than this: the age from which it no longer alerts.
    public static let stoppedAfter: TimeInterval = 15 * 60

    /// The sensor's phase at `now` (all unix s): it ends when its readings stop, not at its end. `latest` = the newest
    /// reading's time (one from before `start` is the sensor's before); `endedAt` = when the source said it ended (nil = it
    /// doesn't say), true until a newer reading comes. Without that, from `end` on it is past its end while the newest
    /// reading is at most `stoppedAfter` old. `sourceStart` = when the source started: no reading since is no news of the
    /// sensor, so its readings get the same time from there to come (nil = it has long been running). `shownUntil` = until when
    /// the source's word that its app still shows the last reading's number is believed (nil = none): it only delays the end,
    /// never a reading (contracts/alerts/SPEC.md §10).
    public static func phase(
        start: TimeInterval, warmupEnd: TimeInterval, end: TimeInterval, latest: TimeInterval?, now: TimeInterval,
        endedAt: TimeInterval? = nil, sourceStart: TimeInterval? = nil, shownUntil: TimeInterval? = nil
    ) -> SensorPhase {
        let newest = latest.flatMap { $0 >= start ? $0 : nil }
        if let endedAt, newest.map({ $0 <= endedAt }) ?? true { return .ended }
        if now < end {
            return warming(start: start, warmupEnd: warmupEnd, latest: latest, now: now) ? .warming : .active
        }
        if let heard = [newest, sourceStart].compactMap({ $0 }).max(), now - heard <= stoppedAfter { return .pastEnd }
        if let shownUntil, now < shownUntil { return .pastEnd }
        return .ended
    }
}

/// What a sensor is doing (#343, contracts/sensor/life.json `phases`): `pastEnd` = past its end, its readings still come.
public enum SensorPhase: String, Sendable { case warming, active, ended, pastEnd = "past_end" }
