// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A follower that mirrors the wearer's alerts (SPEC §2, §4, source "wearer"): which of the wearer's `alert` events
/// show on this device, and this device's own notification actions on them. Strictly local: the wearer never hears of
/// them and keeps publishing what its rules decide.
/// - *Mute* drops the wearer's alerts of that side while it lasts, *Mute all* every alert;
/// - *Remind less* shows a repeat only once `relaxMin` has passed since the last one shown here (a more severe kind of
///   the side always shows);
/// - both end at their time or back by the margin on the readings this device gets (`reading`). While this device mirrors, they
///   are kept here alone (`takeMutes`): only what holds the wearer's alerts back knows whether it still does (#385);
/// - *Unmute*, *Remind as usual* and *Unmute all* let the wearer's newest firing ring (dropped or skipped here) if it isn't over:
///   they only say that it is owed, and `look` alone decides, for every way out alike.
///
/// Codable so this device's Mute / Mute all survive a relaunch (the app stores it next to the engine snapshot and
/// calls `sanitize(at:)` after decoding).
public struct AlertMirror: Codable, Equatable, Sendable {
    private struct Shown: Codable, Equatable, Sendable {
        var at: Date
        var kind: AlertKind
    }

    private struct Newest: Codable, Equatable, Sendable {
        var id: String
        var kind: AlertKind
        /// The threshold it rang at, and the time of the glucose known here when it came (`lasts`; nil = not kept yet).
        var threshold: Double?
        var since: Date?
        /// #39: nobody answered it on the wearer's phone (nil = no).
        var escalated: Bool?
    }

    /// What `look` did: the groups whose alert leaves the screen, what rings now, as the kind it is now, and the groups whose alert is
    /// there again without sound.
    public struct Looked: Equatable, Sendable {
        public struct Ring: Equatable, Sendable {
            public var id: String
            public var kind: AlertKind
            public var escalated: Bool
        }
        public var gone: [AlertGroup] = []
        public var rings: [Ring] = []
        public var shows: [AlertGroup] = []
    }

    public internal(set) var snoozes = SideSnoozes()
    /// *Mute all* on this device until then (nil = off, `muteAllForever` = until turned off).
    public private(set) var muteAllUntil: Date?
    /// group → when and which kind this device last showed (Remind less spaces the wearer's repeats).
    private var lastShown: [AlertGroup: Shown] = [:]
    /// group → id of the wearer's firing whose notification is up here.
    private var shown: [AlertGroup: Newest] = [:]
    /// group → the wearer's newest firing, shown here or not.
    private var newest: [AlertGroup: Newest] = [:]
    /// groups whose newest firing the wearer has cleared.
    private var newestCleared: Set<AlertGroup> = []
    /// #39: groups whose escalation already showed here (it breaks through this device's quiet states once).
    private var escalated: Set<AlertGroup> = []
    /// Groups whose newest firing this device held back: it shows once nothing holds it, if it isn't over (nil = none).
    private var owed: Set<AlertGroup>?
    /// The alerts that a start took off the screen, as nobody knew whether they last: up again once somebody does (nil = none).
    private var hidden: [AlertGroup: Newest]?

    /// Remind less counts from one alert's arrival here to the next one's, and the first may have been longer on its way: the
    /// repeat that is due isn't left for the one after it. The wearer's repeats are whole minutes apart (#385).
    static let onItsWay: TimeInterval = 60

    public init() {}

    public func muteAllEnd(at t: Date) -> Date? { muteAllUntil.flatMap { $0 > t ? $0 : nil } }
    public func isShowing(_ group: AlertGroup) -> Bool { shown[group] != nil }
    /// #39: the wearer's very low of `group` shows here escalated (nobody answered it on the wearer's phone).
    public func isEscalated(_ group: AlertGroup) -> Bool { escalated.contains(group) }

