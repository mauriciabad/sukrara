// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFAudio
import AppIntents
import Foundation
import SukraraCore

/// *Read Glucose Aloud*: a control's press has no voice of Siri's, so iOS's own voice says it, in Sukrara's language. Other sound
/// goes quieter meanwhile, and it is heard in silent mode: it was asked for with a press. Pressed again, it stops.
final class GlucoseVoice {
    private let synthesizer = AVSpeechSynthesizer()
    private var ends: CheckedContinuation<Void, Never>?
    /// Counts the presses: one that came while the value was looked up stops it too.
    private var turn = 0
    private var isBusy = false

    private let listener = SpeechEnd()

    init() {
        listener.over = { [weak self] in self?.ended() }
        synthesizer.delegate = listener
    }

    /// Comes back once it has been said: iOS may put Sukrara to sleep then.
    func toggle(_ text: () async -> String) async throws {
        turn += 1
        if isBusy {
            synthesizer.stopSpeaking(at: .immediate)
            return
        }
        let mine = turn
        isBusy = true
        defer { isBusy = false }
        let words = await text()
        guard mine == turn else { return }
        let session = AVAudioSession.sharedInstance()
        do {
            try session.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers])
            try session.setActive(true)
        } catch {
            AppLog.app.error("read aloud: \(error.localizedDescription, privacy: .public)")
            throw CantSpeak()
        }
        defer { try? session.setActive(false, options: .notifyOthersOnDeactivation) }
        let utterance = AVSpeechUtterance(string: words)
        utterance.voice = AVSpeechSynthesisVoice(language: AppLanguage.current.rawValue)
        // the voice and the speed chosen for VoiceOver or Spoken Content, where there is one
        utterance.prefersAssistiveTechnologySettings = true
        _ = await atMost(Self.longest) { [self] in
            await withCheckedContinuation {
                ends = $0
                synthesizer.speak(utterance)
            }
        }
        // iOS may never say that it is over
        if ends != nil {
            synthesizer.stopSpeaking(at: .immediate)
            ended()
        }
    }

    /// Longer than any sentence takes: a press after it speaks again.
    private static let longest: TimeInterval = 25

    private func ended() {
        ends?.resume()
        ends = nil
    }
}

/// Hears from iOS that it was said, or stopped.
private final class SpeechEnd: NSObject, AVSpeechSynthesizerDelegate {
    @MainActor var over: () -> Void = {}

    nonisolated func speechSynthesizer(_: AVSpeechSynthesizer, didFinish _: AVSpeechUtterance) {
        Task { @MainActor in over() }
    }
    nonisolated func speechSynthesizer(_: AVSpeechSynthesizer, didCancel _: AVSpeechUtterance) {
        Task { @MainActor in over() }
    }
}

/// Something else has the sound (a call): iOS says it where it can.
private nonisolated struct CantSpeak: Error, CustomLocalizedStringResourceConvertible {
    var localizedStringResource: LocalizedStringResource {
        LocalizedStringResource("iPhone doesn't let Sukrara speak now, for example in a call.", table: "Siri")
    }
}
