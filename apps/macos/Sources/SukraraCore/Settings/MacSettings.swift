// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The Mac's typed settings: one `SettingSpec` per schema entry the Mac windows edit (keys from the generated
/// `SettingsSpec.Keys`, number defaults from the generated `NumberSpec`s). Number values are always read through
/// their format (`NumberSpec.coerce`), so only values the settings accept get in.
public enum MacSettings {
    public static let bandVeryLow = number(
        "graph.band.veryLow", SettingsSpec.Keys.bandVeryLow, SettingsSpec.bandVeryLow)
    public static let bandLow = number("graph.band.low", SettingsSpec.Keys.bandLow, SettingsSpec.bandLow)
    public static let bandTight = number("graph.band.tight", SettingsSpec.Keys.bandTight, SettingsSpec.bandTight)
    public static let bandHigh = number("graph.band.high", SettingsSpec.Keys.bandHigh, SettingsSpec.bandHigh)
    public static let bandVeryHigh = number(
        "graph.band.veryHigh", SettingsSpec.Keys.bandVeryHigh, SettingsSpec.bandVeryHigh)
    public static let bandExtremelyHigh = number(
        "graph.band.extremelyHigh", SettingsSpec.Keys.bandExtremelyHigh, SettingsSpec.bandExtremelyHigh)
    public static let graphHours = number("graph.hours", SettingsSpec.Keys.graphHours, SettingsSpec.graphHours)
    public static let gridHours = number("graph.gridHours", SettingsSpec.Keys.gridHours, SettingsSpec.gridHours)
    public static let countdownHours = number(
        "sensor.countdownHours", SettingsSpec.Keys.countdownHours, SettingsSpec.countdownHours)
    /// The widgets' own time shown (`placeHours`, 0 = same as the menu bar's `graphHours`): always this Mac's, never
    /// mirrored.
    public static let widgetHours = number("graph.hours.place", SettingsSpec.Keys.widgetHours, SettingsSpec.placeHours)
    // The structured graph settings, stored in their wire spellings (PROTOCOL-v2 "Settings"); the defaults are the
    // renderer's (`GraphConfig()`, checked by GraphSettingsTests).
    public static let slots = SettingSpec(
        key: SettingsSpec.Keys.slots, defaultValue: "TIR:604800:1:1,TIR:2592000:1:1,GMI:1209600:1:0")
    public static let ringRange = SettingSpec(key: SettingsSpec.Keys.ringRange, defaultValue: "IN_RANGE")
    public static let ringOrder = SettingSpec(
        key: SettingsSpec.Keys.ringOrder, defaultValue: "TIGHT,TARGET,LOW,VERY_LOW,HIGH,VERY_HIGH")
    public static let lines = SettingSpec(key: SettingsSpec.Keys.lines, defaultValue: "100")
    /// The last treatment beside the value, and where it sits while on (NEAR_VALUE / END).
    public static let lastTreatment = SettingSpec(key: SettingsSpec.Keys.lastTreatment, defaultValue: true)
    public static let lastPlace = SettingSpec(key: SettingsSpec.Keys.lastPlace, defaultValue: "NEAR_VALUE")
    /// The metric the last treatment's place shows while there's no recent treatment, on or off.
    public static let lastElse = SettingSpec(key: SettingsSpec.Keys.lastElse, defaultValue: "TIR:86400:1:1")
    public static let marks = SettingSpec(
        key: SettingsSpec.Keys.marks,
        defaultValue: "rapid:point+line+amount+time,long:point+amount+time,carbs:point,note:point")
    public static let ringMarks = SettingSpec(key: SettingsSpec.Keys.ringMarks, defaultValue: true)
    public static let side = SettingSpec(key: SettingsSpec.Keys.side, defaultValue: true)
    public static let columnCrown = SettingSpec(key: SettingsSpec.Keys.columnCrown, defaultValue: true)
    /// The sensor's time left on the menu bar's card; the widgets follow it unless they have their own (this Mac's,
    /// never mirrored).
    public static let sensorTime = SettingSpec(key: SettingsSpec.Keys.sensorTime, defaultValue: true)
    /// The widgets' own sensor time left (`PlaceOverride`: same / on / off): always this Mac's.
    public static let widgetSensorTime = SettingSpec(
        key: SettingsSpec.Keys.placeSensorTimeWidget, defaultValue: PlaceOverride.same.rawValue)
    /// The Settings window's last pane (a view state).
    public static let settingsPane = SettingSpec(key: SettingsSpec.Keys.settingsPane, defaultValue: "general")
    /// The Glucose Report window's period in days (1, 7, 14, 30), remembered between openings.
    public static let reportDays = SettingSpec(key: SettingsSpec.Keys.reportDays, defaultValue: 14)
    public static let settingsFrom = SettingSpec(key: SettingsSpec.Keys.settingsFrom, defaultValue: "wearer")
    public static let unit = SettingSpec(key: SettingsSpec.Keys.unit, defaultValue: GlucoseUnit.mgdl.rawValue)
    /// *Trend arrow* (schema `glucose.trend`, mirrored as `graph.trend`): pump / quick / balanced / smooth / sensor.
    public static let trend = SettingSpec(key: SettingsSpec.Keys.trend, defaultValue: TrendSetting.standard.rawValue)
    /// *Arrow style* (schema `graph.arrowStyle`, mirrored): as on the pump, Sukrara's turning arrow, stacked arrows or
    /// in steps (#295, #289).
    public static let arrowStyle = SettingSpec(key: SettingsSpec.Keys.arrowStyle, defaultValue: "pump")
    // Settings › Pump (schema section `pump`; read into `PumpLook` by `GraphConfig.load`)
    /// She uses an insulin pump (the first-run question, the Pump pane's switch): each device's own.
    public static let pumpUser = SettingSpec(key: SettingsSpec.Keys.pumpUser, defaultValue: false)
    /// The active-insulin shape: `drop` or `cookie` (options `pumpShape`); not mirrored.
    public static let pumpShape = SettingSpec(key: SettingsSpec.Keys.pumpShape, defaultValue: "drop")
    /// *Automatic corrections* counted in the rate.
    public static let pumpCorrections = SettingSpec(key: SettingsSpec.Keys.pumpCorrections, defaultValue: true)
    /// *Time counted*, minutes.
    public static let pumpWindow = number("pump.rateWindow", SettingsSpec.Keys.pumpWindow, SettingsSpec.rateWindow)
    /// *Full at*: `usual` (twice her usual) or `fixed` (`pumpFixed`), options `pumpFull`.
    public static let pumpFull = SettingSpec(key: SettingsSpec.Keys.pumpFull, defaultValue: "usual")
    public static let pumpFixed = number("pump.rateFixed", SettingsSpec.Keys.pumpFixed, SettingsSpec.rateFixed)
    /// What the insulin and battery badges say (options `pumpBadges`).
    public static let pumpBadges = SettingSpec(key: SettingsSpec.Keys.pumpBadges, defaultValue: "both")
    /// Her names for the modes, JSON `{"less":"Gym"}` ("" = the systems' words).
    public static let pumpModeNames = SettingSpec(key: SettingsSpec.Keys.pumpModeNames, defaultValue: "")
    /// The floor line's icons, and the states whose icon shows (options `pumpIcon`, comma-separated).
    public static let pumpIcons = SettingSpec(key: SettingsSpec.Keys.pumpIcons, defaultValue: true)
    public static let pumpIconKinds = SettingSpec(
        key: SettingsSpec.Keys.pumpIconKinds, defaultValue: "holding,paused,stopped,limited,manual,less,more,sleep")
    /// The chart's bands per state (options `pumpBand`, comma-separated).
    public static let pumpBands = SettingSpec(
        key: SettingsSpec.Keys.pumpBands, defaultValue: "less,more,paused,limited,manual")
    /// Insulin flowing as a line.
    public static let pumpFlow = SettingSpec(key: SettingsSpec.Keys.pumpFlow, defaultValue: false)
    /// *Sets I use* (options `setType`, comma-separated; "" = the pump maker's first), her own type's length, *A new set
    /// is* (`last` / `default`) and the default type ("" = the first she uses): `PumpSets`, never mirrored.
    public static let pumpSets = SettingSpec(key: SettingsSpec.Keys.pumpSets, defaultValue: "")
    public static let pumpSetOwnDays = number("pump.setOwnDays", SettingsSpec.Keys.pumpSetOwnDays, SettingsSpec.setDays)
    public static let pumpSetNew = SettingSpec(key: SettingsSpec.Keys.pumpSetNew, defaultValue: "last")
    public static let pumpSetDefault = SettingSpec(key: SettingsSpec.Keys.pumpSetDefault, defaultValue: "")
    /// Active insulin beside the glucose in the menu bar ("124 2.4u"): this Mac's own.
    public static let menubarPumpIob = SettingSpec(key: SettingsSpec.Keys.menubarPumpIob, defaultValue: false)
    /// *Read Glucose Aloud* from any app with Control-Shift-Command-G (on by default; off when another app needs the keys).
    public static let readAloudShortcut = SettingSpec(key: SettingsSpec.Keys.readAloudShortcut, defaultValue: true)
    /// Let Sukrara through a Focus: alarm-level alerts post Time Sensitive (off by default; #184).
    public static let throughFocus = SettingSpec(key: SettingsSpec.Keys.throughFocus, defaultValue: false)
    /// The menu bar's value (schema `statusbar.macValue`, `MenubarStyle.Value`): mixed (a pill when very low or very
    /// high), text or pill.
    public static let menubarValue = SettingSpec(key: SettingsSpec.Keys.menubarValue, defaultValue: "mixed")
    /// The corners of the menu bar's pill (schema `statusbar.macPillCorners`): square, rounded or round (a capsule).
    public static let menubarPillCorners = SettingSpec(key: SettingsSpec.Keys.menubarPillCorners, defaultValue: "round")
    /// The menu bar coloured by range (schema `statusbar.macColor`); off = the menu bar's own colour.
    public static let menubarColor = SettingSpec(key: SettingsSpec.Keys.menubarColor, defaultValue: true)
    /// What goes beside the menu bar's value (schema `statusbar.macTrend`, `MenubarStyle.Trend`): the arrow and the
    /// sparkline to its right (the default), the sparkline to the left, the arrow alone, or the sparkline alone on
    /// either side.
    public static let menubarTrend = SettingSpec(key: SettingsSpec.Keys.menubarTrend, defaultValue: "arrowSparkRight")
    /// The quiet-alerts warning hidden for what was off then (`QuietWarning`, comma-separated); empty = not hidden.
    public static let quietHidden = SettingSpec(key: SettingsSpec.Keys.quietHidden, defaultValue: "")
    /// The panel's one-time *Where should your alarms ring?* tip was closed (Not Now; contracts/alerts/SPEC.md §2).
    public static let alertRingsTipClosed = SettingSpec(key: SettingsSpec.Keys.alertRingsTipClosed, defaultValue: false)
    /// The card guide's tip in the panel was closed (*Open Guide* or *Not Now*, schema `general.guideTipClosed`).
    public static let guideTipClosed = SettingSpec(key: SettingsSpec.Keys.guideTipClosed, defaultValue: false)
    /// Where it comes from (`SourceKind`: another Sukrara, or Juggluco on the home network); empty = not answered yet.
    public static let sourceKind = SettingSpec(key: SettingsSpec.Keys.sourceKind, defaultValue: "")
    /// Juggluco's address ("192.168.1.23" or with ":port"); blank = find it on this Mac's networks.
    public static let jugglucoAddress = SettingSpec(key: SettingsSpec.Keys.jugglucoAddress, defaultValue: "")
    /// The Keychain account of Juggluco's API secret (schema `source.jugglucoSecret`).
    public static let jugglucoSecretAccount = "jugglucoSecret"
    /// The Nightscout site read as the source (its root, `NightscoutSite`); empty = none yet.
    public static let nightscoutURL = SettingSpec(key: SettingsSpec.Keys.nightscoutURL, defaultValue: "")
    /// Treatments both ways with the Nightscout source.
    public static let nightscoutTreatments = SettingSpec(
        key: SettingsSpec.Keys.nightscoutTreatments, defaultValue: true)
    /// The Keychain account of the Nightscout source's token or API secret (schema `source.nightscoutSecret`).
    public static let nightscoutSecretAccount = "nightscoutSourceSecret"
    /// Whom the LibreLinkUp source reads (schema `source.libreLinkUpPatient`: a patientId; "" = pick it at Connect).
    public static let libreLinkUpPatient = SettingSpec(key: SettingsSpec.Keys.libreLinkUpPatient, defaultValue: "")
    /// The Keychain account of the LibreLinkUp source's email, password and token (schema `source.libreLinkUpSecret`).
    public static let libreLinkUpSecretAccount = "libreLinkUpSourceSecret"
    /// How long a sensor read through LibreLinkUp lasts (minutes: 14 or 15 days; it says the start, not the length).
    public static let libreLinkUpWear = number(
        "source.libreLinkUpWear", SettingsSpec.Keys.libreLinkUpWear, SettingsSpec.wearLibre)
    /// The MiniMed source's CareLink country (schema `source.careLinkCountry`: an ISO code; "" = this Mac's region).
    public static let careLinkCountry = SettingSpec(key: SettingsSpec.Keys.careLinkCountry, defaultValue: "")
    /// Whom a CareLink care partner account reads (schema `source.careLinkPatient`: a username; "" = its own, or pick).
    public static let careLinkPatient = SettingSpec(key: SettingsSpec.Keys.careLinkPatient, defaultValue: "")
    /// The Keychain account of the MiniMed source's CareLink sign-in (schema `source.careLinkSecret`).
    public static let careLinkSecretAccount = "careLinkSourceSecret"
    /// The Keychain account of the Medtrum EasyView pump source's follower account (schema `pump.easyViewSecret`).
    public static let easyViewSecretAccount = "easyViewPumpSecret"
    /// How long a sensor read through MiniMed lasts (minutes: CareLink says the time left, never the start).
    public static let miniMedWear = number("source.miniMedWear", SettingsSpec.Keys.miniMedWear, SettingsSpec.wear)
    /// How long a sensor read through the Nightscout source lasts (minutes), also a manual start's length.
    public static let nightscoutWear = number(
        "source.nightscoutWear", SettingsSpec.Keys.nightscoutWear, SettingsSpec.wear)
    /// How long a sensor read through Juggluco on the network lasts (minutes).
    public static let jugglucoWear = number("source.jugglucoWear", SettingsSpec.Keys.jugglucoWear, SettingsSpec.wear)
    /// When your sensor started, set in Settings › Source for a source that doesn't say it (epoch s, 0 = none; schema
    /// `sensor.manualStart`, state): a source or person change clears it (`SourceSpec.store`).
    public static let manualStart = SettingSpec(key: SettingsSpec.Keys.sensorManualStart, defaultValue: 0.0)
    /// The alert settings: ONE JSON value (contracts/alerts/SPEC.md §3), owned by the alert settings store.
    public static let alerts = SettingSpec(key: SettingsSpec.Keys.alerts, defaultValue: Data())
    /// The first-run walk's step states (JSON), owned by `SetupFlow`.
    public static let setupSteps = SettingSpec(key: SettingsSpec.Keys.setupSteps, defaultValue: Data())

