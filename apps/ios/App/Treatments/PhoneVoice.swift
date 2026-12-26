// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraVoice

/// Saying a treatment into *Add Treatment*: the shared dictation (`TreatmentDictation`), and what is special to a phone. An alert
/// always comes first: the microphone closes before one sounds, and doesn't open over one that sounds.
@Observable
final class PhoneVoice {
    let dictation: TreatmentDictation
    /// An alert sounds now, or is about to: the microphone waits, and its button says why.
    private(set) var isAlertSounding = false
    /// ✓ came before what was filled in could be read: it says so and waits for another press.
    private(set) var checksFirst = false
    /// ✓ waits for the last words.
    private(set) var isSaving = false

    @ObservationIgnored private let microphone: OpenMicrophone
    @ObservationIgnored private let listener: GuardedListener
    /// When the known alerts began: a new time is a new alert, or one that rings again.
    @ObservationIgnored private var fired: [AlertKind: Date] = [:]
    @ObservationIgnored private var alarms: [Alarm] = []
    @ObservationIgnored private var soundsUntil = Date.distantPast
    @ObservationIgnored private var next: Task<Void, Never>?

    /// One of iOS's alarms of Sukrara's.
    struct Alarm: Equatable, Sendable {
        var rings: Bool
        /// When it is to ring; nil = iOS doesn't say.
        var at: Date?
    }

    /// An alarm so near counts as ringing: the microphone has closed by then.
    static let lead: TimeInterval = 3

    init(
        listener: any SpeechListener, microphone: OpenMicrophone = .shared, language: String, numbers: Locale,
        usual: @escaping () -> UsualAmounts, patience: TreatmentDictation.Patience = .init(most: .seconds(25)),
        picked: @escaping (String) -> Void = { _ in }
    ) {
        self.microphone = microphone
        self.listener = GuardedListener(listener, microphone)
        dictation = TreatmentDictation(
            listener: self.listener, language: language, numbers: numbers, usual: usual, patience: patience,
            picked: picked)
        self.listener.ended = { [weak self] in self?.dictation.interrupt() }
    }

    /// The one switch for every sentence that the iPhone app reads: Siri's, those at an alert, and the form's.
    static var isOffered: Bool { QuickLog.readsSentences }

    /// The microphone's button: it listens, or ends that.
    func press(_ shown: SaidForm) {
        checksFirst = false
        look()
        if dictation.isOn {
            Task { await dictation.finish() }
        } else if !isAlertSounding {
            dictation.start(shown)
            if dictation.isOn { listener.asks() }
        }
    }

    // MARK: what comes first

    /// The alerts that are up, as the screens know them: in the turn in which iOS gets a new one, 2 s before its alarm.
    func alerts(_ active: [AlertFacts.Active]) {
        let now = Dictionary(active.map { ($0.kind, $0.firedAt) }) { max($0, $1) }
        let new = now.filter { kind, at in fired[kind].map { $0 < at } ?? true }
        if let newest = new.values.max() {
            soundsUntil = max(soundsUntil, newest.addingTimeInterval(OpenMicrophone.sounding))
        }
        fired = now
        look()
    }

    func alarms(_ now: [Alarm]) {
        alarms = now
        look()
    }

    /// Whether an alert sounds is asked again when that may change, and at every press.
    func look(now: Date = .now) {
        next?.cancel()
        let sounding = max(soundsUntil, microphone.soundsUntil)
        let coming = alarms.filter { !$0.rings }.compactMap(\.at).map { $0.addingTimeInterval(-Self.lead) }
        isAlertSounding = sounding > now || alarms.contains(where: \.rings) || coming.contains { $0 <= now }
        if isAlertSounding { microphone.close() }
        guard let at = (coming + [sounding]).filter({ $0 > now }).min() else { return }
        next = Task { [weak self] in
            try? await Task.sleep(for: .seconds(at.timeIntervalSince(now) + 0.01))
            if !Task.isCancelled { self?.look() }
        }
    }

