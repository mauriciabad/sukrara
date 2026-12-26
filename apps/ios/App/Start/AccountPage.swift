// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import UIKit

/// The accounts and sites glucose can come from, as rows.
struct AccountRows<Value: Hashable>: View {
    let value: (SourceKind) -> Value

    var body: some View {
        row(.libreLinkUp, "The Libre app shares it, about 30\u{00A0}s late")
        row(.dexcomShare, "The Dexcom app sends it there")
        row(
            .careLink,
            "\(String(localized: .careLink("A MiniMed pump's glucose, boluses and meals, about 2 min late")))")
        row(.nightscout, "A personal site, about 2\u{00A0}min late")
    }

    private func row(_ kind: SourceKind, _ line: LocalizedStringKey) -> some View {
        NavigationLink(value: value(kind)) {
            ChoiceLabel(title: "\(Words.name(kind))", line: line) { ServiceLogo(kind: kind) }
        }
    }
}

/// A source's own icon.
struct ServiceLogo: View {
    let kind: SourceKind
    @ScaledMetric(relativeTo: .body) private var side: CGFloat = 30

    var body: some View {
        switch kind {
        case .sensor: IconTile(mark: .own("dia-sensor"), colour: .tileNavy)
        case .sukrara: IconTile(mark: .own("sukrara"), colour: .tileTeal)
        case .libreLinkUp: logo("librelinkup")
        case .dexcomShare: logo("dexcom")
        case .careLink: logo("carelink")
        case .nightscout: logo("nightscout")
        }
    }

    private func logo(_ name: String) -> some View {
        // most lie in the app as files, shared with the Mac's app: only UIKit finds those by their name
        Image(uiImage: UIImage(named: name) ?? UIImage())
            .resizable()
            .scaledToFit()
            .frame(width: side, height: side)
            .clipShape(.rect(cornerRadius: side * 0.26))
            .accessibilityHidden(true)
    }
}

/// Signing in to an account or a site, and whose glucose of it, in the first start and from Settings › Source. An account
/// this iPhone still has is offered first.
struct AccountPage: View {
    let kind: SourceKind
    let whose: Whose
    /// It is the source, or takes over as soon as it gives glucose.
    let chosen: () -> Void
    @Environment(AppModel.self) private var model
    @State private var login: String
    @State private var secret = ""
    @State private var region = DexcomShare.Region.of(country: Locale.current.region?.identifier)
    @State private var isAnother: Bool
    @State private var stage = Stage.form
    @State private var trouble: SignInTrouble?
    @State private var problem: Problem?
    @State private var work = PageWork()
    @State private var leaves: (() -> Void)?
    @FocusState private var focus: Field?

    private enum Field { case login, secret }

    /// What is asked now.
    enum Stage: Equatable {
        case form
        case people([Account.Person])
        case noGlucose
    }

    /// `login`: filled in, to sign in again. `stage`: a page of the debug builds.
    init(
        kind: SourceKind, whose: Whose, login: String? = nil, stage: Stage = .form, chosen: @escaping () -> Void
    ) {
        self.kind = kind
        self.whose = whose
        self.chosen = chosen
        self.login = login ?? ""
        isAnother = login != nil
        self.stage = stage
    }

    /// The account this iPhone has already.
    private var known: Account? {
        guard !isAnother, let account = model.accounts[kind], account.state != .trouble(.signedOut) else { return nil }
        return account
    }

    var body: some View {
        Group {
            switch stage {
            case .form:
                if let known { offer(known) } else if kind == .careLink { careLink } else { form }
            case .people(let people): choice(people)
            case .noGlucose: empty
            }
        }
        .alert(
            Text(verbatim: trouble.map(Words.title) ?? ""),
            isPresented: Binding(get: { trouble != nil }, set: { if !$0 { trouble = nil } }), presenting: trouble
        ) { trouble in
            if trouble == .nobodyShares || trouble == .terms {
                Button("Try Again") { again() }
                Button("Cancel", role: .cancel) {}
            } else {
                Button("OK") {}
            }
        } message: {
            Text(verbatim: Words.text($0, kind, now: .now))
        }
        .problemAlert($problem)
        // back here, the account just used is offered
        .onDisappear { isAnother = false }
        .confirmationDialog(
            "Stop following \(Words.person(model.followed))?",
            isPresented: Binding(get: { leaves != nil }, set: { if !$0 { leaves = nil } }), titleVisibility: .visible,
            presenting: leaves
        ) { go in
            Button("Stop Following", role: .destructive, action: go)
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text(
                "Their glucose goes on here until \(Words.name(kind)) gives glucose. To follow them again you need a new invite."
            )
        }
        .ends(work)
    }

