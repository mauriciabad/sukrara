// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// About links to the website, one page per public platform (#179, #451).
struct OtherDevice: Identifiable, Equatable {
    var name: String
    var summary: String
    var url: URL
    var id: URL { url }

    static func devices(for distribution: Distribution) -> [OtherDevice] {
        let phone = OtherDevice(
            name: L10n.t("Sukrara for Android"),
            summary: L10n.t("Reads the sensor, alerts and shares with this Mac"),
            url: URL(string: "https://sukrara.mauri.app/android/")!)
        // App Review 2.3.10 (docs/20): only the phone this Mac can follow.
        if distribution == .appStore { return [phone] }
        return [
            phone,
            OtherDevice(
                name: L10n.t("Sukrara for Windows"), summary: L10n.t("Glucose and alerts on the Windows taskbar"),
                url: URL(string: "https://sukrara.mauri.app/windows/")!),
            OtherDevice(
                name: L10n.t("Sukrara for Garmin"),
                summary: L10n.t("Watch faces, app and data field · requires Android"),
                url: URL(string: "https://sukrara.mauri.app/garmin/")!),
            OtherDevice(
                name: L10n.t("Sukrara for Pebble"), summary: L10n.t("Watch faces, app and plugin · requires Android"),
                url: URL(string: "https://sukrara.mauri.app/pebble/")!),
        ]
    }
}
