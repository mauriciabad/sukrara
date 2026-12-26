// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// An alert of nothing, to hear it as it would come. Until it does it can be taken back.
struct TryAlertSection: View {
    let kind: AlertKind
    /// It rings like an alarm, where iOS lets it.
    let isAlarm: Bool
    /// As the page has them, kept or not yet.
    let rules: AlertSettings
    @Environment(AppModel.self) private var model
    @State private var due: Date?

    var body: some View {
        let isSilent = rules.soundPack(for: kind) == "none"
        Section {
            if let due {
                LabeledContent(isAlarm && !isSilent ? "Rings In" : "Comes In") {
                    Text(timerInterval: Date.now...max(due, .now)).monospacedDigit()
                }
                Button("Cancel") {
                    self.due = nil
                    model.stopTryingAlert()
                }
            } else {
                Button(isAlarm ? "Try an Alarm in 10 Seconds" : "Try It in 10 Seconds") {
                    due = .now.addingTimeInterval(10)
                    Task { await model.tryAlert(kind, isAlarm: isAlarm, by: rules) }
                }
            }
        } footer: {
            if isSilent, kind == .veryLow {
                Text("A very low makes no sound now, by day or at night: you only see it.").foregroundStyle(.low)
            } else if isSilent {
                Text("Lock your iPhone and wait: you only see it.")
            } else if !isAlarm, WatchPaired.shared.isPaired == true {
                Text(.watch("Lock your iPhone and wait. With your watch on, it comes only there."))
            } else if !isAlarm {
                Text("Lock your iPhone and wait: it sounds as loud as the real one.")
            } else if model.phone.alarms == .allowed {
                Text("Turn on silent mode, lock your iPhone and wait: it rings until you stop it.")
            } else {
                Text("Without alarms allowed it comes as a notification, which silent mode keeps quiet.")
            }
        }
        .task(id: due) {
            guard let due else { return }
            try? await Task.sleep(for: .seconds(max(0, due.timeIntervalSinceNow)))
            if !Task.isCancelled { self.due = nil }
        }
    }
}
