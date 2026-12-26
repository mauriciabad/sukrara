// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `SettingsAsks` (Model/Logic+Settings.swift).

/// Settings, first start, help: in the hub.
final class SettingsPart: HubPart, SettingsAsks {
    private unowned let hub: LiveLogic
    private let door: SettingsDoor
    private let file: JSONFileStore<KeptSettings>
    private var writing: Task<Void, Never>?

    init(_ hub: LiveLogic, _ door: SettingsDoor) {
        (self.hub, self.door) = (hub, door)
        file = hub.files.store("settings", hub.clock)
        door.hub = self
    }

    func begin() async {
        door.tell(crash: ReportFiles(hub.files.paths).crash)
        door.tell(await file.load() ?? KeptSettings())
    }

    /// In the order it was changed. A full disk loses it: then it is asked once more.
    func keep(_ kept: KeptSettings) {
        let (file, before) = (file, writing)
        writing = Task {
            await before?.value
            try? await file.save(kept)
        }
    }

    func wentAway() async { await writing?.value }

    func reconnect() { hub.lookAtRelays() }

    func stored() async -> StoredHere {
        guard let files = hub.history?.files else { return StoredHere() }
        let all = (try? await files.readings.load(since: .distantPast)) ?? []
        return StoredHere(readings: all.count, since: all.first?.t)
    }
}
