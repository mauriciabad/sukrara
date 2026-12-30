// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Which rules run here: all of them, or only `no_data` (a follower mirroring the wearer checks its own link).
public enum AlertScope: String, Codable, Sendable {
    case all
    case noDataOnly
}

/// Everything outside the engine the rules read: settings, the treatment log, the sensor, the newest reading.
public struct AlertContext: Equatable, Sendable {
    public var settings: AlertSettings
    public var treatments: [AlertTreatment]
    public var sensor: SensorWindow?
    public var latest: GlucoseSample?
    public var scope: AlertScope
    /// When the reading source started (following someone, Juggluco reached; nil = none): until it delivers a reading no
    /// data counts from it (or from a newer reading), so a source that never delivers a first reading alerts too.
    public var sourceStart: Date?
    /// This Mac's time zone: the night alerts' window is read in it (SPEC §1 "Night alerts"). It changes with a journey
    /// (`AlertEngine.timeZone`).
    public var timeZone: TimeZone
    /// The run is the wearer's own phone's: carbs may quiet very low there only (#2, SPEC §2). The Mac never is.
    public var wearersOwn: Bool

    public init(
        settings: AlertSettings = AlertSettings(), treatments: [AlertTreatment] = [], sensor: SensorWindow? = nil,
        latest: GlucoseSample? = nil, scope: AlertScope = .all, sourceStart: Date? = nil,
        timeZone: TimeZone = .current, wearersOwn: Bool = false
    ) {
        self.settings = settings
        self.treatments = treatments
        self.sensor = sensor
        self.latest = latest
        self.scope = scope
        self.sourceStart = sourceStart
        self.timeZone = timeZone
        self.wearersOwn = wearersOwn
    }
}

/// What happens to the engine. Every input re-evaluates the rules at once.
public enum AlertInput: Equatable, Sendable {
    /// A reading (older than the newest one: ignored, but the rules still run).
    case reading(GlucoseSample)
    /// A reading the source had stored from before Sukrara opened (a follow shows them before the wearer is heard): only no
    /// data counts from it (`AlertEngine.kept`). `mayCome`: the source has spoken, and newer ones may still be on their way: no data
    /// waits as after a wake (`AlertEngine.asks`).
    case kept(GlucoseSample, mayCome: Bool = false)
    /// The treatment log changed (live carbs / rapid insulin entries, no deleted ones).
    case treatments([AlertTreatment])
    case sensor(SensorWindow?)
    /// The reading source started then (nil = none any more). `last`: the last reading known from before Sukrara started
    /// again (`takeSource`); no data counts from it too, but the source hasn't delivered it since (`AlertEngine.kept`).
    /// `closed`: for how long Sukrara was closed before this run (nil = the source wasn't read before): it is asked first
    /// (`AlertEngine.asking`).
    case source(since: Date?, last: GlucoseSample? = nil, closed: TimeInterval? = nil)
    /// The person set the source that is read up anew, for the same glucose (an iPhone's own sensor, scanned again): no data counts
    /// from now, and one that is up is over with its rhythm. Every Mute and every other alert stay (`AlertEngine.isAnew`).
    case sourceAnew
    case settings(AlertSettings)
    case scope(AlertScope)
    /// The timer (`schedule`), a wake from sleep, or anything else that only needs a re-check.
    case tick
    /// The notification's *Mute…* for `minutes` on a side (on a muted side: Change).
    case mute(AlertSide, minutes: Int)
    /// *Remind less*: repeats at least every `notificationActions.relaxMin`.
    case remindLess(AlertSide)
    /// *Unmute* / *Alert me anyway*.
    case unmute(AlertSide)
    /// *Remind as usual*.
    case remindAsUsual(AlertSide)
    /// *Mute all* until then (`muteAllForever` = until turned off).
    case muteAll(until: Date)
    case unmuteAll
}

/// What the shell must do, in order.
public enum AlertEffect: Equatable, Sendable {
    /// Post a notification (sound, Time Sensitive if `alarm`), replacing the group's previous one.
    case fire(AlertFiring)
    /// Remove the notification of that firing.
    case clear(AlertFiring)
    /// After a relaunch: show that firing again without sound (it was up before).
    case resume(AlertFiring)
    /// Show that firing without sound (SPEC §1 "Showing an alert"): the episode's alert on screen again between its
    /// alerts, after a reading back in range for a moment or a change to a milder kind of its side.
    case show(AlertFiring)
    /// The side's Mute / Remind less ended because glucose is back by the margin (history line).
    case back(AlertSide)
    /// Wake the engine with `.tick` at this time (nil = no timer needed). Always the last effect.
    case schedule(Date?)
}

