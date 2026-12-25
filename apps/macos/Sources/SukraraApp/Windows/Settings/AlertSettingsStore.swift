// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore

/// The alert settings (ONE key `alerts`, contracts/alerts/SPEC.md §3) for the settings window. Safety rule
/// (contracts/settings/README.md): an unreadable stored value never turns alerts off or drops a threshold — the
/// last value decoded stays in use (else the SPEC defaults, alerts ON) and `readError` shows a visible error with
/// "Reset alert settings" as its exit.
@Observable
public final class AlertSettingsStore {
    public private(set) var settings: AlertSettings
    public private(set) var readError = false
    @ObservationIgnored private let store: any SettingsStoring
    /// The pump in use now (a `source.pump` id, "" = none): an answer to *Where should your alerts ring?* is stored with it.
    @ObservationIgnored var pumpNow: () -> String = { "" }

    public init(store: any SettingsStoring) {
        self.store = store
        self.settings = AlertSettings()
        reload()
    }

    /// Re-reads the stored value; keeps the current one when it can't be decoded.
    public func reload() {
        let data = store.value(MacSettings.alerts)
        if data.isEmpty {
            readError = false
            return
        }
        do {
            let stored = try JSONDecoder().decode(AlertSettings.self, from: data)
            if stored != settings { settings = stored }
            if readError { readError = false }
        } catch {
            readError = true
        }
    }

    /// Changes what is stored now, not what was read before: the high checklist's *Turn Off* on its notification
    /// (`AppServices.highCheckOff`) is written by another store, and the old value here would bring the checklist back.
    public func update(_ change: (inout AlertSettings) -> Void) {
        reload()
        var s = settings
        change(&s)
        // whichever window made it (contracts/alerts/SPEC.md §2 "Alert sources"): the answer is about one pump
        if s.rings != settings.rings { s.ringsPump = pumpNow() }
        if s.rings.isEmpty { s.ringsPump = "" }
        settings = s
        store.set(s.encoded(), for: MacSettings.alerts)
        readError = false
    }

    /// Settings that don't say whether the night was set are an earlier version's (an update): said once, as soon as it is
    /// known whether this Mac is in the wearer's night, and no night gets quieter by it (`AlertSettings.settleNight`).
    func settleNight(inTheirs: Bool) {
        guard !readError, settings.night.set == nil else { return }
        update { $0.settleNight(inTheirs: inTheirs) }
    }

    /// The exit from the read error, and "Defaults": the SPEC §3 defaults (alerts ON).
    public func resetToDefaults() {
        let source = settings.source
        update {
            $0 = AlertSettings()
            $0.source = source
        }
    }
}
