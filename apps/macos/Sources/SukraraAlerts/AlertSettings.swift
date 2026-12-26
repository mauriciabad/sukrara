// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// One kind's rule (SPEC §3): `threshold` is mg/dL (level kinds), mg/dL/min (rate kinds) or minutes (no data).
public struct AlertRule: Equatable, Sendable {
    public var on: Bool
    public var threshold: Double
    /// Minutes between repeats within an episode; 0 = once per episode.
    public var repeatMin: Int
    /// Ring like an alarm (Mac: Time Sensitive when entitled).
    public var alarm: Bool

    public init(on: Bool, threshold: Double, repeatMin: Int, alarm: Bool = false) {
        self.on = on
        self.threshold = threshold
        self.repeatMin = repeatMin
        self.alarm = alarm
    }

    /// SPEC §3 defaults (the owner's own settings, 2026-10-18).
    public static func defaults(_ kind: AlertKind) -> AlertRule {
        switch kind {
        case .veryLow: AlertRule(on: true, threshold: 55, repeatMin: 5, alarm: true)
        case .low: AlertRule(on: true, threshold: 70, repeatMin: 5)
        case .high: AlertRule(on: true, threshold: 180, repeatMin: 15)
        case .veryHigh: AlertRule(on: true, threshold: 250, repeatMin: 10)
        case .extremelyHigh: AlertRule(on: true, threshold: 300, repeatMin: 5, alarm: true)
        case .fallingFast, .risingFast: AlertRule(on: false, threshold: 2.0, repeatMin: 30)
        case .noData: AlertRule(on: true, threshold: 20, repeatMin: 60)
        }
    }
}

/// A treatment / falling quiet rule: on, and its length in minutes.
public struct QuietRule: Codable, Equatable, Sendable {
    public var on: Bool
    public var min: Double
    public init(on: Bool, min: Double) {
        self.on = on
        self.min = min
    }
}

/// The notification actions' numbers (SPEC §2–§3): Mute's first length, Remind less's interval, the margin.
public struct NotificationActionSettings: Codable, Equatable, Sendable {
    public var muteMin: Int
    public var relaxMin: Int
    public var backMgdl: Int
    public var backMin: Int
    public init(muteMin: Int = 30, relaxMin: Int = 30, backMgdl: Int = 10, backMin: Int = 10) {
        self.muteMin = muteMin
        self.relaxMin = relaxMin
        self.backMgdl = backMgdl
        self.backMin = backMin
    }
}

/// SPEC §1 "Waiting before the first alert" and "Back by the margin" (#37): a low / high side's first alert of an
/// episode waits until the side has been out of range for `lowMin` / `highMin` minutes in a row; a level episode is back
/// in range only once `marginMgdl` inside the threshold. All 0 = today's behaviour.
public struct PersistenceSettings: Codable, Equatable, Sendable {
    public var lowMin: Int
    public var highMin: Int
    public var marginMgdl: Int
    public init(lowMin: Int = 0, highMin: Int = 0, marginMgdl: Int = 0) {
        self.lowMin = lowMin
        self.highMin = highMin
        self.marginMgdl = marginMgdl
    }

    /// Minutes `kind`'s first alert waits for `reading`: very low, extremely high, a LO, a HI and the non-level kinds
    /// never wait (the safety net is never delayed).
    public func waitMin(_ kind: AlertKind, _ reading: GlucoseSample?) -> Int {
        guard let r = reading, !r.isLo, !r.isHi, kind != .veryLow, kind != .extremelyHigh else { return 0 }
        switch kind.side {
        case .low: return lowMin
        case .high: return highMin
        default: return 0
        }
    }
}

/// SPEC §1 "Night alerts" (#38): a second set of every kind's rule in force each day from `from` to `to` (minutes
/// after local midnight; the window may cross midnight; equal = never). Very low is always on at night.
public struct NightSettings: Equatable, Sendable {
    /// 22:00–07:00 (LoopFollow's night starts at 22:00; Nightscout's day starts at 7).
    public static let defaultFrom = 22 * 60
    public static let defaultTo = 7 * 60

