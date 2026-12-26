// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import SukraraVoice
import Testing

@testable import SukraraApp
@testable import SukraraCore

/// What the form says of a sentence that isn't clear: contracts/assistants/sentences/texts.json, in both languages.
@Suite struct SaidTextTests {
    @Test func sameWordsAsEveryApp() throws {
        let data = try Data(contentsOf: Contracts.url("assistants/sentences/texts.json"))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let why = try #require(root["why"] as? [String: [String: String]])
        let odd = try #require(root["odd"] as? [String: [String: String]])
        #expect(Set(why.keys) == Set(Why.allCases.map(\.rawValue)))
        #expect(Set(odd.keys) == Set(OddAmount.allCases.map(\.rawValue)))
        let kinds = try #require(root["kinds"] as? [String: [String: String]])
        let examples = try #require(root["examples"] as? [String: [String: String]])
        let here = L10n.locale.identifier.hasPrefix("es") ? "es" : "en"
        func filled(_ text: String?, _ values: [String: String?]) -> String? {
            values.reduce(text) { text, value in
                text?.replacingOccurrences(of: "{\(value.key)}", with: value.value ?? "?")
            }
        }
        for spoken in SpokenLanguage.languages {
            let values = ["words": "9", "sentence": examples["sentence"]?[spoken]]
            for reason in Why.allCases {
                #expect(
                    SaidText.why(Unclear(why: reason, words: "9"), language: spoken)
                        == filled(why[reason.rawValue]?[here], values))
            }
        }
        let rapid = kinds["rapid"]?[here], long = kinds["long"]?[here], carbs = kinds["carbs"]?[here]
        for reason in OddAmount.allCases {
            let text = odd[reason.rawValue]?[here]
            #expect(SaidText.odd(reason, .rapid, 18) == filled(text, ["amount": "18u", "kind": rapid, "other": long]))
            #expect(SaidText.odd(reason, .long, 4) == filled(text, ["amount": "4u", "kind": long, "other": rapid]))
            #expect(SaidText.odd(reason, .carbs, 150) == filled(text, ["amount": "150g", "kind": carbs, "other": ""]))
        }
        // the Spanish of the catalog, whatever this Mac speaks
        let path = try #require(Bundle.module.path(forResource: "es", ofType: "lproj"))
        let spanish = try #require(Bundle(path: path))
        for texts in Array(why.values) + Array(odd.values) + Array(kinds.values) {
            let words = texts.mapValues { $0.replacing(/{\w+}/) { _ in "%@" } }
            let key = try #require(words["en"])
            #expect(spanish.localizedString(forKey: key, value: nil, table: nil) == words["es"])
        }
    }

    /// Of all that may end a sentence (`closing` in contracts/assistants/sentences), what asks for it to be saved is answered in the
    /// form: only a press saves.
    @Test func whatAsksToSave() throws {
        let sentence = ["es": "18 de lenta y 4 de rápida", "ca": "18 de lenta i 4 de ràpida", "en": "18 long, 4 rapid"]
        var asks: Set<String> = []
        for language in SpokenLanguage.languages {
            let voice = TreatmentDictation(
                listener: SyntheticListener(), language: language, numbers: Locale(identifier: "en_US"))
            let data = try Data(contentsOf: Contracts.url("assistants/sentences/\(language).json"))
            let places = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
            let closing = try #require((places["places"] as? [String: Any])?["closing"] as? String)
            for words in closing.components(separatedBy: " | ") {
                voice.type("\(sentence[language] ?? ""), \(words).", in: SaidForm())
                #expect(voice.form?.fields == .init(rapid: "4", long: "18"), "\(words)")
                if voice.asksToSave { asks.insert(words) }
            }
            voice.type("guárdalo 18", in: SaidForm())
            #expect(!voice.asksToSave)
        }
        #expect(
            asks == [
                "guárdalo", "apúntalo", "anótalo", "regístralo", "guarda-ho", "apunta-ho", "anota-ho", "registra-ho",
                "save it", "log it", "save that", "log that",
            ])
    }

    /// VoiceOver hears what the window shows, once the microphone is closed.
    @Test func spokenIsWhatShows() {
        let voice = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "en_US"),
            usual: { .init(rapid: [4, 5, 6], long: [18]) })
        func said(_ sentence: String, _ problem: TreatmentDictation.Problem? = nil) -> String {
            voice.show(saying: [sentence], problem: problem)
            return SaidStrip.spoken(voice)
        }
        let check = L10n.t("Not saved yet. Press Save.")
        #expect(said("4 de rápida, guárdalo").hasSuffix(check))
        #expect(!said("4 de rápida").contains(check))
        #expect(said("18 de rápida").contains(SaidText.odd(.otherInsulin, .rapid, 18, spoken: true)))
        let unknown = said("4 de rápida y 18 de Tokio")
        #expect(unknown == SaidText.why(Unclear(why: .unknown, words: "Tokio"), language: "es"))
        for problem in [TreatmentDictation.Problem.interrupted, .failed] {
            let cut = said("4 de rápida", problem)
            #expect(cut.contains(SaidText.spoken(.rapid, 4)) && !cut.hasPrefix(SaidText.spoken(.rapid, 4)))
        }
        voice.show(problem: .nothingHeard)
        #expect(SaidStrip.spoken(voice) == SaidStrip.words(.nothingHeard, language: ""))
        // two times: each with its amount
        let twenty = said("45 gramos ahora y 5 de rápida hace 20 minutos")
        for (kind, amount, time) in [(Treatment.Kind.rapid, 5.0, TreatmentForm.When.Pick.ago(20)), (.carbs, 45, .now)] {
            #expect(twenty.contains("\(SaidText.spoken(kind, amount)), \(WhenButton.inside(time, now: .now))"))
        }
        // what a sentence takes away, and *now* once it was said
        voice.type("18 de lenta hace una hora", in: SaidForm())
        let hour = voice.form ?? SaidForm()
        voice.show(saying: ["no, ahora"], into: hour)
        #expect(SaidStrip.spoken(voice).contains(L10n.t("Now")))
        voice.show(saying: ["quita la lenta"], into: hour)
        #expect(SaidStrip.spoken(voice).contains(L10n.t("Removed: \(TreatmentKindLook.name(.long))")))
    }

    /// *He cenado a las 9*, said the next morning: an own time that isn't today's says its day beside the hour.
    @Test func theDayOfAnOwnTime() throws {
        let now = try #require(Calendar.current.date(from: .init(year: 2026, month: 12, day: 26, hour: 8, minute: 30)))
        let nine = try #require(Calendar.current.date(from: .init(year: 2026, month: 12, day: 25, hour: 21)))
        let yesterday = L10n.t("Yesterday \(Clock.time(nine))")
        #expect(WhenButton.label(.init(.at(TreatmentForm.Day(nine), minute: 21 * 60)), now: now) == yesterday)
        #expect(
            WhenButton.inside(.at(TreatmentForm.Day(nine), minute: 21 * 60), now: now)
                == yesterday.prefix(1).lowercased() + yesterday.dropFirst())
        // a day of the week as the language writes it: "Wed 23 Dec", "mié, 23 dic"
        let day = TreatmentForm.When.Pick.at(TreatmentForm.Day(nine).adding(-2), minute: 60)
        #expect(WhenButton.inside(day, now: now) == WhenButton.label(.init(day), now: now))
    }
}
