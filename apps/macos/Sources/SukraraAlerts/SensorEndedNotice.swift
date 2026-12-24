// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the source says now of its sensor's end (unix s), as `SensorTiming.phase` reads it: `start` (0 = not said: every
/// reading is this sensor's), `end` (nil = none known), `endedAt` = when the source said that it ended (nil = it doesn't
/// say) and `sourceStart` = when the source started (nil = long ago). `id`: the source's identity of the sensor (nil = none).
/// `saidAt`: when the source last answered without knowing another sensor (nil = not since the end, `.max` = it says so now;
/// `SensorWindow.Word`). `dated`: its dates are the sensor's own; false = someone typed the start in (a Nightscout site's).
/// `shownUntil`: until when the source's app still shows the last reading's number (`AlertEngine.shownUntil`; nil = it doesn't):
/// that only puts the notice off.
public struct SensorEndNow: Equatable, Sendable {
    public var end: Int64?
    public var endedAt: Int64?
    public var sourceStart: Int64?
    public var start: Int64
    public var id: String?
    public var saidAt: Int64?
    public var dated: Bool
    public var shownUntil: Int64?

    public init(
        end: Int64?, endedAt: Int64? = nil, sourceStart: Int64? = nil, start: Int64 = 0, id: String? = nil,
        saidAt: Int64? = .max, dated: Bool = true, shownUntil: Int64? = nil
    ) {
        self.end = end
        self.endedAt = endedAt
        self.sourceStart = sourceStart
        self.start = start
        self.id = id
        self.saidAt = saidAt
        self.dated = dated
        self.shownUntil = shownUntil
    }

    /// The source itself stands behind the end, its `latest` reading being the last: it answered after the readings had
    /// stopped.
    public func said(_ latest: Int64?) -> Bool {
        guard let saidAt, let end else { return false }
        // from the very second of the end, as no data is quiet from then on (`SensorWindow.saidEnded`)
        return saidAt >= (endedAt == nil ? end : 0) && saidAt > latest.map { $0 + SensorEndedNotice.stopped } ?? 0
    }

    /// Since when nothing was heard of it: its `latest` reading, or the source's start (one ahead of the clock says
    /// nothing).
    public func heard(latest: Int64?, now: Int64) -> Int64? { [latest, started(now)].compactMap { $0 }.max() }

    private func started(_ now: Int64) -> Int64? { sourceStart.flatMap { $0 <= now ? $0 : nil } }

    public func phase(latest: Int64?, now: Int64) -> SensorPhase {
        SensorTiming.phase(
            start: TimeInterval(start), warmupEnd: TimeInterval(start), end: end.map(TimeInterval.init) ?? .infinity,
            latest: latest.map(TimeInterval.init), now: TimeInterval(now), endedAt: endedAt.map(TimeInterval.init),
            sourceStart: started(now).map(TimeInterval.init), shownUntil: shownUntil.map(TimeInterval.init))
    }
}

/// THE rules of *Sensor ended* on a device that doesn't read the wearer's own sensor (SPEC §10; Android's
/// SensorEndedNotice the same): a follower's phone and every Mac. No data is quiet from the sensor's end on, so this one
/// notice says that the readings stopped.
///
/// Only while the source itself stands behind the end: a Mac that was cut off while a new sensor went on says nothing here,
/// its no data rings (SPEC §1 "A source that must be asked"). Android's no data stays quiet then, so its notice rings with
/// other words.
///
/// An end that another sensor has disproved (`disproves`) is over: no data counts as always, and nothing is said here.
public struct SensorEndedNotice: Sendable {
    /// What it does: ring, show without sound (a restart, readings that were back only for a moment), or go.
    public enum Effect: Equatable, Sendable { case ring, show, clear }

