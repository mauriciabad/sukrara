// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// What the page of the upload to LibreView shows in which state: only a choice, everything is Android's uploader's.

/// What only the person can put right; until then nothing goes up, so the page says it first.
nonisolated enum UploadNeed: Equatable, Sendable {
    /// On, and no account; LibreView no longer takes the password.
    case signIn, signInAgain
    /// Another device uploads for the account.
    case takeOver
}

/// Why this iPhone has nothing that could go up.
nonisolated enum UploadLock: Equatable, Sendable {
    /// The glucose is somebody else's.
    case theirs
    /// The Libre app has the sensor, and sends its glucose itself.
    case libreApp
    /// Your other phone, an account or a site gives the glucose, or nothing was chosen yet.
    case otherSource
    /// It should read a sensor and has none.
    case noSensor
}

nonisolated extension LibreViewFacts {
    var need: UploadNeed? {
        switch state {
        case .signIn: .signIn
        case .signInAgain: .signInAgain
        case .otherDevice: .takeOver
        case .off, .waiting, .sent, .behind, .failing: nil
        }
    }

    /// Since when *Send Earlier Glucose* would send; nil = nothing waits for it, or something else has to be done first.
    var offer: Date? {
        switch state {
        case .waiting, .sent, .behind, .failing: earlier
        case .off, .signIn, .signInAgain, .otherDevice: nil
        }
    }

    /// nil = this iPhone reads a sensor of its own person.
    func lock(_ source: SourceFacts) -> UploadLock? {
        if readsSensor { return nil }
        if source.person == .theirs { return .theirs }
        return switch source.kind {
        case .sensor: .noSensor
        case .libreLinkUp: .libreApp
        case .sukrara, .dexcomShare, .careLink, .nightscout, nil: .otherSource
        }
    }
}