    public var on = false
    public var from = NightSettings.defaultFrom
    public var to = NightSettings.defaultTo
    public var rules = NightSettings.standard
    /// SPEC §3 `night.set`: this night was made here, by turning it on or by a change to one of its alerts. nil: stored by a
    /// version that didn't say (`AlertSettings.settleNight`). Read `isSet`, never this.
    public var set: Bool? = false

    public init() {}

    static let standard = Dictionary(uniqueKeysWithValues: AlertKind.allCases.map { ($0, AlertRule.defaults($0)) })

    /// This night has rules of its own, which come back as they were left. Else it is as the day
    /// (`AlertSettings.nightOrDay`).
    public var isSet: Bool { self.set == true || on || rules != Self.standard }

    /// `kind`'s night rule; very low can't be off at night (the safety net).
    public subscript(kind: AlertKind) -> AlertRule {
        get {
            var r = rules[kind] ?? .defaults(kind)
            if kind == .veryLow { r.on = true }
            return r
        }
        set { rules[kind] = newValue }
    }

    private func minute(_ t: Date, _ tz: TimeZone) -> Int {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        let c = cal.dateComponents([.hour, .minute], from: t)
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }

    /// The night rules are in force at `t` (local time in `tz`).
    public func isActive(at t: Date, in tz: TimeZone) -> Bool {
        guard on, from != to else { return false }
        let m = minute(t, tz)
        return from < to ? (m >= from && m < to) : (m >= from || m < to)
    }

    /// The next moment after `t` the rules switch (night starts or ends), or nil when off.
    public func nextSwitch(after t: Date, in tz: TimeZone) -> Date? {
        guard on, from != to else { return nil }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        let today = cal.startOfDay(for: t)
        var out: [Date] = []
        for m in [from, to] {
            for d in 0...1 {
                guard let day = cal.date(byAdding: .day, value: d, to: today),
                    let x = cal.date(bySettingHour: m / 60, minute: m % 60, second: 0, of: day)
                else { continue }
                if x > t { out.append(x) }
            }
        }
        return out.min()
    }
}

/// SPEC §4 "No answer to a very low" (#39), each device's own: the wearer escalates a very low nobody answered on its
/// phone for `min` minutes (`on`); a follower shows those escalations (`follow`).
public struct EscalationSettings: Codable, Equatable, Sendable {
    public var on: Bool
    public var min: Int
    public var follow: Bool
    public init(on: Bool = true, min: Int = 5, follow: Bool = true) {
        self.on = on
        self.min = min
        self.follow = follow
    }
}

/// Sound choice: the pack every kind uses, per-kind overrides (`system` / `none` allowed), shuffle variants.
public struct AlertSoundSettings: Codable, Equatable, Sendable {
    public static let packs = ["arcade", "kart", "quest", "soft"]
    public var pack: String
    public var kinds: [String: String]
    public var shuffle: Bool
    public init(pack: String = "quest", kinds: [String: String] = [:], shuffle: Bool = true) {
        self.pack = pack
        self.kinds = kinds
        self.shuffle = shuffle
    }
}

/// Where a follower's alerts come from (SPEC §3): mirror the wearer's `alert` events, or run the rules here.
public enum AlertSource: String, Codable, Sendable {
    case wearer
    case own
}

/// Where her alarms ring (SPEC §2 "Alert sources", docs/50 "Alerts and prompts"): the pump, its official app (MiniMed
/// Mobile, Omnipod 5, CamAPS FX…), Sukrara. Each device's own answer, never mirrored; none = not answered.
public enum AlertRinger: String, CaseIterable, Codable, Sendable {
    case pump, app, sukrara

    /// The stored comma list (schema `alerts.rings`): unknown words dropped.
    public static func parse(_ text: String) -> Set<AlertRinger> {
        Set(text.split(separator: ",").compactMap { AlertRinger(rawValue: $0.trimmingCharacters(in: .whitespaces)) })
    }

    public static func wire(_ rings: Set<AlertRinger>) -> String {
        allCases.filter { rings.contains($0) }.map(\.rawValue).joined(separator: ",")
    }
}

/// What Sukrara does for a mix of `AlertRinger`s (SPEC §2 "Alert sources"): `asSet` (not answered, or Sukrara alone),
/// `beside` (Sukrara and the pump or its app: never like an alarm but for the safety net), `quiet` (the pump or its app
/// without Sukrara: shown without sound but for the safety net).
public enum RingPreset: String, Sendable {
    case asSet, beside, quiet