    /// As saved, also once it went: the sensor it is about (`id`, `end` unix s), whether it is `up`, whether this stop rang
    /// (false = *Mute All* holds it, or it is `shown` without sound until no data is on again) and when it last did or was so
    /// shown, and whether the person dismissed it.
    public struct State: Codable, Equatable, Sendable {
        public var end: Int64
        public var id: String?
        public var rang: Bool
        public var seen = false
        public var up = true
        /// Its words: *Sensor ended*, or only that no readings come (the dates aren't the sensor's own).
        public var sure = true
        public var rangAt: Int64?
        /// The first reading back after its first ring, and after its last one (nil = none).
        public var backAt: Int64?
        public var againAt: Int64?
        /// Those readings have proved another sensor. nil = no (as saved by an earlier version too).
        public var disproved: Bool?
        /// A ring was taken back at once, so it didn't count (once per sensor).
        public var takenBack: Bool?
        /// The newest reading known while it is up, and when one last came that was newer and yet old.
        public var latest: Int64?
        public var lateAt: Int64?
        /// It is up without sound, and rings once no data is on again. nil = no (as saved by an earlier version too).
        public var shown: Bool?
        /// The person can see it.
        public var visible: Bool { up && (rang || shown == true) }

        public init(
            end: Int64, id: String? = nil, rang: Bool, seen: Bool = false, up: Bool = true, sure: Bool = true,
            rangAt: Int64? = nil, backAt: Int64? = nil, againAt: Int64? = nil, takenBack: Bool? = nil,
            shown: Bool? = nil, latest: Int64? = nil
        ) {
            self.end = end
            self.id = id
            self.rang = rang
            self.seen = seen
            self.up = up
            self.sure = sure
            self.rangAt = rangAt
            self.backAt = backAt
            self.againAt = againAt
            self.takenBack = takenBack
            self.shown = shown
            self.latest = latest
        }

        /// `sensor` is the one this was about: by its id, or without one by its end. A new sensor in between was seen
        /// running, which has dropped this one already.
        func isOf(_ sensor: SensorEndNow, latest: Int64?) -> Bool {
            if let a = sensor.id, let b = id { return a == b }
            guard let other = sensor.end else { return latest.map { $0 - end <= SensorEndedNotice.recent } ?? true }
            return abs(other - end) <= SensorEndedNotice.recent
        }

        /// Readings were back for `again` since the last ring, gaps or not, the newest at `latest`. None seen coming back:
        /// they came while this Mac was closed or cut off, and count from the ring.
        func stoppedAgain(_ latest: Int64?) -> Bool {
            guard let latest, let since = againAt ?? rangAt else { return false }
            return latest - since >= SensorEndedNotice.again
        }
    }

    /// Told at most this long after it ended (s) by a device that has read nothing of that sensor: who follows since today
    /// hears nothing of last week's. One that has read it tells whenever it learns of the end: a Mac can sleep through it,
    /// and its no data is quiet by then.
    public static let recent: Int64 = 12 * 3600
    /// A reading this old (s) or newer is one of now.
    static let stopped = Int64(SensorTiming.stoppedAfter)
    /// A reading this long past the end (s) is another sensor's: no sensor sends for longer than its 12 extra hours.
    static let another = Int64(SensorWindow.outlivedAfter)
    /// Readings that come this long after the first one back (s) are another sensor's, or of one that hasn't ended.
    static let comeBack: Int64 = 3600
    /// Readings back for this long since the last ring (s), and the next stop rings too.
    static let again: Int64 = 15 * 60
    /// A reading this soon after the ring (s) came with the same answer of the source.
    static let sameAnswer: Int64 = 10

    /// What to save: the notice up, or the last one, so that the same stop never rings twice. nil = none yet.
    public private(set) var state: State?

    private var up: State? { state.flatMap { $0.up ? $0 : nil } }

    public init(_ saved: State? = nil) { state = saved }

