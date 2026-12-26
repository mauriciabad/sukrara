// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// The words of what is logged without the form (`QuickLog`, Siri), in App/Texts/Siri.xcstrings. Why a sentence isn't clear and what
/// an assistant answers are contracts/assistants' own words, which a test holds them to.
nonisolated enum QuickWords {
    private static func t(_ text: LocalizedStringResource) -> String { String(localized: text) }

    // MARK: the notification

    static var save: String { t(.siri("Save")) }
    static var dontSave: String { t(.siri("Don't Save")) }
    static var undo: String { t(.siri("Undo")) }
    static var goOn: String { t(.siri("Continue")) }
    static var saveCarbs: String { t(.siri("Save Carbs")) }
    static var notSaved: String { t(.siri("Not Saved")) }
    /// A dose from the watch that waits for an answer there. `waitsOnWatch`: one that still comes by itself, and would be in the log twice.
    static func notSaved(_ entry: Treatment) -> String { t(.siri("Not saved: \(Words.treatment(entry))")) }
    static var waitsOnWatch: String {
        t(.siri("Your Apple Watch keeps it and sends it again. Don't log it here too. To try now, open Sukrara there."))
    }
    static var answerOnWatch: String { t(.siri("Open Sukrara on your Apple Watch to see why.")) }
    /// A yes that waits until Sukrara has begun.
    static func waits(_ entries: [Treatment]) -> String { t(.siri("Not saved yet: \(list(entries))")) }
    static func waitsAloud(_ entries: [Treatment]) -> String {
        t(.siri("Not saved yet: \(list(entries.map(spoken)))")) + ". " + savedByItself
    }
    static var savedByItself: String {
        t(.siri("Sukrara is still starting. This is kept here and saved by itself. Don't repeat it."))
    }
    static var stillStarting: String { t(.siri("Sukrara is still starting. Try again in a moment.")) }
    static var goneSince: String { t(.siri("It isn't in the log any more.")) }
    static var otherNow: String { t(.siri("This was changed or deleted since. See the log in Sukrara.")) }
    static var notUndone: String { t(.siri("Not Undone")) }
    static func changedSince(_ now: [Treatment]) -> String {
        t(.siri("It was changed since, and is \(list(now)) now."))
    }
    static var tapToOpen: String { t(.siri("Tap to open it.")) }
    /// contracts/assistants `not_saved_yet`, after "Sent".
    static var notThereYet: String { t(.siri("The wearer's phone doesn't have it yet. Don't repeat it.")) }

    static func field(_ kind: TreatmentKind) -> String {
        kind == .carbs ? t(.siri("Log Carbs")) : t(.siri("Log Rapid Insulin"))
    }
    static func placeholder(_ kind: TreatmentKind) -> String {
        kind == .carbs ? t(.siri("Grams, for example 15")) : t(.siri("Units, for example 4"))
    }

    /// A field takes nothing else.
    static func onlyANumber(_ kind: TreatmentKind) -> String {
        kind == .carbs
            ? t(.siri("Type only the grams, for example 15")) : t(.siri("Type only the units, for example 4"))
    }

    /// Another person's log: what is saved goes there.
    static func log(of name: String?) -> String {
        name.map { t(.siri("\($0)'s log")) } ?? t(.siri("The log of the person you follow"))
    }
    static var anotherLog: String {
        t(.siri("Sukrara shows another log now than when you typed this. Log it again."))
    }

    /// "18u long-acting insulin and 4u rapid insulin".
    static func list(_ entries: [Treatment]) -> String { list(entries.map(Words.treatment)) }
    static func ask(_ doses: [Dose]) -> String { t(.siri("Save \(list(doses.map(\.entry)))?")) }
    /// `isSent`: another phone keeps the log, and hasn't said that it has it.
    static func saved(_ entries: [Treatment], isSent: Bool = false) -> String {
        isSent ? t(.siri("Sent: \(list(entries))")) : t(.siri("Saved: \(list(entries))"))
    }
    static func undone(_ entries: [Treatment]) -> String { t(.siri("Undone: \(list(entries))")) }

    /// A pen's dose that the typed one could be again.
    static func pen(_ dose: Treatment, aloud: Bool = false) -> String {
        t(.siri("The pen logged \(aloud ? spoken(dose) : Words.treatment(dose)) at \(Words.time(dose.t)) already"))
    }

    /// Under the question: whose log it goes to, the pen's doses near it, what is odd about it, when it was, and what goes quiet.
    static func details(_ doses: [Dose], whose: String?, pens: [String], quiets: String?) -> String {
        let times = Set(doses.map(\.at))
        let when: [String?] =
            times.count == 1
            ? times.map { t(.siri("At \(Words.time($0))")) }
            : doses.map { "\(Words.treatment($0.entry)): \(Words.time($0.at))" }
        return ([whose] + pens.map(Optional.some) + doses.map(odd) + when + [quiets]).compactMap(\.self).joined(
            separator: "\n")
    }

    static func odd(_ dose: Dose) -> String? {
        switch dose.odd.flatMap(OddAmount.init(rawValue:)) {
        case .far?: t(.siri("Not your usual amount"))
        case .otherInsulin?: t(.siri("You usually take this amount of the other insulin"))
        case nil: nil
        }
    }

    /// Why nothing was understood, about the person's own words.
    static func why(_ why: Why, _ words: String = "") -> String {
        switch why {
        case .nothing: t(.siri("No treatment heard. Say, for example: 4 rapid and 45 grams of carbs"))
        case .question: t(.siri("That sounds like a question. Say what you took"))
        case .denied: t(.siri("There was a “no” in it. Say only what you took"))
        case .plan: t(.siri("That sounds like something you haven't taken yet. Save it once you have"))
        case .correction: t(.siri("Not clear what to correct. Say all of it again, or change it by hand"))
        case .kind: t(.siri("“\(words)”: rapid, long-acting or carbs?"))
        case .noAmount: t(.siri("“\(words)”: how much?"))
        case .foodWeight: t(.siri("“\(words)” is what the food weighs. How many grams of carbs?"))
        case .each: t(.siri("“\(words)”: is that each, or all of it?"))
        case .twice: t(.siri("Two amounts of the same kind. Say one"))
        case .sameAmount: t(.siri("The other insulin has that same amount. Is it one of them, or both?"))
        case .limit: t(.siri("“\(words)” is more than can be saved"))
        case .time: t(.siri("Not clear when it was. Check the time"))
        case .unknown: t(.siri("Not understood: “\(words)”. Check the amounts"))
        case .odd: t(.siri("Check the amount"))
        }
    }

    // MARK: said aloud

    /// "4 units of rapid insulin": a voice reads "4u" as letters.
    static func spoken(_ entry: Treatment) -> String {
        switch entry.k {
        case .rapid:
            entry.a == 1
                ? t(.siri("1 unit of rapid insulin")) : t(.siri("\(units(entry.a)) units of rapid insulin"))
        case .long:
            entry.a == 1
                ? t(.siri("1 unit of long-acting insulin"))
                : t(.siri("\(units(entry.a)) units of long-acting insulin"))
        case .carbs:
            entry.a == 1 ? t(.siri("1 gram of carbs")) : t(.siri("\(AmountText.grams(entry.a)) grams of carbs"))
        case .note, .site: Words.treatment(entry)
        }
    }

    /// As a voice reads it (`AppLanguage.spoken`).
    private static func units(_ amount: Double) -> String {
        AmountText.of(amount, locale: AppLanguage.current.spoken)
    }

    /// The question, with whose log it is, the pen's doses and what is odd first: it is heard before the yes.
    static func askAloud(_ doses: [Dose], whose: String?, pens: [String] = [], now: Int64) -> String {
        let what = list(
            doses.map { dose in
                // said when it isn't now
                now - dose.at < 60
                    ? spoken(dose.entry) : t(.siri("\(spoken(dose.entry)) at \(Words.time(dose.at))"))
            })
        return ([whose].compactMap(\.self) + pens + Set(doses.compactMap(odd)).sorted() + [t(.siri("Save \(what)?"))])
            .joined(separator: ". ")
    }

    static func savedAloud(_ entries: [Treatment], isSent: Bool = false, quiets: String?) -> String {
        let what = list(entries.map(spoken))
        return [isSent ? t(.siri("Sent: \(what)")) + ". " + notThereYet : t(.siri("Saved: \(what)")), quiets]
            .compactMap(\.self).joined(separator: ". ")
    }

    static func undoneAloud(_ entries: [Treatment]) -> String {
        t(.siri("Undone: \(list(entries.map { t("\(spoken($0)) at \(Words.time($0.t))") }))"))
    }

    static func howMuch(_ kind: Treatment.Kind) -> String {
        switch kind {
        case .rapid: t(.siri("How many units of rapid insulin?"))
        case .long: t(.siri("How many units of long-acting insulin?"))
        default: t(.siri("How many grams of carbs?"))
        }
    }

    static var unlockFirst: String { t(.siri("Unlock the iPhone first: its Lock Screen shows no glucose.")) }
    static var nothingToUndo: String { t(.siri("This assistant hasn't logged anything it can change.")) }
    static var amountNotPossible: String { t(.siri("That amount isn't possible. Nothing was saved.")) }

    static func list(_ parts: [String]) -> String {
        parts.formatted(.list(type: .and).locale(AppLanguage.current.locale))
    }
}
