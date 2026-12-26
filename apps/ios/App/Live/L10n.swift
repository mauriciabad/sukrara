// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The words of the Mac's files that this app compiles too (App/Mac), from the app's own String Catalog.
nonisolated enum L10n {
    static func t(_ key: String.LocalizationValue) -> String {
        // each area of the app has a table of its own: the first one that knows it says it
        let raw = String(localized: key, table: "none")
        return tables.lazy.map { String(localized: key, table: $0) }.first { $0 != raw } ?? raw
    }
    private static let tables = ["Localizable", "Pump"]
    static func raw(_ key: String) -> String { Bundle.main.localizedString(forKey: key, value: key, table: nil) }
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