    public init(_ rings: Set<AlertRinger>) {
        if rings.isEmpty || rings == [.sukrara] {
            self = .asSet
        } else {
            self = rings.contains(.sukrara) ? .beside : .quiet
        }
    }

    /// The kinds no preset softens: very low, extremely high and no data ring as she set them (SPEC §2).
    public static let safetyNet: Set<AlertKind> = [.veryLow, .extremelyHigh, .noData]
}

/// How an alert rings on this device (SPEC §2 "Alert sources").
public enum AlertRing: Sendable { case alarm, notification, silent }

/// What an alert's page says of its night under *Like an alarm* (SPEC §1 "The first night").
public enum AtNight: String, Sendable {
    /// *At night too*: the night was never set here, so what is chosen by day goes for it as well.
    case too
    /// *At night too: a notification*: the same with the alarm off, for *too* alone could be read as if it rang then.
    case tooNotification = "too_notification"
    /// *At night: like an alarm*, *a notification* or *off*: the night has its own, whatever is chosen by day.
    case alarm, notification, off
}

/// The alert settings: SPEC §3 JSON, the same keys on Android and Mac, and the shape the wearer mirrors to followers.
public struct AlertSettings: Equatable, Sendable {
    public static let formatVersion = 1

    public var on = true
    public var rules: [AlertKind: AlertRule] = Dictionary(
        uniqueKeysWithValues: AlertKind.allCases.map { ($0, .defaults($0)) })
    public var muteAfterInsulin = QuietRule(on: true, min: 60)
    public var muteFallingHigh = QuietRule(on: true, min: 20)
    /// #193: lows quiet while the readings rise back into range within `min` (SPEC §2 `muteRisingLow`).
    public var muteRisingLow = QuietRule(on: true, min: 20)
    public var muteAfterCarbs = QuietRule(on: true, min: 15)
    public var sounds = AlertSoundSettings()
    public var notificationActions = NotificationActionSettings()
    public var persistence = PersistenceSettings()
    public var night = NightSettings()
    public var escalation = EscalationSettings()
    /// A follower's: the wearer's pump alarms this device sounds (SPEC §8; each device's own, never mirrored).
    public var pump: Set<PumpAlertKind> = PumpAlertKind.defaults
    /// *Sensor ended* on this Mac (SPEC §10; each device's own, never mirrored).
    public var sensorEnded = true
    public var source = AlertSource.wearer
    /// Where her alarms ring (SPEC §2 "Alert sources"): each device's own, applied on her own devices only.
    public var rings: Set<AlertRinger> = []
    /// The pump `rings` was answered about (schema `alerts.ringsPump`, a `source.pump` id): for another one it doesn't count.
    public var ringsPump = ""
    /// The unexplained-high checklist (SPEC §9): each device's own, never mirrored.
    public var highCheck = true
    /// A fact of the device running the rules, never stored: this is the wearer's own phone's run. Only there may carbs
    /// (#2) and a rise back into range (#193) quiet very low (SPEC §2); the wearer's run for the followers, every
    /// follower and this Mac keep alerting on very low.
    public var wearersOwn = true

    public init() {}

    public subscript(kind: AlertKind) -> AlertRule {
        get { rules[kind] ?? .defaults(kind) }
        set { rules[kind] = newValue }
    }

    /// These settings with the rules in force at `t`: the night set inside its window, else as they are (SPEC §1).
    public func at(_ t: Date, in tz: TimeZone) -> AlertSettings {
        guard night.isActive(at: t, in: tz) else { return self }
        var s = self
        for k in AlertKind.allCases { s[k] = night[k] }
        return s
    }

    /// The day's rules as a night has them: a very low can't be off (the safety net).
    private var dayAtNight: [AlertKind: AlertRule] {
        var day = Dictionary(uniqueKeysWithValues: AlertKind.allCases.map { ($0, self[$0]) })
        day[.veryLow]?.on = true
        return day
    }

    /// The night as it is, or as it would begin: the day's rules while it was never set here (SPEC §1 "The first night"). On
    /// a follower's too, where the wearer's night can be on though this device never had one.
    public var nightOrDay: NightSettings {
        guard !night.isSet else { return night }
        var night = night
        night.rules = dayAtNight
        return night
    }

