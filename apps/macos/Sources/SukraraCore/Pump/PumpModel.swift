// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// THE pump model (contracts/pump/model.json, README.md; Android's :core:model pump/ the same): every pump and source in
// one vocabulary. Times are epoch seconds, units insulin units, rates absolute u/h. Each enum's raw values are
// model.json's ids (PumpTests checks them).

/// Where the algorithm runs: a pump-run system keeps dosing without the phone; a phone-run loop stops.
public enum PumpAlgorithm: String, CaseIterable, Sendable, Codable {
    case pump, phone, none, unknown
}

/// The automation level now; the vendor's word goes beside it (`PumpAutomation.name`).
public enum Automation: String, CaseIterable, Sendable, Codable {
    case automatic, limited, manual, off, unknown
}

/// What the basal is doing (Tidepool's deliveryType).
public enum DeliveryKind: String, CaseIterable, Sendable, Codable {
    case scheduled, temp, automated, suspended, unknown
}

/// Who suspended: the person, the pump before / at a low, the pump for a fault, the phone's controller.
public enum SuspendWhy: String, CaseIterable, Sendable, Codable {
    case person, low, fault, controller
}

/// What the source's active insulin counts (docs/53 §1.3).
public enum IobCounts: String, CaseIterable, Sendable, Codable {
    case bolus, net, delivered
}

/// The parts she looks after.
public enum PartKind: String, CaseIterable, Sendable, Codable {
    case site, insulin, battery, controller
}

/// The site badge's icon: set D (tubed and clip-on tubeless sets) or Pod A (true pods).
public enum SiteLook: String, CaseIterable, Sendable, Codable {
    case set, pod
}

/// Who said a part changed: the pump's own event wins over a tap.
public enum PartBy: String, CaseIterable, Sendable, Codable {
    case pump, person, follower
}

/// A mode interval's kind (docs/50 "Modes across pumps"); pause over and holding are derived (`PumpFlow`).
public enum ModeKind: String, CaseIterable, Sendable, Codable {
    case less, more, sleep, limited, manual, pause, stopped
}

/// Who turned a mode on.
public enum ModeBy: String, CaseIterable, Sendable, Codable {
    case person, pump, automation
}

/// The bolus now (docs/53 §1.4).
public enum BolusPhase: String, CaseIterable, Sendable, Codable {
    case none, starting, delivering, extended, finished, uncertain
}

/// How a bolus ended.
public enum BolusEnd: String, CaseIterable, Sendable, Codable {
    case completed, cancelled, alarm, uncertain
}

/// The pump alarm kinds (docs/53 §5.3); `other` keeps the pump's own code in `PumpAlarm.code`.
public enum AlarmKind: String, CaseIterable, Sendable, Codable {
    case deliveryStopped = "delivery_stopped"
    case occlusion
    case insulinLow = "insulin_low"
    case insulinEmpty = "insulin_empty"
    case batteryLow = "battery_low"
    case batteryEmpty = "battery_empty"
    case siteDetached = "site_detached"
    case automationExit = "automation_exit"
    case podExpired = "pod_expired"
    case pumpLinkLost = "pump_link_lost"
    /// A fingerstick restores automation (the 780G's "BG required" in Safe Basal).
    case bgRequired = "bg_required"
    /// The sensor's signal lost: a pump that reads the sensor itself (780G) says it.
    case sensorSignal = "sensor_signal"
    case other
}

/// A meal announced by size, not grams (iLet, Medtrum, Diabeloop): less, usual or more than she usually eats.
public enum MealSize: String, CaseIterable, Sendable, Codable {
    case less, usual, more
}

/// What the insulin is doing now (`PumpRate.flow`); the shape's rate is 0 for every value but `flowing`.
public enum PumpFlow: String, CaseIterable, Sendable, Codable {
    case flowing, holding, paused, pauseOver, stopped
}

/// The states that take a header slot, most important first (docs/50 "Slots and their priority"; `PumpOverrides`).
public enum OverrideKind: String, CaseIterable, Sendable, Codable, Comparable {
    case stopped, pauseOver, paused, bolus, extended, limited, manual, more, less, treatment, sleep

    /// The priority: lower first.
    public var rank: Int { Self.allCases.firstIndex(of: self)! }

    public static func < (a: Self, b: Self) -> Bool { a.rank < b.rank }
}

/// A badge's colour: normal, warning (the due day), error (late).
public enum CareLevel: String, CaseIterable, Sendable, Codable {
    case ok, warning, error
}

/// The automation level, the vendor's word ("Safe Basal", "Limited"), since when, and when it was said.
public struct PumpAutomation: Hashable, Sendable, Codable {
    public var state: Automation
    public var name: String?
    public var since: Int64?
    public var t: Int64

