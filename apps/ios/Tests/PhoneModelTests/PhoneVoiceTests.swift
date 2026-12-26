// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraVoice
import Synchronization
import Testing

@testable import PhoneModel

/// Saying a treatment into the form on the iPhone: an alert comes first, and nothing said is saved unseen. The words are made up; no
/// microphone opens.
struct PhoneVoiceTests {
    /// The made-up words behind a microphone that says whether it is open, on any thread.
    private final class Microphone: SpeechListener {
        private let words: SyntheticListener
        private nonisolated let opened = Mutex(false)
        private(set) var wasEverOpen = false
        /// iOS's question stays until `allow`.
        var answersWhenTold = false
        private var answer: CheckedContinuation<Void, Never>?
        var isAsking: Bool { answer != nil }
        func allow() {
            answer?.resume()
            answer = nil
        }
        nonisolated var isOpen: Bool { opened.withLock { $0 } }

        init(_ words: SyntheticListener) { self.words = words }

        var microphone: MicrophoneAccess { words.microphone }
        func requestMicrophone() async -> Bool {
            if answersWhenTold { await withCheckedContinuation { answer = $0 } }
            return await words.requestMicrophone()
        }
        func readiness(_ language: String) async -> SpeechReadiness { await words.readiness(language) }
        func download(_ language: String, progress: @escaping @MainActor (Double) -> Void) async throws {
            try await words.download(language, progress: progress)
        }
        func listen(
            _ language: String, began: @escaping @MainActor () -> Void
        ) -> AsyncThrowingStream<[String], Error> {
            opened.withLock { $0 = true }
            wasEverOpen = true
            return words.listen(language, began: began)
        }
        func stop() {
            opened.withLock { $0 = false }
            words.stop()
        }
        nonisolated func close(then done: @escaping @Sendable () -> Void) {
            opened.withLock { $0 = false }
            done()
        }
    }

    /// *Add Treatment* as the page has it: the fields on screen, and what ✓ stored.
    private final class Page {
        let microphone = OpenMicrophone()
        let listener: Microphone
        let voice: PhoneVoice
        var shown = SaidForm()
        private(set) var stored: [SaidForm] = []

        init(_ listener: SyntheticListener, reading: Duration = .milliseconds(60), silence: Duration = .seconds(20)) {
            self.listener = Microphone(listener)
            voice = PhoneVoice(
                listener: self.listener, microphone: microphone, language: "es", numbers: Locale(identifier: "es_ES"),
                usual: { UsualAmounts() },
                patience: .init(first: silence, last: silence, most: .seconds(25), reading: reading), reading: reading)
        }

        /// iOS is about to sound an alert.
        func alert() { microphone.closes(before: [.banner, .sound], rings: true) { _ in } }

        /// What was said shows, as `onChange` puts it there a moment later.
        func look() {
            guard let form = voice.dictation.form, form.fields != shown.fields || form.when != shown.when else {
                return
            }
            shown = SaidForm(fields: form.fields, when: form.when)
            voice.shows()
        }

        func press() { voice.press(shown) }
        func save() { voice.save({ self.shown }) { self.stored.append(self.shown) } }

        func until(_ what: String, _ isSo: () -> Bool) async throws {
            for _ in 0..<500 where !isSo() { try await Task.sleep(for: .milliseconds(10)) }
            try #require(isSo(), "\(what)")
        }

        func heard(_ rapid: String, _ long: String) async throws {
            try await until("heard \(rapid) and \(long)") {
                look()
                return shown.fields.rapid == rapid && shown.fields.long == long
            }
        }
    }

    private static let sentence = "18 de lenta y 4 de rápida"

