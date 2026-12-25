// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import SukraraApp

/// *Turn Off* on the high checklist's notification (SPEC §9) writes the same settings the Settings window has in memory.
@Suite struct HighCheckOffTests {
    private let services: AppServices
    private let settings: SettingsModel

    /// The app's defaults, never in a file (`LeftoverSuitesTests`).
    private nonisolated final class InMemoryDefaults: UserDefaults {
        nonisolated(unsafe) private var values: [String: Any] = [:]
        private let lock = NSLock()

        override func object(forKey key: String) -> Any? { lock.withLock { values[key] } }
        override func data(forKey key: String) -> Data? { object(forKey: key) as? Data }
        override func set(_ value: Any?, forKey key: String) { lock.withLock { values[key] = value } }
    }

    init() throws {
        let name = "app.mauri.sukrara.tests.\(UUID().uuidString)"
        let root = FileManager.default.temporaryDirectory.appending(path: name)
        let data = DataScope(paths: SukraraPaths(home: root), keychainService: name, defaultsSuite: name)
        services = AppServices(
            plan: LaunchPlan(mode: .normal, services: .none, data: data), defaults: InMemoryDefaults())
        settings = SettingsModel(
            store: DefaultsSettingsStore(defaults: services.defaults),
            follow: FollowModel(status: .notFollowing, actions: nil), version: "0")
        settings.settingsFrom = .custom
    }

    @Test func theNextChangeInSettingsDoesNotUndoIt() {
        settings.alerts.update { $0[.high].threshold = 200 }
        services.highCheckOff()
        #expect(!services.alertSettings.highCheck)
        settings.alerts.update { $0[.low].threshold = 75 }
        #expect(!services.alertSettings.highCheck)
        #expect(services.alertSettings[.low].threshold == 75 && services.alertSettings[.high].threshold == 200)
        #expect(!settings.alerts.settings.highCheck)
        settings.alerts.update { $0.highCheck = true }
        #expect(services.alertSettings.highCheck)
    }

    /// The defaults changed (`AppDelegate.settingsChanged`): the open window shows the switch off.
    @Test func theSettingsWindowShowsIt() {
        settings.alerts.update { $0[.high].threshold = 200 }
        services.highCheckOff()
        settings.alerts.reload()
        #expect(!settings.shownAlerts.highCheck && settings.shownAlerts[.high].threshold == 200)
    }
}