    /// Every alert is at night as by day: it was never set, or nothing in it was changed yet.
    public var nightIsAsDay: Bool {
        let night = nightOrDay
        return dayAtNight.allSatisfy { night[$0.key] == $0.value }
    }

    /// Night alerts turned on or off: the first time they begin as a copy of the day; from then on they are as they were
    /// left.
    public mutating func turnNight(on: Bool) {
        let wasSet = night.isSet
        if on { night = nightOrDay }
        night.on = on
        night.set = on || wasSet
    }

    /// One alert's night rule changed. Of a night never set here the rest is the day's.
    public mutating func changeNight(_ kind: AlertKind, _ change: (inout AlertRule) -> Void) {
        night = nightOrDay
        change(&night[kind])
        night.set = true
    }

    /// What `kind`'s page says of its night; nil = nothing, no night rules ever come. Asked of the settings in use. `setHere`:
    /// this device's own night was set (`NightSettings.isSet`); in the wearer's night the one in use always says it was.
    public func atNight(_ kind: AlertKind, setHere: Bool) -> AtNight? {
        guard on, night.on, night.from != night.to else { return nil }
        let rule = night[kind]
        guard rule.on else { return .off }
        if !setHere, self[kind].on { return rule.alarm ? .too : .tooNotification }
        return rule.alarm ? .alarm : .notification
    }

    /// Once, after an update from a version that didn't store whether the night was set (`NightSettings.set` nil). A night
    /// that was set is only marked: it rings as it was left, quieter or not. A follower's that never was rang by the
    /// standard, so whoever is in the wearer's night then (`inTheirs`) keeps what is quieter here by day, of what each device
    /// sets for itself (*like an alarm*, no data): no night gets quieter by an update. Everybody else's was simply never set.
    public mutating func settleNight(inTheirs: Bool) {
        guard night.set == nil else { return }
        guard !night.isSet else { return night.set = true }
        let day = dayAtNight
        var kept = day
        if inTheirs { for (kind, rule) in day { kept[kind] = Self.louder(kind, rule, .defaults(kind)) } }
        night.set = kept != day
        if kept != day { night.rules = kept }
    }

    /// `day` with what each device sets for itself as loud as in `standard` (`settleNight`).
    private static func louder(_ kind: AlertKind, _ day: AlertRule, _ standard: AlertRule) -> AlertRule {
        var rule = day
        rule.alarm = day.alarm || standard.alarm
        guard kind == .noData else { return rule }
        guard day.on else { return standard }
        rule.threshold = min(day.threshold, standard.threshold)
        // 0 = once
        rule.repeatMin = day.repeatMin == 0 ? standard.repeatMin : min(day.repeatMin, standard.repeatMin)
        return rule
    }

    /// No data is off at `t` and on again when the night starts or ends (unix s): until then *Sensor ended*, which takes its
    /// place, waits to ring (SPEC §10). 0 = it is on, or off both by day and at night.
    public func noDataOffUntil(_ t: Date, in tz: TimeZone) -> Int64 {
        guard !at(t, in: tz)[.noData].on, let next = night.nextSwitch(after: t, in: tz), at(next, in: tz)[.noData].on
        else { return 0 }
        return Int64(next.timeIntervalSince1970)
    }

    /// Without her *Alert sources*: every alert rings as set, whatever she answered.
    public var ringingAsSet: AlertSettings {
        var s = self
        s.rings = []
        return s
    }

    /// What Sukrara does for `rings` (SPEC §2 "Alert sources").
    public var preset: RingPreset { RingPreset(rings) }

    /// How `kind` rings on her own device under `preset` (SPEC §2 "Alert sources"): the safety net as she set it; else
    /// beside the pump never like an alarm, quiet = shown without sound.
    public func ring(_ kind: AlertKind) -> AlertRing {
        let set: AlertRing = self[kind].alarm ? .alarm : .notification
        if RingPreset.safetyNet.contains(kind) { return set }
        switch preset {
        case .asSet: return set
        case .beside: return .notification
        case .quiet: return .silent
        }
    }

