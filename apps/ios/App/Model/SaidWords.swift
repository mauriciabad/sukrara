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

/// What the form says about dictation, in App/Texts/Voice.xcstrings. Why a sentence isn't clear: `QuickWords.why`.
enum SaidWords {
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

    static func odd(_ odd: OddAmount) -> String {
        switch odd {
        case .far: t(.siri("Not your usual amount"))
        case .otherInsulin: t(.siri("You usually take this amount of the other insulin"))
        }
    }

    static var checkFirst: String { t(.voice("Check what was filled in, then save")) }

    /// VoiceOver, once the microphone is closed: what the form holds now, or what went wrong.
    static func spoken(_ voice: PhoneVoice) -> String {
        let dictation = voice.dictation
        let problem = dictation.problem.map { problem($0, language: SpokenLanguage.name(dictation.language)) }
        guard let form = dictation.form else { return problem ?? "" }
        let amounts = form.fields.amounts.compactMap { kind, amount -> String? in
            guard case .value(let value) = amount, form.filled.contains(kind) else { return nil }
            return QuickWords.spoken(entry(SaidTreatment(kind: kind, amount: value, time: nil)))
        }
        let time =
            form.when.pick == .now ? nil : Words.time(form.when.shown(now: Int64(Date.now.timeIntervalSince1970)))
        let why = form.unclear.flatMap { $0.why == .odd ? nil : QuickWords.why($0) }
        return ([problem] + amounts + [time] + form.odd.values.map(odd) + form.otherTime.map(otherTime) + [why])
            .compactMap(\.self).joined(separator: ". ")
    }

    private static func entry(_ said: SaidTreatment) -> Treatment {
        Dose(kind: said.kind, amount: said.amount, at: 0).entry
    }
}
