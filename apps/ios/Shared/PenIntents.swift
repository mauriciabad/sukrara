// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if PENS_YES
    import AppIntents

    // *Read Insulin Pen* from a control, the Action button or a shortcut. In both targets: the widgets' names it, and iOS runs it in the app.

    /// Who does it: the app sets it at its start.
    @MainActor enum PenControlDoor {
        static var read: () -> Void = {}
    }

    /// Opens Sukrara with iOS's scan sheet up. A locked iPhone asks for Face ID or the code first.
    struct ReadPenIntent: AppIntent {
        static let title = LocalizedStringResource("Read Insulin Pen", table: "PenControl")
        static let description = IntentDescription(
            LocalizedStringResource("Opens Sukrara and scans your NovoPen.", table: "PenControl"))
        static let supportedModes: IntentModes = .foreground(.immediate)

        @MainActor func perform() async throws -> some IntentResult {
            PenControlDoor.read()
            return .result()
        }
    }

    /// The same for a control, whose button opens an app only through this kind.
    struct OpenPenIntent: OpenIntent {
        static let title = LocalizedStringResource("Read Insulin Pen", table: "PenControl")
        static let isDiscoverable = false

        @Parameter(title: LocalizedStringResource("Page", table: "PenControl"), default: .pen)
        var target: PenPageToOpen

        @MainActor func perform() async throws -> some IntentResult {
            PenControlDoor.read()
            return .result()
        }
    }

    enum PenPageToOpen: String, AppEnum {
        case pen

        static let typeDisplayRepresentation = TypeDisplayRepresentation(
            name: LocalizedStringResource("Page", table: "PenControl"))
        static let caseDisplayRepresentations: [PenPageToOpen: DisplayRepresentation] = [
            .pen: DisplayRepresentation(title: LocalizedStringResource("Read Insulin Pen", table: "PenControl"))
        ]
    }
#endif
