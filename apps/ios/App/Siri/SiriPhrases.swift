// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents

#if ASKS_YES
    import SukraraIntents

    /// The questions' module: iOS finds its actions through the app.
    struct SukraraPhoneIntents: AppIntentsPackage {
        static var includedPackages: [any AppIntentsPackage.Type] { [SukraraIntentsPackage.self] }
    }
#endif

/// What can be said to Siri without setting anything up, and what the Shortcuts app, Spotlight and the Action button offer of
/// Sukrara's: ten at most. Apple wants the app's name in every phrase. Their Spanish: App/AppShortcuts.xcstrings.
struct SiriPhrases: AppShortcutsProvider {
    static let shortcutTileColor = ShortcutTileColor.navy

    static var appShortcuts: [AppShortcut] {
        #if ASKS_YES
            AppShortcut(
                intent: GlucoseNowIntent(),
                phrases: [
                    "What's my glucose in \(.applicationName)", "What's the glucose in \(.applicationName)",
                    "Glucose in \(.applicationName)", "Read my glucose in \(.applicationName)",
                    "How is my glucose in \(.applicationName)",
                ],
                shortTitle: LocalizedStringResource("Glucose now", table: "Assistants"), systemImageName: "drop.fill")
        #endif
        AppShortcut(
            intent: LogTreatmentIntent(),
            phrases: [
                "Log a treatment in \(.applicationName)", "Log \(\.$kind) in \(.applicationName)",
                "Log in \(.applicationName)", "Log insulin in \(.applicationName)",
                "Add a treatment in \(.applicationName)",
            ],
            shortTitle: LocalizedStringResource("Log a treatment", table: "Siri"), systemImageName: "plus")
        AppShortcut(
            intent: UndoLastIntent(),
            phrases: [
                "Undo the last treatment in \(.applicationName)", "Undo in \(.applicationName)",
            ],
            shortTitle: LocalizedStringResource("Undo the last treatment", table: "Siri"),
            systemImageName: "arrow.uturn.backward")
        #if ASKS_YES
            AppShortcut(
                intent: GlucosePeriodIntent(),
                phrases: [
                    "My time in range in \(.applicationName)", "Glucose \(\.$period) in \(.applicationName)",
                    "My glucose \(\.$period) in \(.applicationName)",
                ],
                shortTitle: LocalizedStringResource("Glucose over a period", table: "Assistants"),
                systemImageName: "chart.bar.fill")
            AppShortcut(
                intent: LastTreatmentsIntent(),
                phrases: [
                    "Last treatments in \(.applicationName)", "What did I log in \(.applicationName)",
                    "My last insulin in \(.applicationName)",
                ],
                shortTitle: LocalizedStringResource("Last treatments", table: "Assistants"),
                systemImageName: "list.bullet")
        #endif
        #if PENS_YES
            AppShortcut(
                intent: ReadPenIntent(),
                phrases: ["Read my insulin pen in \(.applicationName)", "Read my pen in \(.applicationName)"],
                shortTitle: LocalizedStringResource("Read Insulin Pen", table: "PenControl"),
                systemImageName: "syringe.fill")
        #endif
    }
}