    /// The wearer fired `f`, heard at `at` on this device's clock, the one its Mutes are kept on: true = show
    /// it here. `escalated` (#39: nobody answered the very low
    /// on the wearer's phone and this device takes escalations): its first escalation shows whatever this device's Mute,
    /// Remind less or Mute all say; the escalated repeats after it follow them again. `last`: the newest reading here. With this
    /// device's alerts turned off (`on` false) it is only noted.
    public mutating func fire(
        _ f: AlertFiring, at: Date, last: GlucoseSample? = nil, on: Bool = true, escalated esc: Bool = false
    ) -> Bool {
        let kind = f.kind
        let side = kind.side
        let g = kind.group
        let breaks = on && esc && !escalated.contains(g)
        if newest[g]?.id == f.id && !breaks {  // the same firing again (BLE and several relays)
            // with alerts off here: nobody has answered it on the wearer's phone meanwhile
            if !on && esc && !newestCleared.contains(g) { newest[g]?.escalated = true }
            return false
        }
        note(f, at: at, last: last)
        if esc { newest[g]?.escalated = true }
        if breaks {
            escalated.insert(g)
            shown[g] = newest[g]
            lastShown[g] = Shown(at: at, kind: kind)
            return true
        }
        let sn = snoozes[side]
        let muted = (sn?.isMuted(at: at) ?? false) || muteAllEnd(at: at) != nil
        let relaxed =
            sn.map { sn in
                sn.relaxMin > 0
                    && lastShown[g].map { last in
                        last.kind.side == side && kind.severity <= last.kind.severity
                            && at.timeIntervalSince(last.at) < TimeInterval(sn.relaxMin * 60) - Self.onItsWay
                    } ?? false
            } ?? false
        if !on || muted || relaxed { return false }
        shown[g] = newest[g]
        lastShown[g] = Shown(at: at, kind: kind)
        return true
    }

    /// The wearer shows `f` again without sound (`show`, SPEC §4): true = show it here silently.
    /// Not when it is the same one again, this device's Mute / Mute all quiets the side or its alerts are off; it isn't a ring, so
    /// Remind less doesn't space it.
    public mutating func show(_ f: AlertFiring, at: Date, last: GlucoseSample? = nil, on: Bool = true) -> Bool {
        let g = f.kind.group
        if newest[g]?.id == f.id { return false }
        note(f, at: at, last: last)
        if !on || (snoozes[f.kind.side]?.isMuted(at: at) ?? false) || muteAllEnd(at: at) != nil { return false }
        shown[g] = newest[g]
        return true
    }

    /// The wearer's newest firing is `f`, heard at `t` with `last` the newest reading here.
    private mutating func note(_ f: AlertFiring, at t: Date, last: GlucoseSample?) {
        let g = f.kind.group
        // the wearer's clock may be ahead
        let since = max(min(f.reading?.at ?? f.at, t), min(last?.at ?? .distantPast, t))
        newest[g] = Newest(id: f.id, kind: f.kind, threshold: f.threshold, since: since)
        newestCleared.remove(g)
    }

    /// The wearer cleared its firing `id` of `kind`'s group: true = the notification shown here goes. That's the firing
    /// shown here, or the wearer's newest one (a repeat skipped here left the earlier one up). A late older clear
    /// changes nothing.
    public mutating func clear(_ kind: AlertKind, id: String) -> Bool {
        let g = kind.group
        if newest[g]?.id == id {
            newestCleared.insert(g)
            escalated.remove(g)
        }
        guard let cur = shown[g], cur.id == id || newest[g]?.id == id else { return false }
        shown[g] = nil
        return true
    }

    /// #39: the wearer answered the escalated very low of `kind`'s group: the id of the notification shown here, to show
    /// again plain and without sound (nil: none escalated here, or it isn't showing).
    public mutating func answered(_ kind: AlertKind) -> String? {
        let g = kind.group
        newest[g]?.escalated = nil
        shown[g]?.escalated = nil
        hidden?[g]?.escalated = nil
        guard escalated.remove(g) != nil else { return nil }
        return shown[g]?.id
    }

