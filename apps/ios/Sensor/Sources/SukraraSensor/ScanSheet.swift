// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// One opening of iOS's scan sheet: how it ends, said once. The sheet may close (by the person, or its time is over)
/// while the sensor's answer is on its way: what the sensor said counts more, for it may have left the other phone.
public final class ScanSheet<End: Error> {
    /// iOS ends a command within a moment once the sheet is gone; longer than this nobody waits for it.
    static var patience: TimeInterval { 3 }

    private var done: ((Result<ScanResult, End>) -> Void)?
    private let later: (TimeInterval, @escaping @MainActor () -> Void) -> Void
    private var isReading = false
    private var closed: End?

    public convenience init(done: @escaping (Result<ScanResult, End>) -> Void) {
        self.init(later: { _ = LinkKeeper.onMain($0, $1) }, done: done)
    }

    init(
        later: @escaping (TimeInterval, @escaping @MainActor () -> Void) -> Void,
        done: @escaping (Result<ScanResult, End>) -> Void
    ) {
        self.later = later
        self.done = done
    }

    public var isOver: Bool { done == nil }

    /// A sensor is held to the phone.
    public func touched() { isReading = true }

    public func answered(_ result: ScanResult) { end(.success(result)) }

    /// The touch came to nothing. True: the sheet is still there for another one.
    public func broke() -> Bool {
        isReading = false
        if let closed { end(.failure(closed)) }
        return !isOver
    }

    /// No more touches: too many broke off.
    public func gaveUp(_ why: End) { end(.failure(why)) }

    public func closed(_ why: End) {
        guard !isOver, closed == nil else { return }
        closed = why
        guard isReading else { return end(.failure(why)) }
        later(Self.patience) { [self] in end(.failure(why)) }
    }

    private func end(_ result: Result<ScanResult, End>) {
        let done = done
        self.done = nil
        done?(result)
    }
}
