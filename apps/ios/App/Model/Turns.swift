// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// The packages are asked one after another. One that asks for all of them inside its own answer, itself among them, would
/// never end: a debug build stops there and says which one, any other goes on without its second answer.
final class Turns {
    private var open: Set<String> = []
    private let stop: (String) -> Void

    init(stop: @escaping (String) -> Void = { assertionFailure($0) }) { self.stop = stop }

    func take<Answer>(_ name: String, _ answer: () -> [Answer]) -> [Answer] {
        guard open.insert(name).inserted else {
            stop("\(name) asks for itself")
            return []
        }
        defer { open.remove(name) }
        return answer()
    }
}
