// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The language Sukrara speaks where no String Catalog reaches (the card's words, the widget's, the mute lines):
/// Spanish when the system prefers it over English, else English, the same choice the catalog makes for the windows.
public enum AppLanguage: String, Sendable {
    case en, es

    /// The locale every number is written in: this Mac's own when it is in this language, so the decimal separator is its
    /// region's or the one chosen in System Settings ("4,5u" in English with Spain's formats, as in every other app and
    /// on Android), else the language's.
    public var locale: Locale {
        #if DEBUG
            if Self.forced != nil { return Locale(identifier: rawValue) }
        #endif
        return locale(on: .current)
    }

    /// `locale` on a Mac whose own is `mac`.
    func locale(on mac: Locale) -> Locale {
        mac.language.languageCode?.identifier == rawValue ? mac : Locale(identifier: rawValue)
    }

    /// The locale of what a voice says (an assistant's answer, *Read Glucose Aloud*): never this device's formats. "1,125" is one
    /// thousand one hundred and twenty-five to an English voice and to a Mexican one, "1.125" is to a Spanish one. So English has its
    /// point everywhere, and Spanish is written as in its own country, where Spanish is spoken there.
    public var spoken: Locale {
        #if DEBUG
            if Self.forced != nil { return Locale(identifier: rawValue) }
        #endif
        return spoken(on: .current)
    }

    /// `spoken` on a device whose own locale is `device`.
    public func spoken(on device: Locale) -> Locale {
        let plain = Locale(identifier: rawValue)
        guard device.language.languageCode?.identifier == rawValue, let country = device.language.region?.identifier
        else { return plain }
        let there = Locale(identifier: "\(rawValue)_\(country)")
        return switch self {
        case .en: there.decimalSeparator == plain.decimalSeparator ? there : plain
        case .es: Locale.availableIdentifiers.contains(there.identifier) ? there : plain
        }
    }

    public static var current: AppLanguage {
        #if DEBUG
            if let forced { return forced }
        #endif
        return Bundle.preferredLocalizations(from: ["en", "es"]).first == "es" ? .es : .en
    }

    #if DEBUG
        /// Snapshots render one language whatever the Mac's (`sukrara-snap …-es`). Debug builds only.
        nonisolated(unsafe) public static var forced: AppLanguage?
    #endif
}
