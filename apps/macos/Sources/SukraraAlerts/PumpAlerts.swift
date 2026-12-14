// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A follower's alert kinds for the wearer's pump alarms (contracts/alerts/SPEC.md §8; Android's PumpAlertKind the
/// same): `alarms` are the pump's alarms it rings for, `onByDefault` the three that stop insulin (docs/50 E7).
public enum PumpAlertKind: String, CaseIterable, Codable, Sendable {
    case stopped = "pump_stopped"
    case blocked = "pump_blocked"
    case empty = "pump_empty"
    case insulinLow = "pump_insulin_low"
    case batteryLow = "pump_battery_low"
    case automation = "pump_automation"
    case bg = "pump_bg"

    public var alarms: Set<AlarmKind> {
        switch self {
        case .stopped: [.deliveryStopped, .batteryEmpty, .podExpired, .siteDetached]
        case .blocked: [.occlusion]
        case .empty: [.insulinEmpty]
        case .insulinLow: [.insulinLow]
        case .batteryLow: [.batteryLow]
        case .automation: [.automationExit]
        case .bg: [.bgRequired]
        }
    }

    public var onByDefault: Bool { self == .stopped || self == .blocked || self == .empty }

    /// The kinds on by default (schema `alerts.pump`).
    public static let defaults: Set<PumpAlertKind> = Set(allCases.filter(\.onByDefault))

    /// The kind that rings for the pump's `alarm`, or nil: not followed (a lost link, the sensor's signal, other).
    public static func of(_ alarm: AlarmKind) -> PumpAlertKind? { allCases.first { $0.alarms.contains(alarm) } }

    /// As stored (`alerts.pump`): the kinds' ids comma-separated, in this order.
    public static func encode(_ kinds: Set<PumpAlertKind>) -> String {
        allCases.filter(kinds.contains).map(\.rawValue).joined(separator: ",")
    }

    /// A stored list back; an id this app doesn't know is left out.
    public static func decode(_ text: String) -> Set<PumpAlertKind> {
        Set(
            text.split(separator: ",", omittingEmptySubsequences: false).compactMap {
                PumpAlertKind(rawValue: $0.trimmingCharacters(in: .whitespaces))
            })
    }
}

/// What the follower's pump alerts do (SPEC §8): ring, show again without sound, or take the notification away.
public enum PumpAlertEffect: Equatable, Sendable {
    /// Rings once with `cause`'s words (its start is when the alarm began).
    case ring(PumpAlertKind, cause: PumpAlarm)
    /// On screen again without sound: another cause of the kind while it is up, or a restart's resume.
    case show(PumpAlertKind, cause: PumpAlarm)
    case clear(PumpAlertKind)

    public var kind: PumpAlertKind {
        switch self {
        case .ring(let k, _), .show(let k, _), .clear(let k): k
        }
    }
}

/// THE follower's pump alert rules (SPEC §8; Android's PumpAlerts the same), pure: `feed` the wearer's newest pump
/// event (nil = nothing heard yet in this run, which changes nothing), then `evaluate` with this device's kinds and its
/// Mute all. Runs only on a device that follows someone; the wearer's phone never does.
public struct PumpAlerts: Sendable {
    /// One kind up, as saved: the alarms open with it (`<alarm id>@<t>`), the one its words name, whether it rang,
    /// swiped.
    public struct Saved: Codable, Equatable, Sendable {
        public var k: String
        public var open: [String]
        public var cause: String
        public var code: String?
        public var rang: Bool
        public var seen: Bool
    }

    public struct State: Codable, Equatable, Sendable {
        public var up: [Saved] = []
        public init(up: [Saved] = []) { self.up = up }
    }

    private struct Key: Hashable, Sendable {
        var alarm: AlarmKind
        var t: Int64
        var text: String { "\(alarm.rawValue)@\(t)" }
        init(_ alarm: AlarmKind, _ t: Int64) {
            self.alarm = alarm
            self.t = t
        }
        init?(_ text: String) {
            guard let at = text.lastIndex(of: "@"), at > text.startIndex,
                let alarm = AlarmKind(rawValue: String(text[..<at])),
                let t = Int64(text[text.index(after: at)...])
            else { return nil }
            self.init(alarm, t)
        }
    }

    private struct Up: Sendable {
        var open: Set<Key>
        var cause: PumpAlarm
        var rang: Bool
        var seen: Bool
    }

