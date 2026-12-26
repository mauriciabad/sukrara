// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

/// A treatment said into the Add Treatment form, on the Mac and the iPhone: the form fills in while the person speaks,
/// and *Save* stays a press. It never saves, and never changes what was typed by hand: typing in the form ends it.
@Observable
public final class TreatmentDictation {
    public enum State: Equatable {
        case off
        /// The microphone or the language's model is being got ready.
        case starting
        case downloading(Double)
        case listening
        /// The microphone is closed and the last words are on their way.
        case finishing
    }

    public enum Problem: Equatable {
        case microphoneDenied, noMicrophone
        /// Apple's model for the language isn't on the device yet: *Download*.
        case needsDownload
        case downloadFailed
        case languageUnavailable
        case nothingHeard
        case failed
        /// An alert began, or the system took the microphone: what was heard until then stays.
        case interrupted
        /// None: the language is on the device now, and the microphone waits for a press.
        case downloaded
    }

    public struct Patience: Sendable {
        var first: Duration, last: Duration, most: Duration, reading: Duration
        public init(
            first: Duration = .seconds(8), last: Duration = .seconds(3), most: Duration = .seconds(60),
            reading: Duration = .milliseconds(700)
        ) {
            self.first = first
            self.last = last
            self.most = most
            self.reading = reading
        }
    }

    public private(set) var state: State = .off
    public private(set) var problem: Problem?
    /// What was heard, which the person can also type or correct.
    public private(set) var sentence = ""
    /// The form with the sentence in it; nil = nothing said since it was last typed in.
    public private(set) var form: SaidForm?
    /// The language spoken: one of `SpokenLanguage.languages`.
    public private(set) var language: String

    /// The line with the sentence shows, from the first press until the form is saved or closed.
    public private(set) var isShown = false
    @ObservationIgnored private var wasSeen = false
    /// Something was typed in the form since the sentence.
    private var byHand = false
    /// Ended by hand or given up, not by its last words.
    @ObservationIgnored private var cuts = 0
    /// When the sentence last changed the form, or what is said about it.
    @ObservationIgnored private var changed: ContinuousClock.Instant?
    /// The form as it was before the sentence.
    @ObservationIgnored private var before = SaidForm()
    @ObservationIgnored private let listener: any SpeechListener
    @ObservationIgnored private let usual: () -> UsualAmounts
    @ObservationIgnored private let numbers: Locale
    /// The language was picked.
    @ObservationIgnored private let picked: (String) -> Void
    /// How long it waits for the first words, after the last ones, and at most (a television never pauses); and how
    /// long an amount has to have been on screen before *Save* takes it.
    @ObservationIgnored private let patience: Patience
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var silence: Task<Void, Never>?

    public init(
        listener: any SpeechListener, language: String, numbers: Locale,
        usual: @escaping () -> UsualAmounts = { UsualAmounts() },
        patience: Patience = Patience(),
        picked: @escaping (String) -> Void = { _ in }
    ) {
        self.listener = listener
        self.language = language
        self.numbers = numbers
        self.usual = usual
        self.patience = patience
        self.picked = picked
    }

    /// Emptying the sentence brings back the form as it was before it.
    public var canTakeBack: Bool { !sentence.isEmpty && !byHand && state == .off }
    /// The microphone is open, or about to be.
    public var isOn: Bool { state == .starting || state == .listening }

    /// Listens, filling in `form` as it is now. Asks for the microphone the first time.
    public func start(_ form: SaidForm) {
        guard state == .off else { return }
        before = marks(on: form)
        self.form = nil
        problem = nil
        sentence = ""
        isShown = true
        byHand = false
        state = .starting
        work = Task { await listen() }
    }

    /// Ends the listening; the last words still come in. Returns once they have.
    public func finish() async {
        guard isOn else {
            if state == .finishing { await work?.value }
            return
        }
        if state == .starting {
            cancel()
            return
        }
        state = .finishing
        silence?.cancel()
        listener.stop()
        // *Save* waits for the last words, but not for a recogniser that hangs
        let limit = Task {
            try? await Task.sleep(for: patience.last)
            if !Task.isCancelled, state == .finishing { cancel() }
        }
        await work?.value
        limit.cancel()
    }

    /// *Save* was pressed on `shown`, the form as it is on screen: true = save it. An amount that came from a sentence is
    /// never saved unseen: while it listens the press ends that, and it counts only if the last words came, changed nothing
    /// (nor what is said about them), and what is there had been there long enough to be read, also when something else
    /// was typed since. Else the person sees the form and presses again. *Cancel* and Escape meanwhile: false.
    public func maySave(_ shown: SaidForm) async -> Bool {
        let read = changed.map { ContinuousClock.now - $0 >= patience.reading } ?? true
        let seen = form, cuts = cuts, before = problem
        // what isn't clear is said once the listening is over: it can't have been read yet
        let asked = (isOn || state == .finishing) && form?.asks == true
        await finish()
        guard read, !asked, cuts == self.cuts, problem == nil || problem == before, form == seen else { return false }
        return form.map { $0.fields == shown.fields && $0.when == shown.when && $0.times == shown.times } ?? true
    }

    /// Off at once, whatever it was doing. What is filled in stays.
    public func cancel() {
        guard state != .off else { return }
        cuts += 1
        listener.stop()
        work?.cancel()
        silence?.cancel()
        state = .off
    }

    /// An alert begins: the microphone closes at once, so that its sound comes as it always does. What was heard stays, and
    /// *Save* waits for a press of its own.
    public func interrupt() {
        guard isOn || state == .finishing else { return }
        listener.close {}
        cancel()
        problem = .interrupted
    }

