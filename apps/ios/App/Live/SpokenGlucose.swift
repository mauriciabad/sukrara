// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph

extension AppModel {
    /// THE glucose sentence with its age, and whose it is: what the control *Read Glucose Aloud* says.
    var spokenGlucose: String { spokenGlucose(named: true) }

    /// `named` false: a locked iPhone whose Lock Screen has no name says where another person's comes from instead.
    func spokenGlucose(named: Bool) -> String {
        let data = card(at: now)
        var said = GlucoseCard.accessibilityLabel(
            data, unit: look.unit, surface: .menubarTitle, config: look.config)
        // with this iPhone's clock behind the newest readings are left out, and one that is old would be called new: no value then
        if case .account(let trouble) = why.state, trouble.isClock {
            said = Words.title(trouble, source.kind) + ". " + Words.line(trouble, source.kind)
        }
        guard isFollowing, let name = glucose.name else { return said }
        return "\(named ? name : Words.name(source.kind)): \(said)"
    }
}