    /// The six range bands, low to high (their rows keep them in order).
    public static let bands = [bandVeryLow, bandLow, bandTight, bandHigh, bandVeryHigh, bandExtremelyHigh]

    /// A number setting: its schema id, where it's stored and its format.
    public struct Number: Sendable {
        public let id: String
        public let spec: SettingSpec<Double>
        public let format: NumberSpec
    }

    static func number(_ id: String, _ key: String, _ format: NumberSpec) -> Number {
        Number(id: id, spec: SettingSpec(key: key, defaultValue: format.default), format: format)
    }
}

/// Where a follower's mirrored settings come from while it follows a Sukrara (schema option list `settingsFrom`):
/// *Their settings* or *This Mac's own* (#213 decision 7: no Default).
public enum SettingsFrom: String, Sendable, CaseIterable {
    case wearer, custom
}

extension SettingsStoring {
    /// A number setting, coerced to a value its format accepts.
    public func number(_ n: MacSettings.Number) -> Double { n.format.coerce(value(n.spec)) }

    /// Stores `v` when the format accepts it; returns whether it did.
    @discardableResult
    public func setNumber(_ v: Double, for n: MacSettings.Number) -> Bool {
        guard n.format.valid(v) else { return false }
        set(v, for: n.spec)
        return true
    }

