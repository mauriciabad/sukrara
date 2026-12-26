// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

// Its part of the door, for the screens `model.doors.pump`: the states they show are stored in `PumpDoor`, what a person can do is a function of
// `PumpAsks`. Its words: `Text(.pump("…"))`, `String(localized: .pump("…"))`, English and Spanish in Texts/Pump.xcstrings.

/// The pump's pages and alerts: what the screens see.
@Observable
final class PumpDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any PumpAsks)?
    /// The infusion set, its reminders and the pump's clock; nil = nobody knows any.
    var care: PumpCare?
    /// Home opens it: a card's button, or a notification about the pump that was tapped.
    var opens: PumpPage?
    /// The first start asks for the pump: its page stays while it is answered.
    var isAskedInStart = false

    #if DEBUG
        /// The states of a made-up scene (`-scene pump`).
        func show(_ scene: DebugScene) { care = ScriptedPump.care() }
    #endif
}

/// A page about the pump that home opens.
nonisolated enum PumpPage: Hashable, Sendable {
    case pump, set, rings, choose
}

/// What a person can ask of it: all of it is `PumpCare`'s.
protocol PumpAsks: AnyObject {}

extension AppModel {
    var pumpCare: PumpCare? { doors.pump.care }

    func opens(pump about: PumpNotices.Subject) {
        // a file that is being imported steps aside, as for every notification
        fileDesk?.stepAside()
        doors.pump.opens = about == .clock ? .pump : .set
    }

    /// A set change, new or again as it was meant (`old`).
    func log(set entry: Treatment, instead old: Treatment? = nil) async -> Problem? {
        if let old { return await edit(old, to: entry) }
        if case .failure(let failure) = await add([entry]) { return failure.problem }
        return nil
    }

    /// What an answer of `pumpCare` says to the person.
    func settingProblem(_ answer: Answer) -> Problem? { problem(.settings, answer) }
}

nonisolated extension LocalizedStringResource {
    static func pump(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Pump")
    }
}
