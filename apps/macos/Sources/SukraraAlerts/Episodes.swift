// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A stretch of time on one side of a group (SPEC §1 "Episodes"): it starts when a kind of the side matches and ends
/// once nothing of the side has matched for the hold time (the kind's repeat, at least 5 min).
public struct Episode: Codable, Equatable, Sendable {
    public let side: AlertSide
    public internal(set) var start: Date
    /// The kind matching now (or last).
    public var kind: AlertKind
    /// The condition held at the last evaluation, and when it last did.
    public var isOn = true
    public var lastIn: Date
    /// The firing whose notification is up (gone when the condition goes, it's quieted, or the kind changes).
    public var shown: AlertFiring?
    public var n = 0
    public var firedAt: Date?
    public var firedKind: AlertKind
    /// Why it is quiet now (nil = not quiet).
    public var quiet: QuietReason?
    /// When the next alert is due (nil = never), from the last evaluation.
    public var next: Date?
    /// *Unmute* / *Alert me anyway* at this time: treatments logged up to then and the trend quiets don't quiet it.
    public var liftedAt: Date?
    /// Lifted since the last alert: the next match alerts at once.
    public var liftPending = false
    /// Since when the side has been out of range in a row (by the margin, SPEC §1 #37; nil = it is back): a waiting
    /// first alert counts from here.
    public var outSince: Date?

    init(_ kind: AlertKind, at t: Date) {
        side = kind.side
        start = t
        self.kind = kind
        lastIn = t
        firedKind = kind
        next = t
        outSince = t
    }

    /// Minimum hold time: an episode lasts at least this long after its side last matched.
    static let minHoldMin = 5

    func holdTime(_ s: AlertSettings) -> TimeInterval { TimeInterval(max(s[kind].repeatMin, Self.minHoldMin) * 60) }

    /// The clock was set back by `d`: every time moves with it (what is due stays as far away as it was).
    mutating func shiftBack(_ d: TimeInterval) {
        start = start.shiftedBack(d)
        lastIn = lastIn.shiftedBack(d)
        firedAt = firedAt?.shiftedBack(d)
        next = next?.shiftedBack(d)
        liftedAt = liftedAt?.shiftedBack(d)
        outSince = outSince?.shiftedBack(d)
        switch quiet {
        case .treatment(let k, let at, let until): quiet = .treatment(k, at: at, until: until.shiftedBack(d))
        case .sideMuted(let until): quiet = .sideMuted(until: until.shiftedBack(d))
        case .allMuted(let until): quiet = .allMuted(until: until.shiftedBack(d))
        case .fallingBack, .risingBack, nil: break
        }
    }

    /// The clock was put forward by `d`, and the doses with it: what is compared with their times goes too.
    mutating func dosesForward(_ d: TimeInterval) {
        start.addTimeInterval(d)
        liftedAt?.addTimeInterval(d)
    }
}

/// The source that was being read when Sukrara ended (`AlertEngine.takeSource`).
public struct SourceBefore: Equatable, Sendable {
    public var start: Date
    public var delivered: Bool
    /// The last reading heard.
    public var last: GlucoseSample?
}

extension AlertEngine {
    /// What *No data* counted from before a relaunch, taken out of the engine: a Mac that was off must not ring at its
    /// first input, before the app knows what is set up and has asked it. Nil: no source was read.
    public mutating func takeSource() -> SourceBefore? {
        guard let start = context.sourceStart else { return nil }
        defer {
            context.sourceStart = nil
            sourceDelivered = false
        }
        return SourceBefore(start: start, delivered: sourceDelivered, last: recent.last)
    }

    /// Since when *No data* counts for a source set up in this run (SPEC §1 "The source's start"). Sukrara started again:
    /// the count goes on from where it was, however long that was. If it ran out meanwhile the source is asked first
    /// (`asking`), so it never rings at the start itself.
    public func sourceStart(after before: SourceBefore?, at t: Date) -> Date {
        guard let before else { return t }
        let since = before.delivered ? before.last?.at : [before.last?.at, before.start].compactMap { $0 }.max()
        guard let since, since <= t else { return t }
        return since
    }

    /// What survives a relaunch (SPEC: an update must not take an ongoing alert for a new one and ring again): the open
    /// episodes, the sides' Mute / Remind less, Mute all and the last few minutes of readings (the trend). Not the settings: they are stored on their own (schema key
    /// `alerts`, SPEC §3 JSON) and may come from the wearer.
    public struct Snapshot: Codable, Equatable, Sendable {
        public static let formatVersion = 1
        public var v = Snapshot.formatVersion
        public var episodes: [Episode]
        public var snoozes: SideSnoozes
        public var muteAllUntil: Date?
        /// When the reading source started, and whether it has delivered a reading since (no data counts from the start
        /// until then).
        public var sourceStart: Date?
        public var sourceDelivered: Bool?
        /// The newest time the engine saw: a later launch before it means the clock was set back meanwhile.
        public var lastNow: Date?
        /// The last few minutes of readings: the falling / rising quiet's trend after a relaunch (#193).
        public var recent: [GlucoseSample]?
        /// The source was being asked (`AlertEngine.asking`): the time waited counts on.
        public var asking: Asking?
        /// The source still shows the last reading's number, and the numbers of unknown age (SPEC §1); nil = none.
        public var sameNumber: SameNumber?
        public var held: [GlucoseSample]?
        /// The reading's time whose sensor's end was said (`AlertEngine.sensorIs`); nil = none.
        public var endSaid: Date?
        /// The doses of the last two days and what is known of their ages (#359).
        public var doses: [KnownDose]?

