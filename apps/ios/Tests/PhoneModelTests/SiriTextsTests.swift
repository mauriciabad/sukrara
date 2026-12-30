// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// The words of App/Texts/Siri.xcstrings are contracts/assistants' where that has them, and what is read aloud always has its age.
@MainActor struct SiriTextsTests {
    private static let root = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../..")
        .standardized
    private static func json(_ path: String) throws -> [String: Any] {
        let data = try Data(contentsOf: root.appending(path: path))
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    /// English → Spanish.
    private static func table(_ path: String) throws -> [String: String] {
        let strings = try #require(json(path)["strings"] as? [String: [String: Any]])
        return try strings.mapValues {
            let all = try #require($0["localizations"] as? [String: [String: [String: Any]]])
            return try #require(all["es"]?["stringUnit"]?["value"] as? String)
        }
    }

    @Test func whyASentenceIsntClearIsSaidInTheContractsWords() throws {
        let table = try Self.table("apps/ios/App/Texts/Siri.xcstrings")
        let texts = try Self.json("contracts/assistants/sentences/texts.json")
        let whys = try #require(texts["why"] as? [String: [String: String]])
        let examples = try #require((texts["examples"] as? [String: [String: String]])?["sentence"])
        #expect(QuickWords.examples == examples)
        // the table's keys: each place of the English text in its order, which the Spanish one names
        func key(_ text: String) -> String { text.replacing(/\{[a-z]+\}/, with: "%@") }
        func spanish(_ text: [String: String]) throws -> String {
            let en = try #require(text["en"]), es = try #require(text["es"])
            let places = en.matches(of: /\{[a-z]+\}/).map { String($0.output) }
            return es.replacing(/\{[a-z]+\}/) { place in
                places.count == 1 ? "%@" : "%\((places.firstIndex(of: String(place.output)) ?? 0) + 1)$@"
            }
        }
        for why in Why.allCases {
            let text = try #require(whys[why.rawValue]), en = try #require(text["en"])
            for (language, example) in examples {
                #expect(
                    QuickWords.why(why, "x y", language: language)
                        == en.replacing("{words}", with: "x y").replacing("{sentence}", with: example))
            }
            #expect(try table[key(en)] == spanish(text))
        }
        let odds = try #require(texts["odd"] as? [String: [String: String]])
        for odd in OddAmount.allCases {
            let text = try #require(odds[odd.rawValue]), en = try #require(text["en"])
            let dose = Dose(kind: .rapid, amount: 4, at: 0, odd: odd.rawValue)
            #expect(
                QuickWords.odd(dose)
                    == en.replacing("{amount}", with: "4u").replacing("{kind}", with: "rapid")
                    .replacing("{other}", with: "long-acting"))
            #expect(try table[key(en)] == spanish(text))
        }
        let kinds = try #require(texts["kinds"] as? [String: [String: String]])
        for kind in kinds.values { #expect(table[try #require(kind["en"])] == kind["es"]) }
    }

