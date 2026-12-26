// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraIntents

/// The actions in Spotlight and Shortcuts have the names and choices of contracts/assistants/actions.json, in both
/// languages (Bundle/es.lproj/Assistants.strings), and answer with the app's words or stop with its reason.
@Suite(.serialized) struct AssistantIntentsTests {
    private struct Names: Decodable {
        struct Text: Decodable { var en, es: String }
        struct Value: Decodable {
            var id: String
            var title: Text
        }
        struct Parameter: Decodable {
            var name: String
            var title: Text
            var values: [Value]?
        }
        struct Action: Decodable {
            var id: String
            var title: Text
            var parameters: [Parameter]
        }
        var actions: [Action]
    }

    @Test func namesAreTheContracts() throws {
        let names = try JSONDecoder().decode(
            Names.self, from: Data(contentsOf: Contracts.url("assistants/actions.json")))
        let macos = Contracts.root.deletingLastPathComponent().appending(path: "apps/macos")
        let spanish = try #require(
            NSDictionary(contentsOf: macos.appending(path: "Bundle/es.lproj/Assistants.strings")) as? [String: String])
        func check(_ shown: LocalizedStringResource?, _ said: Names.Text) {
            #expect(shown?.key == said.en)
            #expect(spanish[said.en] == said.es, "\(said.en)")
        }
        let titles: [String: LocalizedStringResource] = [
            "glucose_now": GlucoseNowIntent.title, "glucose_period": GlucosePeriodIntent.title,
            "last_treatments": LastTreatmentsIntent.title,
        ]
        for (id, title) in titles {
            let action = try #require(names.actions.first { $0.id == id })
            check(title, action.title)
            for parameter in action.parameters {
                #expect(spanish[parameter.title.en] == parameter.title.es)
                switch parameter.name {
                case "period":
                    let values = try #require(parameter.values)
                    #expect(values.map(\.id) == AssistantPeriod.allCases.map(\.rawValue))
                    #expect(values.map(\.id) == AssistantQuestion.Period.allCases.map(\.rawValue))
                    for v in values {
                        check(
                            AssistantPeriod(rawValue: v.id).flatMap {
                                AssistantPeriod.caseDisplayRepresentations[$0]?.title
                            }, v.title)
                    }
                case "kind":
                    let values = try #require(parameter.values)
                    #expect(values.map(\.id) == AssistantKind.allCases.map(\.rawValue))
                    #expect(values.map(\.id) == AssistantQuestion.kinds.map(\.rawValue))
                    for v in values {
                        check(
                            AssistantKind(rawValue: v.id).flatMap {
                                AssistantKind.caseDisplayRepresentations[$0]?.title
                            }, v.title)
                    }
                default: #expect(parameter.name == "hours")
                }
            }
        }
    }

    @Test func anActionAnswersOrStops() async throws {
        AssistantDoor.answer = { question in
            question == .period(.lastNight)
                ? AssistantReply("fine") : AssistantReply("no reading since 9:50", error: true)
        }
        var period = GlucosePeriodIntent()
        period.period = .lastNight
        #expect(try await period.perform().value == "fine")
        await #expect(throws: NoAnswer.self) { _ = try await GlucoseNowIntent().perform() }
    }
}
