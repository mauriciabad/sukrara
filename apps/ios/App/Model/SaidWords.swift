// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraVoice

nonisolated extension LocalizedStringResource {
    static func voice(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Voice")
    }
}

/// What the form says about dictation, in App/Texts/Voice.xcstrings.
nonisolated enum SaidWords {
    private static func t(_ text: LocalizedStringResource) -> String { String(localized: text) }

    static func problem(_ problem: TreatmentDictation.Problem, language: String) -> String {
        switch problem {
        case .microphoneDenied: t(.voice("Sukrara can't use the microphone"))
        case .noMicrophone: t(.voice("No microphone found"))
        case .needsDownload: t(.voice("\(language) has to be downloaded first"))
        case .downloadFailed: t(.voice("\(language) wasn't downloaded. Try again"))
        case .downloaded: t(.voice("\(language) is on this iPhone now. Tap the microphone to speak"))
        case .languageUnavailable: t(.voice("This iPhone can't understand \(language)"))
        case .nothingHeard: t(.voice("Nothing heard. Try again, or type it"))
        case .interrupted: t(.voice("Dictation was interrupted. Tap the microphone to go on"))
        case .failed: t(.voice("Dictation stopped. Try again, or type it"))
        }
    }

    static func otherTime(_ said: SaidTreatment) -> String {
        t(.voice("\(QuickWords.list([entry(said)])): another time. Add it after saving this"))
    }

    /// Why a sentence isn't clear as a whole: contracts/assistants' words, with an example in the language that is listened to.
    static func why(_ why: Why, _ words: String, in language: String) -> String {
        let sentence = SpokenLanguage.example(language), carbs = SpokenLanguage.example(language, carbs: true)
        return switch why {
        case .nothing: t(.voice("No treatment heard. Say, for example: “\(sentence)”"))
        case .question: t(.voice("That sounds like a question. Say what you took"))
        case .denied: t(.voice("There was a “no” in it. Say only what you took"))
        case .plan: t(.voice("That sounds like something you haven't taken yet. Save it once you have"))
        case .correction: t(.voice("Not clear what to correct. Say all of it again, or change it by hand"))
        case .kind: t(.voice("“\(words)” of what? Say the amount and the kind together: “\(sentence)”"))
        case .noAmount: t(.voice("“\(words)”: the amount is missing. Say both together: “\(sentence)”"))
        case .foodWeight: t(.voice("“\(words)” is what the food weighs. Say its carbs: “\(carbs)”"))
        case .each: t(.voice("“\(words)”: each, or all of it? Say the total: “\(carbs)”"))
        case .twice: t(.voice("Two amounts of the same kind. Say the total"))
        case .sameAmount: t(.voice("The other insulin has that same amount. If you took only one, remove the other"))
        case .limit: t(.voice("“\(words)” is more than can be saved"))
        case .time: t(.voice("Not clear when it was. Check the time"))
        case .unknown: t(.voice("Not understood: “\(words)”. Check the amounts"))
        case .odd: t(.voice("Check the amount"))
        }
    }

    /// At an amount that isn't what this person usually logs. `aloud`: a voice reads "18u" as letters.
    static func odd(_ odd: OddAmount, _ kind: Treatment.Kind, _ number: String, aloud: Bool = false) -> String {
        let kinds = [t(.voice("rapid")), t(.voice("long-acting"))]
        let (own, other) = kind == .long ? (kinds[1], kinds[0]) : (kinds[0], kinds[1])
        let units = number == "1" ? t(.voice("1 unit")) : t(.voice("\(number) units"))
        let amount = aloud ? units : "\(number)u"
        return switch odd {
        case .far: t(.voice("Not your usual amount"))
        case .otherInsulin: t(.voice("\(amount) of \(own)? That's what you usually take of \(other)"))
        }
    }

    static var checkFirst: String { t(.voice("Check what was filled in, then save")) }

    /// VoiceOver, once the microphone is closed: what the form holds now, or what went wrong.
    @MainActor static func spoken(_ voice: PhoneVoice) -> String {
        let dictation = voice.dictation
        let problem = dictation.problem.map { problem($0, language: SpokenLanguage.name(dictation.language)) }
        guard let form = dictation.form else { return problem ?? "" }
        let amounts = form.fields.amounts.compactMap { kind, amount -> String? in
            guard case .value(let value) = amount, form.filled.contains(kind) else { return nil }
            return QuickWords.spoken(entry(SaidTreatment(kind: kind, amount: value, time: nil)))
        }
        let time =
            form.when.pick == .now ? nil : Words.time(form.when.shown(now: Int64(Date.now.timeIntervalSince1970)))
        let why = form.unclear.flatMap { $0.why == .odd ? nil : self.why($0.why, $0.words, in: dictation.language) }
        let odd = form.odd.map { kind, odd in self.odd(odd, kind, text(kind, form.fields), aloud: true) }
        return ([problem] + amounts + [time] + odd + form.otherTime.map(otherTime) + [why])
            .compactMap(\.self).joined(separator: ". ")
    }

    /// What the field of `kind` holds.
    static func text(_ kind: Treatment.Kind, _ fields: TreatmentForm.Fields) -> String {
        kind == .long ? fields.long : kind == .carbs ? fields.carbs : fields.rapid
    }

    private static func entry(_ said: SaidTreatment) -> Treatment {
        Dose(kind: said.kind, amount: said.amount, at: 0).entry
    }
}