    /// Something covers Sukrara, or it left the screen. iOS's own question about the microphone does too, before it is open.
    func covered() { if microphone.isListening { microphone.close() } }

    func left() {
        microphone.close()
        dictation.closeMicrophone()
    }

    // MARK: saving

    /// ✓ on `shown`, the form as it is on screen: `store` saves it. An amount that came from the voice gets there only once it has
    /// been seen: while it listens, or right after a change, ✓ ends the listening and the person presses again. Without a
    /// sentence it is stored in this same turn.
    func save(_ shown: @escaping () -> SaidForm, _ store: @escaping () -> Void) {
        checksFirst = false
        guard dictation.isShown else { return store() }
        guard !isSaving else { return }
        isSaving = true
        let form = shown()
        Task {
            let isSeen = await dictation.maySave(form) && shown() == form
            isSaving = false
            // ✕ or an alert meanwhile: nothing is saved, and only the alert's page is still there to say so
            if isSeen { store() } else { checksFirst = true }
        }
    }

    /// Another language: what it heard in the wrong one goes, and it listens again.
    func pick(_ language: String) {
        checksFirst = false
        dictation.pick(language)
        if dictation.isOn { listener.asks() }
    }

    /// A field was typed in: a hand always wins over the voice.
    func typed() {
        checksFirst = false
        dictation.typed()
    }

    #if DEBUG
        /// Pictures: ✓ was pressed too soon.
        func showCheck() { checksFirst = true }
    #endif
}

extension AppModel {
    /// The amounts logged in the last 30 days, which a spoken one is held against.
    var usualAmounts: UsualAmounts {
        let from = Int64(now.timeIntervalSince1970) - 30 * 86_400
        let recent = treatments.filter { $0.t >= from }
        func amounts(_ kind: Treatment.Kind) -> [Double] { recent.filter { $0.k == kind }.map(\.a) }
        return UsualAmounts(rapid: amounts(.rapid), long: amounts(.long), carbs: amounts(.carbs))
    }
}

/// The microphone of `listener`, which whoever has an alert to sound can close (`OpenMicrophone`).
final class GuardedListener: SpeechListener {
    /// Its `close` works from any thread; everything else is asked for on the main one.
    private nonisolated(unsafe) let listener: any SpeechListener
    private let open: OpenMicrophone
    private var turn: OpenMicrophone.Turn?
    /// It was closed for something that comes first.
    var ended: (() -> Void)?

    init(_ listener: any SpeechListener, _ open: OpenMicrophone) {
        self.listener = listener
        self.open = open
    }

    var microphone: MicrophoneAccess { listener.microphone }
    func requestMicrophone() async -> Bool { await listener.requestMicrophone() }
    func readiness(_ language: String) async -> SpeechReadiness { await listener.readiness(language) }

    func download(_ language: String, progress: @escaping @MainActor (Double) -> Void) async throws {
        try await listener.download(language, progress: progress)
    }

    /// The microphone was tapped: from now on an alert finds it open, and keeps it from opening. `listen` comes later, after iOS's own
    /// question about it.
    func asks() { turn = open.asks { [weak self] in Task { @MainActor in self?.ended?() } } }

    func listen(_ language: String, began: @escaping @MainActor () -> Void) -> AsyncThrowingStream<[String], Error> {
        guard let turn, open.opens(turn, { [self] closed in close(then: closed) }) else {
            return AsyncThrowingStream { $0.finish(throwing: SpeechError.interrupted) }
        }
        let said = listener.listen(language, began: began)
        // closed from another thread while it began
        if !open.isOpen { listener.close {} }
        return said
    }

    func stop() {
        listener.stop()
        guard let turn else { return }
        self.turn = nil
        close { [open] in open.isClosed(turn) }
    }

    nonisolated func close(then done: @escaping @Sendable () -> Void) { listener.close(then: done) }
}