    /// These settings as her own device rings them: *like an alarm* only where `ring` says so (the rules untouched).
    public func ringing() -> AlertSettings {
        guard preset != .asSet else { return self }
        var s = self
        for k in AlertKind.allCases { s[k].alarm = ring(k) == .alarm }
        return s
    }

    /// The treatment whose quiet window covers `kind`, or nil: the rule is off, or `kind` is never quieted by a
    /// treatment (no data; very low on a follower). Rapid insulin quiets every high, extremely high too (the owner,
    /// 2026-11-23: an alarm minutes after the dose is pointless; its window's end still alerts).
    public func quietedBy(_ kind: AlertKind) -> TreatmentKind? {
        guard kind != .veryLow || wearersOwn, let t = kind.treatment else {
            return nil
        }
        return quietRule(t).on ? t : nil
    }

    public func quietRule(_ treatment: TreatmentKind) -> QuietRule {
        treatment == .rapidInsulin ? muteAfterInsulin : muteAfterCarbs
    }

    /// How long a treatment quiets the alerts it answers.
    public func quietDuration(_ treatment: TreatmentKind) -> TimeInterval { quietRule(treatment).min * 60 }

    /// The sound pack `kind` plays: the per-kind override, else the pack.
    public func soundPack(for kind: AlertKind) -> String { sounds.kinds[kind.rawValue] ?? sounds.pack }

    /// The slowest enabled level alert's repeat (minutes; 0 = none): Remind less must be slower than it.
    public var relaxFloor: Int {
        AlertKind.levelsByPriority.map { self[$0] }.filter { $0.on && $0.repeatMin > 0 }.map(\.repeatMin).max() ?? 0
    }

    /// The Remind less presets the settings offer: only ones slower than every enabled level alert's repeat.
    public var relaxChoices: [Int] {
        let c = AlertLimits.relaxPresets.filter { $0 > relaxFloor }
        return c.isEmpty ? [Int(SettingsSpec.actionRelax.max)] : c
    }

    /// The Mute… lengths a notification offers: `muteMin` first, then the other presets.
    public var muteChoices: [Int] {
        var out = [notificationActions.muteMin]
        for p in AlertLimits.mutePresets where !out.contains(p) { out.append(p) }
        return out
    }

    /// Whether Remind less would slow `kind` (it repeats faster than `relaxMin`).
    public func canRelax(_ kind: AlertKind) -> Bool {
        let r = self[kind].repeatMin
        return r > 0 && r < notificationActions.relaxMin
    }
}

// MARK: - SPEC §3 JSON

extension AlertSettings: Codable {
    private enum Key: String, CodingKey {
        case v, on, alerts, muteAfterInsulin, muteFallingHigh, muteRisingLow, muteAfterCarbs, sounds,
            notificationActions
        case persistence
        case night, escalation, pump, sensorEnded, source, rings, ringsPump, highCheck
    }

    private struct DynamicKey: CodingKey {
        var stringValue: String
        var intValue: Int? { nil }
        init(_ s: String) { stringValue = s }
        init?(stringValue: String) { self.stringValue = stringValue }
        init?(intValue: Int) { nil }
    }

    /// The threshold's JSON key per kind (SPEC §3).
    private static func thresholdKey(_ kind: AlertKind) -> String {
        switch kind.group {
        case .level: "mgdl"
        case .rate: "rate"
        case .noData: "min"
        }
    }

    /// Any JSON value, decoded without ever failing: one malformed field can only lose itself.
    private enum Loose: Decodable {
        case bool(Bool)
        case number(Double)
        case string(String)
        case object([String: Loose])
        case other

        init(from decoder: Decoder) throws {
            let c = try decoder.singleValueContainer()
            if let b = try? c.decode(Bool.self) {
                self = .bool(b)
            } else if let n = try? c.decode(Double.self) {
                self = .number(n)
            } else if let s = try? c.decode(String.self) {
                self = .string(s)
            } else if let o = try? c.decode([String: Loose].self) {
                self = .object(o)
            } else {
                self = .other
            }
        }

        subscript(key: String) -> Loose? {
            if case .object(let o) = self { return o[key] }
            return nil
        }
        var bool: Bool? { if case .bool(let b) = self { b } else { nil } }
        var number: Double? { if case .number(let n) = self, n.isFinite { n } else { nil } }
        var string: String? { if case .string(let s) = self { s } else { nil } }
    }