    public init(state: Automation, name: String? = nil, since: Int64? = nil, t: Int64) {
        self.state = state
        self.name = name
        self.since = since
        self.t = t
    }
}

/// What the basal is doing now; `rate` is the source's own current rate (nil: the source sends only doses).
public struct PumpDeliveryNow: Hashable, Sendable, Codable {
    public var kind: DeliveryKind
    public var why: SuspendWhy?
    public var rate: Double?
    /// A suspend's or temp's set end, nil = none.
    public var until: Int64?
    public var t: Int64

    public init(kind: DeliveryKind, why: SuspendWhy? = nil, rate: Double? = nil, until: Int64? = nil, t: Int64) {
        self.kind = kind
        self.why = why
        self.rate = rate
        self.until = until
        self.t = t
    }
}

/// The pump's own active insulin (a minus only when the source sends one).
public struct PumpIob: Hashable, Sendable, Codable {
    public var units: Double
    public var counts: IobCounts
    public var t: Int64

    public init(units: Double, counts: IobCounts, t: Int64) {
        self.units = units
        self.counts = counts
        self.t = t
    }
}

/// Insulin left: units, or a floor the source says instead (Omnipod ">50u").
public struct PumpInsulin: Hashable, Sendable, Codable {
    public var units: Double?
    public var atLeast: Double?
    public var t: Int64

    public init(units: Double?, atLeast: Double? = nil, t: Int64) {
        self.units = units
        self.atLeast = atLeast
        self.t = t
    }
}

/// A battery: the pump's or the controller phone's.
public struct PumpBattery: Hashable, Sendable, Codable {
    public var pct: Double
    public var charging: Bool?
    public var t: Int64

    public init(pct: Double, charging: Bool? = nil, t: Int64) {
        self.pct = pct
        self.charging = charging
        self.t = t
    }
}

/// The bolus now: delivered of programmed, the extended part, estimated or reported, how it ended.
public struct PumpBolus: Hashable, Sendable, Codable {
    public var phase: BolusPhase
    public var delivered: Double?
    public var programmed: Double?
    public var extUnits: Double?
    public var extMinutes: Int?
    public var estimated: Bool
    /// When the running part ends (extended), nil = unknown.
    public var end: Int64?
    public var ended: BolusEnd?
    public var t: Int64
    /// The meal she announced with it by size, nil = none.
    public var meal: MealSize?
    /// The share given so far (0–100) when the source says only that (AAPS's `progressPercent`): delivered and
    /// programmed stay nil.
    public var percent: Double?

    public init(
        phase: BolusPhase, delivered: Double? = nil, programmed: Double? = nil, extUnits: Double? = nil,
        extMinutes: Int? = nil, estimated: Bool = false, end: Int64? = nil, ended: BolusEnd? = nil, t: Int64,
        meal: MealSize? = nil, percent: Double? = nil
    ) {
        self.phase = phase
        self.delivered = delivered
        self.programmed = programmed
        self.extUnits = extUnits
        self.extMinutes = extMinutes
        self.estimated = estimated
        self.end = end
        self.ended = ended
        self.t = t
        self.meal = meal
        self.percent = percent
    }
}

/// A pump alarm: its kind, the pump's own code, raised and cleared.
public struct PumpAlarm: Hashable, Sendable, Codable {
    public var kind: AlarmKind
    public var code: String?
    public var t: Int64
    public var cleared: Int64?

    public init(kind: AlarmKind, code: String? = nil, t: Int64, cleared: Int64? = nil) {
        self.kind = kind
        self.code = code
        self.t = t
        self.cleared = cleared
    }
}

/// The latest per source, a time per part (Tidepool's pumpStatus): parts arrive at different moments. `t` is the
/// source's last contact. `controller` is the phone's battery (for a pump-run system, the phone that uploads).
public struct PumpStatus: Hashable, Sendable, Codable {
    public var t: Int64
    public var model: String?
    public var algorithm: PumpAlgorithm
    public var automation: PumpAutomation?
    public var delivery: PumpDeliveryNow?
    public var iob: PumpIob?
    public var insulin: PumpInsulin?
    public var battery: PumpBattery?
    public var controller: PumpBattery?
    public var bolus: PumpBolus?
    /// The pump may or may not have delivered: never shown as delivered.
    public var uncertain: Bool
    public var alarm: PumpAlarm?
    /// Her usual (u/h) as another Sukrara worked it out (a follower's `sukrara` source, PROTOCOL-v2 "Pump"): taken as
    /// sent; nil = worked out here from the rows.
    public var usual: Double?
    /// Her typical peak (u) as another Sukrara worked it out: taken as sent; nil = worked out here.
    public var peak: Double?

