// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraGraph
import SwiftUI

/// Settings › Sensor: the one this iPhone reads, a scan for the next, the way back to another phone, and its log.
struct SensorView: View {
    @Environment(AppModel.self) private var model
    @State private var scans: ChangeSourceFlow.Start?
    @State private var isForgetting = false
    @State private var problem: Problem?

    private var isRead: Bool { model.source.kind == .sensor }
    private var isPaired: Bool { isRead && model.source.pairing == .paired }

    /// Another phone or app scanned it since: a scan here takes it back.
    private var isTaken: Bool { isPaired && model.why.state == .sensorTaken }

    var body: some View {
        EveryMinute { _ in
            List {
                Section {
                    if isPaired {
                        if let sensor = model.sensor {
                            LabeledContent("Started") { date(sensor.start) }
                            LabeledContent(sensor.endedAt == nil ? "Ends" : "Ended") {
                                date(sensor.endedAt ?? sensor.end)
                            }
                        } else {
                            Text("Its days show once it has answered.").foregroundStyle(.secondary)
                        }
                    }
                    if isTaken { Text("Another phone or app reads the sensor").foregroundStyle(.secondary) }
                    Button(isTaken ? "Scan Again" : isPaired ? "Scan New Sensor" : "Scan Your Sensor") { scans = .sensor }
                        .greyed(.unless(isRead, "Choose “Sukrara reads your sensor” in Source first"))
                } footer: {
                    if isPaired, model.sensor?.endedAt == nil {
                        Text(
                            "Sukrara reminds you 3 days and 1 day before the end and on the day itself, and tells you when it has ended."
                        )
                    }
                }
                if isPaired {
                    Section {
                        Button("Forget This Sensor", role: .destructive) { isForgetting = true }
                            .confirmationDialog(
                                "Forget this sensor?", isPresented: $isForgetting, titleVisibility: .visible
                            ) {
                                Button("Forget", role: .destructive) { Task { problem = await model.forgetSensor() } }
                                Button("Cancel", role: .cancel) {}
                            } message: {
                                Text(
                                    "The sensor goes on, for whoever scans it next. This iPhone gets no readings and rings no alerts until you scan a sensor or choose another source. The readings stay."
                                )
                            }
                    } header: {
                        Text("Back to Your Other Phone")
                    } footer: {
                        Text(
                            "Scan the sensor with your other phone, signed in to the same LibreView account: Sukrara or the Libre app reads it there from then on. Then forget it here, or this iPhone rings No Readings."
                        )
                    }
                }
                Section { NavigationLink("Sensor Log") { SensorLogPage() } }
            }
        }
        .navigationTitle("Sensor")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $scans) { ChangeSourceFlow(start: $0) }
        .problemAlert($problem)
    }

    private func date(_ t: TimeInterval) -> Text {
        Text(Date(timeIntervalSince1970: t), format: .dateTime.weekday().day().month().hour().minute())
    }
}