/// The alert rules of `contracts/alerts/SPEC.md` §1–§2 as a pure state machine: no I/O, no clock, no globals.
///
/// Three groups (level, rate, no data), each with at most one `Episode`. Within an episode: the first match alerts at
/// once, a more severe kind of the side at once, then every `repeatMin` from the last alert (0 = once). A treatment
/// that answers it quiets it for its window and alerts at once when the window ends if it still matches; the falling-high
/// and rising-low quiets (`Trend`) only postpone. This device's *Mute* / *Remind less* act on one side, outlive the episode and end at their time
/// or back by the margin; *Mute all* quiets everything. The ways out (`unmute`, `remindAsUsual`, `unmuteAll`) alert at
/// once when something still matches.
public struct AlertEngine: Sendable {
    /// Readings older than this never alert (backfill, a late chunk).
    public static let freshness: TimeInterval = 15 * 60

    public internal(set) var context: AlertContext
    var episodes: [AlertGroup: Episode] = [:]
    public internal(set) var snoozes = SideSnoozes()
    /// *Mute all* until then (nil = off, `muteAllForever` = until turned off).
    public internal(set) var muteAllUntil: Date?
    /// The device's clock as last seen: a clock set back moves every time kept here back with it.
    var clock = ClockWatch()
    /// What is known of the age of each dose of `context.treatments`, whatever the clock did since it was logged.
    var known = KnownDoses()
    /// How far the clock had been set back while Sukrara was closed (s, 0 = not), as `restore` found it: what the app keeps
    /// beside this engine moves by as much.
    public internal(set) var movedBack: TimeInterval = 0
    /// A reading came since the source started: no data counts from the readings alone (also an old first one).
    var sourceDelivered = false
    /// Since `sourceAnew` no reading taken after it has come: one from before is no first one, however late it comes, and that no
    /// data is over says nothing against a Mute on it.
    var isAnew = false
    /// The last reading from before Sukrara opened. Only no data counts from it and names it. The other rules never judge it:
    /// at the opening nobody knows yet what was logged or whose alerts these are, and a value rang when it came (#353).
    public internal(set) var kept: GlucoseSample?
    /// The last reading judged before Sukrara ended, until one of this run comes: what was up then stays up over it, as long
    /// as it would have with Sukrara running, and nothing rings from it (`step`'s `opening`).
    var resumed: GlucoseSample?
    /// No data fell due while nobody could hear the source (the Mac slept, Sukrara was closed): it is asked first
    /// (SPEC §1 "A source that must be asked"). nil = nothing to wait for.
    public internal(set) var asking: Asking?
    /// The readings of the last few minutes, ascending: the falling / rising quiet read their trend from them (`Trend`).
    public internal(set) var recent: [GlucoseSample] = []

    /// Played forward for a time in which nobody will hear the source (`RingsAhead`, an iPhone that has to ask for its
    /// readings): no data neither falls due nor rings, one that is up stays as it is (SPEC §1).
    public var isCutOff = false

    /// How long the source is waited for, awake, before no data rings.
    public static let asks: TimeInterval = 2 * 60

    /// The shortest time awake in which it can answer. A Mac asleep wakes by itself for some seconds many times a night:
    /// those never count, and none of them, nor the real waking after them, rings before the source had this long.
    public static let answers: TimeInterval = 30

    /// Since when it is being asked, and the time awake before that which counts too: a Mac opened for a minute at a time
    /// rings all the same.
    public struct Asking: Codable, Equatable, Sendable {
        var from: Date
        var awake: TimeInterval = 0
        /// What no data counted from then: something newer, and it has answered.
        var since: Date
    }

    public init(context: AlertContext) {
        self.context = context
        inForce = context.settings
        inForce.wearersOwn = context.wearersOwn
    }

    public var settings: AlertSettings { context.settings }
    /// Whether this is the phone of the person whose glucose it is (`AlertContext.wearersOwn`); judged with the next input.
    public mutating func setWearersOwn(_ on: Bool) { context.wearersOwn = on }
    /// Where this Mac is: whoever feeds the engine says it with every input, and ticks it when it changes (#385).
    public var timeZone: TimeZone {
        get { context.timeZone }
        set { context.timeZone = newValue }
    }
    /// The rules in force at the moment being handled: the night set inside its window (SPEC §1 "Night alerts").
    var inForce = AlertSettings()