    /// The window came in sight or went out of it (closed, covered, minimized), where nobody is listened to.
    public func window(seen: Bool) {
        // a *Save* that waits for the last words was pressed on what was in sight
        if wasSeen, !seen, isOn { cancel() }
        wasSeen = seen
    }

    /// The window can't be seen: nobody is listened to there. A download goes on.
    public func closeMicrophone() {
        if case .downloading = state { return }
        cancel()
    }

    /// The form was saved: a new one starts empty.
    public func close() {
        typed()
        changed = nil
        sentence = ""
        isShown = false
    }

    /// The form was typed in by hand: that is what counts from now on. What was heard stays in sight.
    public func typed() {
        closeMicrophone()
        form = nil
        problem = nil
    }

    /// `kind` (nil: the time or the note) was typed in by hand; `shown` = the form with it. The microphone closes, a download goes
    /// on, and only that one's mark goes: what is odd elsewhere stays said.
    public func typed(_ kind: Treatment.Kind?, shown: SaidForm) {
        closeMicrophone()
        byHand = true
        // one time for all took the single ones away: to be read before it is saved
        if let form, form.times != shown.times { changed = .now }
        form = form?.typed(kind, shown: shown)
        if problem == .nothingHeard || problem == .interrupted { problem = nil }
    }

    /// The form is on screen again after something else had its place: what is in it has to be read anew.
    public func cameBack() {
        if form != nil || changed != nil { changed = .now }
    }

    /// `form`, the one on screen, with the marks it had: what the last sentence left, or what was there before one that said nothing.
    private func marks(on form: SaidForm) -> SaidForm {
        let same = [self.form, before].compactMap { $0 }.first {
            $0.fields == form.fields && $0.when == form.when && $0.times == form.times
        }
        var marked = same ?? form
        marked.unclear = nil
        return marked
    }

    /// The sentence was typed or corrected by hand; `form` = the one on screen when nothing was said before.
    public func type(_ text: String, in form: SaidForm) {
        if self.form == nil || byHand { before = marks(on: form) }
        byHand = false
        closeMicrophone()
        problem = nil
        sentence = text
        isShown = true
        read([text])
    }

    /// Another language: what it heard in the wrong one goes, and it listens again.
    public func pick(_ language: String) {
        guard language != self.language else { return }
        let listened = isOn
        cancel()
        problem = nil
        self.language = language
        picked(language)
        guard listened else { return }
        start(before)
        form = before
    }

    /// Downloads the language's model. The microphone then waits for a press: it may be minutes later.
    public func download() {
        guard state == .off else { return }
        problem = nil
        state = .downloading(0)
        work = Task {
            do {
                try await listener.download(language) { done in
                    if case .downloading = self.state { self.state = .downloading(done) }
                }
                end(.downloaded)
            } catch {
                end(Task.isCancelled ? nil : .downloadFailed)
            }
        }
    }

    private func listen() async {
        if listener.microphone == .notAsked { _ = await listener.requestMicrophone() }
        guard !Task.isCancelled else { return }
        guard listener.microphone == .allowed else { return end(.microphoneDenied) }
        switch await listener.readiness(language) {
        case .ready: break
        case .needsDownload: return end(.needsDownload)
        case .unavailable: return end(.languageUnavailable)
        }
        guard !Task.isCancelled else { return }
        let most = Task {
            try? await Task.sleep(for: patience.most)
            guard !Task.isCancelled else { return }
            let started = state != .starting
            await finish()
            if !started { problem = .failed }
        }
        defer { most.cancel() }
        do {
            // "listening" only once it is: a first syllable lost makes *dieciocho* an *ocho*
            let said = listener.listen(language) {
                guard self.state == .starting else { return }
                self.state = .listening
                self.wait(self.patience.first)
            }
            for try await parts in said {
                guard !Task.isCancelled else { return }
                let text = parts.joined(separator: " ")
                guard text != sentence else { continue }
                sentence = text
                read(parts)
                if state == .listening { wait(patience.last) }
            }
            end(sentence.isEmpty ? .nothingHeard : nil)
        } catch SpeechError.noMicrophone {
            end(.noMicrophone)
        } catch SpeechError.interrupted {
            end(.interrupted)
        } catch {
            end(.failed)
        }
    }

    private func read(_ parts: [String]) {
        let old = form ?? before
        let new =
            parts.contains { !$0.isEmpty }
            ? before.saying(parts, language: language, usual: usual(), numbers: numbers) : before
        if new != old { changed = .now }
        form = new
    }

    private func wait(_ time: Duration) {
        silence?.cancel()
        silence = Task {
            try? await Task.sleep(for: time)
            if !Task.isCancelled { await finish() }
        }
    }

    private func end(_ problem: Problem?) {
        guard !Task.isCancelled else { return }
        silence?.cancel()
        listener.stop()
        self.problem = problem
        state = .off
        if form?.asks == true { changed = .now }
    }

    #if DEBUG
        /// Snapshots and previews: as if this had been said, or this had gone wrong.
        public func show(
            _ state: State = .off, saying parts: [String] = [], into form: SaidForm = SaidForm(),
            problem: Problem? = nil
        ) {
            before = form
            sentence = parts.joined(separator: " ")
            if !parts.isEmpty { read(parts) }
            self.state = state
            self.problem = problem
            isShown = state != .off || problem != nil || !parts.isEmpty
        }
    #endif
}

extension SaidForm {
    /// Something of the sentence isn't clear, and is said.
    fileprivate var asks: Bool { unclear != nil }
}
