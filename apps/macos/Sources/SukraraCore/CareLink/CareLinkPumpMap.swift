// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A mode or alarm the pump said in earlier answers: since when, and the words it came with.
public struct CareLinkSeen: Codable, Equatable, Sendable {
    public var since: Int64
    public var name: String?
    public var target: Double?
    public var expectedEnd: Int64?
    public var by: String?

    public init(
        since: Int64, name: String? = nil, target: Double? = nil, expectedEnd: Int64? = nil, by: String? = nil
    ) {
        self.since = since
        self.name = name
        self.target = target
        self.expectedEnd = expectedEnd
        self.by = by
    }
}

/// What the next answer's mapping needs from the earlier ones (kept in the source's state): what ran, the battery.
public struct CareLinkPumpMemory: Codable, Equatable, Sendable {
    /// Modes running, by `ModeKind` raw value.
    public var modes: [String: CareLinkSeen] = [:]
    /// Alarms said, by `AlarmKind` raw value.
    public var alarms: [String: CareLinkSeen] = [:]
    public var battery: Double?

    public init(modes: [String: CareLinkSeen] = [:], alarms: [String: CareLinkSeen] = [:], battery: Double? = nil) {
        self.modes = modes
        self.alarms = alarms
        self.battery = battery
    }
}

/// THE MiniMed source's pump data (contracts/sources/carelink/pump.json; Android's `CareLinkPumpMap`): one CareLink
/// answer (`CareLink.display`) → one `PumpUpdate` for the pump hub, the modes and alarms opened when first said and
/// closed at the first answer that no longer says them. A dose-only, pump-run 780G: automatic doses in 5-min pulses
/// and auto corrections told apart, its own active insulin, no live rate, no live bolus.
public enum CareLinkPumpMap {
    /// The 780G's Temp Target (docs/53 §1.2).
    public static let tempTargetMgdl = 150.0
    /// The pump battery rising this much at once: a new AA.
    public static let batteryNewPct = 20.0

    /// A suspend marker stamped further before the status isn't this answer's (it lists 24 h): its clock is wrong (#315).
    static let suspendOldestS: Int64 = 2 * 86_400

    static let low: Set<String> = ["SUSPENDED_BEFORE_LOW", "SUSPENDED_ON_LOW"]
    static let pause: Set<String> = ["DELIVERY_SUSPEND", "LOAD_RESERVOIR"]
    static let order: [ModeKind] = [.stopped, .pause, .limited, .manual, .less]

    /// Who the MiniMed source is to the hub (CareLink polls every 5 min, its data ~1.5 min late).
    public static let info = PumpSourceInfo(
        id: "minimed", model: "minimed_780g", algorithm: .pump,
        caps: PumpCaps(
            liveRate: false, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false, sendsMax: true,
            liveBolus: false),
        rank: .online, everyS: Int64(CareLinkPoll.cadence), delayS: Int64(CareLinkPoll.margin))