    public var unit: GlucoseUnit { GlucoseUnit(rawValue: value(MacSettings.unit)) ?? .mgdl }
    /// *Settings from* in use: the answer while the source is another Sukrara (or not answered yet: what the Mac
    /// follows), else this Mac's own. One person, one link (Appendix G finding 13): Settings from exists only while
    /// linked; a Mac reading Juggluco, Nightscout or LibreLinkUp edits and runs its own settings.
    public var settingsFrom: SettingsFrom {
        let kind = SourceKind(rawValue: value(MacSettings.sourceKind))
        return kind == nil || kind == .sukrara ? storedSettingsFrom : .custom
    }

    /// The *Settings from* answer as stored (kept for a link while another source runs this Mac's own).
    public var storedSettingsFrom: SettingsFrom {
        SettingsFrom(rawValue: value(MacSettings.settingsFrom)) ?? .wearer
    }
}

extension SetConfig {
    /// Her set settings as stored (`pump.sets`, `pump.setNew`, `pump.setDefault`, `pump.setOwnDays`).
    public init(store: any SettingsStoring) {
        self.init(
            chosen: store.value(MacSettings.pumpSets).split(separator: ",").map {
                $0.trimmingCharacters(in: .whitespaces)
            },
            rule: SetNew.of(store.value(MacSettings.pumpSetNew)), default: store.value(MacSettings.pumpSetDefault),
            ownDays: Int(store.value(MacSettings.pumpSetOwnDays.spec)))
    }
}
