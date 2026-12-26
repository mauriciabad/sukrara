// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph

extension AppModel {
    /// THE glucose sentence with its age, and whose it is: what the control *Read Glucose Aloud* says.
    var spokenGlucose: String { spokenGlucose(named: true) }

    /// `named` false: a locked iPhone whose Lock Screen has no name says where another person's comes from instead.
    func spokenGlucose(named: Bool, _ words: CardWords = .spoken) -> String {
        let data = card(at: now)
        var said = GlucoseCard.accessibilityLabel(
            data, unit: look.unit, surface: .menubarTitle, config: look.config, words: words)
        // with this iPhone's clock behind the newest readings are left out, and one that is old would be called new: no value then
        if case .account(let trouble) = why.state, trouble.isClock {
            said = Words.title(trouble, source.kind) + ". " + Words.line(trouble, source.kind)
        }
        guard isFollowing, let name = spokenName else { return said }
        return "\(named ? name : Words.name(source.kind)): \(said)"
    }

    /// The followed person's name as a voice says it, in a shop too: never a surname. LibreLinkUp's and CareLink's accounts have both, a
    /// Sukrara has what they call themselves.
    var spokenName: String? {
        guard isFollowing, let name = glucose.name else { return nil }
        switch source.kind {
        case .libreLinkUp, .careLink:
            return glucose.firstName ?? name.split(separator: " ").first.map(String.init)
        case .sensor, .dexcomShare, .nightscout, .lanJuggluco, .sukrara, nil: return name
        }
    }
}
