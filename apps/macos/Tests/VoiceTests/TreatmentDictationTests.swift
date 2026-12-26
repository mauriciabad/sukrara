// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraVoice
import Testing

/// Saying a treatment into the form, with made-up words: no microphone, no sound.
@Suite struct TreatmentDictationTests {
    private func dictation(_ listener: SyntheticListener, language: String = "es") -> TreatmentDictation {
        TreatmentDictation(
            listener: listener, language: language, numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .milliseconds(400), last: .milliseconds(150), reading: .milliseconds(60)))
    }

    private func settled(_ d: TreatmentDictation) async throws {
        for _ in 0..<600 where d.state != .off { try await Task.sleep(for: .milliseconds(10)) }
        try #require(d.state == .off)
    }

    @Test func fillsInAndEndsByItself() async throws {
        let listener = SyntheticListener([["18"], ["18 de lenta"], ["18 de lenta y 4"], ["18 de lenta y 4 de rápida"]])
        let d = dictation(listener)
        d.start(SaidForm())
        try await settled(d)
        #expect(d.form?.fields == .init(rapid: "4", long: "18"))
        #expect(d.sentence == "18 de lenta y 4 de rápida")
        #expect(d.problem == nil)
        #expect(!listener.isListening)
    }

    /// A word the recogniser changes its mind about leaves nothing in the form.
    @Test func changedWordsLeaveNothing() async throws {
        let d = dictation(SyntheticListener([["4 de rápida"], ["14 de lenta"]]))
        d.start(SaidForm(fields: .init(carbs: "30")))
        try await settled(d)
        #expect(d.form?.fields == .init(long: "14", carbs: "30"))
    }

    /// *Save* while it listens: the last words come in first.
    @Test func finishWaitsForTheLastWords() async throws {
        let listener = SyntheticListener([["4 de rápida"]], lastWords: ["4 de rápida y 18 de lenta"])
        let d = dictation(listener)
        d.start(SaidForm())
        for _ in 0..<200 where d.form == nil { try await Task.sleep(for: .milliseconds(2)) }
        #expect(d.form?.fields == .init(rapid: "4"))
        await d.finish()
        #expect(d.state == .off)
        #expect(d.form?.fields == .init(rapid: "4", long: "18"))
    }

    /// A spoken amount is never saved unless it was on screen: not the last words that come in with the press, nor one that
    /// appeared the moment before it.
    @Test func neverSavesWhatWasntSeen() async throws {
        func said(_ last: [String]?) async throws -> TreatmentDictation {
            let d = dictation(SyntheticListener([["4 de rápida"]], lastWords: last))
            d.start(SaidForm())
            for _ in 0..<400 where d.form == nil { try await Task.sleep(for: .milliseconds(1)) }
            return d
        }
        let four = SaidForm(fields: .init(rapid: "4"))
        // pressed as 4 appears
        var d = try await said(nil)
        #expect(await !d.maySave(four))
        #expect(d.state == .off)
        // and again, once it could be read
        try await Task.sleep(for: .milliseconds(80))
        #expect(await d.maySave(four))
        // the last words made it 40: the 4 on screen isn't saved, nor the 40 before it is there
        d = try await said(["40 de rápida"])
        try await Task.sleep(for: .milliseconds(80))
        #expect(await !d.maySave(four))
        #expect(d.form?.fields == .init(rapid: "40"))
        #expect(await !d.maySave(four))
        try await Task.sleep(for: .milliseconds(80))
        #expect(await d.maySave(SaidForm(fields: .init(rapid: "40"))))
        // a sentence typed is held to the same; amounts typed by hand save at once
        d.type("18 de lenta", in: SaidForm())
        #expect(await !d.maySave(SaidForm(fields: .init(rapid: "40", long: "18"))))
        d.typed()
        #expect(await d.maySave(SaidForm(fields: .init(rapid: "5"))))
    }

    @Test func typingByHandEndsIt() async throws {
        let listener = SyntheticListener([["4 de rápida"]], lastWords: ["9 de rápida"])
        let d = dictation(listener)
        d.start(SaidForm())
        for _ in 0..<200 where d.form == nil { try await Task.sleep(for: .milliseconds(2)) }
        d.typed()
        #expect(d.state == .off && d.form == nil && !listener.isListening)
        try await Task.sleep(for: .milliseconds(50))
        #expect(d.form == nil)
        // the sentence typed after it starts from the form as it is now
        d.type("18 de lenta", in: SaidForm(fields: .init(rapid: "5")))
        #expect(d.form?.fields == .init(rapid: "5", long: "18"))
        d.type("", in: SaidForm())
        #expect(d.form?.fields == .init(rapid: "5"))
    }

    @Test func saysWhyItCantListen() async throws {
        func problem(_ listener: SyntheticListener) async throws -> TreatmentDictation.Problem? {
            let d = dictation(listener)
            d.start(SaidForm())
            try await settled(d)
            #expect(!listener.isListening)
            return d.problem
        }
        #expect(try await problem(SyntheticListener(microphone: .denied)) == .microphoneDenied)
        #expect(try await problem(SyntheticListener(ready: ["es": .needsDownload])) == .needsDownload)
        #expect(try await problem(SyntheticListener(ready: ["es": .unavailable])) == .languageUnavailable)
        #expect(try await problem(SyntheticListener()) == .nothingHeard)
        let broken = SyntheticListener()
        broken.error = SpeechError.noMicrophone
        #expect(try await problem(broken) == .noMicrophone)
        #expect(try await problem(SyntheticListener([["4 de rápida"]], microphone: .notAsked)) == nil)
    }

    @Test func downloadsThenListens() async throws {
        let d = dictation(SyntheticListener([["4 de ràpida"]], ready: ["ca": .needsDownload]), language: "ca")
        d.start(SaidForm())
        try await settled(d)
        #expect(d.problem == .needsDownload)
        d.download()
        try await settled(d)
        #expect(d.form?.fields == .init(rapid: "4"))
    }

    @Test func theirOwnLanguage() {
        #expect(SpokenLanguage.preferred(["ca-ES", "es-ES", "en-GB"]) == "ca")
        #expect(SpokenLanguage.preferred(["de-DE", "es-MX"]) == "es")
        #expect(SpokenLanguage.preferred(["de-DE"]) == "en")
        #expect(SpokenLanguage.name("ca") == "Català")
    }
}
