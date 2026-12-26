// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import SwiftUI

/// Settings › Siri and Controls: what can be said, where the controls are added (only the person can), and what a locked iPhone does.
struct SiriPage: View {
    var body: some View {
        List {
            #if ASKS_YES
                Section {
                    Phrase(.siri("“What's my glucose in Sukrara?”"), .siri("The value, its trend and how old it is."))
                    Phrase(
                        .siri("“Glucose last night in Sukrara”"),
                        .siri(
                            "The average, the time in range and the lows. Also today, yesterday, or the last 7, 14, 30 or 90 days."
                        ))
                    Phrase(
                        .siri("“Last treatments in Sukrara”"),
                        .siri("The insulin and carbs of the last 24 hours, with their totals."))
                } header: {
                    Text(.siri("Ask Siri"))
                }
            #endif
            Section {
                Phrase(
                    .siri("“Log carbs in Sukrara”"),
                    .siri(
                        "Or rapid insulin, or long-acting insulin. Siri asks how much, and saves it once you say yes."))
                Phrase(.siri("“Undo in Sukrara”"), .siri("Takes back what was last logged without opening Sukrara."))
                #if PENS_YES
                    Phrase(.siri("“Read my pen in Sukrara”"), .siri("Opens Sukrara and scans your NovoPen."))
                #endif
            } header: {
                Text(.siri("Log with Siri"))
            }
            Section {
                Phrase(
                    .siri("Log carbs or insulin"),
                    .siri("Touch and hold the alert, tap Log Carbs or Log Rapid Insulin, and type the amount."))
            } header: {
                Text(.siri("On an Alert"))
            }
            Section {
                Control(LocalizedStringResource("Read Glucose Aloud", table: "Controls"), "speaker.wave.2.fill")
                Control(LocalizedStringResource("Add Treatment", table: "Controls"), "plus")
                #if PENS_YES
                    Control(LocalizedStringResource("Read Insulin Pen", table: "PenControl"), "syringe.fill")
                #endif
                Place(.siri("Control Center"), .siri("Open it, touch and hold an empty place, then tap Add a Control."))
                Place(
                    .siri("Lock Screen"),
                    .siri("Touch and hold it, tap Customize, then one of the two buttons at the bottom."))
                Place(
                    .siri("Action button"),
                    .siri("In iPhone's Settings, under Action Button, choose Controls or Shortcut."))
            } header: {
                Text(.siri("Controls"))
            } footer: {
                Text(.siri("Look for Sukrara there."))
            }
            Section {
                #if ASKS_YES
                    Locked(.siri("Ask for your glucose now"), asks: false)
                #endif
                Locked(.siri("Read Glucose Aloud"), asks: false)
                Locked(.siri("Log, by Siri or on an alert"), asks: false)
                Locked(.siri("Undo"), asks: true)
                #if ASKS_YES
                    Locked(.siri("Ask for past glucose or treatments"), asks: true)
                #endif
                #if PENS_YES
                    Locked(.siri("Add Treatment and Read Insulin Pen, which open Sukrara"), asks: true)
                #else
                    Locked(.siri("Add Treatment, which opens Sukrara"), asks: true)
                #endif
            } header: {
                Text(.siri("With the iPhone Locked"))
            } footer: {
                Text(.siri("Whether Siri answers a locked iPhone is chosen in iPhone's Settings, under Siri."))
            }
            Section { ShortcutsLink().frame(maxWidth: .infinity).listRowBackground(Color.clear) }
        }
        .navigationTitle(Text(.siri("Siri and Controls")))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// What is said or done, and what comes of it.
private struct Phrase: View {
    let title: LocalizedStringResource
    let line: LocalizedStringResource
    init(_ title: LocalizedStringResource, _ line: LocalizedStringResource) { (self.title, self.line) = (title, line) }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
            Text(line).font(.subheadline).foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}

private typealias Place = Phrase

/// A control as iOS's gallery shows it.
private struct Control: View {
    let title: LocalizedStringResource
    let symbol: String
    init(_ title: LocalizedStringResource, _ symbol: String) { (self.title, self.symbol) = (title, symbol) }

    var body: some View {
        Label {
            Text(title)
        } icon: {
            Image(systemName: symbol).foregroundStyle(.tint)
        }
    }
}

private struct Locked: View {
    let what: LocalizedStringResource
    let asks: Bool
    init(_ what: LocalizedStringResource, asks: Bool) { (self.what, self.asks) = (what, asks) }

    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(what)
                Text(asks ? .siri("Asks for Face ID or the code") : .siri("Works without unlocking"))
                    .font(.subheadline).foregroundStyle(.secondary)
            }
        } icon: {
            Image(systemName: asks ? "lock.fill" : "lock.open.fill").foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}
