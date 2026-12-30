// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The windows' visible text, from the String Catalog (`Localizable.xcstrings`, en + es) in this module's bundle.
nonisolated enum L10n {
    static func t(_ key: String.LocalizationValue) -> String { String(localized: key, bundle: bundle) }

    /// `key`'s text as the catalog has it, never formatted (a key may hold a "%": the card guide's sentences).
    static func raw(_ key: String) -> String { bundle.localizedString(forKey: key, value: key, table: nil) }

    /// The language the text is in, for what Foundation words itself ("12 hours" for VoiceOver).
    static var locale: Locale { Locale(identifier: language ?? Bundle.module.preferredLocalizations.first ?? "en") }

    /// `locale` with this Mac's own region when it is in the same language: dates in the order she is used to.
    static var regionLocale: Locale {
        Locale.current.language.languageCode == locale.language.languageCode ? .current : locale
    }

    /// "3 minutes ago", "yesterday": in the words' own language, also where the Mac has another one first.
    static func ago(_ date: Date) -> String {
        date.formatted(Date.RelativeFormatStyle(presentation: .named, unitsStyle: .wide, locale: regionLocale))
    }

    /// The locale the windows write numbers in: `AppLanguage`'s, as the card's.
    static var numbers: Locale { AppLanguage.current.locale }

    /// `text` (a number with a point) with the decimal separator numbers are written with here ("2.5" / "2,5").
    static func decimal(_ text: String) -> String {
        text.replacingOccurrences(of: ".", with: numbers.decimalSeparator ?? ".")
    }

    #if DEBUG
        /// The table the text comes from: the module (the Mac's language), or one language's table for snapshots.
        nonisolated(unsafe) static var bundle: Bundle = .module
        nonisolated(unsafe) static var language: String?

        /// Snapshots render one language whatever the Mac's (`sukrara-snap windows-es`). Debug builds only.
        static func use(language: String) {
            guard let path = Bundle.module.path(forResource: language, ofType: "lproj"), let b = Bundle(path: path)
            else { return }
            bundle = b
            self.language = language
        }
    #else
        static var bundle: Bundle { .module }
        static var language: String? { nil }
    #endif
}
