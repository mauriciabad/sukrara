// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraCore

/// Numbers are written the way this Mac writes them, whatever Sukrara's language (#342): one separator in the panel, the
/// windows and the alerts, the one Android takes from the phone.
@Suite struct AppLanguageTests {
    @Test(arguments: [
        ("en_US", "4.5"), ("en_ES", "4,5"), ("en_US@rg=eszzzz", "4,5"), ("en_GB", "4.5"),
        // the Mac in another language than Sukrara's: the language's own
        ("de_DE", "4.5"),
    ])
    func englishFollowsTheMacsRegion(_ mac: String, _ want: String) {
        #expect(AmountText.of(4.5, locale: AppLanguage.en.locale(on: Locale(identifier: mac))) == want)
    }

    @Test(arguments: [("es_ES", "4,5"), ("es_MX", "4.5"), ("en_US", "4,5")])
    func spanishToo(_ mac: String, _ want: String) {
        #expect(AmountText.of(4.5, locale: AppLanguage.es.locale(on: Locale(identifier: mac))) == want)
    }
}