    /// The settings with the rules in force at `t`.
    public func settingsInForce(at t: Date) -> AlertSettings {
        var s = context.settings.at(t, in: context.timeZone)
        s.wearersOwn = context.wearersOwn
        return s
    }

    /// Handles `input` at `now` (`monotonic`: a clock that never jumps, in s, so a clock set back is measured exactly);
    /// firing ids come from `rng`.
    public mutating func handle(
        _ input: AlertInput, at now: Date, monotonic: TimeInterval? = nil, using rng: inout some RandomNumberGenerator
    ) -> [AlertEffect] {
        var out: [AlertEffect] = []
        observeClock(now, monotonic: monotonic)
        inForce = settingsInForce(at: now)
        apply(input, at: now)
        inForce = settingsInForce(at: now)
        evaluate(at: now, rng: &rng, out: &out)
        out.append(.schedule(nextCheck(after: now)))
        return out
    }

    public mutating func handle(_ input: AlertInput, at now: Date, monotonic: TimeInterval? = nil) -> [AlertEffect] {
        var rng = SystemRandomNumberGenerator()
        return handle(input, at: now, monotonic: monotonic, using: &rng)
    }

    /// Notes `now` (`ClockWatch`): a clock set back (beyond NTP noise) moves every time this engine keeps back with it,
    /// so a repeat, a window, a Mute or Mute all stays as far away as it was and the last reading keeps its age (a
    /// forward jump needs nothing: what came due alerts at once). The doses keep their age (`KnownDoses`), back and
    /// forward: a clock put forward moves them too, and what is compared with their times goes with them.
    /// Returns how far it was set back (0 = not), so the caller moves its own kept times too (the follower's mirror).
    @discardableResult
    public mutating func observeClock(_ now: Date, monotonic: TimeInterval?) -> TimeInterval {
        let last = clock.lastNow
        let back = clock.observe(now, monotonic: monotonic)
        if back > 0 {
            known.setBack(context.treatments, by: back, measured: clock.measured, at: now)
            shiftBack(back)
        } else if !clock.measured {
            if let last { known.away(now.timeIntervalSince(last)) }
        } else if back < 0 {
            known.putForward(-back)
            for g in Array(episodes.keys) { episodes[g]?.dosesForward(-back) }
        }
        return max(back, 0)
    }

    /// The treatments at the times the rules count them, without those whose age isn't known.
    public var doses: [AlertTreatment] {
        context.treatments.compactMap { d in known.at(d).map { AlertTreatment(kind: d.kind, at: $0) } }
    }

    private mutating func shiftBack(_ d: TimeInterval) {
        for g in Array(episodes.keys) { episodes[g]?.shiftBack(d) }
        snoozes.shiftBack(d)
        muteAllUntil = muteAllUntil?.shiftedBack(d)
        context.latest?.at.addTimeInterval(-d)
        kept?.at.addTimeInterval(-d)
        resumed?.at.addTimeInterval(-d)
        for i in recent.indices { recent[i].at.addTimeInterval(-d) }
        context.sourceStart = context.sourceStart?.shiftedBack(d)
        asking?.from.addTimeInterval(-d)
        asking?.since.addTimeInterval(-d)
        if case .asked(let at?)? = context.sensor?.word { context.sensor?.word = .asked(at.addingTimeInterval(-d)) }
    }

    /// The newest reading known, from before the opening or since: what no data counts from and names.
    var lastKnown: GlucoseSample? { [kept, context.latest].compactMap { $0 }.max { $0.at < $1.at } }

    /// The sensor whose end or warm-up can keep no data quiet: not one that readings of another have outlived.
    private var sensor: SensorWindow? { context.sensor.flatMap { $0.isOutlived(by: lastKnown?.at) ? nil : $0 } }

    /// Since when no data counts: the newer of the last reading and the source's start; nil = nothing to count from.
    public var noDataSince: Date? {
        sourceDelivered ? lastKnown?.at : [lastKnown?.at, context.sourceStart].compactMap { $0 }.max()
    }

    /// The Mac slept `d` seconds until `t`: nothing could be heard. No data that fell due in that time waits until the
    /// source was asked (`asking`).
    public mutating func slept(_ d: TimeInterval, until t: Date) { ask(after: d, until: t, early: Self.asks) }