    /// Not before the rules' review, the alert's hook and a real iPhone that rang while somebody dictated (docs/QA.md Q41).
    @Test("no build offers the microphone yet") func off() { #expect(!PhoneVoice.isOffered) }

    // MARK: never saved unseen

    @Test("✓ while it still listens saves nothing: the last words come in, and another press saves what is seen")
    func notWhileListening() async throws {
        let page = Page(SyntheticListener([["18 de lenta"]], lastWords: [Self.sentence]))
        page.press()
        try await page.heard("", "18")
        page.save()
        try await page.until("✓ is answered") { !page.voice.isSaving }
        #expect(page.stored.isEmpty)
        #expect(page.voice.checksFirst)
        try await page.heard("4", "18")
        try await Task.sleep(for: .milliseconds(80))
        page.save()
        try await page.until("saved") { !page.stored.isEmpty }
        #expect(page.stored == [page.shown])
        #expect(!page.voice.checksFirst)
    }

    @Test("✓ in the moment in which the amounts appear saves nothing")
    func notAtOnce() async throws {
        let page = Page(SyntheticListener([[Self.sentence]]), reading: .seconds(30))
        page.press()
        try await page.heard("4", "18")
        await page.voice.dictation.finish()
        page.save()
        try await page.until("✓ is answered") { !page.voice.isSaving }
        #expect(page.stored.isEmpty)
        #expect(page.voice.checksFirst)
    }

    @Test("amounts that aren't on the screen yet are never saved")
    func notBehindTheScreen() async throws {
        let page = Page(SyntheticListener([[Self.sentence]]))
        page.press()
        try await page.until("understood") { page.voice.dictation.form?.fields.rapid == "4" }
        await page.voice.dictation.finish()
        try await Task.sleep(for: .milliseconds(80))
        // the page hasn't drawn it
        page.save()
        try await page.until("✓ is answered") { !page.voice.isSaving }
        #expect(page.stored.isEmpty)
    }

    @Test("✕ while ✓ waits for the last words: nothing is saved, then or later")
    func cancelled() async throws {
        let listener = SyntheticListener([["18 de lenta"]])
        listener.hangs = true
        let page = Page(listener)
        page.press()
        try await page.heard("", "18")
        page.save()
        #expect(page.voice.isSaving)
        page.voice.drop()
        page.voice.left()
        try await Task.sleep(for: .milliseconds(100))
        #expect(page.stored.isEmpty)
    }

    @Test("✓ and ✕ before anything else had its turn: nothing is saved")
    func droppedAtOnce() async throws {
        let page = Page(SyntheticListener([[Self.sentence]]))
        page.press()
        try await page.heard("4", "18")
        await page.voice.dictation.finish()
        try await Task.sleep(for: .milliseconds(80))
        page.save()
        page.voice.drop()
        try await Task.sleep(for: .milliseconds(100))
        #expect(page.stored.isEmpty)
    }

    @Test("understood long ago, but only just on the screen: not saved yet")
    func shownLate() async throws {
        let page = Page(SyntheticListener([[Self.sentence]]))
        page.press()
        try await page.until("understood") { page.voice.dictation.form?.fields.rapid == "4" }
        await page.voice.dictation.finish()
        // the screen had no turn for a while
        try await Task.sleep(for: .milliseconds(120))
        page.look()
        page.save()
        try await page.until("✓ is answered") { !page.voice.isSaving }
        #expect(page.stored.isEmpty)
        #expect(page.voice.checksFirst)
    }

    @Test("the form goes while a language is being downloaded: that ends too")
    func downloadEnds() async throws {
        let words = SyntheticListener(ready: ["es": .needsDownload], pace: .seconds(5))
        let page = Page(words)
        page.press()
        try await page.until("it asks") { page.voice.dictation.problem == .needsDownload }
        page.voice.dictation.download()
        page.voice.left()
        #expect(page.voice.dictation.state == .off)
    }

    @Test("an alert while ✓ waits: nothing is saved, and what was heard stays to be looked at")
    func alertWhileSaving() async throws {
        let listener = SyntheticListener([["18 de lenta"]])
        listener.hangs = true
        let page = Page(listener)
        page.press()
        try await page.heard("", "18")
        page.save()
        page.alert()
        try await page.until("✓ is answered") { !page.voice.isSaving }
        #expect(page.stored.isEmpty)
        #expect(page.shown.fields.long == "18")
    }

    @Test("pressed twice, ✓ saves once")
    func twice() async throws {
        let page = Page(SyntheticListener([[Self.sentence]]))
        page.press()
        try await page.heard("4", "18")
        await page.voice.dictation.finish()
        try await Task.sleep(for: .milliseconds(80))
        page.save()
        page.save()
        try await page.until("saved") { !page.stored.isEmpty }
        try await Task.sleep(for: .milliseconds(50))
        #expect(page.stored.count == 1)
    }

    @Test("nothing was said: what was typed is saved in the same turn, as ever")
    func typed() {
        let page = Page(SyntheticListener())
        page.shown.fields.rapid = "4"
        page.save()
        #expect(page.stored == [page.shown])
    }

    @Test("nothing said is saved by itself, however long it stands there")
    func neverByItself() async throws {
        let page = Page(SyntheticListener([[Self.sentence]]), silence: .milliseconds(50))
        page.press()
        try await page.until("it ended") { page.voice.dictation.state == .off && page.voice.dictation.form != nil }
        try await Task.sleep(for: .milliseconds(300))
        #expect(page.stored.isEmpty)
        #expect(!page.microphone.isOpen)
    }

    // MARK: an alert comes first

    @Test("an alert that begins closes the microphone at once; what was heard stays, and it says so")
    func alertBegins() async throws {
        let page = Page(SyntheticListener([["18 de lenta y"]]))
        page.press()
        try await page.heard("", "18")
        #expect(page.microphone.isOpen)
        page.alert()
        #expect(!page.microphone.isOpen)
        #expect(!page.listener.isOpen)
        try await page.until("the page is told") { page.voice.dictation.problem == .interrupted }
        #expect(page.voice.dictation.sentence == "18 de lenta y")
        #expect(page.shown.fields.long == "18")
        // not over its sound
        try await page.until("the button says so") { page.voice.isAlertSounding }
        page.press()
        #expect(!page.voice.dictation.isOn)
        #expect(!page.microphone.isOpen)
    }

    @Test("a notification about to sound closes it before iOS is answered")
    func notification() async throws {
        let page = Page(SyntheticListener([["18 de lenta"]]))
        page.press()
        try await page.heard("", "18")
        #expect(page.listener.isOpen)
        var wasOpen: Bool?
        page.microphone.closes(before: [.banner, .sound], rings: true) { _ in wasOpen = page.listener.isOpen }
        #expect(wasOpen == false)
        try await page.until("the page is told") { page.voice.dictation.problem == .interrupted }
        page.press()
        #expect(page.voice.isAlertSounding)
        #expect(!page.voice.dictation.isOn)
    }

    @Test("an alarm of iOS's that is about to ring closes it 3 seconds before, and none opens until it is stopped")
    func alarm() async throws {
        let page = Page(SyntheticListener([["18 de lenta"]]))
        page.voice.alarms([.init(rings: false, at: .now.addingTimeInterval(PhoneVoice.lead + 0.3))])
        #expect(!page.voice.isAlertSounding)
        page.press()
        try await page.heard("", "18")
        try await page.until("closed before it rings") { !page.microphone.isOpen && !page.voice.dictation.isOn }
        #expect(page.voice.isAlertSounding)
        page.voice.alarms([.init(rings: true, at: nil)])
        page.press()
        #expect(!page.voice.dictation.isOn)
        page.voice.alarms([])
        #expect(!page.voice.isAlertSounding)
        page.press()
        #expect(page.voice.dictation.isOn)
        page.voice.left()
    }

    @Test("an alert while iOS still asks about the microphone: it doesn't open afterwards", arguments: [true, false])
    func alertWhileAsking(isNotification: Bool) async throws {
        let words = SyntheticListener([["18 de lenta"]], microphone: .notAsked)
        let page = Page(words)
        page.listener.answersWhenTold = true
        page.press()
        try await page.until("iOS asks") { page.listener.isAsking }
        #expect(page.microphone.isOpen, "it counts from the tap on")
        #expect(!page.microphone.isListening)
        if isNotification {
            var isAnswered = false
            page.microphone.closes(before: [.banner, .sound], rings: true) { _ in isAnswered = true }
            #expect(isAnswered, "there was nothing to close: in the same turn")
        } else {
            page.voice.alarms([.init(rings: false, at: .now.addingTimeInterval(2))])
        }
        page.listener.allow()
        try await page.until("the page is told") { page.voice.dictation.problem == .interrupted }
        try await Task.sleep(for: .milliseconds(100))
        #expect(!page.listener.wasEverOpen)
        #expect(!page.microphone.isOpen)
        #expect(!page.voice.dictation.isOn)
    }

    // MARK: leaving

    @Test("covered or off the screen, it closes; iOS's own question about the microphone doesn't end it")
    func left() async throws {
        let page = Page(SyntheticListener([["18 de lenta"]]))
        page.press()
        page.voice.covered(true)
        #expect(page.voice.dictation.isOn, "nothing is open yet")
        page.voice.covered(false)
        try await page.heard("", "18")
        page.voice.covered(true)
        #expect(!page.microphone.isOpen)
        try await page.until("the page is told") { !page.voice.dictation.isOn }
        page.press()
        try await page.until("it doesn't open behind what covers it") { page.voice.dictation.problem == .interrupted }
        #expect(!page.listener.isOpen)
        page.voice.covered(false)
        page.press()
        try await page.until("open again") { page.listener.isOpen }
        page.voice.left()
        #expect(!page.microphone.isOpen)
        #expect(!page.voice.dictation.isOn)
    }

    @Test("its own end leaves no microphone open, also when another language is picked meanwhile")
    func ends() async throws {
        let page = Page(SyntheticListener([["18 de lenta"]]))
        page.press()
        try await page.heard("", "18")
        page.voice.pick("ca")
        try await page.until("listens again") { page.voice.dictation.state == .listening && page.microphone.isOpen }
        await page.voice.dictation.finish()
        #expect(!page.microphone.isOpen)
        #expect(!page.listener.isOpen)
    }
}
