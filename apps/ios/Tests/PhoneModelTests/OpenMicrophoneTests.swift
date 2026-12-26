// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization
import Testing
import UserNotifications

@testable import PhoneModel

/// An alert that begins while somebody dictates: iOS is answered once, with the sound, half a second late at most, whatever
/// the microphone and the main thread do meanwhile.
struct OpenMicrophoneTests {
    private nonisolated static let shown: UNNotificationPresentationOptions = [.banner, .sound, .list]

    /// What iOS was told, and how long after it had asked.
    private nonisolated final class Told: Sendable {
        private let since = ContinuousClock.now
        private let answers = Mutex<[(options: UNNotificationPresentationOptions, after: Duration)]>([])

        func take(_ options: UNNotificationPresentationOptions) {
            answers.withLock { $0.append((options, ContinuousClock.now - since)) }
        }

        var all: [UNNotificationPresentationOptions] { answers.withLock { $0.map(\.options) } }
        var first: Duration? { answers.withLock { $0.first?.after } }

        /// Until it was told, and long enough after it for a second answer to show.
        func wait() async throws {
            for _ in 0..<500 where all.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
            try await Task.sleep(for: .milliseconds(150))
        }
    }

    private nonisolated final class Count: Sendable {
        private let n = Mutex(0)
        var value: Int { n.withLock { $0 } }
        func add() { n.withLock { $0 += 1 } }
    }

    /// The main thread does nothing else meanwhile.
    private func block(for seconds: TimeInterval) { Thread.sleep(forTimeInterval: seconds) }

    @Test("no microphone is open: iOS is answered in the same turn, on the same thread")
    func closed() {
        let microphone = OpenMicrophone()
        var told: [UNNotificationPresentationOptions] = []
        microphone.closes(before: Self.shown, rings: true) { told.append($0) }
        #expect(told == [Self.shown])
        // one that was open before counts as little
        let turn = microphone.opens({ _ in Issue.record("it was closed already") }, ended: {})
        microphone.isClosed(turn)
        microphone.closes(before: [.list], rings: true) { told.append($0) }
        #expect(told == [Self.shown, [.list]])
    }

    @Test("iOS is answered once the microphone is closed, not before")
    func closesFirst() async throws {
        let microphone = OpenMicrophone(patience: 5)
        let told = Told(), closing = Mutex<(@Sendable () -> Void)?>(nil), ended = Count()
        _ = microphone.opens({ closed in closing.withLock { $0 = closed } }, ended: { ended.add() })
        microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        try await Task.sleep(for: .milliseconds(100))
        #expect(told.all.isEmpty)
        #expect(microphone.isOpen)
        #expect(ended.value == 1, "the page is told")
        closing.withLock { $0 }?()
        #expect(told.all == [Self.shown])
        #expect(!microphone.isOpen)
    }

    @Test("a microphone that never closes: the alert comes half a second later")
    func hangs() async throws {
        let microphone = OpenMicrophone(), told = Told()
        _ = microphone.opens({ _ in }, ended: {})
        microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        try await told.wait()
        #expect(told.all == [Self.shown])
        let after = try #require(told.first)
        #expect(after >= .milliseconds(450))
        // a busy test machine is given its time, but never the seconds of a main thread that hangs
        #expect(after < .milliseconds(1500))
    }

    @Test("a main thread that is blocked for 3 seconds doesn't hold the alert back")
    func blocked() async throws {
        let microphone = OpenMicrophone(), told = Told()
        // as a microphone whose end is told on the main thread
        _ = microphone.opens({ closed in DispatchQueue.main.async { closed() } }, ended: {})
        microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        block(for: 3)
        #expect(told.all == [Self.shown], "while it was still blocked")
        #expect(try #require(told.first) < .milliseconds(1500))
        try await told.wait()
        #expect(told.all == [Self.shown], "and not again when the microphone was closed after all")
    }

    @Test("closed at the very moment in which the time is over: answered once")
    func sameMoment() async throws {
        let all = (0..<300).map { _ in Told() }
        for told in all {
            let microphone = OpenMicrophone(patience: 0.02)
            _ = microphone.opens(
                { closed in DispatchQueue.global().asyncAfter(deadline: .now() + 0.02, execute: closed) }, ended: {})
            microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        }
        for told in all { for _ in 0..<500 where told.all.isEmpty { try await Task.sleep(for: .milliseconds(10)) } }
        try await Task.sleep(for: .milliseconds(200))
        #expect(all.allSatisfy { $0.all == [Self.shown] })
    }

    @Test("two alerts at once: each is shown once, by one closing or by the time", arguments: [true, false])
    func two(closes: Bool) async throws {
        let microphone = OpenMicrophone(), low = Told(), pump = Told(), ended = Count()
        _ = microphone.opens(
            { closed in if closes { DispatchQueue.global().asyncAfter(deadline: .now() + 0.05, execute: closed) } },
            ended: { ended.add() })
        DispatchQueue.concurrentPerform(iterations: 2) { i in
            microphone.closes(before: Self.shown, rings: true) { (i == 0 ? low : pump).take($0) }
        }
        try await low.wait()
        try await pump.wait()
        #expect(low.all == [Self.shown])
        #expect(pump.all == [Self.shown])
        #expect(ended.value == 1)
        #expect(microphone.isOpen == !closes)
    }

    @Test("what makes no sound doesn't end what somebody is saying")
    func silent() {
        let microphone = OpenMicrophone()
        var told: [UNNotificationPresentationOptions] = []
        _ = microphone.opens({ _ in Issue.record("nothing rings") }, ended: {})
        microphone.closes(before: [.list], rings: false) { told.append($0) }
        #expect(told == [[.list]])
        #expect(microphone.isOpen)
        #expect(microphone.soundsUntil < .now)
    }

    @Test("it knows for how long an alert sounds, so that nobody opens it over one")
    func sounds() {
        let microphone = OpenMicrophone()
        microphone.closes(before: Self.shown, rings: true) { _ in }
        #expect(microphone.soundsUntil > .now.addingTimeInterval(4))
        #expect(microphone.soundsUntil < .now.addingTimeInterval(6))
    }

    @Test("left open by mistake it closes by itself; one opened since stays")
    func longest() async throws {
        let microphone = OpenMicrophone(longest: 0.2)
        let first = Count(), second = Count()
        let turn = microphone.opens(
            { closed in
                first.add()
                closed()
            }, ended: {})
        microphone.isClosed(turn)
        try await Task.sleep(for: .milliseconds(120))
        _ = microphone.opens(
            { closed in
                second.add()
                closed()
            }, ended: {})
        try await Task.sleep(for: .milliseconds(120))
        microphone.isClosed(turn)
        #expect(microphone.isOpen, "neither the first one's time nor its late end is the second one's")
        for _ in 0..<300 where microphone.isOpen { try await Task.sleep(for: .milliseconds(10)) }
        #expect(!microphone.isOpen)
        #expect(first.value == 0)
        #expect(second.value == 1)
    }
}
