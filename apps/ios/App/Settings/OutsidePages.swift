// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SwiftUI
import UIKit

/// Settings › Live Activity: what it is, how it comes back, and how it is turned off, which only iOS can.
struct LiveActivityView: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase
    @State private var isOn = ActivityAuthorizationInfo().areActivitiesEnabled

    var body: some View {
        List {
            Section {
                LabeledContent("Live Activity") { Text(isOn ? "On" : "Off") }
                Button("Open Settings") {
                    if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                }
            } footer: {
                Text("Turn it on or off under Live Activities. Alerts ring with or without it.")
            }
            Section {
                Text("Your glucose stays on the Lock Screen and in the Dynamic Island.")
                Text(
                    "It starts when you open Sukrara. iPhone ends it after 8 hours: open Sukrara again to have it back."
                )
                Text("Swiped away, it stays away for 8 hours.")
            }
        }
        .navigationTitle("Live Activity")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: phase) { isOn = ActivityAuthorizationInfo().areActivitiesEnabled }
    }
}

/// Settings › Widgets: no app can add its own, so the page says how.
struct WidgetsView: View {
    var body: some View {
        List {
            Section("Home Screen") {
                NumberedRow(number: 1, text: "Touch and hold an empty place on it")
                NumberedRow(number: 2, text: "Tap Edit, then Add Widget")
                NumberedRow(number: 3, text: "Look for Sukrara and choose a size")
            }
            Section {
                NumberedRow(number: 1, text: "Touch and hold it, then tap Customize")
                NumberedRow(number: 2, text: "Tap the place under the time")
                NumberedRow(number: 3, text: "Choose Sukrara")
            } header: {
                Text("Lock Screen")
            } footer: {
                Text("iPhone lets a widget change only now and then. An old value is crossed out, with its time.")
            }
        }
        .navigationTitle("Widgets")
        .navigationBarTitleDisplayMode(.inline)
    }
}
