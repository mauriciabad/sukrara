// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import Foundation

// What the controls do (Widget/Controls.swift). In both targets: the widgets' names them, and iOS runs them in the app.

/// Who does it: the app sets it at its start.
@MainActor enum ControlDoor {
    static var readAloud: () async throws -> Void = {}
    static var addTreatment: () -> Void = {}
}

/// Says the glucose with its age; pressed again while it speaks, it stops. *What's my glucose?* is asked of Siri
/// instead, once that is on (SUKRARA_ASKS): there Siri speaks.
struct ReadAloudIntent: AudioPlaybackIntent {
    static let title = LocalizedStringResource("Read Glucose Aloud", table: "Controls")
    static let description = IntentDescription(
        LocalizedStringResource("Says your glucose, its trend and how old it is.", table: "Controls"))
    /// The value is on the Lock Screen too: whoever can press this can read it there.
    static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed

    @MainActor func perform() async throws -> some IntentResult {
        try await ControlDoor.readAloud()
        return .result()
    }
}

/// Opens Sukrara at *Add Treatment*: a locked iPhone asks for Face ID or the code first.
struct AddTreatmentIntent: OpenIntent {
    static let title = LocalizedStringResource("Add Treatment", table: "Controls")
    static let description = IntentDescription(
        LocalizedStringResource("Opens Sukrara where insulin and carbs are typed.", table: "Controls"))
    /// *Log Treatment* asks for it without opening Sukrara: in Shortcuts this one would only be in its way.
    static let isDiscoverable = false

    @Parameter(title: LocalizedStringResource("Page", table: "Controls"), default: .treatment)
    var target: ControlPage

    @MainActor func perform() async throws -> some IntentResult {
        ControlDoor.addTreatment()
        return .result()
    }
}

/// The pages a control opens: `OpenIntent` wants one.
enum ControlPage: String, AppEnum {
    case treatment

    static let typeDisplayRepresentation = TypeDisplayRepresentation(
        name: LocalizedStringResource("Page", table: "Controls"))
    static let caseDisplayRepresentations: [ControlPage: DisplayRepresentation] = [
        .treatment: DisplayRepresentation(title: LocalizedStringResource("Add Treatment", table: "Controls"))
    ]
}