    /// The rules at `now`: the source's `sensor` (nil = it says nothing of it now, which changes nothing), its newest
    /// reading's time (`latest`), whether the notice and the alerts are on, and this device's Mute all (`muteAllUntil`,
    /// 0 = off). `quietUntil`: no data is off until then, by the night rule or by the day's alone
    /// (`AlertSettings.noDataOffUntil`, 0 = it isn't): it shows without sound, and rings then.
    public mutating func evaluate(
        _ sensor: SensorEndNow?, latest: Int64?, on: Bool, muteAllUntil: Int64, now: Int64, quietUntil: Int64 = 0
    ) -> Effect? {
        guard on else { return end() }
        let phase = sensor?.phase(latest: latest, now: now)
        let fresh = latest.flatMap { now - $0 <= Self.stopped ? $0 : nil }
        // running or warming up: another sensor (or the same one, its end moved)
        if phase == .active || phase == .warming {
            let gone = if let fresh { back(fresh, now: now) } else { end() }
            if sensor?.id == nil || sensor?.id != state?.id { state = nil }
            return gone
        }
        // a reading of now: it still sends, whatever the source says of it: a wearer's phone with 0.26.0 says *ended* at the
        // planned end
        if let fresh { return back(fresh, now: now) }
        guard let sensor else { return nil }
        // noted when it comes, also while a start still gives the readings their time
        late(sensor, latest: latest, now: now)
        guard phase == .ended else { return nil }
        if let heard = heard(sensor, latest: latest, now: now), now - heard <= Self.stopped { return nil }
        if disproves(sensor, latest: latest) { return end() }
        guard sensor.said(latest) else { return nil }
        let muted = muteAllUntil > now
        let quiet = !muted && quietUntil > now
        let was = state.flatMap { $0.isOf(sensor, latest: latest) ? $0 : nil }
        // readings were back for long enough since the last ring: this is another stop, to be told as the first one
        let again = was.map { $0.rang && $0.stoppedAgain(latest) } ?? false
        guard var up = was, up.up else {
            let passed = sensor.end.flatMap { $0 > 0 && $0 <= now ? $0 : nil }
            guard let ended = [passed, latest].compactMap({ $0 }).max() else { return nil }
            let read = latest.map { $0 > sensor.start } ?? false
            guard read || now - ended <= Self.recent else { return nil }
            let told = was?.rang == true && !again
            let rings = !told && !muted && !quiet
            let shows = !told && quiet
            state = State(
                end: sensor.end ?? was?.end ?? ended, id: sensor.id ?? was?.id, rang: told || rings,
                sure: sensor.dated, rangAt: rings || shows ? now : was?.rangAt,
                // the hour goes on over a stop and its ring
                backAt: was?.backAt, againAt: rings || shows ? nil : was?.againAt, takenBack: was?.takenBack,
                shown: shows ? true : nil, latest: latest)
            return told || shows ? .show : rings ? .ring : nil
        }
        if again, muted {
            up.rang = false
            up.seen = false
            state = up
            return .clear
        }
        guard !up.rang || again, !muted else { return nil }
        // already there without sound
        if quiet, !again, up.visible { return nil }
        up.rang = !quiet
        up.shown = quiet ? true : nil
        up.seen = false
        up.rangAt = now
        up.againAt = nil
        state = up
        return quiet ? .show : .ring
    }

    /// Another sensor is on, although nobody has said so: the end `sensor` tells of quiets no data no more (SPEC §1). Its
    /// readings still came an hour after the first one that followed the ring, or its `latest` one is more than a day past
    /// the end.
    public func disproves(_ sensor: SensorEndNow?, latest: Int64?) -> Bool {
        guard let sensor else { return false }
        if let latest, let end = sensor.end, latest - end > Self.another { return true }
        return state.map { $0.disproved == true && $0.isOf(sensor, latest: latest) } ?? false
    }

    /// The person dismissed or clicked it away: it stays away until the readings come back and stop again. One shown without
    /// sound has told them, so it doesn't ring later.
    public mutating func seen() {
        guard let up else { return }
        state?.seen = true
        state?.rang = up.visible
        state?.shown = nil
    }

