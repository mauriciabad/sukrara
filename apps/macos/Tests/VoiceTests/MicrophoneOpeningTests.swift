// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization
import Testing

@testable import SukraraVoice

/// An alert that begins while the microphone opens waits for one system call at most: with a made-up microphone, at each step.
@Suite struct MicrophoneOpeningTests {
    nonisolated final class Steps: MicrophoneSteps {
        let calls = Mutex<[String]>([])
        /// Happens while that call is going on.
        let during = Mutex<(step: String, act: @Sendable () -> Void)?>(nil)

        private func call(_ name: String) {
            calls.withLock { $0.append(name) }
            let act = during.withLock { $0?.step == name ? $0?.act : nil }
            act?()
        }

        func prepare() { call("prepare") }
        func activate() { call("activate") }
        func run() { call("run") }
        func halt() { call("halt") }
        func letGo() { call("letGo") }
    }

    @Test(arguments: [
        ("prepare", ["prepare", "done"]), ("activate", ["prepare", "activate", "letGo", "done"]),
        ("run", ["prepare", "activate", "run", "halt", "letGo", "done"]),
    ])
    func anAlertAtEachStep(step: String, calls: [String]) async throws {
        let steps = Steps(), opening = MicrophoneOpening(steps)
        try await confirmation { closed in
            await withCheckedContinuation { done in
                steps.during.withLock {
                    $0 = (
                        step,
                        {
                            opening.close(interrupted: true) {
                                steps.calls.withLock { $0.append("done") }
                                closed()
                                done.resume()
                            }
                        }
                    )
                }
                Task { await #expect(throws: SpeechError.interrupted) { try await opening.start() } }
            }
        }
        #expect(steps.calls.withLock { $0 } == calls)
        #expect(opening.wasInterrupted)
    }

    /// Before it: no step at all. After it: all of it is taken back, once, however often it is closed.
    @Test func beforeAndAfter() async throws {
        let early = Steps(), never = MicrophoneOpening(early)
        never.close()
        await #expect(throws: CancellationError.self) { try await never.start() }
        #expect(early.calls.withLock { $0 }.isEmpty && !never.wasInterrupted)

        let steps = Steps(), ends = Mutex(0)
        let opening = MicrophoneOpening(steps) { ends.withLock { $0 += 1 } }
        try await opening.start()
        #expect(!opening.isClosed)
        await withCheckedContinuation { done in opening.close(interrupted: true) { done.resume() } }
        await withCheckedContinuation { done in opening.close { done.resume() } }
        #expect(steps.calls.withLock { $0 } == ["prepare", "activate", "run", "halt", "letGo"])
        #expect(opening.wasInterrupted)
        #expect(ends.withLock { $0 } > 0)
    }

    /// One closes before the next one opens, also when both are asked for at once.
    @Test func oneAfterTheOther() async throws {
        let first = Steps(), second = Steps()
        let one = MicrophoneOpening(first), two = MicrophoneOpening(second)
        try await one.start()
        second.during.withLock {
            $0 = ("prepare", { #expect(first.calls.withLock { $0 }.last == "letGo") })
        }
        one.close()
        try await two.start()
        #expect(second.calls.withLock { $0 } == ["prepare", "activate", "run"])
        two.close()
    }
}
