// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the search of Settings knows of the pages: the rows inside those that no package has of its own, and the other
/// words people look for.
enum SettingsFinds {
    /// Their titles, letter for letter: another text than the page's leads nobody to the row.
    static let rows: [SettingsPage: [LocalizedStringResource]] = [
        .alerts: [
            "Settings From", "Very Low", "Low", "High", "Very High", "Extremely High", "Falling Fast", "Rising Fast",
            "No Readings", "Ring Like an Alarm", "Repeat", "Night Alerts", "Automatic Mute", "Sound Pack",
            "Different Sound Each Time", .settings("Fine-Tuning"), .settings("Low Alerts Wait"),
            .settings("High Alerts Wait"), .settings("Ignore Bounces Within"), .settings("Mute For"),
            .settings("Repeat Less: Every"), .settings("Back in Range By"), .settings("Back in Range For"),
        ],
        .reliability: [
            "Notifications", "Alarms", "Sounds", "Banners", "Time Sensitive Notifications", "Background App Refresh",
        ],
        .source: ["Change Source", "Whose Glucose", .settings("Treatments Both Ways"), "Also Kept on This iPhone"],
        .readings: ["Unit", "Ranges", "Very Good Up To"],
        .graph: [
            "Time Shown", "Vertical Lines", "Time in Range Beside the Graph", "Sensor Time Left",
            .settings("Lines Across the Graph"), .settings("Treatments"), .settings("Mute Line"),
        ],
        .sensor: [
            "Scan New Sensor", .settings("Lasts"), .settings("Set Start"), "Sensor End", "Reminders",
            "Remind the Evening Before", "Sensor Log",
        ],
        .sharing: ["Invite Someone", "Followers", "Your Name", "Stop Sharing with Everyone"],
        .files: ["Import History", "Export Data", "Import Settings", "Export Settings"],
        .about: ["Version", "Website", "Source Code", "Licenses", .settings("Privacy Policy")],
    ]

    /// Other words for a page, never shown (Android's `*_keywords`).
    static func words(_ page: SettingsPage) -> LocalizedStringResource? {
        switch page {
        case .alerts: .settings("hypo, hypoglycemia, hyper, hyperglycemia, threshold, limit, snooze, alarm")
        case .reliability: .settings("permissions, Focus, Do Not Disturb, silent")
        case .source: .settings("account, sign in, sign out, Libre, Dexcom, LibreLinkUp, Nightscout, CareLink")
        case .readings: .settings("target range, colours, colors, mmol/L, mg/dL")
        case .graph: .settings("chart, hours, treatments")
        case .metrics: .settings("statistics, GMI, A1c, average, variability, time in range, active insulin, IOB")
        case .liveActivity: .settings("notification, Dynamic Island, StandBy")
        case .report: .settings("PDF, doctor, AGP, percentiles")
        case .pens: .settings("NovoPen 6, NovoPen Echo Plus, NFC, dose")
        case .pump: .settings("MiniMed, Omnipod, Medtrum, basal, active insulin, IOB")
        case .set: .settings("cannula, catheter, site, pod, patch, tubing")
        case .apps: .settings("LibreView, Tidepool, Health, clinic, upload")
        case .files: .settings("CSV, back up")
        case .help: .settings("support, contact, email, bug, crash, error")
        case .guides: .settings("symbols, legend, icons, learn")
        case .sharing: .settings("family, follow, invite, link, QR")
        case .profile, .widgets, .sensor, .backup, .advanced, .about: nil
        }
    }
}
