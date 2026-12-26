// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import UIKit

/// *Another Sensor*: the ones of other brands that this iPhone can read, and those it can't, with the way that is left.
struct OtherSensorsPage: View {
    let chosen: (OtherSensorFamily) -> Void
    @Environment(AppModel.self) private var model

    var body: some View {
        StartPage(title: Text(.sensors("Which sensor?"))) {
            Section {
                ForEach(OtherSensorFamily.readHere) { family in
                    Button {
                        chosen(family)
                    } label: {
                        row(family)
                    }
                    .tint(.primary)
                    .greyed(
                        .unless(OtherSensorFamily.isInThisBuild, .sensors("This build of Sukrara can't read it")))
                }
            } footer: {
                Text(
                    .sensors(
                        "Untested: nobody has read one of these with Sukrara yet. It reads them by what is published about them."
                    ))
            }
            Section(.sensors("Not Read by This iPhone")) {
                indirect(
                    "Dexcom G6 / ONE", .dexcomG6,
                    .sensors("Its glucose comes through Dexcom Share (not the ONE's), or a Nightscout site"))
                indirect(
                    OtherSensorFamily.smartGuide.name, .smartguide,
                    .sensors("Its glucose comes through a Nightscout site"))
                indirect("AiDEX X / LinX", .linx, .sensors("Its glucose comes through a Nightscout site"))
            }
        } buttons: {
            EmptyView()
        }
    }

    private func row(_ family: OtherSensorFamily) -> some View {
        HStack(spacing: 14) {
            SensorDrawing(look: family.look, side: 44).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: family.name)
                Text(family.isReadAlong ? .sensors("Beside the Dexcom app") : .sensors("Instead of the SmartGuide app"))
                    .font(.subheadline).foregroundStyle(.secondary)
                if !family.isTried { NotTriedMark() }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                .accessibilityHidden(true)
        }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }

    private func indirect(_ name: String, _ look: SensorLook, _ way: LocalizedStringResource) -> some View {
        HStack(spacing: 14) {
            SensorDrawing(look: look, side: 44).accessibilityHidden(true)
            Text(verbatim: name).frame(maxWidth: .infinity, alignment: .leading)
        }
        .greyedRow(Greyed(reason: way), says: way)
    }
}

/// Red, with a flask, wherever a sensor is chosen that nobody has read with Sukrara.
struct NotTriedMark: View {
    var body: some View {
        Label {
            Text(.sensors("Untested"))
        } icon: {
            Image(systemName: "flask.fill")
        }
        .font(.subheadline.weight(.medium))
        .foregroundStyle(.red)
        .labelStyle(.titleAndIcon)
    }
}

/// What the person does before Sukrara looks for it, and that nobody has tried it.
struct SetUpOtherSensorPage: View {
    let family: OtherSensorFamily
    let done: () -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
    @State private var problem: Problem?
    /// The warning is read before the button works.
    @State private var left = 10

    private var takesOver: Bool { model.source.readsSensor && model.source.pairing == .paired }