    /// `early`: also when it falls due that soon after `t`.
    private mutating func ask(after d: TimeInterval, until t: Date, early: TimeInterval) {
        if var a = asking {
            // still not heard: the time awake since then counts, so waking again and again never puts it off for good
            let awake = t.timeIntervalSince(a.from) - d
            if awake >= Self.answers { a.awake += awake }
            a.from = t
            asking = a
            return
        }
        guard let since = silentSince(at: t) else { return }
        // of one that is up, its next ring (nil = none any more)
        let due =
            noDataUp(at: t)
            ? episodes[.noData]?.next : since.addingTimeInterval(settingsInForce(at: t)[.noData].threshold * 60)
        guard let due, t >= due.addingTimeInterval(-early) else { return }
        asking = Asking(from: t, since: since)
    }

    /// No data has rung and that isn't over: also while the app, just opened, hasn't said yet what is set up.
    private func noDataUp(at t: Date) -> Bool {
        guard let e = episodes[.noData], e.firedAt != nil else { return false }
        return e.isOn || t.timeIntervalSince(e.lastIn) < e.holdTime(settingsInForce(at: t))
    }

    /// Until when the source is waited for (nil = it isn't). With the last sensor known past its end, as long as for any
    /// silence: someone may well be between sensors.
    private func askedUntil(at t: Date) -> Date? {
        guard let a = asking else { return nil }
        let wait =
            sensor?.mustAsk(at: t) == true
            ? max(Self.asks, settingsInForce(at: t)[.noData].threshold * 60) : Self.asks
        return a.from.addingTimeInterval(max(Self.answers, wait - a.awake))
    }

    /// Since when the source has said nothing: no data counts from here. Its word that the sensor has ended counts as a
    /// reading does, until a reading of another sensor (`sensor`): it answers on, and knows no better.
    private func silentSince(at t: Date) -> Date? {
        guard let since = noDataSince else { return nil }
        guard let sensor, sensor.mustAsk(at: t), let said = sensor.saidEnded else { return since }
        return max(since, said)
    }

    /// The firing whose notification is up in `group` (nil = none).
    public func showing(_ group: AlertGroup) -> AlertFiring? { episodes[group]?.shown }

    /// Mute all's end in force at `t` (nil = off).
    public func muteAllEnd(at t: Date) -> Date? { muteAllUntil.flatMap { $0 > t ? $0 : nil } }

    /// The level kind `reading` is in at `t`, or nil (stale, in range, alerts off). `AlertKind.reaches`: low `<`, very
    /// low `<=`, highs `>=`; a LO
    /// matches every low kind and a HI every high kind, whatever the thresholds (its real value is beyond them all).
    public static func level(of reading: GlucoseSample?, _ s: AlertSettings, at t: Date) -> AlertKind? {
        guard let r = reading, s.on, t.timeIntervalSince(r.at) <= freshness else { return nil }
        return AlertKind.levelsByPriority.first { k in
            s[k].on && ((k.isLowSide ? r.isLo : r.isHi) || k.reaches(r.mgdl, s[k].threshold))
        }
    }

    // MARK: inputs

