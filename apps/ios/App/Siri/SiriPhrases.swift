// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents

/// What can be said to Siri without setting anything up, and what the Shortcuts app, Spotlight and the Action button offer of
/// Sukrara's. Apple wants the app's name in every phrase. Their Spanish: App/AppShortcuts.xcstrings.
struct SiriPhrases: AppShortcutsProvider {
    static let shortcutTileColor = ShortcutTileColor.navy

    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: LogTreatmentIntent(),
            phrases: [
                "Log a treatment in \(.applicationName)", "Log in \(.applicationName)",
                "Log insulin in \(.applicationName)",
                "Log carbs in \(.applicationName)", "Add a treatment in \(.applicationName)",
            ],
            shortTitle: LocalizedStringResource("Log a treatment", table: "Siri"), systemImageName: "plus")
        AppShortcut(
            intent: UndoLastIntent(),
            phrases: [
                "Undo the last treatment in \(.applicationName)", "Undo in \(.applicationName)",
            ],
            shortTitle: LocalizedStringResource("Undo the last treatment", table: "Siri"),
            systemImageName: "arrow.uturn.backward")
    }
}
