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
                LaterSource(title: "LibreLinkUp", line: "The Libre app shares it, about 30 s late", logo: "librelinkup")
                LaterSource(title: "Dexcom Share", line: "The Dexcom app sends it there", logo: "dexcom")
                LaterSource(title: "MiniMed CareLink", line: "From an insulin pump", logo: "carelink")
                LaterSource(title: "Nightscout", line: "Your own site, about 2 min late", logo: "nightscout")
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

/// A source this version can't read yet: in its place, greyed.
private struct LaterSource: View {
    let title: LocalizedStringKey
    let line: LocalizedStringKey
    let logo: String

    var body: some View {
        ChoiceLabel(title: title, line: line) { ServiceLogo(name: logo) }
            .greyedRow(.notYet, says: Greyed.notYet.reason)
    }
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

/// One page of the pairing, in the first start and from home.
struct SensorStepPage: View {
    let step: SensorStep
    let answer: (SensorAnswer) -> Void

    var body: some View {
        switch step {
        case .scan(let atOnce): ScanSensorPage(atOnce: atOnce, found: found)
        case .libreAppHasIt: LibreAccountPage(isNew: false, answer: answer)
        case .accountForNew: LibreAccountPage(isNew: true, answer: answer)
        case .stopLibreApp: StopLibreAppPage(found: found)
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

/// *Scan your sensor*. The sheet that reads it is iOS's own: it opens with the page, and again with the button.
private struct ScanSensorPage: View {
    let atOnce: Bool
    let found: (ScanOutcome) -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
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
            Section {
            } footer: {
                Text("If another phone reads this sensor, it stops getting readings once Sukrara takes it over here.")
            }
        } buttons: {
            Button(action: scan) { MainLabel(title: "Scan", isWorking: work.isRunning) }.mainButton()
            SensorLogButton()
        }
        .task {
            guard atOnce, !hasOpened else { return }
            hasOpened = true
            scan()
        }
        .problemAlert($problem)
        .ends(work)
    }

    private func scan() { work.scan(model, $problem, found) }
}

extension PageWork {
    /// Closing iOS's sheet is no problem: the page is still there.
    fileprivate func scan(
        _ model: AppModel, _ problem: Binding<Problem?>, _ found: @escaping (ScanOutcome) -> Void
    ) {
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
    @FocusState private var focus: Field?

    private enum Field { case email, password }

    var body: some View {
        StartPage(
            title: isNew ? Text("Your new sensor needs an account") : Text("The Libre app has this sensor"),
            line: isNew
                ? Text(
                    "A Libre 3 belongs for its whole life to the LibreView account that starts it. Sign in, so you can also read it with another phone or the Libre app later."
                )
                : Text(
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
                Text("Sent only to LibreView, and not kept.")
            }
        } buttons: {
            Button(action: signIn) { MainLabel(title: "Sign In", isWorking: work.isRunning) }
                .mainButton()
                .greyed(.unless(!email.isEmpty && !password.isEmpty, "Type the email and the password"))
            if !isNew { Button("Keep It in the Libre App") { answer(.left) }.quietButton() }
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
            if $0 == nil { answer(.next(isNew ? .scan(atOnce: true) : .stopLibreApp)) }
        }
    }
}

/// No app can stop another one on an iPhone: the person does.
private struct StopLibreAppPage: View {
    let found: (ScanOutcome) -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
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
            Section {
            } footer: {
                Text(
                    "Another phone that reads this sensor, with Sukrara or the Libre app, stops getting readings and rings no more alerts for them."
                )
            }
        } buttons: {
            Button {
                work.scan(model, $problem, found)
            } label: {
                MainLabel(title: "Take Over the Sensor", isWorking: work.isRunning)
            }
            .mainButton()
            SensorLogButton()
        }
        .problemAlert($problem)
        .ends(work)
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
    @State private var work = PageWork()

    init(model: AppModel, kinds: [AlertKind], problem: Binding<Problem?>) {
        self.model = model
        self.kinds = kinds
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
                    if $0 == nil { Task { await model.finishSetUp() } }
                }
            } label: {
                MainLabel(title: "Confirm Levels", isWorking: work.isRunning)
            }
            .mainButton()
            Button("Later") { Task { await model.finishSetUp() } }.quietButton()
        }
        .ends(work)
    }
}
