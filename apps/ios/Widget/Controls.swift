// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import SwiftUI
import WidgetKit

// For Control Center, the bottom of the Lock Screen and the Action button. None shows a glucose value: iOS doesn't draw a
// control again by itself, and an old value would look like now's.

struct ReadAloudControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "app.mauri.sukrara.control.aloud") {
            ControlWidgetButton(action: ReadAloudIntent()) {
                Label {
                    Text("Read Glucose Aloud", tableName: "Controls")
                } icon: {
                    Image(systemName: "speaker.wave.2.fill")
                }
            }
        }
        .displayName(LocalizedStringResource("Read Glucose Aloud", table: "Controls"))
        .description(LocalizedStringResource("Says your glucose, its trend and how old it is.", table: "Controls"))
    }
}

struct AddTreatmentControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "app.mauri.sukrara.control.treatment") {
            ControlWidgetButton(action: AddTreatmentIntent()) {
                Label {
                    Text("Add Treatment", tableName: "Controls")
                } icon: {
                    Image(systemName: "plus")
                }
            }
        }
        .displayName(LocalizedStringResource("Add Treatment", table: "Controls"))
        .description(LocalizedStringResource("Opens Sukrara where insulin and carbs are typed.", table: "Controls"))
    }
}