    public init(
        t: Int64, model: String? = nil, algorithm: PumpAlgorithm = .unknown, automation: PumpAutomation? = nil,
        delivery: PumpDeliveryNow? = nil, iob: PumpIob? = nil, insulin: PumpInsulin? = nil,
        battery: PumpBattery? = nil, controller: PumpBattery? = nil, bolus: PumpBolus? = nil,
        uncertain: Bool = false, alarm: PumpAlarm? = nil, usual: Double? = nil, peak: Double? = nil
    ) {
        self.usual = usual
        self.peak = peak
        self.t = t
        self.model = model
        self.algorithm = algorithm
        self.automation = automation
        self.delivery = delivery
        self.iob = iob
        self.insulin = insulin
        self.battery = battery
        self.controller = controller
        self.bolus = bolus
        self.uncertain = uncertain
        self.alarm = alarm
    }
}

/// A basal interval (Tidepool's basal): the floor line's source and her usual's for sources that report rates.
public struct DeliveryInterval: Hashable, Sendable, Codable {
    public var kind: DeliveryKind
    public var start: Int64
    /// Its actual end, nil = running.
    public var end: Int64?
    public var expectedEnd: Int64?
    /// Absolute u/h, nil = unknown.
    public var rate: Double?
    /// The share of the scheduled basal for a percent temp (70 = 70 %).
    public var percent: Double?
    /// Delivered units when the source says them: they win over rate × time.
    public var units: Double?
    public var why: SuspendWhy?

    public init(
        kind: DeliveryKind, start: Int64, end: Int64? = nil, expectedEnd: Int64? = nil, rate: Double? = nil,
        percent: Double? = nil, units: Double? = nil, why: SuspendWhy? = nil
    ) {
        self.kind = kind
        self.start = start
        self.end = end
        self.expectedEnd = expectedEnd
        self.rate = rate
        self.percent = percent
        self.units = units
        self.why = why
    }
}

/// The automatic doses of one 5-minute slot `[start, start + 300)`: a dose-only source's auto basal pulses in `basal`,
/// every automatic bolus (auto correction, SMB, Control-IQ's auto-bolus) in `bolus`. A source never puts the same
/// insulin in a slot and in an interval's rate.
public struct AutoSlot: Hashable, Sendable, Codable {
    public var start: Int64
    public var basal: Double
    public var bolus: Double
    public var count: Int

    public init(start: Int64, basal: Double = 0, bolus: Double = 0, count: Int = 0) {
        self.start = start
        self.basal = basal
        self.bolus = bolus
        self.count = count
    }

    public var units: Double { basal + bolus }
}

/// One automatic dose as a source gives it, before it's grouped into its slot (`PumpRate.slots`).
public struct AutoDose: Hashable, Sendable, Codable {
    public var t: Int64
    public var units: Double
    /// An automatic bolus (correction, SMB), not an auto basal pulse.
    public var bolus: Bool

    public init(t: Int64, units: Double, bolus: Bool) {
        self.t = t
        self.units = units
        self.bolus = bolus
    }
}

/// One point of the active-insulin series: the pump's number as it arrived.
public struct IobPoint: Hashable, Sendable, Codable {
    public var t: Int64
    public var units: Double

    public init(t: Int64, units: Double) {
        self.t = t
        self.units = units
    }
}

/// A mode interval: what ran, not the preset. `percent` is the share of normal insulin (an override's 70 or 135).
public struct PumpMode: Hashable, Sendable, Codable {
    public var id: String
    public var kind: ModeKind
    public var name: String?
    /// mg/dL.
    public var target: Double?
    public var percent: Double?
    public var start: Int64
    public var expectedEnd: Int64?
    public var end: Int64?
    public var by: ModeBy

    public init(
        id: String, kind: ModeKind, name: String? = nil, target: Double? = nil, percent: Double? = nil,
        start: Int64, expectedEnd: Int64? = nil, end: Int64? = nil, by: ModeBy = .person
    ) {
        self.id = id
        self.kind = kind
        self.name = name
        self.target = target
        self.percent = percent
        self.start = start
        self.expectedEnd = expectedEnd
        self.end = end
        self.by = by
    }
}

/// One part's session: its badge counts from `start`; `lifeDays` nil = a level only.
public struct PumpPart: Hashable, Sendable, Codable {
    public var kind: PartKind
    public var look: SiteLook?
    /// The set's id (contracts/pump/sets.json), or a custom one's.
    public var type: String?
    public var lifeDays: Int?
    public var start: Int64
    public var by: PartBy

    public init(
        kind: PartKind, look: SiteLook? = nil, type: String? = nil, lifeDays: Int? = nil, start: Int64,
        by: PartBy = .person
    ) {
        self.kind = kind
        self.look = look
        self.type = type
        self.lifeDays = lifeDays
        self.start = start
        self.by = by
    }
}
