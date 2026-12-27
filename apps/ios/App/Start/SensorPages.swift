// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// *Where does your glucose come from?*
struct WhereFromPage: View {
    let chosen: () -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        StartPage(title: Text("Where does your glucose come from?")) {
            Section {
                Button(action: readSensor) {
                    HStack {
                        ChoiceLabel(
                            title: "Sukrara reads your sensor", line: "FreeStyle Libre 3 and 3 Plus, every minute"
                        ) {
                            IconTile(mark: .own("dia-sensor"), colour: .tileNavy)
                        }
                        if work.isRunning { ProgressView() }
                    }
                }
                .tint(.primary)
            }
            Section("Through Another App or Website") {
                AccountRows { StartStep.account($0, .yours) }
                NavigationLink(value: StartStep.followSomeone(.yours)) {
                    ChoiceLabel(title: "Another Sukrara", line: "Your other phone, which already reads it") {
                        IconTile(mark: .own("sukrara"), colour: .tileTeal)
                    }
                }
            }
        } buttons: {
            EmptyView()
        }
        .problemAlert($problem)
        .ends(work)
    }

    private func readSensor() {
        work.run {
            await model.choose(.yours, .sensor)
        } then: {
            problem = $0
            if $0 == nil { chosen() }
        }
    }
}

/// One page of the pairing, in the first start and from home.
struct SensorStepPage: View {
    let step: SensorStep
    let answer: (SensorAnswer) -> Void

    var body: some View {
        switch step {
        case .scan: ScanSensorPage(found: found)
        case .libreAppHasIt: LibreAccountPage(isNew: false, answer: answer)
        case .accountForNew: LibreAccountPage(isNew: true, answer: answer)
        case .stopLibreApp: StopLibreAppPage(found: found)
        case .noAnswer: NoAnswerPage(found: found) { answer(.left) }
        }
    }

    private func found(_ outcome: ScanOutcome) {
        switch outcome {
        case .paired: answer(.paired)
        case .libreAppHasIt: answer(.next(.libreAppHasIt))
        case .newNeedsAccount: answer(.next(.accountForNew))
        }
    }
}

/// *Scan your sensor*. The sheet that reads it is iOS's own: only the button starts it.
private struct ScanSensorPage: View {
    let found: (ScanOutcome) -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        StartPage(title: Text("Scan your sensor"), line: Text("A new one, or one that is already running.")) {
            EarlyVersionSection(readsSensor: true)
            Section {
                HStack(spacing: 14) {
                    Image("libre-3")
                        .resizable()
                        .scaledToFit()
                        .frame(width: 72)
                        .accessibilityHidden(true)
                    Text("Hold the top of the iPhone to the sensor until it vibrates.")
                }
            }
            KeepOpenNote()
        } buttons: {
            Button(action: scan) { MainLabel(title: "Scan", isWorking: work.isRunning) }.mainButton()
                .greyed(scanBlock(model))
            if model.phone.bluetooth == .denied { BluetoothSettingsButton() }
            SensorLogButton()
        }
        .problemAlert($problem)
        .ends(work)
    }

    private func scan() { work.scan(model, $problem, found) }
}

private func scanBlock(_ model: AppModel) -> Greyed? {
    .unless(model.phone.bluetooth != .denied, "Allow Bluetooth for Sukrara before scanning")
}

private struct BluetoothSettingsButton: View {
    @Environment(\.openURL) private var openURL

    var body: some View {
        Button("Allow Bluetooth in Settings") {
            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
        }.quietButton()
    }
}

extension PageWork {
    /// Closing iOS's sheet is no problem: the page is still there.
    fileprivate func scan(
        _ model: AppModel, _ problem: Binding<Problem?>, _ found: @escaping (ScanOutcome) -> Void
    ) {
        guard scanBlock(model) == nil else { return }
        run {
            await model.scanSensor()
        } then: { result in
            switch result {
            case .success(let outcome): found(outcome)
            case .failure(let error): if error.problem.why != .cancelled { problem.wrappedValue = error.problem }
            }
        }
    }
}

