// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization
import Testing
import UserNotifications

@testable import PhoneModel

/// An alert that begins while somebody dictates: iOS is answered once, on the main thread, with the sound. It waits half a second
/// for the microphone at most, whatever that one does.
struct OpenMicrophoneTests {
    private nonisolated static let shown: UNNotificationPresentationOptions = [.banner, .sound, .list]

    /// Tapped and opened.
    @discardableResult
    private nonisolated static func open(
        _ microphone: OpenMicrophone, _ close: @escaping OpenMicrophone.Close,
        ended: @escaping @Sendable () -> Void = {}
    ) -> OpenMicrophone.Turn {
        let turn = microphone.asks(close, ended: ended)
        #expect(microphone.opens(turn))
        return turn
    }

    /// What iOS was told, and how long after it had asked.
    private nonisolated final class Told: Sendable {
        private let since = ContinuousClock.now
        private let answers = Mutex<[(options: UNNotificationPresentationOptions, after: Duration)]>([])

        private let onMain: Bool
        init(onMain: Bool = true) { self.onMain = onMain }

        func take(_ options: UNNotificationPresentationOptions) {
            let isMain = Thread.isMainThread
            answers.withLock { $0.append((options, ContinuousClock.now - since)) }
            if onMain, !isMain { elsewhere.withLock { $0 = true } }
        }

        private let elsewhere = Mutex(false)
        private let others = Mutex(0)
        func add() { others.withLock { $0 += 1 } }
        var added: Int { others.withLock { $0 } }

        var all: [UNNotificationPresentationOptions] { answers.withLock { $0.map(\.options) } }
        var first: Duration? { answers.withLock { $0.first?.after } }

        /// Until it was told, and long enough after it for a second answer to show.
        func wait() async throws {
            for _ in 0..<500 where all.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
            try await Task.sleep(for: .milliseconds(150))
            #expect(!elsewhere.withLock { $0 }, "UIKit ends an app that answers from another thread than the main one")
        }
    }

    private nonisolated final class Count: Sendable {
        private let n = Mutex(0)
        var value: Int { n.withLock { $0 } }
        func add() { n.withLock { $0 += 1 } }
    }

    @Test("no microphone is open: iOS is answered in the same turn, on the same thread")
    func closed() {
        let microphone = OpenMicrophone()
        var told: [UNNotificationPresentationOptions] = []
        microphone.closes(before: Self.shown, rings: true) { told.append($0) }
        #expect(told == [Self.shown])
        // one that was open before counts as little
        let turn = Self.open(microphone, { _ in Issue.record("it was closed already") })
        microphone.isClosed(turn)
        microphone.closes(before: [.list], rings: true) { told.append($0) }
        #expect(told == [Self.shown, [.list]])
    }

    @Test("iOS is answered once the microphone is closed, not before")
    func closesFirst() async throws {
        let microphone = OpenMicrophone(patience: 5)
        let told = Told(), closing = Mutex<(@Sendable () -> Void)?>(nil), ended = Count()
        Self.open(microphone, { closed in closing.withLock { $0 = closed } }, ended: { ended.add() })
        microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        try await Task.sleep(for: .milliseconds(100))
        #expect(told.all.isEmpty)
        #expect(microphone.isOpen)
        #expect(ended.value == 1, "the page is told")
        closing.withLock { $0 }?()
        try await told.wait()
        #expect(told.all == [Self.shown])
        #expect(!microphone.isOpen)
    }

    @Test("a microphone that never closes: the alert comes half a second later")
    func hangs() async throws {
        let microphone = OpenMicrophone(), told = Told()
        Self.open(microphone, { _ in })
        microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        try await told.wait()
        #expect(told.all == [Self.shown])
        let after = try #require(told.first)
        #expect(after >= .milliseconds(450))
        // a busy test machine is given its time
        #expect(after < .milliseconds(2500))
    }

    @Test(
        "the main thread is blocked for 3 seconds: once, with the sound, as soon as it is free, as without a microphone"
    )
    func blocked() async throws {
        // a thread of its own in the main one's place: blocking that would hold up every other test
        let main = DispatchQueue(label: "main")
        let onMain: @Sendable (@escaping @Sendable () -> Void) -> Void = { main.async(execute: $0) }
        let closes = OpenMicrophone(onMain: onMain), hangs = OpenMicrophone(onMain: onMain)
        let low = Told(onMain: false), pump = Told(onMain: false)
        Self.open(closes) { closed in DispatchQueue.global().async(execute: closed) }
        Self.open(hangs) { _ in }
        main.async { Thread.sleep(forTimeInterval: 3) }
        closes.closes(before: Self.shown, rings: true) { low.take($0) }
        hangs.closes(before: Self.shown, rings: true) { pump.take($0) }
        for told in [low, pump] {
            try await told.wait()
            #expect(told.all == [Self.shown])
            #expect(try #require(told.first) >= .milliseconds(2900))
        }
        #expect(!closes.isOpen)
        #expect(hangs.isOpen)
    }

