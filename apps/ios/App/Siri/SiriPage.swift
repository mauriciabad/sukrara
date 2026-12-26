// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import SwiftUI

/// Settings › Siri and Controls: what can be said, where the controls are added (only the person can), and what a locked iPhone does.
struct SiriPage: View {
    var body: some View {
        List {
            Section {
                Phrase("“What's my glucose in Sukrara?”", "Siri says it, with its trend and how old it is.")
                Phrase("“Log in Sukrara”", "Siri asks what you took. Say, for example: 18 long-acting and 4 rapid.")
                Phrase("“Undo in Sukrara”", "Takes back what was last logged without opening Sukrara.")
            } header: {
                Text("Say to Siri", tableName: "Siri")
            } footer: {
                Text(
                    "Siri always asks before it saves. Apple's Siri hears you; this iPhone works out the amounts.",
                    tableName: "Siri")
            }
            Section {
                Phrase(
                    "Log carbs or insulin",
                    "Touch and hold the alert, tap Log Carbs or Log Rapid Insulin, and type the amount.")
            } header: {
                Text("On an Alert", tableName: "Siri")
            }
            Section {
                Control("Read Glucose Aloud", "speaker.wave.2.fill")
                Control("Add Treatment", "plus")
                Place("Control Center", "Open it, touch and hold an empty place, then tap Add a Control.")
                Place("Lock Screen", "Touch and hold it, tap Customize, then one of the two buttons at the bottom.")
                Place("Action button", "In iPhone's Settings, under Action Button, choose Controls or Shortcut.")
            } header: {
                Text("Controls", tableName: "Siri")
            } footer: {
                Text("Look for Sukrara there.", tableName: "Siri")
            }
            Section {
                Locked("Glucose now, aloud or by Siri", asks: false)
                Locked("Log and undo, by Siri or on an alert", asks: false)
                Locked("Add Treatment, which opens Sukrara", asks: true)
                Locked("Earlier glucose and treatments, by Siri", asks: true)
            } header: {
                Text("With the iPhone Locked", tableName: "Siri")
            } footer: {
                Text(
                    "Whether Siri answers a locked iPhone is chosen in iPhone's Settings, under Siri.",
                    tableName: "Siri")
            }
            Section { ShortcutsLink().frame(maxWidth: .infinity).listRowBackground(Color.clear) }
        }
        .navigationTitle(Text("Siri and Controls", tableName: "Siri"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// What is said or done, and what comes of it.
private struct Phrase: View {
    let title: LocalizedStringKey
    let line: LocalizedStringKey
    init(_ title: LocalizedStringKey, _ line: LocalizedStringKey) { (self.title, self.line) = (title, line) }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title, tableName: "Siri")
            Text(line, tableName: "Siri").font(.subheadline).foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}

private typealias Place = Phrase

/// A control as iOS's gallery shows it.
private struct Control: View {
    let title: LocalizedStringKey
    let symbol: String
    init(_ title: LocalizedStringKey, _ symbol: String) { (self.title, self.symbol) = (title, symbol) }

    var body: some View {
        Label {
            Text(title, tableName: "Controls")
        } icon: {
            Image(systemName: symbol).foregroundStyle(.tint)
        }
    }
}

private struct Locked: View {
    let what: LocalizedStringKey
    let asks: Bool
    init(_ what: LocalizedStringKey, asks: Bool) { (self.what, self.asks) = (what, asks) }

    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(what, tableName: "Siri")
                Text(asks ? "Asks for Face ID or the code" : "Works without unlocking", tableName: "Siri")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
        } icon: {
            Image(systemName: asks ? "lock.fill" : "lock.open.fill").foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}