    // MARK: Its pages

    private func offer(_ account: Account) -> some View {
        StartPage(title: Text("Use this account?")) {
            Section {
                LabeledContent {
                    Text(verbatim: account.login).textSelection(.enabled)
                } label: {
                    ChoiceLabel(title: "\(Words.name(kind))") { ServiceLogo(kind: kind) }
                }
            }
            LateNote()
        } buttons: {
            Button {
                use(account)
            } label: {
                MainLabel(title: "Use This Account", isWorking: work.isRunning)
            }
            .mainButton()
            Button("Another Account") { isAnother = true }.quietButton()
        }
    }

    private var careLink: some View {
        CareLinkForm(whose: whose, isWorking: work.isRunning) { login in
            isAnother = true
            work.run {
                await model.signIn(login)
            } then: {
                take($0)
            }
        }
    }

    private var form: some View {
        StartPage(title: Text(title), line: Text(line)) {
            Section {
                if kind == .dexcomShare {
                    Picker("Country", selection: $region) {
                        ForEach(DexcomShare.Region.allCases, id: \.self) { Text(verbatim: Words.country($0)).tag($0) }
                    }
                }
                TextField(loginLabel, text: $login)
                    .textContentType(kind == .nightscout ? .URL : .username)
                    .keyboardType(kind == .nightscout ? .URL : .emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($focus, equals: .login)
                    .submitLabel(.next)
                    .onSubmit { focus = .secret }
                SecureField(kind == .nightscout ? "Token or API Secret" : "Password", text: $secret)
                    .textContentType(.password)
                    .focused($focus, equals: .secret)
                    .submitLabel(.go)
                    .onSubmit(signIn)
            } footer: {
                if kind == .nightscout {
                    Text("Leave the token empty if anyone can see its glucose without one.")
                } else {
                    Text("Sent only to \(Words.name(kind)), and kept on this phone.")
                }
            }
            LateNote()
        } buttons: {
            Button(action: signIn) { MainLabel(title: "Sign In", isWorking: work.isRunning) }
                .mainButton()
                .greyed(.unless(isFilled, missing))
        }
        .onAppear {
            guard isAnother, let account = model.accounts[kind], login == account.login else { return }
            if let region = account.region { self.region = region }
            focus = .secret
        }
    }

    private func choice(_ people: [Account.Person]) -> some View {
        StartPage(title: Text("Whose glucose?"), line: Text("These people share with the account.")) {
            Section {
                ForEach(people) { person in
                    Button {
                        work.run {
                            await model.read(person, from: kind)
                        } then: {
                            problem = $0
                            if $0 == nil { choose() }
                        }
                    } label: {
                        ChoiceLabel(title: "\(Words.person(person))") { PersonPicture(name: person.name, side: 40) }
                    }
                    .tint(.primary)
                }
            }
            if work.isRunning { Section { ProgressView().frame(maxWidth: .infinity) } }
        } buttons: {
            EmptyView()
        }
    }

    private var empty: some View {
        StartPage(
            title: Text("This account has no glucose yet"),
            line: Text(verbatim: Words.line(.silent(never: true), kind))
        ) {
            EmptyView()
        } buttons: {
            Button(action: again) { MainLabel(title: "Try Again", isWorking: work.isRunning) }.mainButton()
            Button("Use It Anyway", action: choose).quietButton()
            Button("Another Account") {
                (stage, isAnother, secret) = (.form, true, "")
            }
            .quietButton()
        }
    }

    // MARK: What it asks

    private var isFilled: Bool {
        !login.trimmingCharacters(in: .whitespaces).isEmpty && (kind == .nightscout || !secret.isEmpty)
    }

    private func signIn() {
        guard isFilled else { return }
        // the account is known the moment it answers: the form stays until the next page covers it
        isAnother = true
        let login: SourceLogin =
            switch kind {
            case .dexcomShare: .dexcomShare(region: region, name: self.login, password: secret)
            case .nightscout: .nightscout(address: self.login, token: secret)
            default: .libreLinkUp(email: self.login, password: secret)
            }
        work.run {
            await model.signIn(login)
        } then: {
            take($0)
        }
    }

    private func again() {
        work.run {
            await model.signInAgain(kind)
        } then: {
            take($0)
        }
    }

    /// One with people is asked who shares with it now; the others are read as they are.
    private func use(_ account: Account) {
        kind == .libreLinkUp || account.careLink?.isCarePartner == true ? again() : choose()
    }

    private func take(_ answer: Result<SignedIn, SignInTrouble>) {
        switch answer {
        case .success(.ready): choose()
        case .success(.choose(let people)): stage = .people(people)
        case .success(.noGlucose): stage = .noGlucose
        case .failure(.cancelled): break
        case .failure(let why): trouble = why
        }
    }

    /// One person, one link: reading an account ends following, which only a new invite brings back. So it is asked.
    private func choose() {
        if model.source.kind == .sukrara, model.link.state == .following {
            leaves = apply
        } else {
            apply()
        }
    }

    private func apply() {
        work.run {
            await model.choose(whose, kind)
        } then: {
            problem = $0
            if $0 == nil { chosen() }
        }
    }

    // MARK: Its words

    private var title: LocalizedStringKey {
        guard kind == .nightscout else { return "Sign in to \(Words.name(kind))" }
        return whose == .yours ? "Connect your Nightscout" : "Connect their Nightscout"
    }

    private var line: LocalizedStringKey {
        switch (kind, whose) {
        case (.libreLinkUp, .yours):
            "Use the LibreLinkUp account the Libre app shares your glucose with. To share with yourself: in the Libre app, Menu › Connected apps › LibreLinkUp, invite your own email, then accept the invite in LibreLinkUp once."
        case (.libreLinkUp, .theirs):
            "Use your LibreLinkUp account: the one their Libre app invited."
        case (.dexcomShare, .yours):
            "With the account of the Dexcom app. Share must be on there, with at least one follower."
        case (.dexcomShare, .theirs):
            "With the account of their Dexcom app, not a follower's. Share must be on there, with at least one follower."
        case (_, .yours): "The address of your Nightscout site, and a token if it needs one."
        case (_, .theirs): "The address of their Nightscout site, and a token if it needs one."
        }
    }

    private var loginLabel: LocalizedStringKey {
        switch kind {
        case .dexcomShare: "Username, Email or Phone"
        case .nightscout: "Address"
        default: "Email"
        }
    }

    private var missing: LocalizedStringResource {
        switch kind {
        case .nightscout: "Type the address"
        case .dexcomShare: "Type the username and the password"
        default: "Type the email and the password"
        }
    }
}

/// Said where the sensor is scanned and in Alert Reliability. iOS doesn't start Sukrara again for the sensor once it was
/// swiped away, nor, if it had ended it, after Bluetooth was turned off, in Settings or Control Center (Apple's TN3115).
struct KeepOpenNote: View {
    var body: some View {
        Section {
        } footer: {
            Text(
                "Don't swipe Sukrara away, and open it once after Bluetooth was off. Until you do, its readings and alerts can stop."
            )
            .foregroundStyle(Color.primary)
        }
    }
}

/// Said where a source is chosen that must be asked (an account, a site, another phone) and in Alert Reliability: iOS decides
/// when a sleeping app may ask, and *No data* can't ring for it ahead (SPEC §1).
struct LateNote: View {
    var body: some View {
        Section {
        } footer: {
            Text("Alerts come only while Sukrara is open. Locked, iPhone lets it look now and then.")
                // `.primary` would be the footer's own grey
                .foregroundStyle(Color.primary)
        }
    }
}
