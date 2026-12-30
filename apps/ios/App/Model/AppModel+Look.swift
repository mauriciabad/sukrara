// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

extension AppModel {
    /// Keeps which sensor the person wears whose glucose shows, for a source that doesn't say; nil = not said.
    func wears(_ id: String?) async -> Problem? {
        guard let history = glucose.history else { return Problem(doing: .settings, why: .notAllowed) }
        var look = look
        look.wears = (look.wears ?? [:]).filter { $0.key != history }
        if let id { look.wears?[history] = id }
        return await set(look: look)
    }
}
