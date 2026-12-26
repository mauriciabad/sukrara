// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Observation
import SwiftUI

/// What a page asks for and waits for, one thing at a time. It ends with the page: an answer that comes after *Back*
/// takes nobody anywhere.
@Observable
final class PageWork {
    private(set) var isRunning = false
    @ObservationIgnored private var task: Task<Void, Never>?

    /// Asks with `ask`, then does `done` if the page is still there. Ignored while something is asked.
    func run<Answer>(_ ask: @escaping () async -> Answer, then done: @escaping (Answer) -> Void) {
        guard !isRunning else { return }
        isRunning = true
        task = Task {
            let answer = await ask()
            guard !Task.isCancelled else { return }
            isRunning = false
            done(answer)
        }
    }

    func end() {
        task?.cancel()
        isRunning = false
    }
}

extension View {
    func ends(_ work: PageWork) -> some View { onDisappear { work.end() } }
}
