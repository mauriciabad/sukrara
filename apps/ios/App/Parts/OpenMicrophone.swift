// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization
@preconcurrency import UserNotifications

/// Whether Sukrara's microphone is open, and who closes it before an alert sounds. While an app records, iOS plays no system
/// sounds or haptics unless it is asked to (`AVAudioSession.h`), and nobody says whether that goes for a notification's sound:
/// so none is let through before the microphone is closed (docs/62, "While an app records"). Closing works from any thread and
/// waits for none.
nonisolated final class OpenMicrophone: Sendable {
    static let shared = OpenMicrophone()

    /// Closes the microphone, whichever thread it is called from, and calls back once it is closed. It may never do so.
    typealias Close = @Sendable (_ closed: @escaping @Sendable () -> Void) -> Void

    /// The longest an alert waits for the microphone.
    static let patience: TimeInterval = 0.5
    /// How long an alert's sound is taken to last: the longest of Sukrara's own is 4.6 s.
    static let sounding: TimeInterval = 5
    /// No sentence is this long: it closes by itself, whatever else went wrong.
    static let longest: TimeInterval = 30

    /// Which opening it is.
    typealias Turn = Int

    private struct State {
        var turn: Turn = 0
        /// Set from the tap on: it counts as open from then on.
        var close: Close?
        /// It was let open.
        var isListening = false
        /// Told once, when it is closed from here.
        var ended: (@Sendable () -> Void)?
        /// It was closed from here: this opening never comes to an end.
        var isOvertaken = false
        var soundsUntil = Date.distantPast
        var sounds: (@Sendable () -> Void)?
    }

    private let state = Mutex(State())
    private let patience: TimeInterval
    private let longest: TimeInterval
    private let onMain: @Sendable (@escaping @Sendable () -> Void) -> Void

    /// `onMain`: does something on the main thread, at once when it is called there.
    init(
        patience: TimeInterval = OpenMicrophone.patience, longest: TimeInterval = OpenMicrophone.longest,
        onMain: @escaping @Sendable (@escaping @Sendable () -> Void) -> Void = {
            if Thread.isMainThread { $0() } else { DispatchQueue.main.async(execute: $0) }
        }
    ) {
        self.patience = patience
        self.longest = longest
        self.onMain = onMain
    }

    /// From the tap on.
    var isOpen: Bool { state.withLock { $0.close != nil } }

    /// It opens or has opened: iOS's own question about the microphone was answered before.
    var isListening: Bool { state.withLock { $0.close != nil && $0.isListening } }

    /// Until when the alert that iOS was last told to sound is sounding.
    var soundsUntil: Date { state.withLock { $0.soundsUntil } }

    /// `sounds`: iOS was told to sound an alert, whether a microphone is open or not.
    func tells(_ sounds: @escaping @Sendable () -> Void) { state.withLock { $0.sounds = sounds } }

    /// The microphone was tapped. `close` closes it, and waits for the one before it if that is still closing. `ended`: it was
    /// closed from here, not by whoever opened it.
    func asks(_ close: @escaping Close, ended: @escaping @Sendable () -> Void) -> Turn {
        state.withLock {
            $0.turn += 1
            $0.close = close
            $0.isListening = false
            $0.ended = ended
            $0.isOvertaken = false
            return $0.turn
        }
    }

    /// Whether `turn`'s microphone may open now. false: an alert was faster, and it mustn't.
    func opens(_ turn: Turn) -> Bool {
        let mayOpen = state.withLock {
            guard $0.turn == turn, $0.close != nil, !$0.isOvertaken else { return false }
            $0.isListening = true
            return true
        }
        guard mayOpen else { return false }
        Self.later(longest) { [weak self] in
            guard let self, state.withLock({ $0.turn == turn && $0.close != nil }) else { return }
            self.close()
        }
        return true
    }

    /// `turn`'s is closed: whoever opened it did it, or it went by itself. One opened since stays open.
    func isClosed(_ turn: Turn) {
        state.withLock {
            guard $0.turn == turn else { return }
            $0.close = nil
            $0.ended = nil
        }
    }

    /// An alert, or the page left the front: it closes now, and one that is only about to open never does. `then` once it is
    /// closed, at once when none is open.
    func close(then: @escaping @Sendable () -> Void = {}) {
        let (turn, close, ended) = state.withLock { state in
            defer {
                state.ended = nil
                state.isOvertaken = true
            }
            return (state.turn, state.close, state.ended)
        }
        guard let close else { return then() }
        close { [weak self] in
            self?.isClosed(turn)
            then()
        }
        ended?()
    }

    /// iOS asks how to show a notification, on the main thread, and plays its sound after `answer`: the microphone is closed before
    /// that. `answer` is called once, on the main thread, where UIKit wants it: in this same turn when no microphone is open, else as
    /// soon as it is closed or `patience` is over. A main thread that is busy holds an alert back as it does without a microphone.
    /// `rings`: it sounds, or an alarm does beside it; what only changes a value on the screen, as every reading does during a low,
    /// cuts nobody short.
    func closes(
        before options: UNNotificationPresentationOptions, rings: Bool,
        _ answer: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        guard rings else { return answer(options) }
        let sounds = state.withLock {
            $0.soundsUntil = max($0.soundsUntil, .now.addingTimeInterval(Self.sounding))
            return $0.sounds
        }
        defer { sounds?() }
        guard isOpen else { return answer(options) }
        nonisolated(unsafe) let answer = answer
        let asked = ContinuousClock.now
        let once = Once { [onMain] in
            #if DEBUG
                // for the check on a real iPhone (docs/QA.md Q41): how long does a microphone take to close?
                AppLog.alerts.debug(
                    "an alert waited \(ContinuousClock.now - asked, privacy: .public) for the microphone")
            #endif
            onMain { answer(options) }
        }
        Self.later(patience) { once() }
        close { once() }
    }

    private static func later(_ seconds: TimeInterval, _ work: @escaping @Sendable () -> Void) {
        DispatchQueue.global(qos: .userInteractive).asyncAfter(deadline: .now() + seconds, execute: work)
    }
}

/// Does its work the first time it is called, from any thread.
private nonisolated final class Once: Sendable {
    private let work: Mutex<(() -> Void)?>

    init(_ work: sending @escaping () -> Void) { self.work = Mutex(work) }

    func callAsFunction() {
        nonisolated(unsafe) var mine: (() -> Void)?
        work.withLock {
            mine = $0
            $0 = nil
        }
        mine?()
    }
}