    @Test func theActionsHaveTheListsNames() throws {
        let table = try Self.table("apps/ios/App/Texts/Siri.xcstrings")
        let list = try Self.json("contracts/assistants/actions.json")
        let actions = try #require(list["actions"] as? [[String: Any]])
        let source = try String(
            contentsOf: Self.root.appending(path: "apps/ios/App/Siri/LogIntents.swift"), encoding: .utf8)
        for action in actions where ["log", "undo_last"].contains(action["id"] as? String) {
            var titles = [try #require(action["title"] as? [String: String])]
            for parameter in try #require(action["parameters"] as? [[String: Any]])
            // each press or phrase of iOS's is one: it needs no id of its own
            where parameter["name"] as? String != "request" {
                titles.append(try #require(parameter["title"] as? [String: String]))
                if let most = parameter["max"] as? Double {
                    #expect(source.contains(", \(most.formatted(.number.grouping(.never))))"), "\(parameter)")
                }
            }
            for title in titles {
                let en = try #require(title["en"])
                #expect(table[en] == title["es"])
                #expect(source.contains("LocalizedStringResource(\"\(en)\", table: \"Siri\")"))
            }
        }
        let errors = try #require(list["errors"] as? [[String: String]])
        for (id, text) in [
            ("nothing_to_change", QuickWords.nothingToUndo), ("amount", QuickWords.amountNotPossible),
        ] {
            let error = try #require(errors.first { $0["id"] == id })
            #expect(error["en"] == text)
            #expect(table[text] == error["es"])
        }
    }

    /// What went to another phone isn't called saved.
    @Test func sentIsSaidInTheListsWords() throws {
        let list = try Self.json("contracts/assistants/actions.json")
        let error = try #require((list["errors"] as? [[String: String]])?.first { $0["id"] == "not_saved_yet" })
        #expect(error["en"] == "Sent. " + QuickWords.notThereYet)
        let table = try Self.table("apps/ios/App/Texts/Siri.xcstrings")
        #expect(error["es"] == "Enviado. " + (table[QuickWords.notThereYet] ?? "-"))
    }

    /// Apple takes no phrase without the app's name, and a phrase of the code that isn't in the table has no Spanish.
    @Test func everyPhraseHasTheAppsNameAndItsSpanish() throws {
        let strings = try #require(
            Self.json("apps/ios/App/AppShortcuts.xcstrings")["strings"] as? [String: [String: Any]])
        var english: Set<String> = []
        for (key, entry) in strings {
            let all = try #require(entry["localizations"] as? [String: [String: [String: Any]]])
            for language in ["en", "es"] {
                let phrases = try #require(all[language]?["stringSet"]?["values"] as? [String])
                #expect(!phrases.isEmpty)
                #expect(phrases.allSatisfy { $0.contains("${applicationName}") })
                if language == "en" {
                    #expect(phrases.first == key)
                    english.formUnion(phrases)
                }
            }
        }
        let source = try String(
            contentsOf: Self.root.appending(path: "apps/ios/App/Siri/SiriPhrases.swift"), encoding: .utf8)
        let said = Set(
            source.matches(of: #/"([^"]*)\\\(\.applicationName\)"/#).map {
                String($0.1.replacing(#/\\\(\\\.\$(\w+)\)/#) { "${\($0.1)}" }) + "${applicationName}"
            })
        #expect(!said.isEmpty)
        #expect(said.subtracting(english).isEmpty)
        // a sentence with amounts in it isn't offered (`QuickLog.readsSentences`)
        #expect(!said.contains { $0.contains(where: \.isNumber) })
    }

    // MARK: read aloud

    @Test func whatIsReadAloudHasItsAgeAndAnOldValueIsNeverNows() async {
        let world = LiveWorld()
        let model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
        await world.logic.settled()
        await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        await world.tell(.history("me"))
        #expect(!model.spokenGlucose.isEmpty)
        let digits = model.spokenGlucose.filter(\.isNumber)
        #expect(digits.isEmpty)
        await world.reading(112)
        #expect(model.spokenGlucose.hasPrefix("112 milligrams per decilitre"))
        world.clock.advance(by: 130)
        #expect(model.spokenGlucose.contains("2 min ago"))
        world.clock.advance(by: 5 * 60)
        #expect(model.spokenGlucose.contains("old reading"))
        world.clock.advance(by: 60 * 60)
        #expect(!model.spokenGlucose.contains("112"))
    }

    /// The newest readings are left out then: the last one that shows is old, and would be read as new.
    @Test func withTheClockBehindNoValueIsReadAloud() async {
        let world = LiveWorld()
        let model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
        await world.logic.settled()
        await world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await world.tell(.history("ana"))
        await world.tell(.name("Ana"))
        await world.reading(112)
        #expect(model.spokenGlucose.contains("112"))
        await world.tell(.why(WhyFacts(state: .account(.clockBehind(minutes: 30)))))
        #expect(!model.spokenGlucose.contains("112"), "\(model.spokenGlucose)")
        #expect(model.spokenGlucose.hasPrefix("Ana: This iPhone's clock is behind. "))
        await world.tell(.why(WhyFacts()))
        #expect(model.spokenGlucose.contains("112"))
    }

    @Test func anotherPersonsHasTheirName() async {
        let world = LiveWorld()
        let model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
        await world.logic.settled()
        await world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await world.tell(.history("ana"))
        await world.tell(.name("Ana"))
        await world.reading(112)
        #expect(model.spokenGlucose.hasPrefix("Ana: 112"))
    }

    // MARK: said

    @Test func aVoiceSaysTheUnitsInWords() {
        let doses = [Dose(kind: .long, amount: 18, at: 1000), Dose(kind: .rapid, amount: 1, at: 1000)]
        #expect(
            QuickWords.askAloud(doses, whose: nil, now: 1000)
                == "Save 18 units of long-acting insulin and 1 unit of rapid insulin?")
        // when it wasn't now it is said, and what is odd comes before the question
        let far = Dose(kind: .carbs, amount: 200, at: 1000, odd: OddAmount.far.rawValue)
        let said = QuickWords.askAloud([far], whose: nil, now: 1000 + 1200)
        #expect(
            said.hasPrefix(
                "200 grams of carbs? You haven't logged an amount like that lately. Save 200 grams of carbs at "))
        #expect(said.hasSuffix("?"))
    }
}