        public init(
            episodes: [Episode], snoozes: SideSnoozes, muteAllUntil: Date?, sourceStart: Date? = nil,
            sourceDelivered: Bool? = nil, lastNow: Date? = nil, recent: [GlucoseSample]? = nil,
            asking: Asking? = nil, sameNumber: SameNumber? = nil, held: [GlucoseSample]? = nil,
            endSaid: Date? = nil, doses: [KnownDose]? = nil
        ) {
            self.episodes = episodes
            self.snoozes = snoozes
            self.muteAllUntil = muteAllUntil
            self.sourceStart = sourceStart
            self.sourceDelivered = sourceDelivered
            self.lastNow = lastNow
            self.recent = recent
            self.asking = asking
            self.sameNumber = sameNumber
            self.held = held
            self.endSaid = endSaid
            self.doses = doses
        }

        public func encoded() -> Data {
            let e = JSONEncoder()
            e.outputFormatting = [.sortedKeys]
            e.dateEncodingStrategy = .secondsSince1970
            return (try? e.encode(self)) ?? Data()
        }

        /// nil when unreadable or of another format version: the caller starts fresh (alerts active, nothing muted).
        public static func decode(_ data: Data) -> Snapshot? {
            let d = JSONDecoder()
            d.dateDecodingStrategy = .secondsSince1970
            guard let s = try? d.decode(Snapshot.self, from: data), s.v == formatVersion else { return nil }
            return s
        }
    }

    public var snapshot: Snapshot {
        let doses = known.saved
        return Snapshot(
            episodes: AlertGroup.allCases.compactMap { episodes[$0] }, snoozes: snoozes, muteAllUntil: muteAllUntil,
            sourceStart: context.sourceStart, sourceDelivered: sourceDelivered, lastNow: clock.lastNow,
            recent: recent.isEmpty ? nil : recent, asking: asking, sameNumber: sameNumber,
            held: held.isEmpty ? nil : held, endSaid: endSaid, doses: doses.isEmpty ? nil : doses)
    }

    /// An engine back in the `snapshot` state at `t` (no evaluation, so nothing rings). A clock set back meanwhile moves
    /// every kept time back with it; episodes over by `t` are dropped, untrustworthy mutes sanitized. The effects are the
    /// firings whose notification was up (`.resume`: show again silently, same id and n, never republish) and the next
    /// timer (`.schedule`).
    public static func restore(_ snapshot: Snapshot?, context: AlertContext, at t: Date) -> (AlertEngine, [AlertEffect])
    {
        var e = AlertEngine(context: context)
        guard let snapshot else { return (e, [.schedule(e.nextCheck(after: t))]) }
        if let start = snapshot.sourceStart {
            e.context.sourceStart = start
            e.sourceDelivered = snapshot.sourceDelivered ?? false
        }
        e.snoozes = snapshot.snoozes
        e.muteAllUntil = snapshot.muteAllUntil
        e.recent = (snapshot.recent ?? []).sorted { $0.at < $1.at }
        e.asking = snapshot.asking
        e.sameNumber = snapshot.sameNumber
        e.held = snapshot.held ?? []
        e.endSaid = snapshot.endSaid
        var kept: [AlertGroup: Episode] = [:]
        for ep in snapshot.episodes { kept[ep.kind.group] = ep }
        e.episodes = kept
        e.clock = ClockWatch(lastNow: snapshot.lastNow)
        e.known = KnownDoses(snapshot.doses ?? [])
        e.movedBack = e.observeClock(t, monotonic: nil)
        e.known.log(context.treatments, at: t)
        e.snoozes.sanitize(at: t)
        if let all = e.muteAllUntil {
            e.muteAllUntil =
                all <= t
                ? nil
                : all >= muteAllForever ? muteAllForever : min(all, t.addingTimeInterval(SettingsSpec.muteAll.max * 60))
        }
        e.inForce = e.settingsInForce(at: t)
        e.resumed = e.recent.last
        // a reading that would still be judged with Sukrara running: the alert up about it goes on, however short its repeat
        let fresh = ([e.resumed].compactMap { $0 } + e.held).contains { t.timeIntervalSince($0.at) <= freshness }
        e.episodes = e.episodes.filter { g, ep in
            ep.lastIn <= t
                && (t.timeIntervalSince(ep.lastIn) < ep.holdTime(e.inForce)
                    || (fresh && g != .noData && ep.shown != nil))
        }
        let resumed = AlertGroup.allCases.compactMap { e.episodes[$0]?.shown }.map(AlertEffect.resume)
        return (e, resumed + [.schedule(e.nextCheck(after: t))])
    }
}