    /// A reading this device got at `t` (nil = none recent): ends a side's Mute / Remind less back by the margin.
    public mutating func reading(_ r: GlucoseSample?, _ s: AlertSettings, at t: Date) -> [AlertSide] {
        snoozes.advance(at: t, backMin: s.notificationActions.backMin) { side in
            guard let r, t.timeIntervalSince(r.at) <= AlertEngine.freshness else { return nil }
            return isBackByMargin(side, r, s)
        }
    }

    /// This device's *Mute* on `side` until `until`: true = an alert of it was showing (it goes).
    public mutating func mute(_ side: AlertSide, until: Date) -> Bool {
        snoozes.mute(side, until: until)
        let g = side.mainKind.group
        guard shown[g]?.kind.side == side else { return false }
        shown[g] = nil
        return true
    }

    public mutating func remindLess(_ side: AlertSide, relaxMin: Int) { snoozes.relax(side, relaxMin: relaxMin) }

    /// *Mute all* until `until`: the groups whose alert was showing (they go).
    public mutating func muteAll(until: Date) -> [AlertGroup] {
        muteAllUntil = until
        let gone = AlertGroup.allCases.filter { shown[$0] != nil }
        shown = [:]
        return gone
    }

    /// *Unmute* on `side` at `t`: the wearer's newest firing is owed (`look`).
    public mutating func unmute(_ side: AlertSide, at t: Date) { if snoozes.unmute(side, at: t) { owe(side) } }

    /// *Remind as usual* on `side`: like `unmute`, for a repeat that was skipped.
    public mutating func remindAsUsual(_ side: AlertSide) { if snoozes.unrelax(side) { owe(side) } }

    /// *Unmute all*: what it held back is owed (`look`).
    public mutating func unmuteAll() { muteAllUntil = nil }

    /// The wearer's newest firing is to show here if it is of `side` (`look`).
    private mutating func owe(_ side: AlertSide) {
        let g = side.mainKind.group
        if newest[g]?.kind.side == side { owed = (owed ?? []).union([g]) }
    }

    /// The one place that ends the wearer's alerts without the wearer's word, and that rings what this device held back (SPEC §4
    /// "How long theirs lasts here", #395). It comes after everything that this device hears or does, and when a Mute all ends.
    /// `last`: the newest reading here, `s`: the rules in force, `doses`: the log, which the wearer shares.
    ///
    /// - One that is over by the glucose (`lasts`) goes, shown or not: its end may have been missed. So does a low once the wearer's
    ///   phone says high.
    /// - With alerts off or in a *Mute all* nothing of the wearer's rings, and all of it is owed.
    /// - Then what is owed rings, if it lasts, as the level that is now. While nobody knows it waits for a glucose that says so, and
    ///   while a treatment quiets it for the wearer's phone's next ring. What the side's own Mute still holds back is left to that
    ///   ring too, as at the end of that Mute.
    /// - What a start took away (`dropOld`) is there again, without sound, as it has rung.
    public mutating func look(
        _ last: GlucoseSample?, _ s: AlertSettings, doses: [AlertTreatment] = [], at t: Date
    ) -> Looked {
        var out = Looked(gone: endOver(last, s, at: t))
        if !s.on {
            out.gone += AlertGroup.allCases.filter { shown[$0] != nil }
            shown = [:]
        }
        guard s.on, muteAllEnd(at: t) == nil else {
            owed = newest.isEmpty ? nil : Set(newest.keys)
            hidden = nil
            return out
        }
        muteAllUntil = nil
        for g in AlertGroup.allCases where owed?.contains(g) == true {
            guard var n = newest[g], !newestCleared.contains(g), shown[g]?.id != n.id,
                snoozes[n.kind.side]?.isMuted(at: t) != true
            else {
                owed?.remove(g)
                continue
            }
            // the wearer's word that it got worse or better may have been missed: a very low never rings as a low because its first
            // alert didn't get here
            let now = kindNow(n, last, s, at: t)
            guard lasts(n, last, s, at: t) == true, !treated(now, since: n.since, s, doses, at: t) else { continue }
            owed?.remove(g)
            if now != n.kind {
                n.kind = now
                n.threshold = s[now].threshold
                if now != .veryLow { n.escalated = nil }
                newest[g] = n
            }
            shown[g] = n
            lastShown[g] = Shown(at: t, kind: n.kind)
            if n.escalated == true { escalated.insert(g) }
            out.rings.append(.init(id: n.id, kind: n.kind, escalated: n.escalated == true))
        }
        if owed?.isEmpty == true { owed = nil }
        for g in AlertGroup.allCases {
            guard let was = hidden?[g] else { continue }
            guard let n = newest[g], !newestCleared.contains(g), shown[g] == nil, n.kind.side == was.kind.side,
                snoozes[n.kind.side]?.isMuted(at: t) != true
            else {
                hidden?[g] = nil
                continue
            }
            guard lasts(n, last, s, at: t) == true,
                !treated(kindNow(n, last, s, at: t), since: n.since, s, doses, at: t)
            else { continue }
            hidden?[g] = nil
            shown[g] = was
            if was.escalated == true { escalated.insert(g) }
            out.shows.append(g)
        }
        if hidden?.isEmpty == true { hidden = nil }
        return out
    }

