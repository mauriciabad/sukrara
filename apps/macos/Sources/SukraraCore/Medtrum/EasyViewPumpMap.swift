// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A mode or alarm EasyView said in earlier answers: since when, who (a mode) or the pump's code (an alarm).
public struct EasyViewSeen: Codable, Equatable, Sendable {
    public var since: Int64
    public var by: String?
    public var code: String?

    public init(since: Int64, by: String? = nil, code: String? = nil) {
        self.since = since
        self.by = by
        self.code = code
    }
}

/// What the next answer's mapping needs from the earlier ones (kept in the source's state file): the modes and
/// alarms running, the suspend before a low, the patch's start.
public struct EasyViewPumpMemory: Codable, Equatable, Sendable {
    /// Modes running, by `ModeKind` raw value.
    public var modes: [String: EasyViewSeen] = [:]
    /// Alarms said, by `AlarmKind` raw value.
    public var alarms: [String: EasyViewSeen] = [:]
    /// Since when the pump holds insulin for a low (nil = it doesn't).
    public var low: Int64?
    /// The patch's start as last said (nil = none known).
    public var patch: Int64?

    public init(
        modes: [String: EasyViewSeen] = [:], alarms: [String: EasyViewSeen] = [:], low: Int64? = nil,
        patch: Int64? = nil
    ) {
        self.modes = modes
        self.alarms = alarms
        self.low = low
        self.patch = patch
    }
}

/// THE Medtrum source's pump data (contracts/sources/medtrum/pump.json; Android's `EasyViewPumpMap`): one EasyView
/// `pump_status` → one `PumpUpdate` for the pump hub, the modes, alarms and the low suspend opened when first said and
/// closed at the first answer that no longer says them. No live rate, no automation, no boluses: EasyView says none
/// in a way any source explains (contracts/sources/medtrum/README.md "Left out, and why").
public enum EasyViewPumpMap {
    public static let model = "medtrum_nano"
    /// The set type the patch badge counts (contracts/pump/sets.json).
    public static let patchType = "medtrum-nano"
    public static let patchDays = 3
    /// A patch start said again within this of the one kept is the same patch.
    public static let samePatchS: Int64 = 3600

    static let running: Set<Int> = [6, 32, 33]
    static let low: Set<Int> = [64, 65]
    static let pause: Set<Int> = [1, 2, 3, 4, 5, 69]
    /// The pump stopped itself: code → the alarm it raises.
    static let stopped: [Int: AlarmKind] = [
        66: .deliveryStopped, 67: .deliveryStopped, 68: .deliveryStopped, 96: .occlusion, 97: .podExpired,
        98: .insulinEmpty, 99: .deliveryStopped, 100: .deliveryStopped, 101: .deliveryStopped, 102: .batteryEmpty,
        103: .deliveryStopped, 128: .deliveryStopped,
    ]
    /// A patch is on the body: its remaining time counts.
    static let patchOn: Set<Int> = running.union(low).union([66, 67, 68, 69, 96, 97, 98, 99, 100, 101, 102, 103])

    /// Who the Medtrum source is to the hub (EasyFollow's ~2 min, the patch's data about as late).
    public static let info = PumpSourceInfo(
        id: "medtrum", model: model, algorithm: .unknown,
        caps: PumpCaps(
            liveRate: false, separatesAutoBoluses: false, sendsIob: true, sendsMinus: false, sendsMax: false,
            liveBolus: false),
        rank: .online, everyS: Int64(EasyViewPoll.every), delayS: 120)

    /// The hub's id for the pump account `email` reads of `uid` (`medtrum:…`): another account or person is another one
    /// (Android's `EasyViewPump.idOf`).
    public static func id(email: String, uid: String) -> String {
        PumpPerson.id(info.id, email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() + "/" + uid)
    }

    /// What delivery a status code says (nil = nothing).
    static func delivery(_ code: Int?) -> (DeliveryKind, SuspendWhy?)? {
        guard let code else { return nil }
        if running.contains(code) { return (.unknown, nil) }
        if low.contains(code) { return (.suspended, .low) }
        if pause.contains(code) { return (.suspended, .person) }
        if stopped[code] != nil { return (.suspended, .fault) }
        return nil
    }

