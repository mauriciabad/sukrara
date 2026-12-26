// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraGraph
import SwiftUI

/// Settings › Sensor: the one this iPhone reads, a scan for the next, the way back to another phone, and its log.
struct SensorView: View {
    @Environment(AppModel.self) private var model
    @State private var scans: ChangeSourceFlow.Start?
    @State private var problem: Problem?

    private var isRead: Bool { model.source.kind == .sensor }
    private var isPaired: Bool { isRead && model.source.pairing == .paired }
    private var other: OtherSensorFamily? { isPaired ? model.source.otherSensor : nil }

    /// Another phone or app scanned it since, or most likely did: a scan here takes it back.
    private var isTaken: Bool { isPaired && [.sensorTaken, .sensorElsewhere].contains(model.why.state) }

    var body: some View {
        EveryMinute { _ in
            List {
                WornSensorSection()
                if !isRead, model.source.kind != nil { SensorLifeSection() }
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
                    if isTaken {
                        Text(verbatim: Words.noReadings(model.why.state, model.followed)).foregroundStyle(.secondary)
                    }
                    if isPaired, case .connecting(let link) = model.why.state {
                        Text(verbatim: Words.noReadings(model.why.state, model.followed)).foregroundStyle(.secondary)
                        if link.isLate { NavigationLink("What to Do", value: HomeRoute.sensor(.noAnswer)) }
                    }
                    if let other {
                        if case .otherSensor(let sensor) = model.why.state {
                            Text(verbatim: Words.title(sensor))
                            Text(verbatim: Words.line(sensor)).foregroundStyle(.secondary)
                            if case .isItYours = sensor.state {
                                Button(.sensors("Yes, Use It")) { model.isYours(true) }
                            }
                        }
                        if other.isReadAlong {
                            // the one that app is connected to now may be an old one, or somebody else's who used this iPhone
                            Button(.sensors("Look for Another \(other.name)")) { model.isYours(false) }
                        }
                        Button(.sensors("Set Up New Sensor")) { scans = .otherSensor(other) }
                        Button(.sensors("Scan a Libre 3 Instead")) { scans = .sensor }
                    } else {
                        Button(isTaken ? "Scan Again" : isPaired ? "Scan New Sensor" : "Scan Your Sensor") {
                            scans = .sensor
                        }
                        .greyed(.unless(isRead, "Choose “Sukrara reads your sensor” in Source first"))
                        Button(.sensors("Another Sensor")) { scans = .otherSensor(nil) }
                            .greyed(.unless(isRead, "Choose “Sukrara reads your sensor” in Source first"))
                    }
                }
                Section {
                    NavigationLink("Sensor End") { SensorEndView() }
                } footer: {
                    Text("Reminders before the end, and “Sensor ended” when its readings stop.")
                }
                if let other {
                    ForgetOtherSensorSection(family: other, problem: $problem)
                } else if isPaired {
                    BackToOtherPhoneSection(problem: $problem)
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
