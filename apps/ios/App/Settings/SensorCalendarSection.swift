// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraGraph
import SwiftUI
import UIKit

/// Settings › Sensor › Sensor End › Calendar.
struct SensorCalendarSection: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var isAsking = false
    @State private var hasFailed = false

    var body: some View {
        if let calendar = model.doors.history.sensorCalendar {
            Section {
                Toggle(isOn: Binding(get: { calendar.isOn || isAsking }, set: { turn(calendar, on: $0) })) {
                    Text(.history("Add Sensor End to Calendar"))
                    if let event = calendar.event {
                        Text(
                            .history(
                                "In your calendar: \(event.formatted(.dateTime.weekday().day().month().hour().minute()))"
                            ))
                    }
                }
                .greyed(why(calendar))
                .task { calendar.look() }
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                    calendar.look()
                }
                .sensoryFeedback(.success, trigger: calendar.event) { $0 == nil && $1 != nil }
                .alert(Text(.history("Couldn't add the event")), isPresented: $hasFailed) {
                    Button("OK") {}
                } message: {
                    Text(.history("Is there a calendar on this iPhone? Turn it on again to try once more."))
                }
                // Sukrara can't take it out again: the way to it
                if let event = calendar.event,
                    let day = URL(string: "calshow:\(Int(event.timeIntervalSinceReferenceDate))")
                {
                    Button {
                        openURL(day)
                    } label: {
                        Text(.history("Show in Calendar"))
                    }
                }
            } header: {
                Text(.history("Calendar"))
            } footer: {
                Text(
                    .history(
                        "One event for each sensor of yours, in the calendar iPhone uses for new events. Sukrara can only add: it doesn't see your calendar and can't delete there. If you change a sensor before its time, delete its event yourself."
                    ))
            }
        }
    }

    private func why(_ calendar: SensorCalendar) -> Greyed? {
        if model.isFollowing {
            return .unless(false, .history("Only for a sensor of your own"))
        }
        return .unless(
            calendar.access != .refused,
            .history("Needs the calendar allowed for Sukrara"),
            fix: .init(label: "Open Settings") {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            })
    }

    private func turn(_ calendar: SensorCalendar, on: Bool) {
        // the switch stays where it was put while iOS asks
        isAsking = on
        Task {
            let isDone = await calendar.turn(on: on)
            isAsking = false
            hasFailed = !isDone && calendar.access == .allowed
        }
    }
}
