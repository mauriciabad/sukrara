// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Synchronization
import Testing

@testable import PhoneModel

/// iOS's end of the background time: it counts what is out, and may want it back.
private nonisolated final class MadeUpTime: TimeGiver, @unchecked Sendable {
    private let lock = NSLock()
    private var _out: [Int: @Sendable () -> Void] = [:]
    private var _given = 0
    private var _ended: [Int] = []
    var out: Int { lock.withLock { _out.count } }
    var given: Int { lock.withLock { _given } }
    var ended: [Int] { lock.withLock { _ended } }

    func begin(_ over: @escaping @Sendable () -> Void) -> Int {
        lock.withLock {
            _given += 1
            _out[_given] = over
            return _given
        }
    }
    func end(_ id: Int) {
        lock.withLock {
            _out[id] = nil
            _ended.append(id)
        }
    }
    func wantItBack() { lock.withLock { Array(_out.values) }.forEach { $0() } }
}

private nonisolated final class Names: @unchecked Sendable {
    private let lock = NSLock()
    private var _all: [[String]] = []
    var all: [[String]] { lock.withLock { _all } }
    func add(_ names: [String]) { lock.withLock { _all.append(names) } }
}

/// CareLink's server: answers everything, and writes down what it was asked.
private nonisolated final class Answers: CareLinkHTTP {
    private let state = Mutex<(asked: [URLRequest], left: TimeInterval)>(([], .infinity))
    var asked: [URLRequest] { state.withLock { $0.asked } }
    var left: TimeInterval {
        get { state.withLock { $0.left } }
        set { state.withLock { $0.left = newValue } }
    }

    func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
        state.withLock { $0.asked.append(request) }
        return (200, Data(), [:])
    }
    func page(_ url: URL) -> URL { url }
}

@MainActor @Suite struct BackgroundTimeTests {
    private let ios = MadeUpTime()
    private let late = Names()
    private func time(_ most: TimeInterval) -> BackgroundTime {
        BackgroundTime(giver: ios, most: most) { [late] in late.add($0) }
    }

    @Test func piecesThatOverlapAreOneAndGoBackWithTheLast() {
        let time = time(20)
        let a = time.take("alerts")
        let b = time.take("live activity")
        #expect(ios.given == 1)
        a()
        #expect(ios.out == 1)
        b()
        #expect(ios.out == 0)
        // twice gives nothing back twice
        a()
        b()
        #expect(ios.ended == [1])
        time.take("next")()
        #expect(ios.ended == [1, 2])
    }

    @Test func iOSWantsItBack() {
        let time = time(20)
        let a = time.take("alerts")
        ios.wantItBack()
        #expect(ios.out == 0)
        #expect(late.all == [["alerts"]])
        // the late piece takes nothing from the next
        let b = time.take("reading")
        a()
        #expect(ios.out == 1)
        b()
        #expect(ios.ended == [1, 2])
    }

    /// The main thread itself hangs, so nobody can give anything back: the time goes back all the same.
    @Test func aStuckMainThreadKeepsNothing() {
        let time = time(0.2)
        let release = time.take("sensor")
        Thread.sleep(forTimeInterval: 1)
        #expect(ios.out == 0)
        #expect(late.all == [["sensor"]])
        release()
        #expect(ios.ended == [1])
    }

    /// The link to the sensor took most of the time, and something of it is still held when the reading comes: that has all of it again,
    /// and what the older ones held of iOS goes back.
    @Test func aReadingHasItsOwnTime() {
        let time = time(1)
        let outside = time.take("outside")
        // not a sleeping task: the other tests keep the main thread for longer than that
        Thread.sleep(forTimeInterval: 0.6)
        let reading = time.take("reading", anew: true)
        #expect(ios.out == 1 && ios.ended == [1])
        Thread.sleep(forTimeInterval: 0.6)
        #expect(ios.out == 1 && late.all.isEmpty)
        outside()
        #expect(ios.out == 1)
        reading()
        #expect(ios.ended == [1, 2])
        // and no longer than that
        let late = time.take("outside")
        _ = time.take("reading", anew: true)
        Thread.sleep(forTimeInterval: 1.3)
        #expect(ios.out == 0 && self.late.all == [["outside", "reading"]])
        late()
    }

    /// CareLink ends the session when a refresh token comes twice, so its answer may not be lost to iOS: the question has all of
    /// iOS's time, whoever held the first of it, and isn't begun with little left.
    @Test func aNewTokenHasItsOwnTime() async throws {
        let time = time(20)
        let http = Answers()
        let awake = AwakeCareLinkHTTP(inner: http) {
            time.take($0, anew: $1)
        } left: {
            http.left
        }
        let url = try #require(URL(string: "https://example.com/token"))
        let ask = CareLinkApi.form(url, CareLink.refreshForm(clientId: "id", refresh: "first"))
        let other = time.take("sensor")

        _ = try await awake.send(URLRequest(url: url))
        #expect(ios.given == 1, "any other question joins what is held")
        _ = try await awake.send(ask)
        #expect(ios.given == 2 && ios.ended == [1])
        #expect(try #require(http.asked.last).timeoutInterval <= AwakeCareLinkHTTP.most)

        // little time left: it isn't begun, so the old token isn't used up; the next wake asks
        http.left = 9
        let next = CareLinkApi.form(url, CareLink.refreshForm(clientId: "id", refresh: "second"))
        await #expect(throws: AwakeCareLinkHTTP.TooLate.self) { _ = try await awake.send(next) }
        #expect(http.asked.count == 2)
        http.left = 25
        _ = try await awake.send(next)
        // its answer lost: asked again at once, for it is used up already
        http.left = 3
        _ = try await awake.send(next)
        #expect(http.asked.count == 4)
        other()
    }

    /// Pieces that follow each other without a gap don't add up to more than one stretch.
    @Test func overlappingPiecesDoNotAddUp() async throws {
        let time = time(0.3)
        var last = time.take("0")
        for i in 1...12 {
            let next = time.take("\(i)")
            last()
            last = next
            try await Task.sleep(for: .milliseconds(100))
            #expect(ios.out <= 1)
        }
        last()
        #expect(ios.given >= 3)
        #expect(ios.out == 0)
    }

    @Test func toldOnce() {
        var told: [Bool] = []
        let over = Once { told.append($0) }
        over(false)
        over(true)
        #expect(told == [false])
    }
}
