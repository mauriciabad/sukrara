// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph

extension AppModel {
    /// THE glucose sentence with its age, and whose it is: what the control *Read Glucose Aloud* says.
    var spokenGlucose: String {
        let data = card(at: now)
        let said = GlucoseCard.accessibilityLabel(
            data, unit: look.unit, surface: .menubarTitle, config: look.config)
        guard isFollowing, let name = glucose.name else { return said }
        return "\(name): \(said)"
    }
}