    private mutating func apply(_ input: AlertInput, at t: Date) {
        switch input {
        case .reading(var r):
            // dated after now (the source's clock ahead, or this Mac's set back): counts as taken now, else it would
            // hide every reading until the clock caught up
            r.at = min(r.at, t)
            // an older one (a late or backfilled reading) still fills the trend's window
            recent = TrendRate.keep(recent, r)
            // the newest one sent again with another value (a corrected one: MiniMed's value from before, then the new
            // one, at one time) is judged at once unless it would alert less (the next reading clears it); the episodes,
            // their repeats and the Mutes go on
            if context.latest.map({
                r.at > $0.at || (r.at == $0.at && r.mgdl != $0.mgdl && !isMilder(r, than: $0, at: t))
            }) ?? true {
                context.latest = r
            }
            resumed = nil
            // set up anew it may hand over what it had from before that (a sensor's last values): no first reading of it
            if !isAnew || context.sourceStart.map({ r.at >= $0 }) ?? true { (sourceDelivered, isAnew) = (true, false) }
        case .kept(var r, let mayCome):
            r.at = min(r.at, t)
            if kept.map({ r.at > $0.at }) ?? true { kept = r }
            sourceDelivered = true
            if mayCome, asking == nil, let since = noDataSince { asking = Asking(from: t, since: since) }
        case .treatments(let list):
            context.treatments = list
            known.log(list, at: t)
        case .sensor(let s): context.sensor = s
        case .source(let since, let last, let closed):
            if let last { kept = last }
            // the start already known changes nothing
            guard since != context.sourceStart else { return }
            context.sourceStart = since
            sourceDelivered = false
            // back in a moment (a crash): the count just goes on
            if let closed { ask(after: closed, until: t, early: closed > 60 ? Self.asks : 0) }
        case .sourceAnew:
            kept = lastKnown
            (context.sourceStart, sourceDelivered, isAnew, asking) = (t, false, true, nil)
            // over at once, not after its hold time: its next ring would come in the rhythm of before
            episodes[.noData]?.lastIn = .distantPast
        case .settings(let s): context.settings = s
        case .scope(let s): context.scope = s
        case .tick: break
        case .mute(let side, let minutes):
            guard minutes > 0 else { return }
            snoozes.mute(side, until: t.addingTimeInterval(TimeInterval(minutes * 60)))
        case .remindLess(let side):
            snoozes.relax(side, relaxMin: settings.notificationActions.relaxMin)
        case .unmute(let side):
            let muted = snoozes.unmute(side, at: t)
            let group = side.mainKind.group
            guard var e = episodes[group], e.side == side else { return }
            let quiet = e.quiet != nil || cover(e, e.kind, at: t) != nil
            guard muted || quiet else { return }
            e.liftedAt = t
            e.liftPending = true
            episodes[group] = e
        case .remindAsUsual(let side):
            snoozes.unrelax(side)
        case .muteAll(let until):
            guard until > t else { return }
            muteAllUntil = until
        case .unmuteAll:
            guard muteAllEnd(at: t) != nil else { return }
            muteAllUntil = nil
            // every episode was quiet under Mute all, as when it ends at its time: the next match alerts at once
            for g in Array(episodes.keys) { episodes[g]?.liftPending = true }
        }
    }

    /// `r` would alert less than `was`, taken at the same time: no level kind, or a milder one of the same side.
    private func isMilder(_ r: GlucoseSample, than was: GlucoseSample, at t: Date) -> Bool {
        guard let had = Self.level(of: was, inForce, at: t) else { return false }
        guard let has = Self.level(of: r, inForce, at: t) else { return true }
        return has.side == had.side && has.severity < had.severity
    }

    // MARK: rules

    /// No reading is expected now: the sensor has ended for sure, or warms up.
    private func expectsNoReading(at t: Date) -> Bool {
        sensor?.expectsNoReading(at: t, latestReading: lastKnown?.at) ?? false
    }

    private mutating func evaluate(at t: Date, rng: inout some RandomNumberGenerator, out: inout [AlertEffect]) {
        let s = inForce
        guard s.on else {
            for g in AlertGroup.allCases {
                if var e = episodes[g] { hide(&e, at: t, out: &out) }
            }
            episodes = [:]
            return
        }
        // no reading of this run yet: the one from before only decides whether what was up stays up
        let opening = context.latest == nil
        let r = context.latest ?? resumed
        let fresh = r.map { t.timeIntervalSince($0.at) <= Self.freshness } ?? false
        let nd = s[.noData]
        let since = silentSince(at: t)
        let silent = since.map { t.timeIntervalSince($0) >= nd.threshold * 60 } ?? false
        // it answered: the next time nobody can hear it starts anew
        if let a = asking, !silent, let since, since > a.since { asking = nil }
        let held = askedUntil(at: t).map { t < $0 } ?? false
        // one that is up stays up; only its next ring waits (`step`)
        let noData =
            nd.on && silent && !expectsNoReading(at: t) && (!(held || isCutOff) || noDataUp(at: t))
        // once no data holds, the last reading is no longer now: the level and rate alerts go (no data's own alert
        // says the last value and its time; SPEC §1 "Showing an alert"), and a source set up anew doesn't bring them back.
        // One that it hadn't taken the place of by then goes on until it does
        let isPast =
            if isAnew, nd.on, let start = context.sourceStart, let last = lastKnown {
                start.timeIntervalSince(last.at) >= nd.threshold * 60
            } else { false }
        let rules = context.scope == .all && !noData && !isPast
        var rate: AlertKind?
        if rules, fresh, let v = r?.held {
            if s[.fallingFast].on, v <= -s[.fallingFast].threshold {
                rate = .fallingFast
            } else if s[.risingFast].on, v >= s[.risingFast].threshold {
                rate = .risingFast
            }
        }
        // a Mute over by its time: an alert of its side from before it comes at once (SPEC §2), also when the repeat is
        // later (`due` can't read the end once `advance` clears it)
        for (g, e) in episodes {
            if let u = snoozes[e.side]?.until, u <= t, let fired = e.firedAt, fired < u {
                episodes[g]?.liftPending = true
            }
        }
        let backSides = snoozes.advance(at: t, backMin: s.notificationActions.backMin) { side -> Bool? in
            switch side {
            case .noData: return noData ? false : isAnew ? nil : true
            case _ where !fresh || opening: return nil
            case .low, .high: return r.flatMap { isBackByMargin(side, $0, s) } ?? false
            case .fallingFast, .risingFast: return r?.held == nil ? nil : rate?.side != side  // not held: can't tell
            }
        }
        out += backSides.map(AlertEffect.back)
        let level = rules ? Self.level(of: r, s, at: t) : nil
        // back over the threshold but not yet by the margin: the level episode holds (SPEC §1 #37)
        let holding = level == nil && !noData && (episodes[.level].map { isOutOfRange($0.side, r, s, at: t) } ?? false)
        step(.level, level, holding: holding, opening: opening, at: t, rng: &rng, out: &out)
        // a fresh reading without a held rate is no sign the fast change stopped: the rate episode stays (its repeat
        // due, its hold not running down, a Mute holds); one without any trend (a LO / HI has none) also takes its
        // notification away: at a LO the very low is the message, a "falling 3 mg/dL/min" left up beside it misleads
        // (#127, SPEC §1); a trend not held 5 min yet (after a gap or a LO) changes nothing
        if !(rules && fresh) || r?.held != nil {
            step(.rate, rate, opening: opening, at: t, rng: &rng, out: &out)
        } else if r?.rate == nil, var e = episodes[.rate] {
            hide(&e, at: t, out: &out)
            episodes[.rate] = e
        }
        if !isCutOff { step(.noData, noData ? .noData : nil, at: t, rng: &rng, out: &out) }
    }

