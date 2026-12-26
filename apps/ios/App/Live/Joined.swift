// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// How what the hub keeps joins what came while its file couldn't be read (`Joinable`), as in SukraraCore's own.

nonisolated extension KeptLog: Joinable {
    static func joined(_ kept: KeptLog, _ newer: KeptLog) -> KeptLog {
        var all = newer
        all.own = .joined(kept.own, newer.own)
        if all.given.isEmpty { (all.given, all.locks) = (kept.given, kept.locks) }
        all.name = newer.name ?? kept.name
        all.sensor = newer.sensor ?? kept.sensor
        all.answered = newer.answered ?? kept.answered
        all.readsSince = newer.readsSince ?? kept.readsSince
        all.earlier = newer.earlier ?? kept.earlier
        if let had = kept.writers { all.writers = had.merging(newer.writers ?? [:]) { $1 } }
        return all
    }
}

nonisolated extension KeptSource: Joinable {
    /// What is read is what the source has said since; nothing yet: what was.
    static func joined(_ kept: KeptSource, _ newer: KeptSource) -> KeptSource {
        var all = newer.isSaid != true && newer.source.kind == nil && newer.history == nil ? kept : newer
        all.sharing = newer.sharing.map { .joined(kept.sharing ?? KeptSharing(), $0) } ?? kept.sharing
        return all
    }
}

nonisolated extension KeptSharing: Joinable {
    /// The switch is the newer one's, on or off, unless that wasn't known then.
    static func joined(_ kept: KeptSharing, _ newer: KeptSharing) -> KeptSharing {
        var all = StoreFiles.joined(kept, newer, since: KeptSharing())
        let known = newer.isUnknown == true ? kept : newer
        (all.isOn, all.isUnknown) = (known.isOn, known.isUnknown)
        return all
    }
}

nonisolated extension AlertSettings: @retroactive Joinable {
    public static func joined(_ kept: AlertSettings, _ newer: AlertSettings) -> AlertSettings {
        StoreFiles.joined(kept, newer, since: AlertSettings())
    }
}

nonisolated extension LookFacts: Joinable {
    static func joined(_ kept: LookFacts, _ newer: LookFacts) -> LookFacts {
        StoreFiles.joined(kept, newer, since: LookFacts())
    }
}

nonisolated extension SensorEndSettings: Joinable {
    static func joined(_ kept: SensorEndSettings, _ newer: SensorEndSettings) -> SensorEndSettings {
        StoreFiles.joined(kept, newer, since: SensorEndSettings())
    }
}

nonisolated extension SettingsBefore: Joinable {
    static func joined(_ kept: SettingsBefore, _ newer: SettingsBefore) -> SettingsBefore { newer }
}
