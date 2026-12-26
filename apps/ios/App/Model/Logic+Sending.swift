// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.sending`: the states they show are stored in `SendingDoor`, what a person can do is a function of
// `SendingAsks`. Its words: `Text(.sending("…"))`, `String(localized: .sending("…"))`, English and Spanish in Texts/Sending.xcstrings.

/// Sending to LibreView, Nightscout and Tidepool: what the screens see.
@Observable
final class SendingDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SendingAsks)?
    /// Nightscout and Tidepool; LibreView's is `AppModel.libreView`.
    var facts = UploadsFacts()
    /// Home's words about the uploads that were read; not a setting.
    var hidden = UploadNote.Hidden(rawValue: UserDefaults.standard.string(forKey: hiddenKey) ?? "") {
        didSet { UserDefaults.standard.set(hidden.rawValue, forKey: Self.hiddenKey) }
    }
    private static let hiddenKey = "homeUploadsHidden"
    /// Home opens its page: its card's button.
    var opens: UploadPlace?

    #if DEBUG
        @ObservationIgnored private var script: ScriptedUploads?

        /// The states of a made-up scene (`-scene low`); `-uploads beside` says which.
        func show(_ scene: DebugScene) { show(UploadExample.atLaunch) }

        func show(_ example: UploadExample) {
            let script = ScriptedUploads(self, example)
            (self.script, hub) = (script, script)
        }
    #endif
}

/// What a person can ask of it.
protocol SendingAsks: AnyObject {
    var uploads: any Uploads { get }
}

nonisolated extension LocalizedStringResource {
    static func sending(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Sending")
    }
}
