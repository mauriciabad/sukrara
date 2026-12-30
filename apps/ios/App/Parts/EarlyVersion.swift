// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// A stored LibreView account can let the first scan take a running sensor immediately.
struct EarlyVersionSection: View {
    let readsSensor: Bool

    var body: some View {
        Section {
            if readsSensor {
                Label(
                    "While Sukrara reads your sensor, the Libre app gets no readings and gives no alarms.",
                    systemImage: "sensor.tag.radiowaves.forward")
            }
            Label(
                "We haven't tested a whole night with the iPhone locked. Keep a second alarm that works independently of Sukrara.",
                systemImage: "moon")
            Label(
                "After every update, no alarms will ring until you open Sukrara. In TestFlight, open Sukrara and turn off Automatic Updates under App Information.",
                systemImage: "arrow.triangle.2.circlepath")
            Label(
                "Each TestFlight build stops working 90 days after upload. Check the expiry date in TestFlight.",
                systemImage: "calendar")
        } header: {
            Text("Before You Test")
        }
        .font(.subheadline)
    }
}