    private func hide(_ e: inout Episode, at t: Date, out: inout [AlertEffect]) {
        if var f = e.shown {
            f.at = t
            out.append(.clear(f))
        }
        e.shown = nil
    }

    /// `opening`: no reading has come since Sukrara opened. What was up stays up without a sound, and still goes when it is
    /// muted, answered by a treatment, turned off or too old; nothing rings or shows that wasn't up.
    private mutating func step(
        _ g: AlertGroup, _ want: AlertKind?, holding: Bool = false, opening: Bool = false, at t: Date,
        rng: inout some RandomNumberGenerator, out: inout [AlertEffect]
    ) {
        let s = inForce
        guard let want else {
            guard var e = episodes[g] else { return }
            hide(&e, at: t, out: &out)
            e.isOn = false
            e.quiet = nil
            if holding {
                // between the threshold and the margin: nothing alerts, but the episode holds and a wait keeps counting
                e.lastIn = t
                episodes[g] = e
                return
            }
            e.outSince = nil
            episodes[g] = t.timeIntervalSince(e.lastIn) >= e.holdTime(s) ? nil : e
            return
        }
        var found = episodes[g]
        if var e = found, e.side != want.side || (!e.isOn && t.timeIntervalSince(e.lastIn) >= e.holdTime(s)) {
            hide(&e, at: t, out: &out)
            found = nil
        }
        if opening, found?.shown == nil {
            found?.lastIn = t
            episodes[g] = found
            return
        }
        var e = found ?? Episode(want, at: t)
        defer { episodes[g] = e }
        // out of range again: a waiting first alert counts from here
        if e.outSince == nil { e.outSince = t }
        e.isOn = true
        e.lastIn = t
        e.kind = want
        // a last alert in the future (the clock was set back) counts as now, so repeats never stall
        if let f = e.firedAt, f > t { e.firedAt = t }
        if let sh = e.shown, sh.kind != want { hide(&e, at: t, out: &out) }

        if let by = s.quietedBy(want), let tc = cover(e, want, at: t) {
            hide(&e, at: t, out: &out)
            let until = tc.at.addingTimeInterval(s.quietDuration(by))
            // named by its time in the log, as the card has it
            e.quiet = .treatment(by, at: tc.logged, until: until)
            e.next = until
            return
        }
        if e.liftedAt == nil, let minutes = fallingBackMinutes(want, at: t) {
            hide(&e, at: t, out: &out)
            e.quiet = .fallingBack(inMinutes: minutes)
            // the trend quiets have no end of their own: re-judged on every reading and when it goes stale
            e.next = nil
            return
        }
        if e.liftedAt == nil, let minutes = risingBackMinutes(want, e, at: t) {
            hide(&e, at: t, out: &out)
            e.quiet = .risingBack(inMinutes: minutes)
            e.next = nil
            return
        }
        let all = muteAllEnd(at: t)
        let side = snoozes.muteEnd(e.side, at: t)
        if let q = [side, all].compactMap({ $0 }).max() {
            hide(&e, at: t, out: &out)
            e.quiet = q == all ? .allMuted(until: q) : .sideMuted(until: q)
            e.next = q
            return
        }
        e.quiet = nil
        if opening {
            e.next = nil
            return
        }
        // the episode's first alert waits until the side has been out of range long enough (never very low, #37)
        let wait = TimeInterval(s.persistence.waitMin(want, context.latest) * 60)
        let waitUntil = (e.outSince ?? t).addingTimeInterval(wait)
        if e.firedAt == nil, t < waitUntil {
            e.next = waitUntil
            return
        }
        e.next = due(e, want, at: t)
        if g == .noData, let until = askedUntil(at: t), let next = e.next, next < until { e.next = until }
        guard let next = e.next, t >= next else {
            // between its alerts the episode's alert stays on screen: after a reading back in range for a moment or a
            // change to a milder kind it is shown again at once, without sound (its sound waits for the repeat)
            if e.shown == nil, e.firedAt != nil {
                let f = AlertFiring(
                    id: AlertFiring.newID(using: &rng), kind: want, at: t, reading: reading(for: want),
                    threshold: s[want].threshold, n: e.n, treated: treated(e, want, at: t))
                e.shown = f
                out.append(.show(f))
            }
            return
        }
        e.n += 1
        e.firedAt = t
        e.firedKind = want
        e.liftPending = false
        // what waited has rung: the next sleep waits for the source again
        if g == .noData { asking = nil }
        let f = AlertFiring(
            id: AlertFiring.newID(using: &rng), kind: want, at: t, reading: reading(for: want),
            threshold: s[want].threshold,
            n: e.n, treated: treated(e, want, at: t))
        e.shown = f
        e.next = due(e, want, at: t)
        out.append(.fire(f))
    }

