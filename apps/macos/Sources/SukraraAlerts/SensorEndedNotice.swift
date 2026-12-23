// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the source says now of its sensor's end (unix s), as `SensorTiming.phase` reads it: `start` (0 = not said: every
/// reading is this sensor's), `end` (nil = none known), `endedAt` = when the source said that it ended (nil = it doesn't
/// say) and `sourceStart` = when the source started (nil = long ago).
public struct SensorEndNow: Equatable, Sendable {
    public var end: Int64?
    public var endedAt: Int64?
    public var sourceStart: Int64?
    public var start: Int64

    public init(end: Int64?, endedAt: Int64? = nil, sourceStart: Int64? = nil, start: Int64 = 0) {
        self.end = end
        self.endedAt = endedAt
        self.sourceStart = sourceStart
        self.start = start
    }

    /// Since when nothing was heard of it: its `latest` reading, or the source's start (one ahead of the clock says
    /// nothing).
    public func heard(latest: Int64?, now: Int64) -> Int64? { [latest, started(now)].compactMap { $0 }.max() }

    private func started(_ now: Int64) -> Int64? { sourceStart.flatMap { $0 <= now ? $0 : nil } }

    public func phase(latest: Int64?, now: Int64) -> SensorPhase {
        SensorTiming.phase(
            start: TimeInterval(start), warmupEnd: TimeInterval(start), end: end.map(TimeInterval.init) ?? .infinity,
            latest: latest.map(TimeInterval.init), now: TimeInterval(now), endedAt: endedAt.map(TimeInterval.init),
            sourceStart: started(now).map(TimeInterval.init))
    }
}

/// THE rules of *Sensor ended* on a device that doesn't read the wearer's own sensor (SPEC §10; Android's
/// SensorEndedNotice the same): a follower's phone and every Mac. No data is quiet from the sensor's end on, so this one
/// notice says that the readings stopped.
public struct SensorEndedNotice: Sendable {
    /// What it does: ring once, show again without sound (a restart), or go.
    public enum Effect: Equatable, Sendable { case ring, show, clear }

    /// As saved: the newest reading it knew of (`last`, unix s, 0 = none), whether it rang (false = *Mute All* holds it)
    /// and whether the person dismissed it.
    public struct State: Codable, Equatable, Sendable {
        public var last: Int64
        public var rang: Bool
        public var seen = false
        public init(last: Int64, rang: Bool, seen: Bool = false) {
            self.last = last
            self.rang = rang
            self.seen = seen
        }
    }

    /// Told at most this long after it ended (s), as the wearer's own notice: not days later, to who follows since today.
    public static let recent: Int64 = 12 * 3600

    /// What to save, nil = nothing up.
    public private(set) var state: State?

    public init(_ saved: State? = nil) { state = saved }

    /// The rules at `now`: the source's `sensor` (nil = it says nothing of it now, which changes nothing), its newest
    /// reading's time (`latest`), whether the notice and the alerts are on, and this device's Mute all (`muteAllUntil`,
    /// 0 = off).
    public mutating func evaluate(
        _ sensor: SensorEndNow?, latest: Int64?, on: Bool, muteAllUntil: Int64, now: Int64
    ) -> Effect? {
        guard on else { return end() }
        let phase = sensor?.phase(latest: latest, now: now)
        if phase == .ended {
            let muted = muteAllUntil > now
            guard var was = state else {
                // whoever says so: a wearer's phone with 0.26.0 says it at the planned end, the sensor still sending
                if let heard = sensor?.heard(latest: latest, now: now), now - heard <= Int64(SensorTiming.stoppedAfter)
                {
                    return nil
                }
                let ended = [sensor?.end.flatMap { (1...max(1, now)).contains($0) ? $0 : nil }, latest]
                    .compactMap { $0 }.max()
                guard let ended, now - ended <= Self.recent else { return nil }
                state = State(last: latest ?? 0, rang: !muted)
                return muted ? nil : .ring
            }
            let rings = !was.rang && !muted
            was.last = max(was.last, latest ?? 0)
            if rings { was.rang = true }
            state = was
            return rings ? .ring : nil
        }
        // another sensor, or a reading since: this one still sends (or the source doesn't say which one it is of)
        let back = phase == .active || phase == .warming || (latest ?? 0) > (state?.last ?? 0)
        return back ? end() : nil
    }

    /// The person dismissed or clicked it away: it stays away until it rings again.
    public mutating func seen() { state?.seen = true }

    /// After a restart: what is up shows again without sound, unless it was dismissed.
    public func resume() -> Effect? { state.flatMap { $0.rang && !$0.seen ? .show : nil } }

    /// Another person's readings, or none any more.
    public mutating func clear() -> Effect? { end() }

    /// This Mac's clock was set back by `delta` s.
    public mutating func shiftBack(_ delta: Int64) {
        if let last = state?.last, last > 0 { state?.last = last - delta }
    }

    /// When to evaluate again without a new input: when the readings will have stopped, or Mute all's end; nil = never.
    public func nextCheckAt(_ sensor: SensorEndNow?, latest: Int64?, muteAllUntil: Int64, now: Int64) -> Int64? {
        if let state {
            return !state.rang && muteAllUntil > now && muteAllUntil != Int64.max ? muteAllUntil : nil
        }
        guard let sensor, let end = sensor.end else { return nil }
        let stopped = sensor.heard(latest: latest, now: now).map { $0 + Int64(SensorTiming.stoppedAfter) + 1 } ?? 0
        // said to have ended, its planned end doesn't count
        let at = max(sensor.endedAt == nil ? end : 0, stopped)
        return at > now ? at : nil
    }

    private mutating func end() -> Effect? {
        let was = state
        state = nil
        return was?.rang == true ? .clear : nil
    }
}
