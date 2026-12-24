// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// *Where does your glucose come from?*
struct WhereFromPage: View {
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var notYet = false
    @State private var problem: Problem?

    var body: some View {
        StartPage(title: Text("Where does your glucose come from?")) {
            Section {
                ChoiceRow(
                    title: "Sukrara reads your sensor", line: "FreeStyle Libre 3 and 3 Plus, every minute"
                ) {
                    Task {
                        problem = await model.choose(.yours, .sensor)
                        if problem == nil { path.append(.silentLow(.yours)) }
                    }
                } icon: {
                    IconTile(mark: .own("dia-sensor"), colour: .tileNavy)
                }
            }
            Section("Through Another App or Website") {
                ChoiceRow(title: "LibreLinkUp", line: "The Libre app shares it, about 30 s late", action: later) {
                    ServiceLogo(name: "librelinkup")
                }
                ChoiceRow(title: "Dexcom Share", line: "The Dexcom app sends it there", action: later) {
                    ServiceLogo(name: "dexcom")
                }
                ChoiceRow(title: "MiniMed CareLink", line: "From an insulin pump", action: later) {
                    ServiceLogo(name: "carelink")
                }
                ChoiceRow(title: "Nightscout", line: "Your own site, about 2 min late", action: later) {
                    ServiceLogo(name: "nightscout")
                }
                ChoiceRow(title: "Another Sukrara", line: "A phone that already reads it") {
                    path.append(.followSomeone)
                } icon: {
                    IconTile(mark: .own("sukrara"), colour: .tileTeal)
                }
            }
        } buttons: {
            EmptyView()
        }
        .alert("Not in This Version Yet", isPresented: $notYet) {
            Button("OK") {}
        } message: {
            Text("Sukrara for iPhone can't sign in there yet.")
        }
        .problemAlert($problem)
    }

    private func later() { notYet = true }
}

/// A service's own icon.
private struct ServiceLogo: View {
    let name: String
    @ScaledMetric(relativeTo: .body) private var side: CGFloat = 30

    var body: some View {
        // most lie in the app as files, shared with the Mac's app: only UIKit finds those by their name
        Image(uiImage: UIImage(named: name) ?? UIImage())
            .resizable()
            .scaledToFit()
            .frame(width: side, height: side)
            .clipShape(.rect(cornerRadius: side * 0.26))
            .accessibilityHidden(true)
    }
}

/// *Scan your sensor*. The sheet that reads it is iOS's own: it opens with the page, and again with the button.
struct ScanSensorPage: View {
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var isScanning = false
    @State private var hasOpened = false
    @State private var problem: Problem?

    var body: some View {
        StartPage(title: Text("Scan your sensor"), line: Text("A new one, or one that is already running.")) {
            Section {
                Image("libre-3")
                    .resizable()
                    .scaledToFit()
                    .frame(width: 150)
                    .frame(maxWidth: .infinity)
                    .listRowBackground(Color.clear)
                    .accessibilityHidden(true)
            } footer: {
                Text("Hold the top of the iPhone to the sensor until it vibrates.")
            }
        } buttons: {
            Button(action: scan) { MainLabel(title: "Scan", isWorking: isScanning) }.mainButton()
        }
        .task {
            guard !hasOpened else { return }
            hasOpened = true
            scan()
        }
        .problemAlert($problem)
    }

    private func scan() {
        guard !isScanning else { return }
        isScanning = true
        Task {
            (path, problem) = await path.afterScan(model)
            isScanning = false
        }
    }
}

extension [StartStep] {
    /// Where a scan leads. Closing iOS's sheet is no problem: the page is still there.
    fileprivate func afterScan(_ model: AppModel) async -> ([StartStep], Problem?) {
        switch await model.scanSensor() {
        case .success(.paired): (self + [.levels], nil)
        case .success(.libreAppHasIt): (self + [.libreAppHasIt], nil)
        case .failure(let error): (self, error.problem.why == .cancelled ? nil : error.problem)
        }
    }
}