    /// The reading an alert of `k` names: no data's is the last one known, also from before the opening.
    private func reading(for k: AlertKind) -> GlucoseSample? { k == .noData ? lastKnown : context.latest }

    private func times(_ k: TreatmentKind) -> [Date] {
        context.treatments.compactMap { $0.kind == k ? known.at($0) : nil }
    }

    /// The newest treatment that quiets `k` in `e` at `t` (logged after an *Alert me anyway*), or nil.
    /// `logged` = its time in the log, `at` = the one the rules count it at.
    func cover(_ e: Episode, _ k: AlertKind, at t: Date) -> (logged: Date, at: Date)? {
        let s = inForce
        guard let tk = s.quietedBy(k) else { return nil }
        return context.treatments.compactMap { d -> (logged: Date, at: Date)? in
            guard d.kind == tk, let x = known.at(d), x <= t, t.timeIntervalSince(x) < s.quietDuration(tk),
                e.liftedAt.map({ x > $0 }) ?? true
            else { return nil }
            return (d.at, x)
        }.max { $0.at < $1.at }
    }

    /// When `e` alerts next for `k` (nil = never).
    private func due(_ e: Episode, _ k: AlertKind, at t: Date) -> Date? {
        let s = inForce
        guard let fired = e.firedAt else { return e.start }
        if k.side == e.firedKind.side, k.severity > e.firedKind.severity { return t }
        if e.liftPending { return t }
        // a treatment, the side's Mute or Mute all after the last alert: at once when its window ends
        var ends: [Date] = []
        if let by = s.quietedBy(k),
            let tc = times(by).filter({ x in x >= fired && x <= t && (e.liftedAt.map { x > $0 } ?? true) }).max()
        {
            ends.append(tc.addingTimeInterval(s.quietDuration(by)))
        }
        if let q = snoozes[e.side]?.until, q > fired { ends.append(q) }
        if let a = muteAllUntil, a > fired, a != muteAllForever { ends.append(a) }
        if let end = ends.max() { return max(end, fired.addingTimeInterval(1)) }
        let base = s[k].repeatMin
        let relax = snoozes.relaxMin(e.side)
        let interval = relax > 0 && base > 0 ? max(base, relax) : base
        return interval > 0 ? fired.addingTimeInterval(TimeInterval(interval * 60)) : nil
    }

