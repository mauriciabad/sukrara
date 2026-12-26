// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// *Sensor Ended* in Settings › Alerts (`alerts.sensorEnded`, SPEC §10), under *No Readings*, which is quiet from a sensor's end on. Only on
/// an iPhone that doesn't read the sensor itself: the one that does has Settings › Sensor › Sensor End.
struct SensorEndedSection: View {
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model
    /// Nothing else tells then that the readings stopped: asked first, and shown as picked meanwhile.
    @State private var asks = false

    var body: some View {
        if let kind = model.source.kind, kind != .sensor {
            Section {
                Toggle(
                    isOn: Binding {
                        draft.rules.sensorEnded && !asks
                    } set: { on in
                        if on { draft.rules.sensorEnded = true } else { asks = true }
                    }
                ) {
                    Text(.history("Sensor Ended"))
                    if draft.rules[.noData].on {
                        Text(.history("When its readings stop after its end. Sounds like No Readings."))
                    } else {
                        Text(.history("When its readings stop after its end. No sound while No Readings is off."))
                    }
                }
                .greyed(.unless(draft.rules.on, "Needs Alerts on"))
                .confirmationDialog(
                    Text(.history("Turn off Sensor Ended?")), isPresented: $asks, titleVisibility: .visible
                ) {
                    Button(.history("Turn Off"), role: .destructive) { draft.rules.sensorEnded = false }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(
                        .history(
                            "Nothing will tell you when readings stop after the sensor's end. No Readings is already quiet by then."
                        ))
                }
            }
        }
    }
}
