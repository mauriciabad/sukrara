// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// The words of what is logged without the form (`QuickLog`, Siri), in App/Texts/Siri.xcstrings. Why a sentence isn't clear and what
/// an assistant answers are contracts/assistants' own words, which a test holds them to.
nonisolated enum QuickWords {
    private static func t(_ key: String.LocalizationValue) -> String { String(localized: key, table: "Siri") }

    // MARK: the notification

    static var save: String { t("Save") }
    static var dontSave: String { t("Don't Save") }
    static var undo: String { t("Undo") }
    static var goOn: String { t("Continue") }
    static var saveCarbs: String { t("Save Carbs") }
    static var notSaved: String { t("Not Saved") }
    static var changedSince: String { t("It isn't in the log any more.") }

    static func field(_ kind: TreatmentKind) -> String {
        kind == .carbs ? t("Log Carbs") : t("Log Rapid Insulin")
    }
    static func placeholder(_ kind: TreatmentKind) -> String {
        kind == .carbs ? t("Grams, for example 15") : t("Units, for example 4")
    }

    /// "18u long-acting insulin and 4u rapid insulin".
    static func list(_ entries: [Treatment]) -> String { list(entries.map(Words.treatment)) }
    static func ask(_ doses: [Dose]) -> String { t("Save \(list(doses.map(\.entry)))?") }
    static func saved(_ entries: [Treatment]) -> String { t("Saved: \(list(entries))") }
    static func undone(_ entries: [Treatment]) -> String { t("Undone: \(list(entries))") }

    /// Under the question: when it was, what goes quiet, and what is odd about it.
    static func details(_ doses: [Dose], quiets: String?) -> String {
        let times = Set(doses.map(\.at))
        let when =
            times.count == 1
            ? times.map { t("At \(Words.time($0))") }
            : doses.map { "\(Words.treatment($0.entry)): \(Words.time($0.at))" }
        return (doses.compactMap(odd) + when + [quiets].compactMap(\.self)).joined(separator: "\n")
    }

    static func odd(_ dose: Dose) -> String? {
        switch dose.odd.flatMap(OddAmount.init(rawValue:)) {
        case .far?: t("Not your usual amount")
        case .otherInsulin?: t("You usually take this amount of the other insulin")
        case nil: nil
        }
    }

    /// Why nothing was understood, about the person's own words.
    static func why(_ unclear: Unclear) -> String {
        let words = unclear.words
        return switch unclear.why {
        case .nothing: t("No treatment heard. Say, for example: 4 rapid and 45 grams of carbs")
        case .question: t("That sounds like a question. Say what you took")
        case .denied: t("There was a “no” in it. Say only what you took")
        case .plan: t("That sounds like something you haven't taken yet. Save it once you have")
        case .correction: t("Not clear what to correct. Say all of it again, or change it by hand")
        case .kind: t("“\(words)”: rapid, long-acting or carbs?")
        case .noAmount: t("“\(words)”: how much?")
        case .foodWeight: t("“\(words)” is what the food weighs. How many grams of carbs?")
        case .each: t("“\(words)”: is that each, or all of it?")
        case .twice: t("Two amounts of the same kind. Say one")
        case .sameAmount: t("The other insulin has that same amount. Is it one of them, or both?")
        case .limit: t("“\(words)” is more than can be saved")
        case .time: t("Not clear when it was. Check the time")
        case .unknown: t("Not understood: “\(words)”. Check the amounts")
        case .odd: t("Check the amount")
        }
    }

    // MARK: said aloud

    /// "4 units of rapid insulin": a voice reads "4u" as letters.
    static func spoken(_ entry: Treatment) -> String {
        switch entry.k {
        case .rapid:
            entry.a == 1 ? t("1 unit of rapid insulin") : t("\(Words.units(entry.a)) units of rapid insulin")
        case .long:
            entry.a == 1
                ? t("1 unit of long-acting insulin") : t("\(Words.units(entry.a)) units of long-acting insulin")
        case .carbs: entry.a == 1 ? t("1 gram of carbs") : t("\(AmountText.grams(entry.a)) grams of carbs")
        case .note, .site: Words.treatment(entry)
        }
    }

    /// The question, with what is odd first: it is heard before the yes.
    static func askAloud(_ doses: [Dose], now: Int64) -> String {
        let what = list(
            doses.map { dose in
                // said when it isn't now
                now - dose.at < 60
                    ? spoken(dose.entry) : t("\(spoken(dose.entry)) at \(Words.time(dose.at))")
            })
        return (Set(doses.compactMap(odd)).sorted() + [t("Save \(what)?")]).joined(separator: ". ")
    }

    static func savedAloud(_ entries: [Treatment], quiets: String?) -> String {
        [t("Saved: \(list(entries.map(spoken)))"), quiets].compactMap(\.self).joined(separator: ". ")
    }

    static func undoneAloud(_ entries: [Treatment]) -> String {
        t("Undone: \(list(entries.map { t("\(spoken($0)) at \(Words.time($0.t))") }))")
    }

    static var nothingToUndo: String { t("This assistant hasn't logged anything it can change.") }
    static var amountNotPossible: String { t("That amount isn't possible. Nothing was saved.") }

    static func list(_ parts: [String]) -> String {
        parts.formatted(.list(type: .and).locale(AppLanguage.current.locale))
    }
}
