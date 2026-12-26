// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization
@preconcurrency import UserNotifications

/// Whether Sukrara's microphone is open, and who closes it before an alert sounds. While an app records, iOS plays no system
/// sounds or haptics unless it is asked to (`AVAudioSession.h`), and nobody says whether that goes for a notification's sound:
/// so none is let through before the microphone is closed (docs/62, "While an app records"). Everything here works from any thread and waits for none,
/// so that a busy or blocked main thread can't hold an alert back.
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

    private struct State {
        /// Counts the openings: what belongs to an earlier one changes nothing.
        var turn: Turn = 0
        var close: Close?
        var ended: (@Sendable () -> Void)?
        var soundsUntil = Date.distantPast
    }

    private let state = Mutex(State())
    private let patience: TimeInterval
    private let longest: TimeInterval

    init(patience: TimeInterval = OpenMicrophone.patience, longest: TimeInterval = OpenMicrophone.longest) {
        self.patience = patience
        self.longest = longest
    }

    var isOpen: Bool { state.withLock { $0.close != nil } }

    /// Until when the alert that iOS was last told to sound is sounding.
    var soundsUntil: Date { state.withLock { $0.soundsUntil } }

    /// Which opening it is.
    typealias Turn = Int

    /// To be called before the microphone opens. `ended`: it was closed from here, not by whoever opened it.
    func opens(_ close: @escaping Close, ended: @escaping @Sendable () -> Void) -> Turn {
        let turn = state.withLock {
            $0.turn += 1
            $0.close = close
            $0.ended = ended
            return $0.turn
        }
        Self.later(longest) { [weak self] in
            guard let self, state.withLock({ $0.turn == turn && $0.close != nil }) else { return }
            self.close()
        }
        return turn
    }

    /// `turn`'s is closed: whoever opened it did it, or it went by itself. One opened since stays open.
    func isClosed(_ turn: Turn) {
        state.withLock {
            guard $0.turn == turn else { return }
            $0.close = nil
            $0.ended = nil
        }
    }

    /// An alert, or the page left the front: it closes now. `then` once it has, at once when none is open.
    func close(then: @escaping @Sendable () -> Void = {}) {
        let (turn, close, ended) = state.withLock { state in
            defer { state.ended = nil }
            return (state.turn, state.close, state.ended)
        }
        guard let close else { return then() }
        close { [weak self] in
            self?.isClosed(turn)
            then()
        }
        ended?()
    }

    /// iOS asks how to show a notification, and plays its sound after `answer`: the microphone is closed before that. `answer` is
    /// called once whatever happens: in this same turn when no microphone is open, else as soon as it is closed or `patience` is
    /// over, from whichever thread that is known on. `rings`: it sounds, or an alarm does beside it; what only changes a value on
    /// the screen, as every reading does during a low, cuts nobody short.
    func closes(
        before options: UNNotificationPresentationOptions, rings: Bool,
        _ answer: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        guard rings else { return answer(options) }
        state.withLock { $0.soundsUntil = max($0.soundsUntil, .now.addingTimeInterval(Self.sounding)) }
        guard isOpen else { return answer(options) }
        nonisolated(unsafe) let answer = answer
        let once = Once { answer(options) }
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
