// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import SukraraVoice

/// Saying a treatment into the form, with made-up words: no microphone, no sound.
@Suite struct TreatmentDictationTests {
    private func dictation(_ listener: SyntheticListener, language: String = "es") -> TreatmentDictation {
        TreatmentDictation(
            listener: listener, language: language, numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(1), last: .milliseconds(500), reading: .milliseconds(60)))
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
        // the pause is only known after the words
        let pause = dictation(
            SyntheticListener([["6 de rápida ay perdón, 9 de rápida"], ["6 de rápida", "ay perdón, 9 de rápida"]]))
        pause.start(SaidForm())
        try await settled(pause)
        #expect(pause.form?.fields == .init(rapid: "9"))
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
        for _ in 0..<500 where d.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(2)) }
        #expect(d.form?.fields == .init(rapid: "4"))
        await d.finish()
        #expect(d.state == .off)
        #expect(d.form?.fields == .init(rapid: "4", long: "18"))
    }

    /// Heard "4 de rápida" and still listening.
    private func heard(_ listener: SyntheticListener, reading: Duration = .milliseconds(200)) async throws
        -> TreatmentDictation
    {
        let d = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(20), last: .seconds(20), reading: reading))
        d.start(SaidForm())
        for _ in 0..<2000 where d.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(1)) }
        try #require(d.form?.fields.rapid == "4" && d.state == .listening)
        return d
    }

    private let four = SaidForm(fields: .init(rapid: "4"))
    private let read = Duration.milliseconds(260)

    /// A spoken amount is never saved unless it was on screen: not the last words that come in with the press, nor one that
    /// appeared the moment before it.
    @Test func neverSavesWhatWasntSeen() async throws {
        // pressed as 4 appears, and again once it could be read
        var d = try await heard(SyntheticListener([["4 de rápida"]]), reading: .seconds(1))
        #expect(await !d.maySave(four))
        #expect(d.state == .off)
        try await Task.sleep(for: .milliseconds(1100))
        #expect(await d.maySave(four))
        // the last words made it 40: neither the 4 on screen is saved, nor the 40 before it could be read
        d = try await heard(SyntheticListener([["4 de rápida"]], lastWords: ["40 de rápida"]))
        try await Task.sleep(for: read)
        #expect(await !d.maySave(four))
        #expect(d.form?.fields == .init(rapid: "40"))
        #expect(await !d.maySave(SaidForm(fields: .init(rapid: "40"))))
        try await Task.sleep(for: read)
        #expect(await d.maySave(SaidForm(fields: .init(rapid: "40"))))
        // what is on screen isn't what was understood
        #expect(await !d.maySave(four))
    }

    /// Return on "18 de lenta" as "y 4" comes in: the 18 alone isn't saved, for more was said. The form goes back to what it was before
    /// the sentence, and says why.
    @Test func neverSavesPartOfASentence() async throws {
        for last in ["4 de rápida y 18", "4 de rápida y 18 de Tokio", "4 de rápida no"] {
            let d = try await heard(SyntheticListener([["4 de rápida"]], lastWords: [last]))
            try await Task.sleep(for: read)
            #expect(await !d.maySave(four), "\(last)")
            #expect(d.form?.fields == .init() && d.form?.isUnderstood == false && d.sentence == last, "\(last)")
            // the 4 is still on screen: it isn't what was understood
            #expect(await !d.maySave(four), "\(last)")
        }
    }

    /// While somebody speaks the form keeps what it had: a sentence is often none for a word or two. What it understands goes in at
    /// once, and what it doesn't is said once the microphone is closed.
    @Test func noFlickerWhileTheySpeak() async throws {
        let listener = SyntheticListener(), there = TreatmentForm.Fields(carbs: "30")
        let d = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(60), last: .seconds(60)))
        let long = TreatmentForm.Fields(long: "18", carbs: "30")
        func speak(_ steps: [(String, TreatmentForm.Fields)]) async throws {
            d.start(SaidForm(fields: there))
            try await until { d.state == .listening }
            for (words, fields) in steps {
                listener.hear([words])
                try await until { d.sentence == words }
                #expect(d.form?.fields == fields && d.form?.unclear == nil, "\(words)")
            }
            await d.finish()
        }
        let half = [("18", there), ("18 de lenta", long), ("18 de lenta y", long), ("18 de lenta y 4", long)]
        let both = TreatmentForm.Fields(rapid: "4", long: "18", carbs: "30")
        try await speak(half + [("18 de lenta y 4 de", long), ("18 de lenta y 4 de rápida", both)])
        #expect(d.form?.fields == both && d.form?.unclear == nil)
        // the same, and it ends in the middle
        try await speak(half)
        #expect(d.form?.fields == there && d.form?.unclear?.why == .kind)
    }

    /// `done` came true, waited for 30 s at most: this Mac may be busy.
    private func until(_ done: () -> Bool) async throws {
        for _ in 0..<15_000 where !done() { try await Task.sleep(for: .milliseconds(2)) }
        try #require(done())
    }

    /// *Lenta 22* of which only 20 was read when the listening ended: the amount stays, marked, and no press that didn't see the mark
    /// saves it.
    private func marked(_ d: TreatmentDictation) async -> Bool {
        guard d.form?.fields.long == "20", d.form?.cut == [.long], d.form?.odd.isEmpty == true else { return false }
        let shown = d.form ?? SaidForm()
        guard await !d.maySave(shown) else { return false }
        try? await Task.sleep(for: .milliseconds(3100))
        return await d.maySave(shown)
    }

    private func slow(_ listener: SyntheticListener, most: Duration = .seconds(60)) -> TreatmentDictation {
        TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(
                first: .seconds(60), last: .milliseconds(200), voice: .milliseconds(900), most: most,
                // longer than the whole suite beside it may hold up this test between the mark and the press
                reading: .seconds(3)))
    }

    /// The words are slower than the voice: while it is heard it isn't over, and what came in time is whole.
    @Test func wordsSlowerThanTheVoice() async throws {
        let listener = SyntheticListener([["lenta 20"]]), d = slow(listener)
        listener.hearsVoice = true
        d.start(SaidForm())
        try await until { d.form?.fields.long == "20" }
        try await Task.sleep(for: .milliseconds(500))
        try #require(d.state == .listening)
        listener.hear(["lenta 22"])
        listener.hearsVoice = false
        try await settled(d)
        #expect(d.form?.fields.long == "22" && d.form?.cut.isEmpty == true)
    }

    /// The voice never ended: somebody still speaks, or somebody else does.
    @Test(arguments: [true, nil]) func endedWhileAVoiceIsHeard(voice: Bool?) async throws {
        let listener = SyntheticListener([["4 de rápida y lenta 20"]]), d = slow(listener)
        listener.hearsVoice = voice
        d.start(SaidForm())
        try await settled(d)
        #expect(d.form?.fields.rapid == "4")
        #expect(await marked(d))
        // the mark goes with the amount typed over, and stays through what is said of another
        var shown = try #require(d.form)
        d.start(shown)
        try await settled(d)
        #expect(d.form?.cut == [.long])
        shown.fields.long = "22"
        d.typed(.long, shown: shown)
        #expect(d.form?.cut.isEmpty == true)
    }

    /// The recogniser never gives its last words.
    @Test func theLastWordsNeverCame() async throws {
        let listener = SyntheticListener([["lenta 20"]]), d = slow(listener)
        listener.hangs = true
        d.start(SaidForm())
        try await settled(d)
        #expect(await marked(d))
    }

    /// The longest listening ends in the middle of a word.
    @Test func theLongestListening() async throws {
        let listener = SyntheticListener([["lenta 20"]]), d = slow(listener, most: .milliseconds(400))
        listener.hearsVoice = true
        d.start(SaidForm())
        try await settled(d)
        #expect(await marked(d))
    }

    /// It ended while a voice was heard, and the minute is over while its last words are still on their way.
    @Test func theLongestListeningDuringTheLastWords() async throws {
        let listener = SyntheticListener([["lenta 20"]])
        let d = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(
                first: .seconds(60), last: .milliseconds(800), voice: .milliseconds(800), most: .milliseconds(1200),
                reading: .seconds(3)))
        listener.hangs = true
        listener.hearsVoice = true
        d.start(SaidForm())
        try await until { d.state == .finishing }
        listener.hearsVoice = false
        try await Task.sleep(for: .milliseconds(600))
        listener.unhang()
        try await settled(d)
        #expect(await marked(d))
    }

    /// Whatever else ends it in the middle of a word: an alert, another field typed in, Escape, a covered window, a headset that went
    /// away, a recogniser that fails.
    @Test(arguments: 0..<5) func endedByAnythingElse(_ what: Int) async throws {
        let listener = SyntheticListener([["lenta 20"]]), d = slow(listener)
        listener.hearsVoice = true
        d.start(SaidForm())
        try await until { d.form?.fields.long == "20" }
        switch what {
        case 0: d.interrupt()
        case 1:
            var shown = try #require(d.form)
            shown.fields.carbs = "30"
            d.typed(.carbs, shown: shown)
        case 2: d.cancel()
        case 3:
            d.window(seen: true)
            d.window(seen: false)
        default: listener.unhang()
        }
        try await settled(d)
        #expect(await marked(d))
    }

    /// Quiet, and all the words are there: nothing to look at. Nor when the person ends it.
    @Test func aWholeSentenceIsntMarked() async throws {
        for voice in [false, true] {
            let listener = SyntheticListener([["lenta 20"]]), d = slow(listener)
            listener.hearsVoice = voice
            d.start(SaidForm())
            try await until { d.form?.fields.long == "20" }
            if voice { await d.finish() } else { try await settled(d) }
            #expect(d.form?.fields.long == "20" && d.form?.cut.isEmpty == true)
        }
    }

    /// A tenth of a second at each level.
    private struct Ears {
        let loudness = Loudness()
        func heard(_ level: Float?, at t: ContinuousClock.Instant) { loudness.heard(level, lasting: 0.1, at: t) }
        func hearsVoice(at t: ContinuousClock.Instant) -> Bool? { loudness.hearsVoice(at: t) }
        func begin() { loudness.begin() }
    }

    /// The room isn't one level: from one buffer of 10 ms to the next it goes up and down by some decibels, and none of that is a voice.
    @Test func aRoomThatSwingsIsNoVoice() {
        let ears = Loudness(), t = ContinuousClock.now
        func hear(_ levels: [Float], from: Int, to: Int) {
            for i in from..<to { ears.heard(levels[i % levels.count], lasting: 0.01, at: t + .milliseconds(10 * i)) }
        }
        let room: [Float] = [-50, -44, -53, -47, -56, -46, -51, -45, -58, -48]
        hear(room, from: 0, to: 50)
        hear([-27, -24, -31, -25, -29], from: 50, to: 150)
        #expect(ears.hearsVoice(at: t + .milliseconds(1500)) == true)
        hear(room, from: 150, to: 400)
        #expect(ears.hearsVoice(at: t + .seconds(4)) == false)
    }

    /// A microphone that takes the noise out gives zeros in every pause: silence, not a dead one.
    @Test func zerosBetweenTheWords() {
        let ears = Ears(), t = ContinuousClock.now
        func hear(_ level: Float, from: Int, to: Int) {
            for i in from..<to { ears.heard(level, at: t + .milliseconds(100 * i)) }
        }
        hear(-90, from: 0, to: 8)
        hear(-26, from: 8, to: 18)
        #expect(ears.hearsVoice(at: t + .milliseconds(1800)) != false)
        hear(-90, from: 18, to: 20)
        #expect(ears.hearsVoice(at: t + .milliseconds(2000)) == true)
        hear(-90, from: 20, to: 48)
        #expect(ears.hearsVoice(at: t + .milliseconds(4800)) == false)
        // and then nothing at all
        #expect(ears.hearsVoice(at: t + .milliseconds(5500)) == nil)
    }

    /// A microphone that begins late gives zeros until then, and the room after them is still no voice.
    @Test func aMicrophoneThatBeginsLate() {
        let ears = Ears(), t = ContinuousClock.now
        for i in 0..<60 { ears.heard(i < 8 ? -90 : i < 12 || i > 22 ? -45 : -25, at: t + .milliseconds(100 * i)) }
        #expect(ears.hearsVoice(at: t + .seconds(6)) == false)
    }

    /// A voice is what stands out of the same room, loud or quiet.
    @Test func whatAVoiceIs() {
        let ears = Ears(), t = ContinuousClock.now
        #expect(ears.hearsVoice(at: t) == nil)
        for i in 0..<20 { ears.heard(i % 2 == 0 ? -34 : -31, at: t + .milliseconds(20 * i)) }
        #expect(ears.hearsVoice(at: t + .milliseconds(400)) == nil)
        ears.heard(-90, at: t)  // no sound yet
        #expect(ears.hearsVoice(at: t + .milliseconds(400)) == nil)
        ears.heard(-14, at: t + .milliseconds(500))
        #expect(ears.hearsVoice(at: t + .milliseconds(900)) == true)
        for i in 0..<105 { ears.heard(-32, at: t + .milliseconds(520 + 20 * i)) }
        // its words come up to a second after it, later on a busy Mac
        #expect(ears.hearsVoice(at: t + .milliseconds(2400)) == true)
        #expect(ears.hearsVoice(at: t + .milliseconds(2600)) == false)
        // a loud first word doesn't make the next ones silence
        ears.heard(-26, at: t + .milliseconds(2700))
        #expect(ears.hearsVoice(at: t + .milliseconds(2800)) == true)
        // a headset whose battery is empty: nothing comes any more, or only zeros
        for i in 0..<150 { ears.heard(-32, at: t + .milliseconds(2720 + 20 * i)) }
        #expect(ears.hearsVoice(at: t + .milliseconds(5800)) == false)
        for i in 0..<50 { ears.heard(-90, at: t + .milliseconds(5720 + 20 * i)) }
        #expect(ears.hearsVoice(at: t + .milliseconds(6700)) == nil)
        ears.heard(-26, at: t + .seconds(7))
        ears.heard(nil, at: t + .seconds(7))
        #expect(ears.hearsVoice(at: t + .seconds(7)) == true)
        ears.begin()
        #expect(ears.hearsVoice(at: t + .seconds(7)) == nil)
    }

    /// However it ends in the middle of a sentence, nothing of half a sentence stays without a word about it.
    @Test func cutOffInTheMiddle() async throws {
        func half() async throws -> TreatmentDictation {
            let d = try await heard(SyntheticListener([["4 de rápida"], ["4 de rápida y 18"]]))
            for _ in 0..<2000 where d.sentence != "4 de rápida y 18" { try await Task.sleep(for: .milliseconds(1)) }
            #expect(d.form?.fields == four.fields && d.form?.unclear == nil)
            return d
        }
        for end in [{ $0.cancel() }, { $0.interrupt() }, { $0.closeMicrophone() }] as [(TreatmentDictation) -> Void] {
            let d = try await half()
            end(d)
            #expect(d.form?.fields == .init() && d.form?.unclear?.why == .kind)
        }
        // typed in by hand: what was in sight stays, and the rest is said. It has to be read before *Save*
        let d = try await half(), both = SaidForm(fields: .init(rapid: "4", carbs: "30"))
        d.typed(.carbs, shown: both)
        #expect(d.form?.fields == both.fields && d.form?.unclear?.why == .kind)
        #expect(await !d.maySave(both))
        try await Task.sleep(for: read)
        #expect(await d.maySave(both))
    }

    /// A warning is only shown once the listening is over, whoever ends it: until it could be read it isn't passed.
    @Test func aWarningIsReadFirst() async throws {
        let ends: [(TreatmentDictation, SaidForm) -> Void] = [
            { d, both in d.typed(.carbs, shown: both) }, { d, _ in d.cancel() }, { d, _ in d.interrupt() },
        ]
        for end in ends {
            let d = TreatmentDictation(
                listener: SyntheticListener([["22 de rápida"]]), language: "es", numbers: Locale(identifier: "es_ES"),
                usual: { .init(rapid: [4, 5, 6]) },
                patience: .init(first: .seconds(20), last: .seconds(20), reading: .milliseconds(200)))
            d.start(SaidForm())
            for _ in 0..<2000 where d.form?.odd[.rapid] == nil { try await Task.sleep(for: .milliseconds(1)) }
            try await Task.sleep(for: read)
            end(d, SaidForm(fields: .init(rapid: "22", carbs: "45")))
            let shown = try #require(d.form)
            #expect(await !d.maySave(shown))
            try await Task.sleep(for: read)
            #expect(await d.maySave(shown))
        }
    }

    /// Nor by listening again at once: it hides the warning of the sentence before.
    @Test func anEarlierWarningIsReadToo() async throws {
        let listener = SyntheticListener()
        let d = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            usual: { .init(rapid: [4, 5, 6]) },
            patience: .init(first: .seconds(60), last: .seconds(60), reading: .milliseconds(200)))
        d.type("22 de rápida", in: SaidForm())
        d.start(try #require(d.form))
        try await until { d.state == .listening }
        listener.hear(["40 gramos"])
        try await until { d.form?.fields.carbs == "40" }
        try await Task.sleep(for: read)
        let shown = try #require(d.form)
        #expect(shown.odd[.rapid] == .far)
        #expect(await !d.maySave(shown))
        try await Task.sleep(for: read)
        #expect(await d.maySave(shown))
    }

    /// A press that hears nothing takes no warning and no time of its own away.
    @Test func marksOutliveSilence() async throws {
        let d = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .milliseconds(80), last: .milliseconds(80), reading: .milliseconds(200)))
        d.type("200 gramos y 6 de rápida hace 20 minutos", in: SaidForm(fields: .init(long: "18")))
        let said = try #require(d.form)
        try #require(said.odd[.carbs] == .far && said.times[.rapid] == .ago(20))
        d.start(said)
        #expect(d.form == said || d.form?.odd == said.odd)
        try await settled(d)
        #expect(d.problem == .nothingHeard && d.form?.filled == said.filled && d.form?.odd == said.odd)
        // one time for all, typed and saved with the same Return: it has to be read first
        try await Task.sleep(for: read)
        let all = SaidForm(fields: said.fields, when: .init(.ago(5)))
        d.typed(nil, shown: all)
        #expect(await !d.maySave(all))
    }

    /// The window closed while *Save* waits: nothing is saved. Opened again it is a new form with a microphone of its own, and what the
    /// old one still hears goes nowhere.
    @Test func closedWhileSaveWaits() async throws {
        let listener = SyntheticListener([["4 de rápida"]])
        listener.hangs = true
        let d = try await heard(listener)
        try await Task.sleep(for: read)
        let saves = Task { await d.maySave(four) }
        for _ in 0..<500 where d.state != .finishing { try await Task.sleep(for: .milliseconds(1)) }
        d.closeMicrophone()
        listener.unhang()
        #expect(await !saves.value)
        #expect(!listener.isListening && d.state == .off)
    }

    /// A download goes on when its window is closed, and is in sight in the next one, whose form is empty.
    @Test func aDownloadOutlivesItsWindow() async throws {
        let d = TreatmentDictation(
            listener: SyntheticListener(ready: ["ca": .needsDownload], pace: .milliseconds(60)), language: "ca",
            numbers: Locale(identifier: "es_ES"))
        d.type("18 de lenta", in: SaidForm())
        d.download()
        d.closeMicrophone()
        d.close()
        #expect(d.isShown && d.sentence.isEmpty && d.form == nil)
        guard case .downloading = d.state else { throw SpeechError.notReady }
        try await settled(d)
        #expect(d.problem == .downloaded)
    }

    /// Out of sight nobody is listened to; before the window was ever seen (a snapshot) nothing is closed.
    @Test func closesOutOfSight() async throws {
        let listener = SyntheticListener([["4 de rápida"]])
        let d = try await heard(listener)
        d.window(seen: false)
        #expect(d.isOn)
        d.window(seen: true)
        d.window(seen: false)
        #expect(!d.isOn && !listener.isListening && d.form?.fields == four.fields)
    }

    /// Escape, *Cancel* or the window closed while *Save* waits for the last words: nothing is saved. Nor when they never come.
    @Test func cancelledWhileSaveWaits() async throws {
        let listener = SyntheticListener([["4 de rápida"]])
        listener.hangs = true
        let d = try await heard(listener)
        try await Task.sleep(for: read)
        let saves = Task { await d.maySave(four) }
        for _ in 0..<500 where d.state != .finishing { try await Task.sleep(for: .milliseconds(1)) }
        #expect(d.state == .finishing)
        d.cancel()
        #expect(await !saves.value)
        let silent = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(20), last: .milliseconds(100), reading: .zero))
        silent.start(SaidForm())
        for _ in 0..<2000 where silent.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(1)) }
        #expect(await !silent.maySave(four))
        #expect(silent.state == .off)
    }

    /// An alert begins, or the system takes the microphone: it closes at once, what was heard stays, and nothing is saved by it.
    @Test func anAlertEndsIt() async throws {
        let listener = SyntheticListener([["4 de rápida"]], lastWords: ["40 de rápida"])
        let d = try await heard(listener)
        d.interrupt()
        #expect(d.state == .off && d.problem == .interrupted && d.form?.fields == four.fields)
        try await Task.sleep(for: read)
        #expect(!listener.isListening && d.form?.fields == four.fields)
        #expect(await d.maySave(four))
        // it does nothing while nobody is listened to
        d.typed()
        d.interrupt()
        #expect(d.problem == nil)
        let waiting = SyntheticListener([["4 de rápida"]])
        waiting.hangs = true
        let saved = try await heard(waiting)
        try await Task.sleep(for: read)
        let saves = Task { await saved.maySave(four) }
        for _ in 0..<500 where saved.state != .finishing { try await Task.sleep(for: .milliseconds(1)) }
        saved.interrupt()
        #expect(await !saves.value)
        // closed from another thread, by the listener itself
        let closed = SyntheticListener([["4 de rápida"]])
        let outside = try await heard(closed)
        await withCheckedContinuation { done in closed.close { done.resume() } }
        try await settled(outside)
        #expect(outside.problem == .interrupted && outside.form?.fields == four.fields)
    }

    /// Another field typed in, or the microphone pressed again, right after the voice changed one: that one still has to be read.
    @Test func typingDoesntHurryIt() async throws {
        let d = try await heard(SyntheticListener([["4 de rápida"]]), reading: .milliseconds(400))
        d.typed()
        let both = SaidForm(fields: .init(rapid: "4", carbs: "30"))
        #expect(await !d.maySave(both))
        try await Task.sleep(for: .milliseconds(450))
        #expect(await d.maySave(both))
    }

    /// By hand in one field: the microphone closes, a download goes on, the other marks stay, and the sentence typed next starts
    /// from what is on screen.
    @Test func handsAndVoiceTogether() async throws {
        let d = try await heard(SyntheticListener([["4 de rápida"]]))
        d.typed(.carbs, shown: SaidForm(fields: .init(rapid: "4", carbs: "30")))
        #expect(!d.isOn && d.form?.filled == [.rapid] && d.form?.fields.carbs == "30")
        d.type("18 de lenta", in: SaidForm(fields: .init(rapid: "4", carbs: "30")))
        #expect(d.form?.fields == .init(rapid: "4", long: "18", carbs: "30") && d.form?.filled == [.rapid, .long])
        d.typed(.rapid, shown: SaidForm(fields: .init(rapid: "5", long: "18", carbs: "30")))
        #expect(d.form?.filled == [.long])
        let slow = TreatmentDictation(
            listener: SyntheticListener(ready: ["ca": .needsDownload], pace: .milliseconds(40)), language: "ca",
            numbers: Locale(identifier: "es_ES"))
        slow.download()
        slow.typed(.carbs, shown: SaidForm(fields: .init(carbs: "30")))
        slow.type("4 de ràpida", in: SaidForm(fields: .init(carbs: "30")))
        try await settled(slow)
        #expect(slow.problem == .downloaded && slow.form?.fields == .init(rapid: "4", carbs: "30"))
    }

    /// Single times (#200) stay through a press that hears nothing and through another language, go when one time is set for all, and
    /// then have to be read again before *Save*.
    @Test func singleTimes() async throws {
        let quick = TreatmentDictation.Patience(
            first: .milliseconds(80), last: .milliseconds(80), reading: .milliseconds(200))
        let listener = SyntheticListener()
        let d = TreatmentDictation(
            listener: listener, language: "ca", numbers: Locale(identifier: "es_ES"), patience: quick)
        d.pick("es")
        d.type("4 de rápida hace 20 minutos", in: SaidForm(fields: .init(carbs: "45")))
        let form = try #require(d.form)
        #expect(form.times == [.rapid: .ago(20)])
        d.start(form)
        try await settled(d)
        #expect(d.problem == .nothingHeard)
        listener.said = [["18 de lenta"]]
        d.start(form)
        try await settled(d)
        #expect(d.form?.fields == .init(rapid: "4", long: "18", carbs: "45") && d.form?.times == form.times)
        let all = try #require(d.form)
        d.start(all)
        d.pick("ca")
        #expect(d.form?.times == form.times)
        try await settled(d)
        d.type("", in: all)
        #expect(d.form?.times == form.times)
        // *Now* for all, which it already was for the others: the single one is gone for good
        try await Task.sleep(for: read)
        #expect(await d.maySave(all))
        let now = SaidForm(fields: all.fields, when: all.when)
        d.typed(nil, shown: now)
        #expect(d.form?.times.isEmpty == true)
        #expect(await !d.maySave(now))
        try await Task.sleep(for: read)
        #expect(await d.maySave(now))
    }

    /// The question about the last words shows as the microphone closes: a *Save* in that moment doesn't go past it.
    @Test func asksWhileItFinishes() async throws {
        let listener = SyntheticListener([["4 de rápida"], ["4 de rápida y 18"]])
        listener.hangs = true
        let d = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(20), last: .milliseconds(300), reading: .milliseconds(50)))
        d.start(SaidForm())
        for _ in 0..<2000 where d.state != .finishing { try await Task.sleep(for: .milliseconds(1)) }
        try #require(d.state == .finishing && d.form?.fields.rapid == "4")
        #expect(await !d.maySave(four))
        #expect(d.form?.fields == .init() && d.form?.unclear?.why == .kind)
    }

    /// Back on screen after something else had its place: read anew.
    @Test func backOnScreen() async throws {
        let d = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(reading: .milliseconds(200)))
        d.type("4 de rápida", in: SaidForm())
        try await Task.sleep(for: read)
        d.cameBack()
        #expect(await !d.maySave(four))
        try await Task.sleep(for: read)
        #expect(await d.maySave(four))
    }

    /// A sentence typed by hand is one once nobody types for a moment: no word of it is called wrong before.
    @Test func typedLetterByLetter() async throws {
        let d = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(reading: .milliseconds(50), typing: .milliseconds(300)))
        let there = SaidForm(fields: .init(carbs: "30")), whole = "18 de lenta y 4 de rápida"
        for n in 1...whole.count {
            d.type(String(whole.prefix(n)), in: d.form ?? there)
            #expect(d.form?.isUnderstood != false)
        }
        #expect(d.form?.fields == .init(rapid: "4", long: "18", carbs: "30"))
        d.type("18 de lenta y 4", in: there)
        #expect(d.form?.fields == .init(rapid: "4", long: "18", carbs: "30") && d.form?.unclear == nil)
        try await until { d.form?.unclear != nil }
        #expect(d.form?.fields == there.fields && d.form?.unclear?.why == .kind)
        // Return before that: said at once, and nothing is saved
        d.type("18 de lenta", in: there)
        d.type("18 de lenta y", in: there)
        #expect(await !d.maySave(SaidForm(fields: .init(long: "18", carbs: "30"))))
        #expect(d.form?.fields == there.fields && d.form?.isUnderstood == false)
        // the microphone right after a key: what is said now isn't ended by the typing
        d.type("18 de lenta y", in: there)
        d.start(there)
        #expect(d.sentence.isEmpty && d.form?.fields == there.fields)
        d.cancel()
    }

    /// A sentence typed is held to the same.
    @Test func typedSentences() async throws {
        let d = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "es_ES"),
            patience: .init(reading: .milliseconds(300)))
        d.type("18 de lenta", in: SaidForm())
        let form = SaidForm(fields: .init(long: "18"))
        #expect(d.form?.fields == form.fields)
        #expect(await !d.maySave(form))
        try await Task.sleep(for: .milliseconds(350))
        #expect(await d.maySave(form))
        // emptied, the line stays and the form is what it was
        d.type("", in: form)
        #expect(d.isShown && d.form?.fields == .init())
        d.close()
        #expect(!d.isShown && d.form == nil)
    }

    /// A minute at most (a television never pauses); two presses are one microphone; another language starts over.
    @Test func endsAndStartsOver() async throws {
        let words = (0..<400).map { ["4 de rápida \($0)"] }
        let listener = SyntheticListener(words, pace: .milliseconds(5))
        let d = TreatmentDictation(
            listener: listener, language: "ca", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(20), last: .seconds(20), most: .milliseconds(150)))
        d.start(SaidForm(fields: .init(carbs: "20")))
        d.start(SaidForm())
        try await settled(d)
        #expect(!listener.isListening && d.problem == nil)
        // another language while it listens
        let other = SyntheticListener()
        let e = TreatmentDictation(
            listener: other, language: "ca", numbers: Locale(identifier: "es_ES"),
            patience: .init(first: .seconds(60), last: .seconds(60)))
        e.start(SaidForm(fields: .init(carbs: "20")))
        try await until { e.state == .listening }
        e.pick("es")
        #expect(e.isOn && e.language == "es" && e.form?.fields == .init(carbs: "20"))
        try await until { e.state == .listening }
        other.hear(["4 de rápida"])
        try await until { e.sentence == "4 de rápida" }
        #expect(e.form?.fields == .init(rapid: "4", carbs: "20"))
        e.cancel()
    }

    /// The whole way with Apple's own recogniser, on a Mac that has its Spanish; the sound file is made without a sound:
    /// `say -v Mónica -o a.wav --data-format=LEI16@16000 "Registra 18 de insulina lenta y 4 de rápida"`, then
    /// `SUKRARA_SPEECH=$PWD/a.wav swift test --filter appleHearsIt`.
    @Test(.enabled(if: ProcessInfo.processInfo.environment["SUKRARA_SPEECH"] != nil)) func appleHearsIt() async throws {
        guard #available(macOS 26, *), let file = ProcessInfo.processInfo.environment["SUKRARA_SPEECH"] else { return }
        let d = TreatmentDictation(
            listener: AppleListener(.file(URL(fileURLWithPath: file))), language: "es",
            numbers: Locale(identifier: "es_ES"))
        d.start(SaidForm())
        for _ in 0..<3000 where d.state != .off { try await Task.sleep(for: .milliseconds(10)) }
        #expect(d.form?.fields == .init(rapid: "4", long: "18"), "\(d.sentence)")
        #expect(d.problem == nil)
    }

    @Test func typingByHandEndsIt() async throws {
        let listener = SyntheticListener([["4 de rápida"]], lastWords: ["9 de rápida"])
        let d = dictation(listener)
        d.start(SaidForm())
        for _ in 0..<500 where d.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(2)) }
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

    /// The microphone doesn't open by itself minutes later.
    @Test func downloadsThenWaitsForAPress() async throws {
        let d = dictation(SyntheticListener([["4 de ràpida"]], ready: ["ca": .needsDownload]), language: "ca")
        d.start(SaidForm())
        try await settled(d)
        #expect(d.problem == .needsDownload)
        d.download()
        d.closeMicrophone()  // the window covered: the download goes on
        try await settled(d)
        #expect(d.problem == .downloaded && d.form?.fields == .init())
        d.start(SaidForm())
        try await settled(d)
        #expect(d.form?.fields == .init(rapid: "4"))
    }

    @Test func theirOwnLanguage() {
        #expect(SpokenLanguage.preferred(["ca-ES", "es-ES", "en-GB"]) == "ca")
        #expect(SpokenLanguage.preferred(["de-DE", "es-MX"]) == "es")
        #expect(SpokenLanguage.preferred(["de-DE"]) == "en")
        #expect(SpokenLanguage.name("ca") == "Català")
    }

    /// What Apple's Catalan recogniser writes for *m'he posat* isn't taken for "never"; only there, as the rules read *mai* right.
    @Test func catalanThatSaysNever() {
        #expect(SpokenLanguage.catalanAsSaid("Mai he posat 5 de ràpida") == "m'he posat 5 de ràpida")
        #expect(SpokenLanguage.catalanAsSaid("i mai he punxat 13") == "i m'he punxat 13")
        #expect(SpokenLanguage.catalanAsSaid("mai m'he posat 5") == "mai m'he posat 5")
    }
}
