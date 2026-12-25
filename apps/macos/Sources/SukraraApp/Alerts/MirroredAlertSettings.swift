// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore

extension AlertSettings {
    /// The rules this Mac runs while following in "Settings from: Wearer": this Mac's own settings with every value
    /// the schema marks `mirror` replaced by the wearer's (each kind's on / threshold / repeat, the quiet-after rules, the
    /// waits and margin near a threshold, the night set and its hours).
    /// What the wearer didn't send keeps the value it is applied to (`inUse` applies it to the defaults); what isn't
    /// mirrored (alerts on/off, alarm, sounds, no data, notification actions) is always this Mac's, so a mirrored
    /// payload can't silence this Mac.
    /// The kinds whose on / threshold / repeat follow the wearer: every kind but the schema's `mirrorExcept` (no data is
    /// this Mac's own alarm: a wearer's payload never changes or silences it).
    static var mirroredKinds: [AlertKind] {
        let perKind = SettingsSpec.settings.filter { $0.mirror && $0.wire?.contains("{kind}") == true }
        return AlertKind.allCases.filter { kind in perKind.allSatisfy { $0.mirrors(kind: kind.rawValue) } }
    }

    func mirroring(_ wearer: WearerSettings) -> AlertSettings {
        var s = self
        for kind in Self.mirroredKinds {
            var rule = s[kind]
            if let on = wearer.bool("alerts.kind.on", kind: kind.rawValue) { rule.on = on }
            if let threshold = wearer.number("alerts.threshold.\(kind.rawValue)") { rule.threshold = threshold }
            if let repeatMin = wearer.number("alerts.kind.repeat", kind: kind.rawValue) {
                rule.repeatMin = Int(repeatMin)
            }
            s[kind] = rule
        }
        func quiet(_ rule: inout QuietRule, _ id: String) {
            if let on = wearer.bool("alerts.\(id).on") { rule.on = on }
            if let min = wearer.number("alerts.\(id).min") { rule.min = min }
        }
        quiet(&s.muteAfterInsulin, "muteAfterInsulin")
        quiet(&s.muteFallingHigh, "muteFallingHigh")
        quiet(&s.muteRisingLow, "muteRisingLow")
        quiet(&s.muteAfterCarbs, "muteAfterCarbs")
        if let v = wearer.number("alerts.persistence.lowMin") { s.persistence.lowMin = Int(v) }
        if let v = wearer.number("alerts.persistence.highMin") { s.persistence.highMin = Int(v) }
        if let v = wearer.number("alerts.persistence.marginMgdl") { s.persistence.marginMgdl = Int(v) }
        s.night = mirroredNight(wearer, day: s)
        return s
    }

    /// The night set the same way (#38): its switch, hours and each kind's on / threshold / repeat are the wearer's; like an
    /// alarm and no data's night rule stay this Mac's, and are as its day while its night was never set here (#405).
    /// `day`: these settings with the wearer's day.
    private func mirroredNight(_ wearer: WearerSettings, day: AlertSettings) -> NightSettings {
        var mine = nightOrDay
        if let on = wearer.bool("alerts.night.on") { mine.on = on }
        if let v = wearer.number("alerts.night.from") { mine.from = Int(v) }
        if let v = wearer.number("alerts.night.to") { mine.to = Int(v) }
        var theirs = NightSettings()
        theirs.on = mine.on
        for kind in Self.mirroredKinds {
            func apply(_ rule: inout AlertRule) {
                if let on = wearer.bool("alerts.night.kind.on", kind: kind.rawValue) { rule.on = on }
                if let threshold = wearer.number("alerts.night.threshold.\(kind.rawValue)") {
                    rule.threshold = threshold
                }
                if let repeatMin = wearer.number("alerts.night.kind.repeat", kind: kind.rawValue) {
                    rule.repeatMin = Int(repeatMin)
                }
            }
            apply(&mine[kind])
            apply(&theirs[kind])
        }
        if !theirs.isSet, !night.isSet {
            // never set on either: only the hours are the wearer's
            (mine.rules, mine.set) = (night.rules, night.set)
            return mine
        }
        if !theirs.isSet {
            // never set there: as their day
            for kind in Self.mirroredKinds {
                mine[kind] = day[kind]
                mine[kind].alarm = night[kind].alarm
            }
        }
        mine.set = true
        return mine
    }

    /// The rules this Mac runs in "Settings from: Default": this Mac's own settings with every mirrored value at
    /// Sukrara's default (each kind's on / threshold / repeat but no data's, the quiet-after rules), so choosing Default
    /// never overwrites this Mac's own values (they come back with Custom).
    func withMirroredDefaults() -> AlertSettings {
        var s = self
        let d = AlertSettings()
        for kind in Self.mirroredKinds {
            var rule = s[kind]
            rule.on = d[kind].on
            rule.threshold = d[kind].threshold
            rule.repeatMin = d[kind].repeatMin
            s[kind] = rule
        }
        s.muteAfterInsulin = d.muteAfterInsulin
        s.muteFallingHigh = d.muteFallingHigh
        s.muteRisingLow = d.muteRisingLow
        s.muteAfterCarbs = d.muteAfterCarbs
        s.persistence = d.persistence
        // a night made here stays one when only its levels made it differ from the standard (#405)
        if night.isSet { s.night.set = true }
        s.night.on = d.night.on
        s.night.from = d.night.from
        s.night.to = d.night.to
        for kind in Self.mirroredKinds {
            var rule = s.night[kind]
            rule.on = d.night[kind].on
            rule.threshold = d.night[kind].threshold
            rule.repeatMin = d.night[kind].repeatMin
            s.night[kind] = rule
        }
        return s
    }

    /// The rules in use for "Settings from" `from`: Custom = this Mac's own; Wearer = the wearer's mirrored values, the defaults until they arrive. What isn't mirrored is always this Mac's own.
    /// A key the wearer didn't send is its default (PROTOCOL-v2 "Settings"), as for the card. `source` follows `from`,
    /// so whether this Mac mirrors the wearer's alerts has one source of truth.
    func inUse(from: SettingsFrom, wearer: WearerSettings?) -> AlertSettings {
        var s: AlertSettings
        switch from {
        case .custom: s = self
        case .wearer: s = wearer.map { withMirroredDefaults().mirroring($0) } ?? withMirroredDefaults()
        }
        s.source = from == .wearer ? .wearer : .own
        return s
    }
}
