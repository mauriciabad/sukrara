// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the pages about files say.
nonisolated enum FileWords {
    static func title(_ source: ImportSource) -> String {
        switch source {
        case .libreView: String(localized: "LibreView's file")
        case .file: String(localized: "Sukrara export")
        }
    }

    static func title(_ period: GlucoseCsv.Period) -> String {
        switch period {
        case .sensor: String(localized: "This Sensor")
        case .d7: String(localized: "Last 7 Days")
        case .d14: String(localized: "Last 14 Days")
        case .d30: String(localized: "Last 30 Days")
        case .all: String(localized: "Everything on This iPhone")
        }
    }

    /// "3 Jan 2024 – 10 Dec 2026".
    static func days(_ one: KeptImport) -> String? {
        guard let from = one.from, let to = one.to else { return nil }
        return (from..<max(to, from.addingTimeInterval(1))).formatted(.interval.day().month(.abbreviated).year())
    }

    /// "212,345 readings · 1,204 treatments".
    static func amounts(_ one: KeptImport) -> String {
        [
            one.readings > 0 ? String(localized: "\(one.readings) readings") : nil,
            one.entries > 0 ? String(localized: "\(one.entries) treatments") : nil,
        ].compactMap { $0 }.joined(separator: " · ")
    }

    static func refusal(_ why: ImportRefusal) -> (title: String, text: String) {
        switch why {
        case .notGlucoseData:
            (
                String(localized: "Not a Glucose File"),
                String(
                    localized: "Choose LibreView's file (Download glucose data) or a Sukrara export. Nothing was added."
                )
            )
        case .unknownDates(let first):
            (
                String(localized: "Can't Read Its Dates"),
                String(
                    localized:
                        "The first one is “\(first)”. Download the file from LibreView again and choose it as it is: a spreadsheet app can change its dates. Nothing was added."
                )
            )
        case .tooMuch:
            (
                String(localized: "Too Much in One File"),
                String(
                    localized:
                        "It has more readings or treatments than a person's years with a sensor. Nothing was added.")
            )
        case .unreadable:
            (
                String(localized: "Can't Open the File"),
                String(localized: "If it is in iCloud, connect to the internet and try again.")
            )
        case .notStored:
            (
                String(localized: "Not Added"),
                String(localized: "This iPhone couldn't save it. Is there room on it? Nothing was changed.")
            )
        case .theirs:
            (
                String(localized: "Not for Their Glucose"),
                String(
                    localized:
                        "This iPhone shows someone else's glucose: their history comes from them. Import it where their glucose is read."
                )
            )
        case .noSource:
            (
                String(localized: "Set Up Sukrara First"),
                String(localized: "Choose where the glucose comes from, then open the file again.")
            )
        case .notSettings:
            (
                String(localized: "Not a Settings File"),
                String(
                    localized: "Choose the file that Export Settings wrote, here or on Android. Nothing was changed.")
            )
        }
    }
}
