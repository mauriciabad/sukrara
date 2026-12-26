// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The language somebody says a treatment in, whatever language Sukrara is in. (Our own words, given to Apple's recogniser
/// as what to expect, changed nothing in Catalan and made English worse: investigations/200-assistants.)
public nonisolated enum SpokenLanguage {
    /// In the menu, in this order; the rules read the same ones (`TreatmentSentence.languages`).
    public static let languages = ["es", "ca", "en"]

    /// The first of them among the person's own languages, in the order they have them in System Settings.
    public static func preferred(_ system: [String] = Locale.preferredLanguages) -> String {
        system.lazy.compactMap { id in languages.first { id == $0 || id.hasPrefix($0 + "-") } }.first ?? "en"
    }

    /// "Español", "Català", "English": each in its own language, for a menu; or in a sentence of `locale` ("catalán").
    public static func name(_ language: String, in locale: Locale? = nil) -> String {
        if let locale { return locale.localizedString(forLanguageCode: language) ?? language }
        let name = Locale(identifier: language).localizedString(forLanguageCode: language) ?? language
        return name.prefix(1).uppercased() + name.dropFirst()
    }

    /// What to say, for example, in that language: both kinds of amount, or the carbs of a food
    /// (contracts/assistants/sentences/texts.json `examples`).
    public static func example(_ language: String, carbs: Bool = false) -> String {
        switch language {
        case "es": carbs ? "45 gramos de hidratos" : "4 de rápida y 45 gramos de hidratos"
        case "ca": carbs ? "45 grams d'hidrats" : "4 de ràpida i 45 grams d'hidrats"
        default: carbs ? "45 grams of carbs" : "4 rapid and 45 grams of carbs"
        }
    }

    /// With the person's region where they have one for the language (en-GB, es-MX), else Spain's and the US's.
    static func locale(_ language: String, system: [String] = Locale.preferredLanguages) -> Locale {
        let own = system.first { $0.hasPrefix(language + "-") }
        return Locale(identifier: own ?? ["es": "es-ES", "ca": "ca-ES"][language] ?? "en-US")
    }

    /// Apple's Catalan recogniser writes *m'he posat* as *mai he posat*, "never" (19 of 19 sentences).
    static func catalanAsSaid(_ text: String) -> String {
        text.replacing(/\bmai he\b/.ignoresCase()) { _ in "m'he" }
    }
}