    /// Answer `d` → its update (nil: a blank answer, or no pump in it) and the memory for the next one.
    public static func update(_ d: CareLinkDisplay, memory: CareLinkPumpMemory) -> (PumpUpdate?, CareLinkPumpMemory) {
        guard !d.blank, let p = d.pump else { return (nil, memory) }
        let t = Int64(p.t)
        var banners: [String: Int?] = [:]
        for b in p.banners { banners[b.type] = b.minutes }
        let shield = p.shield
        let isLow = banners.keys.contains { low.contains($0) }
        let stop = banners["NO_DELIVERY"] != nil
        let isPause = banners.keys.contains { pause.contains($0) } || (p.suspended == true && !isLow && !stop)
        let delivery: (DeliveryKind, SuspendWhy?)? =
            if stop {
                (.suspended, .fault)
            } else if isLow {
                (.suspended, .low)
            } else if isPause {
                (.suspended, .person)
            } else if shield == "AUTO_BASAL" || shield == "SAFE_BASAL" {
                (.automated, nil)
            } else if shield == "FEATURE_OFF" {
                (banners["TEMP_BASAL"] != nil ? .temp : .scheduled, nil)
            } else {
                nil
            }
        var want: [ModeKind: CareLinkSeen] = [:]
        if shield == "SAFE_BASAL" {
            want[.limited] = CareLinkSeen(since: t, name: "Safe Basal", by: ModeBy.automation.rawValue)
        }
        if shield == "FEATURE_OFF" { want[.manual] = CareLinkSeen(since: t, by: ModeBy.person.rawValue) }
        if let left = banners["TEMP_TARGET"] {
            want[.less] = CareLinkSeen(
                since: t, name: "Temp Target", target: tempTargetMgdl, expectedEnd: left.map { t + Int64($0) * 60 },
                by: ModeBy.person.rawValue)
        }
        if isPause { want[.pause] = CareLinkSeen(since: t, by: ModeBy.person.rawValue) }
        if stop { want[.stopped] = CareLinkSeen(since: t, by: ModeBy.pump.rawValue) }
        var memModes = memory.modes
        var modes: [PumpMode] = []
        for kind in order {
            let had = memModes[kind.rawValue]
            if var now = want[kind] {
                now.since = had?.since ?? t
                memModes[kind.rawValue] = now
                modes.append(mode(kind, now, end: nil))
            } else if let had {
                memModes[kind.rawValue] = nil
                modes.append(mode(kind, had, end: t))
            }
        }
        var memAlarms = memory.alarms
        var alarms: [PumpAlarm] = []
        var open: [PumpAlarm] = []
        for (kind, on) in [(AlarmKind.bgRequired, banners["BG_REQUIRED"] != nil), (.deliveryStopped, stop)] {
            let had = memAlarms[kind.rawValue]
            if on {
                let since = had?.since ?? t
                memAlarms[kind.rawValue] = CareLinkSeen(since: since)
                let a = PumpAlarm(kind: kind, t: since)
                alarms.append(a)
                open.append(a)
            } else if let had {
                memAlarms[kind.rawValue] = nil
                alarms.append(PumpAlarm(kind: kind, t: had.since, cleared: t))
            }
        }
        let b = p.pumpBattery
        var parts: [PumpPart] = []
        if let b, let was = memory.battery, b - was >= batteryNewPct {
            parts.append(PumpPart(kind: .battery, start: t, by: .pump))
        }
        var intervals: [DeliveryInterval] = []
        var run: Int64?
        for s in d.suspends where Int64(s.t) >= t - suspendOldestS {
            if s.on && run == nil {
                run = Int64(s.t)
            } else if !s.on, let r = run {
                intervals.append(DeliveryInterval(kind: .suspended, start: r, end: Int64(s.t), why: .low))
                run = nil
            }
        }
        if let r = run { intervals.append(DeliveryInterval(kind: .suspended, start: r, end: nil, why: .low)) }
        let automation: PumpAutomation? = shield.map {
            switch $0 {
            case "AUTO_BASAL": PumpAutomation(state: .automatic, name: "SmartGuard", t: t)
            case "SAFE_BASAL": PumpAutomation(state: .limited, name: "Safe Basal", t: t)
            case "FEATURE_OFF": PumpAutomation(state: .manual, t: t)
            default: PumpAutomation(state: .unknown, t: t)
            }
        }
        let iob = p.iob.map { PumpIob(units: $0, counts: .bolus, t: p.iobT.map(Int64.init) ?? t) }
        var status = PumpStatus(t: t)
        status.model = info.model
        status.algorithm = .pump
        status.automation = automation
        status.delivery = delivery.map { PumpDeliveryNow(kind: $0.0, why: $0.1, t: t) }
        status.iob = iob
        status.insulin = p.reservoir.map { PumpInsulin(units: $0, t: t) }
        status.battery = b.map { PumpBattery(pct: $0, t: t) }
        status.controller = p.phoneBattery.map { PumpBattery(pct: $0, t: t) }
        status.alarm = open.max { ($0.t, $0.kind.rawValue) < ($1.t, $1.kind.rawValue) }
        let u = PumpUpdate(
            status: status, iob: iob.map { [IobPoint(t: $0.t, units: $0.units)] } ?? [], doses: d.doses,
            intervals: intervals, modes: modes, parts: parts, alarms: alarms, maxBasal: d.maxBasal,
            covers: d.pumpCovers.map { PumpSpan(from: Int64($0.lowerBound), to: Int64($0.upperBound)) },
            boluses: d.boluses)
        return (u, CareLinkPumpMemory(modes: memModes, alarms: memAlarms, battery: b ?? memory.battery))
    }

    static func mode(_ kind: ModeKind, _ s: CareLinkSeen, end: Int64?) -> PumpMode {
        PumpMode(
            id: "minimed-\(kind.rawValue)-\(s.since)", kind: kind, name: s.name, target: s.target, start: s.since,
            expectedEnd: s.expectedEnd, end: end, by: s.by.flatMap(ModeBy.init(rawValue:)) ?? .person)
    }
}