    var body: some View {
        StartPage(title: Text(.sensors("Set up \(family.name)"))) {
            Section {
                HStack(spacing: 14) {
                    SensorDrawing(look: family.look, side: 72).accessibilityHidden(true)
                    Text(
                        family.isReadAlong
                            ? .sensors(
                                "The Dexcom app opens the sensor, and Sukrara listens beside it. It sends the sensor nothing."
                            )
                            : .sensors("The sensor sends to one phone or app at a time: from here on to Sukrara.")
                    )
                }
            }
            Section(.sensors("First")) {
                ForEach(Array(steps.enumerated()), id: \.offset) { index, step in
                    NumberedRow(number: index + 1, text: step)
                }
            }
            if !family.isTried {
                Section {
                    VStack(alignment: .leading, spacing: 6) {
                        NotTriedMark()
                        Text(
                            .sensors(
                                "Nobody has read a real \(family.name) with Sukrara yet. It may not connect, and readings may be missing or wrong. Keep its own app or a meter at hand, and check every value before you act on it."
                            ))
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            if takesOver {
                Section {
                    Text(
                        .sensors(
                            "The sensor this iPhone reads now is let go. Its readings stay, and Sukrara can scan or set it up again."
                        )
                    )
                    .foregroundStyle(.secondary)
                }
            }
        } buttons: {
            Button(role: family.isTried ? nil : .destructive, action: start) {
                MainLabel(
                    title: isReady ? "Use It Anyway" : "Use It Anyway (\(left))", table: "Sensors",
                    isWorking: work.isRunning)
            }
            .mainButton()
            .tint(family.isTried ? .accentColor : .red)
            .greyed(.unless(isReady, .sensors("First read what is untested")))
        }
        .task {
            while !isReady {
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
                left -= 1
            }
        }
        .problemAlert($problem)
        .ends(work)
    }

    private var isReady: Bool { family.isTried || left <= 0 }

    private var steps: [LocalizedStringResource] {
        if family.isReadAlong {
            return [
                .sensors("Start the sensor in the Dexcom app on this iPhone, as always"),
                .sensors("Leave that app installed and running: without it the sensor says nothing to Sukrara"),
                .sensors("Both apps ring from then on: decide which one shall"),
            ]
        }
        return [
            .sensors("Remove the sensor in the SmartGuide app, or delete that app"),
            .sensors("Have the cap at hand: iOS will ask for the six digits printed on it"),
            .sensors("Keep Sukrara open and the iPhone near the sensor"),
        ]
    }

    private func start() {
        work.run {
            await model.pair(family)
        } then: {
            problem = $0
            if $0 == nil { done() }
        }
    }
}

/// What a person can do about it, on home and in Settings › Sensor.
struct OtherSensorButtons: View {
    let sensor: OtherSensor
    let setUp: () -> Void
    @Environment(AppModel.self) private var model

    static func has(_ sensor: OtherSensor) -> Bool {
        if case .isItYours = sensor.state { true } else { sensor.state.needsSetUp }
    }

    var body: some View {
        if case .isItYours = sensor.state {
            Button {
                model.isYours(true)
            } label: {
                Text(.sensors("Yes, Use It")).frame(maxWidth: .infinity)
            }
            .blockButton(.accentColor)
            Button {
                model.isYours(false)
            } label: {
                Text(.sensors("No, Look On")).frame(maxWidth: .infinity)
            }
            .blockButton(.accentColor)
        } else if sensor.state.needsSetUp {
            Button(action: setUp) { Text(.sensors("Set It Up Again")).frame(maxWidth: .infinity) }
                .blockButton(.accentColor)
        }
    }
}

/// On home for as long as such a sensor is read: that nobody has tried it, and where to say how it goes.
struct NotTriedCard: View {
    let family: OtherSensorFamily
    @Environment(\.openURL) private var openURL

    var body: some View {
        Block(
            title: Text(.sensors("\(family.name): untested")),
            line: Text(
                .sensors("You are the first. Check its values against its own app or a meter, and tell us how it goes.")
            )
        ) {
            Image(systemName: "flask.fill").foregroundStyle(.red)
        } buttons: {
            Button {
                if let url = OtherSensorFeedback.issue(family, version: version, ios: UIDevice.current.systemVersion) {
                    openURL(url)
                }
            } label: {
                Text(.sensors("Tell Us")).frame(maxWidth: .infinity)
            }
            .blockButton(.accentColor)
        }
    }

    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }
}

/// In Settings › Sensor: how to let go of it.
struct ForgetOtherSensorSection: View {
    let family: OtherSensorFamily
    @Binding var problem: Problem?
    @State private var isForgetting = false

    var body: some View {
        Section {
            Button("Forget This Sensor", role: .destructive) { isForgetting = true }
                .confirmationDialog(
                    Text(.sensors("Forget this sensor?")), isPresented: $isForgetting, titleVisibility: .visible
                ) {
                    ForgetButton(problem: $problem)
                } message: {
                    Text(
                        .sensors(
                            "This iPhone gets no readings and rings no alerts until you set up a sensor or choose another source. The readings stay."
                        ))
                }
        } footer: {
            Text(
                family.isReadAlong
                    ? .sensors("The Dexcom app goes on with it as before.")
                    : .sensors("To read it with another phone, remove it in the iPhone's Settings › Bluetooth too."))
        }
    }

    private struct ForgetButton: View {
        @Binding var problem: Problem?
        @Environment(AppModel.self) private var model
        var body: some View {
            Button("Forget", role: .destructive) { Task { problem = await model.forgetSensor() } }
            Button("Cancel", role: .cancel) {}
        }
    }
}
