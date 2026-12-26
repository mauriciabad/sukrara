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

    /// What a voice says: "1,125" is a thousand and more to an English and to a Mexican voice, "1.125" is to a Spanish one, so no
    /// region of the other kind may write it.
    @Test(arguments: [
        ("en_US", "4.5", "1.125"), ("en_ES", "4.5", "1.125"), ("en_US@rg=eszzzz", "4.5", "1.125"),
        ("en_ZA", "4.5", "1.125"), ("en_GB", "4.5", "1.125"), ("de_DE", "4.5", "1.125"),
    ])
    func anEnglishVoiceHasAPoint(_ device: String, _ dose: String, _ small: String) {
        let locale = AppLanguage.en.spoken(on: Locale(identifier: device))
        #expect(AmountText.of(4.5, locale: locale) == dose && AmountText.of(1.125, locale: locale) == small)
    }

    @Test(arguments: [
        ("es_ES", "4,5", "1,125"), ("es_ES@rg=uszzzz", "4,5", "1,125"), ("es_GB", "4,5", "1,125"),
        ("en_US", "4,5", "1,125"), ("es_AR", "4,5", "1,125"),
        // Latin America's voices, those of the United States' Spanish too
        ("es_MX", "4.5", "1.125"), ("es_US", "4.5", "1.125"),
    ])
    func aSpanishVoiceHasItsCountrys(_ device: String, _ dose: String, _ small: String) {
        let locale = AppLanguage.es.spoken(on: Locale(identifier: device))
        #expect(AmountText.of(4.5, locale: locale) == dose && AmountText.of(1.125, locale: locale) == small)
    }

    @Test(arguments: [("es_ES", "4,5"), ("es_MX", "4.5"), ("en_US", "4,5")])
    func spanishToo(_ mac: String, _ want: String) {
        #expect(AmountText.of(4.5, locale: AppLanguage.es.locale(on: Locale(identifier: mac))) == want)
    }
}
