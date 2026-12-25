// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What `ask` answers, or nil after `seconds`: right after a restart iOS may leave a question about notifications without
/// an answer for minutes, and neither the next ring nor the first page may wait for it. `ask` goes on by itself.
func atMost<T: Sendable>(_ seconds: Double, _ ask: @escaping () async -> T) async -> T? {
    await withCheckedContinuation { (continuation: CheckedContinuation<T?, Never>) in
        var waiting: CheckedContinuation<T?, Never>? = continuation
        func answer(_ value: T?) {
            waiting?.resume(returning: value)
            waiting = nil
        }
        Task { answer(await ask()) }
        Task {
            try? await Task.sleep(for: .seconds(seconds))
            answer(nil)
        }
    }
}