    /// The level that the wearer's firing `n` is now: its own, or that of the `last` reading on its side.
    private func kindNow(_ n: Newest, _ last: GlucoseSample?, _ s: AlertSettings, at t: Date) -> AlertKind {
        guard n.kind.group == .level, let now = AlertEngine.level(of: news(n, last, at: t), s, at: t),
            now.side == n.kind.side
        else { return n.kind }
        return now
    }

    /// A treatment logged after `since` quiets `kind` at `t` (SPEC §2: a treatment quiets the followers alike), or did until a minute
    /// ago: the wearer's phone rings when that is over, and its ring is on its way, so it doesn't come second.
    private func treated(
        _ kind: AlertKind, since: Date?, _ s: AlertSettings, _ doses: [AlertTreatment], at t: Date
    ) -> Bool {
        var theirs = s
        theirs.wearersOwn = false
        guard let by = theirs.quietedBy(kind) else { return false }
        let window = TimeInterval(s.quietRule(by).min * 60) + Self.onItsWay
        return doses.contains {
            $0.kind == by && $0.at > since ?? .distantPast && $0.at <= t && t.timeIntervalSince($0.at) < window
        }
    }

    /// The wearer's alerts that are over by the glucose count as cleared: the groups of those that showed here (they go). So does one
    /// whose group says the other side now: its end was missed, and that one may be muted here.
    public mutating func endOver(_ last: GlucoseSample?, _ s: AlertSettings, at t: Date) -> [AlertGroup] {
        AlertGroup.allCases.filter { g in
            if let up = shown[g], let n = newest[g], n.kind.side != up.kind.side {
                shown[g] = nil
                return true
            }
            guard let n = newest[g], !newestCleared.contains(g), lasts(n, last, s, at: t) == false else { return false }
            return clear(n.kind, id: n.id)
        }
    }

    /// Whether the wearer's firing `n` lasts, by the glucose alone; nil = nobody knows here. Only a reading that came after the
    /// alert and is newer than its glucose can end it: by their times alone one from before would, once the wearer's clock was
    /// changed. While there is none it lasts as long as its glucose is fresh.
    private func lasts(_ n: Newest, _ last: GlucoseSample?, _ s: AlertSettings, at t: Date) -> Bool? {
        if let r = news(n, last, at: t) { return stillHolds(n.kind, n.threshold ?? s[n.kind].threshold, at: r, s) }
        return n.since.map { t.timeIntervalSince($0) <= AlertEngine.freshness } == true ? true : nil
    }

    /// `last`, if it says something new of `n`.
    private func news(_ n: Newest, _ last: GlucoseSample?, at t: Date) -> GlucoseSample? {
        guard let last, last.at > n.since ?? .distantPast, t.timeIntervalSince(last.at) <= AlertEngine.freshness
        else { return nil }
        return last
    }