    /// `ps` (one person's `pump_status`) → its update (nil: no updateTime) and the memory for the next one.
    public static func update(_ ps: [String: Any], memory: EasyViewPumpMemory) -> (PumpUpdate?, EasyViewPumpMemory) {
        guard let time = EasyView.num(ps, "updateTime") else { return (nil, memory) }
        let t = Int64(time)
        let code = EasyView.num(ps, "status").map { Int($0) }
        var mem = memory

        var want: [ModeKind: ModeBy] = [:]
        if let code, pause.contains(code) { want[.pause] = .person }
        if let code, stopped[code] != nil { want[.stopped] = .pump }
        var modes: [PumpMode] = []
        for kind in [ModeKind.stopped, .pause] {
            let had = mem.modes[kind.rawValue]
            if let by = want[kind] {
                let since = had?.since ?? t
                mem.modes[kind.rawValue] = EasyViewSeen(since: since, by: by.rawValue)
                modes.append(mode(kind, since: since, end: nil, by: by))
            } else if let had {
                mem.modes[kind.rawValue] = nil
                modes.append(mode(kind, since: had.since, end: t, by: had.by.flatMap(ModeBy.init) ?? .person))
            }
        }

        var wantA: [String: String] = [:]
        if let code, let kind = stopped[code] { wantA[kind.rawValue] = String(code) }
        var alarms: [PumpAlarm] = []
        var open: [PumpAlarm] = []
        for kind in Set(wantA.keys).union(mem.alarms.keys).sorted() {
            guard let k = AlarmKind(rawValue: kind) else { continue }
            let had = mem.alarms[kind]
            if let c = wantA[kind] {
                let since = had.flatMap { $0.code == c ? $0.since : nil } ?? t
                mem.alarms[kind] = EasyViewSeen(since: since, code: c)
                let a = PumpAlarm(kind: k, code: c, t: since)
                alarms.append(a)
                open.append(a)
            } else if let had {
                mem.alarms[kind] = nil
                alarms.append(PumpAlarm(kind: k, code: had.code, t: had.since, cleared: t))
            }
        }

        var intervals: [DeliveryInterval] = []
        if let code, low.contains(code) {
            let since = mem.low ?? t
            mem.low = since
            intervals.append(DeliveryInterval(kind: .suspended, start: since, why: .low))
        } else if let since = mem.low {
            intervals.append(DeliveryInterval(kind: .suspended, start: since, end: t, why: .low))
            mem.low = nil
        }

        var parts: [PumpPart] = []
        if let code, patchOn.contains(code), let left = EasyView.num(ps, "remainingTime"), left > 0 {
            var start = t + Int64(left) * 60 - Int64(patchDays) * 86_400
            if let kept = mem.patch, abs(start - kept) <= samePatchS { start = kept }
            mem.patch = start
            parts.append(
                PumpPart(kind: .site, look: .pod, type: patchType, lifeDays: patchDays, start: start, by: .pump))
        }

        let iob = EasyView.num(ps, "iob").map { PumpIob(units: $0, counts: .bolus, t: t) }
        var status = PumpStatus(t: t)
        status.model = model
        status.algorithm = .unknown
        status.delivery = delivery(code).map { PumpDeliveryNow(kind: $0.0, why: $0.1, t: t) }
        status.iob = iob
        status.insulin = EasyView.num(ps, "remainingDose").map { PumpInsulin(units: $0, t: t) }
        status.alarm = open.max { ($0.t, $0.kind.rawValue) < ($1.t, $1.kind.rawValue) }
        let u = PumpUpdate(
            status: status, iob: iob.map { [IobPoint(t: $0.t, units: $0.units)] } ?? [], intervals: intervals,
            modes: modes, parts: parts, alarms: alarms)
        return (u, mem)
    }

    static func mode(_ kind: ModeKind, since: Int64, end: Int64?, by: ModeBy) -> PumpMode {
        PumpMode(id: "medtrum-\(kind.rawValue)-\(since)", kind: kind, start: since, end: end, by: by)
    }
}
