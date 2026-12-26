// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The words of the Mac's files that this app compiles too (App/Mac), from the app's own String Catalog.
nonisolated enum L10n {
    static func t(_ key: String.LocalizationValue) -> String { String(localized: key) }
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