    @Test("closed at the very moment in which the time is over: answered once")
    func sameMoment() async throws {
        let all = (0..<300).map { _ in Told() }
        for told in all {
            let microphone = OpenMicrophone(patience: 0.02)
            Self.open(
                microphone, { closed in DispatchQueue.global().asyncAfter(deadline: .now() + 0.02, execute: closed) })
            microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        }
        for told in all { for _ in 0..<500 where told.all.isEmpty { try await Task.sleep(for: .milliseconds(10)) } }
        try await Task.sleep(for: .milliseconds(200))
        #expect(all.allSatisfy { $0.all == [Self.shown] })
    }

    @Test("two alerts at once: each is shown once, by one closing or by the time", arguments: [true, false])
    func two(closes: Bool) async throws {
        let microphone = OpenMicrophone(), low = Told(), pump = Told(), ended = Count()
        Self.open(
            microphone,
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

    @Test("an alert between the tap and the microphone: it never opens")
    func beforeItOpens() {
        let microphone = OpenMicrophone(), ended = Count()
        let turn = microphone.asks({ $0() }) { ended.add() }
        #expect(microphone.isOpen)
        #expect(!microphone.isListening)
        var told: [UNNotificationPresentationOptions] = []
        microphone.closes(before: Self.shown, rings: true) { told.append($0) }
        #expect(told == [Self.shown])
        #expect(ended.value == 1)
        #expect(!microphone.opens(turn))
        #expect(!microphone.isOpen)
        // the next tap is another one
        let next = microphone.asks({ $0() }) {}
        #expect(!microphone.opens(turn))
        #expect(microphone.opens(next))
        #expect(microphone.isListening)
    }

    @Test("tapped again while the last one still closes: an alert waits for that one too")
    func twoTurns() async throws {
        let microphone = OpenMicrophone(patience: 5), told = Told(), queue = DispatchQueue(label: "microphone")
        let close: OpenMicrophone.Close = { closed in queue.async(execute: closed) }
        let first = Self.open(microphone, close)
        queue.async { Thread.sleep(forTimeInterval: 0.3) }
        close { microphone.isClosed(first) }
        _ = microphone.asks(close) {}
        microphone.closes(before: Self.shown, rings: true) { told.take($0) }
        try await told.wait()
        #expect(told.all == [Self.shown])
        #expect(try #require(told.first) >= .milliseconds(250))
    }

    @Test("an alert at the very moment of opening: either it is closed for it, or it never opens")
    func whileItOpens() async throws {
        for _ in 0..<300 {
            let microphone = OpenMicrophone(patience: 5), hears = Mutex(false), told = Told()
            let turn = microphone.asks(
                { done in
                    hears.withLock { $0 = false }
                    done()
                }, ended: {})
            async let opening: Void = Task.detached {
                // what opens it is asked under the same lock as what closes it, as on the microphone's own queue
                hears.withLock { if microphone.opens(turn) { $0 = true } }
            }.value
            async let alert: Void = Task.detached { microphone.close { told.add() } }.value
            _ = await (opening, alert)
            #expect(told.added == 1)
            #expect(!hears.withLock { $0 }, "never open behind the alert")
            #expect(!microphone.isOpen)
        }
    }

    @Test("whoever shows the microphone hears of an alert's sound, open or not")
    func tells() {
        let microphone = OpenMicrophone(), sounds = Count()
        microphone.tells { sounds.add() }
        microphone.closes(before: [.list], rings: false) { _ in }
        #expect(sounds.value == 0)
        microphone.closes(before: Self.shown, rings: true) { _ in }
        #expect(sounds.value == 1)
        #expect(microphone.soundsUntil > .now)
    }

    @Test("what makes no sound doesn't end what somebody is saying")
    func silent() {
        let microphone = OpenMicrophone()
        var told: [UNNotificationPresentationOptions] = []
        Self.open(microphone, { _ in Issue.record("nothing rings") })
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
        let turn = Self.open(
            microphone,
            { closed in
                first.add()
                closed()
            })
        microphone.isClosed(turn)
        try await Task.sleep(for: .milliseconds(120))
        Self.open(
            microphone,
            { closed in
                second.add()
                closed()
            })
        try await Task.sleep(for: .milliseconds(120))
        microphone.isClosed(turn)
        #expect(microphone.isOpen, "neither the first one's time nor its late end is the second one's")
        for _ in 0..<300 where microphone.isOpen { try await Task.sleep(for: .milliseconds(10)) }
        #expect(!microphone.isOpen)
        #expect(first.value == 0)
        #expect(second.value == 1)
    }
}
