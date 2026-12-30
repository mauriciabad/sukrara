// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph

extension AppModel {
    /// THE glucose sentence with its age, and whose it is: what the control *Read Glucose Aloud* says.
    var spokenGlucose: String { spokenGlucose(named: true) }

    /// `named` false: a locked iPhone whose Lock Screen has no name doesn't say another person's; that it isn't yours, always.
    func spokenGlucose(named: Bool, _ words: CardWords = .spoken) -> String {
        let data = card(at: now)
        var said = GlucoseCard.accessibilityLabel(
            data, unit: look.unit, surface: .menubarTitle, config: look.config, words: words)
        // with this iPhone's clock behind the newest readings are left out, and one that is old would be called new: no value then
        if case .account(let trouble) = why.state, trouble.isClock {
            said = Words.title(trouble, source.kind) + ". " + Words.line(trouble, source.kind)
        }
        return AssistantAnswer.who(whose(named: named), words).map { "\($0): \(said)" } ?? said
    }

    /// Another person's glucose is never said as if it were yours: their name, or that it is the person's you follow. A name that is an
    /// address (someone's email) isn't told.
    func whose(named: Bool) -> AssistantFacts.Whose? {
        guard isFollowing else { return nil }
        guard named, let name = spokenName, !AssistantAnswer.hasAddress(name) else { return .unnamed }
        return .person(name)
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
