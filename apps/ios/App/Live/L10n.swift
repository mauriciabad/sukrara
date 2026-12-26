// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The words of the Mac's files that this app compiles too (App/Mac), from the app's own String Catalogs.
nonisolated enum L10n {
    static func t(_ key: String.LocalizationValue) -> String {
        String(localized: key, table: table(of: LocalizedStringResource(key).key))
    }
    static func raw(_ key: String) -> String {
        Bundle.main.localizedString(forKey: key, value: key, table: table(of: key))
    }

    /// The packages' own (Texts/): a linked file of the Mac's says no table, so its words may stand in any.
    static let tables = [
        "CareLink", "Pump", "Look", "Widgets", "Siri", "Sending", "Health", "Pens", "Nearby", "Sharing", "History",
        "Settings", "Running", "Sensors",
    ]
    private static func table(of key: String) -> String? {
        let isIn = { Bundle.main.localizedString(forKey: key, value: "\u{0}", table: $0) != "\u{0}" }
        return isIn(nil) ? nil : tables.first(where: isIn)
    }
    static var language: String? { nil }
    static var locale: Locale { Locale(identifier: Bundle.main.preferredLocalizations.first ?? "en") }
    static var regionLocale: Locale {
        Locale.current.language.languageCode == locale.language.languageCode ? .current : locale
    }
    static var numbers: Locale { AppLanguage.current.locale }
    static func decimal(_ text: String) -> String {
        text.replacingOccurrences(of: ".", with: numbers.decimalSeparator ?? ".")
    }
}