    /// When a Mute or Mute all of this device ends next (the timer), or nil.
    public func nextCheck(after t: Date) -> Date? {
        (snoozes.all.values.compactMap(\.until) + [muteAllUntil].compactMap { $0 })
            .filter { $0 > t && $0 < muteAllForever }.min()
    }

    /// The clock was set back by `d`: this device's mutes keep their length.
    public mutating func shiftBack(_ d: TimeInterval) {
        snoozes.shiftBack(d)
        muteAllUntil = muteAllUntil?.shiftedBack(d)
        for g in Array(lastShown.keys) { lastShown[g]?.at.addTimeInterval(-d) }
        for g in AlertGroup.allCases {
            newest[g]?.since?.addTimeInterval(-d)
            shown[g]?.since?.addTimeInterval(-d)
            hidden?[g]?.since?.addTimeInterval(-d)
        }
    }

    /// After a restore at `t`: cuts mutes that reach implausibly far (clock changes, a damaged file), as `AlertEngine.restore` does
    /// for the engine's own. One that ended quiets nothing here (`look` asks what is muted then). One on no data is the engine's
    /// alone: kept here too, by an older version, it was said twice (#385).
    public mutating func sanitize(at t: Date) {
        snoozes.sanitize(at: t)
        snoozes.drop(.noData)
        if let all = muteAllUntil {
            muteAllUntil =
                all <= t
                ? nil
                : all >= muteAllForever ? muteAllForever : min(all, t.addingTimeInterval(SettingsSpec.muteAll.max * 60))
        }
    }

    /// This device's Mute and Remind less now on the wearer's alerts, as the UI shows them (Android's `AlertUiState.ofMirror`).
    public func quiets(_ s: AlertSettings, at t: Date) -> [AlertUIState.Quiet] {
        snoozes.active(at: t).sorted { $0.key < $1.key }.map { side, sn in
            let k = side.mainKind
            return AlertUIState.Quiet(
                kind: k, isOn: shown[k.group]?.kind.side == side, quiet: sn.until.map { .sideMuted(until: $0) },
                relaxMin: sn.relaxMin, canRelax: !sn.isRelaxed && s.canRelax(k))
        }
    }

    /// The wearer's alert of `group` doesn't show here any more.
    public mutating func hide(_ group: AlertGroup) {
        shown[group] = nil
        hidden?[group] = nil
    }

    /// After a start at `t`: what was up here goes when its newest glucose, its own or the `last` reading, is too old to alert (the
    /// groups of those that go). Whether it is over nobody knows here, as the wearer's word may have been missed: with the first
    /// glucose that says that it lasts it is there again, without sound (`look`).
    public mutating func dropOld(_ last: GlucoseSample?, at t: Date) -> [AlertGroup] {
        let old = AlertGroup.allCases.filter { g in
            guard let up = shown[g] else { return false }
            return ![last?.at, up.since, newest[g]?.since].compactMap { $0 }
                .contains { t.timeIntervalSince($0) <= AlertEngine.freshness }
        }
        for g in old {
            hidden = (hidden ?? [:]).merging([g: shown[g]].compactMapValues { $0 }) { $1 }
            shown[g] = nil
            escalated.remove(g)
        }
        return old
    }

    /// Alerts off: nothing of the wearer's shows here.
    public mutating func forgetShown() { shown = [:] }

    /// Not mirroring any more (own rules): what the wearer has up isn't known here from now on, so nothing of it shows again when
    /// this device's Mute all ends (#385). Its own Mutes stay.
    public mutating func forgetWearer() {
        shown = [:]
        newest = [:]
        newestCleared = []
        escalated = []
        owed = nil
        hidden = nil
    }
}

extension AlertEngine {
    /// This device mirrors the wearer's alerts now, which are the same person's: its Mute and Remind less go to who shows the
    /// alerts, `mirror` (SPEC §2 "Scope and end"). No data stays this device's own.
    public mutating func giveMutes(to mirror: inout AlertMirror) { mirror.snoozes.take(from: &snoozes) }

    /// Its own rules again: they come back.
    public mutating func takeMutes(from mirror: inout AlertMirror) { snoozes.take(from: &mirror.snoozes) }
}