/// If the Libre app has the sensor, its account proves whose it is; a new one will belong to the account.
private struct LibreAccountPage: View {
    let isNew: Bool
    let answer: (SensorAnswer) -> Void
    @Environment(AppModel.self) private var model
    @State private var email = ""
    @State private var password = ""
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        StartPage(
            title: isNew ? Text("Your new sensor needs an account") : Text("This sensor is already running"),
            line: isNew
                ? Text(
                    "A Libre 3 belongs for its whole life to the LibreView account that starts it. Sign in, so you can also read it with another phone or the Libre app later."
                )
                : Text(
                    "It belongs to the LibreView account that started it. Sign in to it, so Sukrara can take over the sensor. What reads it now then gets no readings and rings no alerts."
                )
        ) {
            Section {
                EmailAndPassword(email: $email, password: $password, done: signIn)
            } footer: {
                Text(
                    "Sukrara saves the account ID, not your password. To send readings and doses, sign in separately in Settings › Share with Apps › LibreView."
                )
            }
        } buttons: {
            Button(action: signIn) { MainLabel(title: "Sign In", isWorking: work.isRunning) }
                .mainButton()
                .greyed(.unless(!email.isEmpty && !password.isEmpty, "Type the email and the password"))
            if !isNew { Button("Don't Take It Over") { answer(.left) }.quietButton() }
        }
        .problemAlert($problem)
        .ends(work)
    }

    private func signIn() {
        guard !email.isEmpty, !password.isEmpty else { return }
        work.run {
            await model.signInToLibreView(email: email, password: password)
        } then: {
            problem = $0
            if $0 == nil { answer(.next(isNew ? .scan : .stopLibreApp)) }
        }
    }
}

/// No app can stop another one on an iPhone, and a link that is still there holds the sensor: the person ends it.
private struct StopLibreAppPage: View {
    let found: (ScanOutcome) -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        StartPage(
            title: Text("Stop what reads it now"),
            line: Text(
                "The Libre app will lose readings and alarms. If you have no independent alarm, go back before turning off Bluetooth."
            )
        ) {
            LetsGoSections()
        } buttons: {
            Button {
                work.scan(model, $problem, found)
            } label: {
                MainLabel(title: "Take Over the Sensor", isWorking: work.isRunning)
            }
            .mainButton()
            .greyed(scanBlock(model))
            if model.phone.bluetooth == .denied { BluetoothSettingsButton() }
            SensorLogButton()
        }
        .problemAlert($problem)
        .ends(work)
    }
}

/// How whatever reads the sensor lets go of it, named by what the person sees there.
private struct LetsGoSections: View {
    var body: some View {
        Section {
            Text(
                "If Libre by Abbott 1.4 or later started this sensor, go back. Sukrara can't take it over. Leave Bluetooth on for the Libre app."
            )
            Text(
                "If you cancel or the scan fails, turn Bluetooth back on for the previous app and check its readings and alarms."
            )
        }
        Section {
            NumberedRow(number: 1, text: "Open the Settings app")
            NumberedRow(number: 2, text: "Tap Apps, then the Libre app")
            NumberedRow(number: 3, text: "Turn off Bluetooth for the Libre app only")
        } header: {
            Text("For a Compatible Sensor on This iPhone")
        } footer: {
            Text("Leave Bluetooth on for Sukrara and for the iPhone itself.")
        }
        Section {
            Text(
                "Turn off its Bluetooth until this iPhone shows the first reading. Afterwards that phone gets no readings from this sensor and rings no alerts for it."
            )
            Text("On Android: swipe down from the top of the screen and tap Bluetooth.")
            Text(
                "On an iPhone: open Settings, tap Bluetooth and turn it off. Its button in Control Center isn't enough."
            )
        } header: {
            Text("For a Compatible Sensor on Another Phone")
        }
    }
}

/// The sensor was scanned and gives no first reading: what may hold it, and every way out. It goes by itself once a reading
/// is here.
private struct NoAnswerPage: View {
    let found: (ScanOutcome) -> Void
    let leave: () -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        StartPage(
            title: Text("If the sensor doesn't answer"),
            line: Text(
                "A sensor sends to one phone or app at a time. Once the one before lets go, the first reading comes here by itself."
            )
        ) {
            LetsGoSections()
            Section {
                Text(
                    "Keep Sukrara open and the iPhone close to the sensor for two minutes. Then scan again."
                )
            } header: {
                Text("If Nothing Else Reads It")
            }
            BackToOtherPhoneSection(problem: $problem)
        } buttons: {
            Button {
                work.scan(model, $problem, found)
            } label: {
                MainLabel(title: "Scan Again", isWorking: work.isRunning)
            }
            .mainButton()
            .greyed(scanBlock(model))
            if model.phone.bluetooth == .denied { BluetoothSettingsButton() }
            SensorLogButton()
        }
        .problemAlert($problem)
        .ends(work)
        .onChange(of: model.why.isFirst) { if !model.why.isFirst, !work.isRunning { leave() } }
        .onChange(of: model.source.pairing) { if model.source.pairing != .paired { leave() } }
    }
}