    /// Lenient (a wearer's mirrored JSON, a file from another version): unknown keys are ignored, a missing or
    /// malformed field keeps its SPEC §3 default (only that field), every number is coerced to its schema format
    /// (`SettingsSpec`).
    public init(from decoder: Decoder) throws {
        self.init()
        let root = try Loose(from: decoder)
        if let on = root["on"]?.bool { self.on = on }
        /// An `alerts` object's rules, each missing or bad field at its default (also the night set's).
        func rules(_ alerts: Loose?) -> [AlertKind: AlertRule] {
            Dictionary(
                uniqueKeysWithValues: AlertKind.allCases.map { kind in
                    var r = AlertRule.defaults(kind)
                    guard let p = alerts?[kind.rawValue] else { return (kind, r) }
                    if let on = p["on"]?.bool { r.on = on }
                    if let alarm = p["alarm"]?.bool { r.alarm = alarm }
                    if let x = p[Self.thresholdKey(kind)]?.number {
                        r.threshold = AlertLimits.threshold(kind).coerce(x)
                    }
                    if let x = p["repeatMin"]?.number { r.repeatMin = Int(SettingsSpec.alertRepeat.coerce(x)) }
                    return (kind, r)
                })
        }
        self.rules = rules(root["alerts"])
        if let n = root["night"] {
            func minute(_ key: String, _ fallback: Int) -> Int {
                n[key]?.number.flatMap { $0 >= 0 && $0 < 1440 ? Int($0) : nil } ?? fallback
            }
            night.on = n["on"]?.bool ?? night.on
            night.from = minute("from", night.from)
            night.to = minute("to", night.to)
            night.rules = rules(n["alerts"])
            night.rules[.veryLow]?.on = true  // never off at night
        }
        night.set = root["night"]?["set"]?.bool
        func quiet(_ key: String, _ d: QuietRule, _ limits: NumberSpec) -> QuietRule {
            QuietRule(on: root[key]?["on"]?.bool ?? d.on, min: root[key]?["min"]?.number.map(limits.coerce) ?? d.min)
        }
        muteAfterInsulin = quiet("muteAfterInsulin", muteAfterInsulin, SettingsSpec.muteInsulin)
        muteFallingHigh = quiet("muteFallingHigh", muteFallingHigh, SettingsSpec.muteFalling)
        muteRisingLow = quiet("muteRisingLow", muteRisingLow, SettingsSpec.muteRising)
        muteAfterCarbs = quiet("muteAfterCarbs", muteAfterCarbs, SettingsSpec.muteCarbs)
        if let snd = root["sounds"] {
            var kinds: [String: String] = [:]
            if case .object(let o)? = snd["kinds"] {
                for (k, v) in o { if let pack = v.string { kinds[k] = pack } }
            }
            sounds = AlertSoundSettings(
                pack: snd["pack"]?.string ?? sounds.pack, kinds: kinds, shuffle: snd["shuffle"]?.bool ?? sounds.shuffle)
        }
        if let a = root["notificationActions"] {
            let d = notificationActions
            func int(_ key: String, _ limits: NumberSpec, _ fallback: Int) -> Int {
                a[key]?.number.map { Int(limits.coerce($0)) } ?? fallback
            }
            notificationActions = NotificationActionSettings(
                muteMin: int("muteMin", SettingsSpec.actionMute, d.muteMin),
                relaxMin: int("relaxMin", SettingsSpec.actionRelax, d.relaxMin),
                backMgdl: int("backMgdl", SettingsSpec.backMgdl, d.backMgdl),
                backMin: int("backMin", SettingsSpec.backMin, d.backMin))
        }
        if let p = root["persistence"] {
            let d = persistence
            func int(_ key: String, _ limits: NumberSpec, _ fallback: Int) -> Int {
                p[key]?.number.map { Int(limits.coerce($0)) } ?? fallback
            }
            persistence = PersistenceSettings(
                lowMin: int("lowMin", SettingsSpec.persistLow, d.lowMin),
                highMin: int("highMin", SettingsSpec.persistHigh, d.highMin),
                marginMgdl: int("marginMgdl", SettingsSpec.persistMargin, d.marginMgdl))
        }
        if let e = root["escalation"] {
            escalation = EscalationSettings(
                on: e["on"]?.bool ?? escalation.on,
                min: e["min"]?.number.map { Int(SettingsSpec.escalateMin.coerce($0)) } ?? escalation.min,
                follow: e["follow"]?.bool ?? escalation.follow)
        }
        if let p = root["pump"]?.string { pump = PumpAlertKind.decode(p) }
        if let e = root["sensorEnded"]?.bool { sensorEnded = e }
        if let s = root["source"]?.string.flatMap(AlertSource.init(rawValue:)) { source = s }
        if let r = root["rings"]?.string { rings = AlertRinger.parse(r) }
        if let p = root["ringsPump"]?.string { ringsPump = p }
        if let h = root["highCheck"]?.bool { highCheck = h }
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: Key.self)
        try c.encode(Self.formatVersion, forKey: .v)
        try c.encode(on, forKey: .on)
        var alerts = c.nestedContainer(keyedBy: DynamicKey.self, forKey: .alerts)
        for kind in AlertKind.allCases { try encodeRule(self[kind], kind, into: &alerts) }
        try c.encode(muteAfterInsulin, forKey: .muteAfterInsulin)
        try c.encode(muteFallingHigh, forKey: .muteFallingHigh)
        try c.encode(muteRisingLow, forKey: .muteRisingLow)
        try c.encode(muteAfterCarbs, forKey: .muteAfterCarbs)
        try c.encode(sounds, forKey: .sounds)
        try c.encode(notificationActions, forKey: .notificationActions)
        var n = c.nestedContainer(keyedBy: DynamicKey.self, forKey: .night)
        try n.encode(night.on, forKey: DynamicKey("on"))
        try n.encode(night.from, forKey: DynamicKey("from"))
        try n.encode(night.to, forKey: DynamicKey("to"))
        try n.encodeIfPresent(night.set, forKey: DynamicKey("set"))
        try encodeRules(into: &n, { night[$0] })
        try c.encode(persistence, forKey: .persistence)
        try c.encode(escalation, forKey: .escalation)
        try c.encode(PumpAlertKind.encode(pump), forKey: .pump)
        try c.encode(sensorEnded, forKey: .sensorEnded)
        try c.encode(source, forKey: .source)
        try c.encode(AlertRinger.wire(rings), forKey: .rings)
        try c.encode(ringsPump, forKey: .ringsPump)
        try c.encode(highCheck, forKey: .highCheck)
    }

    private func encodeRule(
        _ r: AlertRule, _ kind: AlertKind, into alerts: inout KeyedEncodingContainer<DynamicKey>
    ) throws {
        var rule = alerts.nestedContainer(keyedBy: DynamicKey.self, forKey: DynamicKey(kind.rawValue))
        try rule.encode(r.on, forKey: DynamicKey("on"))
        try rule.encode(r.threshold, forKey: DynamicKey(Self.thresholdKey(kind)))
        try rule.encode(r.repeatMin, forKey: DynamicKey("repeatMin"))
        try rule.encode(r.alarm, forKey: DynamicKey("alarm"))
    }

    /// `rule`'s every kind as an `alerts` object inside `parent` (the night set's).
    private func encodeRules(
        into parent: inout KeyedEncodingContainer<DynamicKey>, _ rule: (AlertKind) -> AlertRule
    ) throws {
        var alerts = parent.nestedContainer(keyedBy: DynamicKey.self, forKey: DynamicKey("alerts"))
        for kind in AlertKind.allCases { try encodeRule(rule(kind), kind, into: &alerts) }
    }

    /// Lenient decode of stored / mirrored JSON; anything unreadable gives the defaults.
    public static func decode(_ data: Data) -> AlertSettings {
        (try? JSONDecoder().decode(AlertSettings.self, from: data)) ?? AlertSettings()
    }

    /// Canonical JSON (sorted keys): what is stored and mirrored.
    public func encoded() -> Data {
        let e = JSONEncoder()
        e.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        // Encoding plain numbers, strings and bools can't fail.
        return (try? e.encode(self)) ?? Data("{}".utf8)
    }
}