    /// Entries of the answering treatment logged in the episode or within the quiet length before it: 0, 1, 2 (2+).
    private func treated(_ e: Episode, _ k: AlertKind, at t: Date) -> Int {
        guard k.group == .level, let tk = k.treatment else { return 0 }
        let from = e.start.addingTimeInterval(-inForce.quietDuration(tk))
        return min(2, times(tk).filter { $0 >= from && $0 <= t }.count)
    }

    private func fallingBackMinutes(_ k: AlertKind, at t: Date) -> Int? {
        Self.fallingBackMinutes(k, recent, inForce, at: t)
    }

    /// Minutes until back below the high threshold, if the readings' clear fall (`Trend`, never the sensor's lagging
    /// rate) gets there within the falling rule's window: `newest + slope × min < high` (SPEC §2 `muteFallingHigh`).
    public static func fallingBackMinutes(
        _ k: AlertKind, _ recent: [GlucoseSample], _ s: AlertSettings, at t: Date
    ) -> Int? {
        guard s.muteFallingHigh.on, k == .high || k == .veryHigh, let v = TrendRate.clear(recent, at: t, up: false),
            let r = recent.last
        else { return nil }
        let high = s[.high].threshold
        guard r.mgdl + v * s.muteFallingHigh.min < high else { return nil }
        return max(1, Int(((r.mgdl - high) / -v).rounded(.up)))
    }

    /// Minutes until back in range, if the readings' clear rise gets there within the rising rule's window: `newest +
    /// slope × min` matches no enabled low kind (SPEC §2 `muteRisingLow`, #193). Any low alert; a very low only on the
    /// wearer's own phone and only once a very low has alerted in `e` (never its first alert nor the escalation to it;
    /// this Mac is never the wearer's phone).
    private func risingBackMinutes(_ k: AlertKind, _ e: Episode, at t: Date) -> Int? {
        let s = inForce
        let veryLowRepeat = k == .veryLow && s.wearersOwn && e.firedAt != nil && e.firedKind == .veryLow
        guard s.muteRisingLow.on, k == .low || veryLowRepeat, let v = TrendRate.clear(recent, at: t, up: true),
            let r = recent.last
        else { return nil }
        let predicted = r.mgdl + v * s.muteRisingLow.min
        guard
            !AlertKind.allCases.contains(where: { $0.isLowSide && s[$0].on && $0.reaches(predicted, s[$0].threshold) })
        else { return nil }
        // range starts at the low threshold (or above very low's with low off)
        let floor = s[.low].on ? s[.low].threshold : s[.veryLow].threshold
        return max(1, Int(((floor - r.mgdl) / v).rounded(.up)))
    }

    /// When the next timer check is useful (no-data deadline, freshness end, a repeat, a mute ending, the margin), or nil.
    public func nextCheck(after now: Date) -> Date? {
        let s = settingsInForce(at: now)
        guard s.on else { return nil }
        var c: [Date] = []
        // the rules switch at the night window's edges: what matches changes
        if let n = context.settings.night.nextSwitch(after: now, in: context.timeZone) { c.append(n) }
        let nd = s[.noData]
        if !isCutOff, let since = silentSince(at: now), nd.on, episodes[.noData]?.isOn != true {
            let due = since.addingTimeInterval(nd.threshold * 60)
            c.append(askedUntil(at: now).map { max($0, due) } ?? due)
        }
        // the time awake is counted as it goes: it can end (a sleep, a crash) without a word
        if !isCutOff, let until = askedUntil(at: now), until > now { c.append(now.addingTimeInterval(30)) }
        if let r = context.latest ?? resumed { c.append(r.at.addingTimeInterval(Self.freshness + 1)) }
        if let w = context.sensor, w.isWarmingUp(at: now, latestReading: lastKnown?.at) {
            c.append(w.warmupEnd.addingTimeInterval(SensorWindow.warmupGrace))
        }
        for (g, e) in episodes where e.isOn && !(isCutOff && g == .noData) {
            if let n = e.next, n < muteAllForever { c.append(n) }
        }
        // a trend quiet ends once the newest reading is too old for a trend: a held alert comes then without readings
        let byTrend = episodes.values.contains { e in
            switch e.quiet {
            case .fallingBack?, .risingBack?: e.isOn
            default: false
            }
        }
        if byTrend, let r = recent.last { c.append(r.at.addingTimeInterval(TrendRate.clearMaxAge + 1)) }
        c += snoozes.wakeTimes(after: now, backMin: s.notificationActions.backMin)
        if let a = muteAllUntil, a > now, a < muteAllForever { c.append(a) }
        return c.filter { $0 > now }.min()
    }
}