extension View {
    /// The question behind every *Forget This Sensor*.
    func asksToForgetSensor(_ isAsking: Binding<Bool>, _ problem: Binding<Problem?>) -> some View {
        modifier(AsksToForgetSensor(isAsking: isAsking, problem: problem))
    }
}

private struct AsksToForgetSensor: ViewModifier {
    @Binding var isAsking: Bool
    @Binding var problem: Problem?
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        content.confirmationDialog("Forget this sensor?", isPresented: $isAsking, titleVisibility: .visible) {
            Button("Forget", role: .destructive) { Task { problem = await model.forgetSensor() } }
            Button("Cancel", role: .cancel) {}
        } message: {
            if model.sharing?.reachesSomebody == true {
                Text(
                    "The sensor goes on, for whoever scans it next. This iPhone gets no readings and rings no alerts until you scan a sensor or choose another source, and whoever follows you gets no readings either. The readings stay."
                )
            } else {
                Text(
                    "The sensor goes on, for whoever scans it next. This iPhone gets no readings and rings no alerts until you scan a sensor or choose another source. The readings stay."
                )
            }
        }
    }
}

/// The sensor goes back to the phone that read it before; in Settings › Sensor too.
struct BackToOtherPhoneSection: View {
    @Binding var problem: Problem?
    @State private var isForgetting = false

    var body: some View {
        Section {
            Button("Forget This Sensor", role: .destructive) { isForgetting = true }
                .asksToForgetSensor($isForgetting, $problem)
        } header: {
            Text("Back to Your Other Phone")
        } footer: {
            Text(
                "Turn Bluetooth back on for the Libre app or the other phone. Sign in with the same LibreView account and scan again there. Check readings and alarms before relying on them. Forgetting the sensor here stops Sukrara's readings and alerts."
            )
        }
    }
}

/// A step the person does in another place of the iPhone.
struct NumberedRow: View {
    let number: Int
    let text: LocalizedStringResource

    var body: some View {
        Label {
            Text(text)
        } icon: {
            Text(verbatim: "\(number)").font(.title3.weight(.semibold)).foregroundStyle(.tint)
        }
        .accessibilityElement(children: .combine)
    }
}

/// *Check your alert levels*: nothing is saved until confirmed.
struct LevelsPage: View {
    /// Confirmed, or left for later.
    let goOn: () -> Void
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    private let kinds: [AlertKind] = [.extremelyHigh, .veryHigh, .high, .low, .veryLow, .noData]

    var body: some View {
        LevelsList(model: model, kinds: kinds, goOn: goOn, problem: $problem)
            .problemAlert($problem)
    }
}

private struct LevelsList: View {
    let model: AppModel
    let kinds: [AlertKind]
    let goOn: () -> Void
    @Binding var problem: Problem?
    @State private var draft: AlertsDraft
    @State private var work = PageWork()

    init(model: AppModel, kinds: [AlertKind], goOn: @escaping () -> Void, problem: Binding<Problem?>) {
        self.model = model
        self.kinds = kinds
        self.goOn = goOn
        _problem = problem
        draft = AlertsDraft(model, isKept: false)
    }

    var body: some View {
        StartPage(
            title: Text("Check your alert levels"),
            line: Text("Nothing is saved until you confirm.")
        ) {
            Section { UnitRow(problem: $problem) }
            Section {
                ForEach(kinds, id: \.self) { kind in
                    NavigationLink {
                        AlertView(kind: kind, draft: draft)
                    } label: {
                        AlertLevelLabel(kind: kind, rules: draft.rules, unit: model.look.unit)
                    }
                }
            }
        } buttons: {
            Button {
                work.run {
                    await model.set(alerts: draft.rules)
                } then: {
                    problem = $0
                    guard $0 == nil else { return }
                    model.doors.settings.confirmLevels(at: model.now)
                    goOn()
                }
            } label: {
                MainLabel(title: "Confirm Levels", isWorking: work.isRunning)
            }
            .mainButton()
            Button("Later", action: goOn).quietButton()
        }
        .ends(work)
    }
}