/// Only if the Libre app has the sensor: its account proves whose it is.
struct LibreAppHasItPage: View {
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var email = ""
    @State private var password = ""
    @State private var isWorking = false
    @State private var problem: Problem?
    @FocusState private var focus: Field?

    private enum Field { case email, password }

    var body: some View {
        StartPage(
            title: Text("The Libre app has this sensor"),
            line: Text(
                "Sign in to LibreView, the account of the Libre app, so Sukrara can take over the sensor. The Libre app then gets no readings and rings no alarms."
            )
        ) {
            Section {
                TextField("Email", text: $email)
                    .textContentType(.username)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($focus, equals: .email)
                    .submitLabel(.next)
                    .onSubmit { focus = .password }
                SecureField("Password", text: $password)
                    .textContentType(.password)
                    .focused($focus, equals: .password)
                    .submitLabel(.go)
                    .onSubmit(signIn)
            } footer: {
                Text("Sent only to LibreView, and kept on this phone.")
            }
        } buttons: {
            Button(action: signIn) { MainLabel(title: "Sign In", isWorking: isWorking) }
                .mainButton()
                .greyed(.unless(!email.isEmpty && !password.isEmpty, "Type the email and the password"))
            // back to the choice of a source: this phone can still follow or read an account
            Button("Keep It in the Libre App") { path = [.whereFrom] }.quietButton()
        }
        .problemAlert($problem)
    }

    private func signIn() {
        guard !isWorking, !email.isEmpty, !password.isEmpty else { return }
        isWorking = true
        Task {
            problem = await model.signInToLibreView(email: email, password: password)
            isWorking = false
            if problem == nil { path.append(.stopLibreApp) }
        }
    }
}

/// No app can stop another one on an iPhone: the person does.
struct StopLibreAppPage: View {
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var isScanning = false
    @State private var problem: Problem?

    var body: some View {
        StartPage(
            title: Text("Stop the Libre app first"),
            line: Text(
                "With both apps on the sensor, neither gets readings. An iPhone app can't stop another one: only you can."
            )
        ) {
            Section {
                NumberedRow(number: 1, text: "Open the Settings app")
                NumberedRow(number: 2, text: "Tap Apps, then the Libre app")
                NumberedRow(number: 3, text: "Turn off Bluetooth")
            } header: {
                Text("Turn Off Its Bluetooth")
            } footer: {
                Text("Or delete the Libre app: what it sent stays in LibreView.")
            }
        } buttons: {
            Button {
                guard !isScanning else { return }
                isScanning = true
                Task {
                    (path, problem) = await path.afterScan(model)
                    isScanning = false
                }
            } label: {
                MainLabel(title: "Take Over the Sensor", isWorking: isScanning)
            }
            .mainButton()
        }
        .problemAlert($problem)
    }
}

private struct NumberedRow: View {
    let number: Int
    let text: LocalizedStringKey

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
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    private let kinds: [AlertKind] = [.extremelyHigh, .veryHigh, .high, .low, .veryLow, .noData]

    var body: some View {
        LevelsList(model: model, kinds: kinds, problem: $problem)
            .problemAlert($problem)
    }
}

private struct LevelsList: View {
    let model: AppModel
    let kinds: [AlertKind]
    @Binding var problem: Problem?
    @State private var draft: AlertsDraft

    init(model: AppModel, kinds: [AlertKind], problem: Binding<Problem?>) {
        self.model = model
        self.kinds = kinds
        _problem = problem
        draft = AlertsDraft(model, isKept: false)
    }

    var body: some View {
        StartPage(
            title: Text("Check your alert levels"),
            line: Text("In \(model.look.unit.symbol). Nothing is saved until you confirm.")
        ) {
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
                Task {
                    problem = await model.set(alerts: draft.rules)
                    if problem == nil { await model.finishSetUp() }
                }
            } label: {
                MainLabel(title: "Confirm Levels")
            }
            .mainButton()
            Button("Later") { Task { await model.finishSetUp() } }.quietButton()
        }
    }
}
