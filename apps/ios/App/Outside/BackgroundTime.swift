// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What iOS gives an app that isn't on the screen. Tests put a made-up iPhone here.
nonisolated protocol TimeGiver: AnyObject, Sendable {
    /// `over`: iOS wants it back at once, or gave none.
    func begin(_ over: @escaping @Sendable () -> Void) -> Int
    func end(_ id: Int)
}

/// The one owner of the time iOS gives Sukrara in the background: every piece of work takes it here and gives it back.
///
/// Nothing that takes long can keep it: iOS is asked once for all pieces together, and `most` seconds later everything
/// goes back, whoever still wants it, from a thread of its own (the main one may be what is stuck). The work itself isn't
/// stopped: it goes on when iOS wakes the app the next time.
nonisolated final class BackgroundTime: @unchecked Sendable {
    /// Of iOS's some 30.
    static let most: TimeInterval = 20

    private let giver: any TimeGiver
    private let most: TimeInterval
    /// Told when time ran out: who still had it.
    private let ranOut: @Sendable ([String]) -> Void
    private let clock = DispatchQueue(label: "app.mauri.sukrara.background-time", qos: .userInteractive)
    private let lock = NSRecursiveLock()
    /// Guarded by `lock`.
    private var pieces: [Int: String] = [:]
    private var count = 0
    private var stretch = 0
    private var held: Int?
    private var timer: (any DispatchSourceTimer)?

    init(giver: any TimeGiver, most: TimeInterval = most, ranOut: @escaping @Sendable ([String]) -> Void = { _ in }) {
        self.giver = giver
        self.most = most
        self.ranOut = ranOut
    }

    /// Keeps the app awake until what it returns is called, `most` seconds at the longest.
    /// `anew`: they count from now, not from the first piece that is still held: a reading that comes after a long search for the sensor
    /// has them all.
    func take(_ name: String, anew: Bool = false) -> @Sendable () -> Void {
        lock.withLock {
            count += 1
            let mine = count
            pieces[mine] = name
            if pieces.count == 1 {
                begin()
            } else if anew {
                let before = held
                timer?.cancel()
                begin()
                if let before { giver.end(before) }
            }
            return { [self] in done(mine) }
        }
    }

    private func begin() {
        stretch += 1
        let mine = stretch
        held = giver.begin { [weak self] in self?.over(mine) }
        // strict: iOS lets the other timers of an app in the background come late
        let timer = DispatchSource.makeTimerSource(flags: .strict, queue: clock)
        timer.schedule(deadline: .now() + most, leeway: .milliseconds(100))
        timer.setEventHandler { [weak self] in self?.over(mine) }
        timer.resume()
        self.timer = timer
    }

    private func done(_ piece: Int) {
        lock.withLock {
            guard pieces.removeValue(forKey: piece) != nil, pieces.isEmpty else { return }
            giveBack()
        }
    }

    /// The time of that stretch is up, by our count or iOS's.
    private func over(_ mine: Int) {
        let late: [String] = lock.withLock {
            guard stretch == mine, !pieces.isEmpty else { return [] }
            let names = pieces.values.sorted()
            pieces = [:]
            giveBack()
            return names
        }
        if !late.isEmpty { ranOut(late) }
    }

    private func giveBack() {
        stretch += 1
        timer?.cancel()
        timer = nil
        if let held { giver.end(held) }
        held = nil
    }
}

/// Something iOS wants to hear once, whoever is first: the work done, or its time up.
nonisolated final class Once: @unchecked Sendable {
    private let lock = NSLock()
    private var tell: ((Bool) -> Void)?

    init(_ tell: @escaping (Bool) -> Void) { self.tell = tell }

    func callAsFunction(_ isDone: Bool) {
        let tell = lock.withLock {
            defer { self.tell = nil }
            return self.tell
        }
        tell?(isDone)
    }
}