    /// This Mac's clock was set back by `delta` (s): its own times move with it, never the sensor's end.
    public mutating func shiftBack(_ delta: Int64) {
        guard var s = state else { return }
        s.rangAt = s.rangAt.map { $0 - delta }
        s.backAt = s.backAt.map { $0 - delta }
        s.againAt = s.againAt.map { $0 - delta }
        s.latest = s.latest.map { $0 - delta }
        s.lateAt = s.lateAt.map { $0 - delta }
        state = s
    }

    /// After a restart: what is up shows again without sound, unless it was dismissed.
    public func resume() -> Effect? { up.flatMap { $0.visible && !$0.seen ? .show : nil } }

    /// Another person's readings, or none any more: nothing of the last sensor is kept.
    public mutating func clear() -> Effect? {
        defer { state = nil }
        return end()
    }

    /// When to evaluate again without a new input: when the readings will have stopped, or the end of what holds it (Mute all,
    /// `quietUntil`); nil = never.
    public func nextCheckAt(
        _ sensor: SensorEndNow?, latest: Int64?, muteAllUntil: Int64, now: Int64, quietUntil: Int64 = 0
    ) -> Int64? {
        let silent = sensor.flatMap { heard($0, latest: latest, now: now) }.map { $0 + Self.stopped + 1 } ?? 0
        // a word of the source that it ended goes before the number it still shows
        let stopped = max(silent, sensor?.endedAt == nil ? sensor?.shownUntil ?? 0 : 0)
        if let up {
            // told, and nothing has come back since
            guard !up.rang || up.stoppedAgain(latest) else { return nil }
            // held, or another stop to tell; after a start or a wake the readings get their time first
            let at = max(muteAllUntil > now ? muteAllUntil : quietUntil, stopped)
            return at > now && at != Int64.max ? at : nil
        }
        guard let sensor, let end = sensor.end else { return nil }
        // said to have ended, its planned end doesn't count
        let at = max(sensor.endedAt == nil ? end : 0, stopped)
        return at > now ? at : nil
    }

    /// While it is up, a newer reading that is old already: the rest of what was missed may be right behind it (a Bluetooth
    /// backlog comes oldest hour first), or a source is always this late. The readings get their time again, as after a start.
    private mutating func late(_ sensor: SensorEndNow, latest: Int64?, now: Int64) {
        guard var was = up, was.isOf(sensor, latest: latest), let latest, latest != was.latest else { return }
        if let known = was.latest, latest > known { was.lateAt = now }
        was.latest = latest
        state = was
    }

    /// Since when nothing was heard of `sensor`, the readings that came late counted from when they came.
    private func heard(_ sensor: SensorEndNow, latest: Int64?, now: Int64) -> Int64? {
        let late = up.flatMap { $0.isOf(sensor, latest: latest) ? $0.lateAt : nil }.flatMap { $0 <= now ? $0 : nil }
        return [sensor.heard(latest: latest, now: now), late].compactMap { $0 }.max()
    }

    private mutating func end() -> Effect? {
        guard var was = up else { return nil }
        let visible = was.visible
        was.up = false
        was.seen = false
        was.shown = nil
        // held it never rang: nothing to remember
        state = was.rang || was.takenBack == true || was.backAt != nil ? was : nil
        return visible ? .clear : nil
    }

    /// Readings come (again), the newest at `latest`: it goes, and what they prove is remembered.
    private mutating func back(_ latest: Int64, now: Int64) -> Effect? {
        guard var was = state, was.rang || was.backAt != nil else { return end() }
        let gone: Effect? = was.visible ? .clear : nil
        if was.up, was.rang, was.takenBack != true, let rang = was.rangAt, (0...Self.sameAnswer).contains(now - rang) {
            // the answer it rang at brought them: that ring told nothing
            was.rang = false
            was.takenBack = true
        } else {
            let since = was.backAt.flatMap { $0 <= latest ? $0 : nil } ?? latest
            was.backAt = since
            was.againAt = was.againAt.flatMap { $0 <= latest ? $0 : nil } ?? latest
            if latest - since >= Self.comeBack { was.disproved = true }
        }
        was.up = false
        was.seen = false
        was.shown = nil
        state = was
        return gone
    }
}