    private var up: [PumpAlertKind: Up] = [:]
    private var feedNow: PumpAlarmsNow?

    public init(_ saved: State? = nil) {
        for s in saved?.up ?? [] {
            guard let kind = PumpAlertKind(rawValue: s.k), let cause = Key(s.cause) else { continue }
            up[kind] = Up(
                open: Set(s.open.compactMap(Key.init)), cause: PumpAlarm(kind: cause.alarm, code: s.code, t: cause.t),
                rang: s.rang, seen: s.seen)
        }
    }

    /// The kinds whose notification is up now (rang, not ended).
    public var showing: Set<PumpAlertKind> { Set(up.filter { $0.value.rang && !$0.value.seen }.keys) }

    /// The wearer's newest pump event (nil = not heard yet in this run: nothing changes).
    public mutating func feed(_ now: PumpAlarmsNow?) { feedNow = now }

    /// The rules at `now` with this device's `kinds` (none while its alerts are off) and its Mute all (`muteAllUntil`,
    /// 0 = off): what to ring, show and take away.
    public mutating func evaluate(kinds: Set<PumpAlertKind>, muteAllUntil: Int64, now: Int64) -> [PumpAlertEffect] {
        var out: [PumpAlertEffect] = []
        let muted = muteAllUntil > now
        let f = feedNow
        for kind in PumpAlertKind.allCases {
            if !kinds.contains(kind) || f?.pump == false {
                end(kind, &out)
                continue
            }
            // old pump data (or none heard yet) never rings and never clears (SPEC §8)
            guard let f, f.fresh(now) else { continue }
            let open = f.open.filter { $0.cleared == nil && kind.alarms.contains($0.kind) && $0.t <= max(f.t, now) }
            if open.isEmpty {
                end(kind, &out)
                continue
            }
            let keys = Set(open.map { Key($0.kind, $0.t) })
            let cause = open.max { ($0.t, $0.kind.rawValue) < ($1.t, $1.kind.rawValue) }!
            if var st = up[kind], !st.open.isDisjoint(with: keys) {
                st.open = keys
                if !st.rang && !muted {
                    st.rang = true
                    st.seen = false
                    st.cause = cause
                    out.append(.ring(kind, cause: cause))
                } else if cause != st.cause {
                    st.cause = cause
                    if st.rang && !st.seen { out.append(.show(kind, cause: cause)) }
                }
                up[kind] = st
            } else {
                // a new alarm: none of those it rang for is still open
                if up[kind]?.rang == true && muted { out.append(.clear(kind)) }
                up[kind] = Up(open: keys, cause: cause, rang: !muted, seen: false)
                if !muted { out.append(.ring(kind, cause: cause)) }
            }
        }
        return out
    }

    /// The person swiped or clicked `kind` away: it stays away until its next ring.
    public mutating func seen(_ kind: PumpAlertKind) { up[kind]?.seen = true }

    /// After a restart: what is still up, shown again without sound (unless swiped away).
    public func resume() -> [PumpAlertEffect] {
        PumpAlertKind.allCases.compactMap { k in
            guard let u = up[k], u.rang, !u.seen else { return nil }
            return .show(k, cause: u.cause)
        }
    }

    /// This device no longer follows that person: every notification goes, nothing is kept.
    public mutating func clearAll() -> [PumpAlertEffect] {
        let out = PumpAlertKind.allCases.filter { up[$0]?.rang == true }.map { PumpAlertEffect.clear($0) }
        up = [:]
        feedNow = nil
        return out
    }

    /// When to evaluate again: the end of Mute all while an alarm waits for it to ring; nil = only on new input.
    public func nextCheckAt(muteAllUntil: Int64, now: Int64) -> Int64? {
        guard muteAllUntil > now, muteAllUntil != Int64.max, up.values.contains(where: { !$0.rang }) else { return nil }
        return muteAllUntil
    }

    public var snapshot: State {
        State(
            up: PumpAlertKind.allCases.compactMap { k in
                guard let u = up[k] else { return nil }
                return Saved(
                    k: k.rawValue, open: u.open.map(\.text).sorted(), cause: Key(u.cause.kind, u.cause.t).text,
                    code: u.cause.code, rang: u.rang, seen: u.seen)
            })
    }

    private mutating func end(_ kind: PumpAlertKind, _ out: inout [PumpAlertEffect]) {
        guard let st = up.removeValue(forKey: kind) else { return }
        if st.rang { out.append(.clear(kind)) }
    }
}
