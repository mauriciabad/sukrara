// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraShare
import SwiftUI

/// Medtrum's patch pump: whose it is, the EasyView account it is read from, how that does, and the way out.
struct MedtrumView: View {
    @Environment(AppModel.self) private var model
    @State private var signsIn = false
    @State private var asksAgain = false
    @State private var isLeaving = false
    @State private var problem: Problem?
    @State private var work = PageWork()

    private var use: PumpFacts { model.pumpUse }

    var body: some View {
        EveryMinute { now in
            List {
                if let account = use.account { whose(account) }
                if let easy = use.easyView { account(easy, now) } else { signIn }
            }
        }
        .navigationTitle(Text(verbatim: Words.name(.medtrum)))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $signsIn) { EasyViewSignIn(email: use.easyView?.email, server: use.easyView?.server) }
        .problemAlert($problem)
        .ends(work)
    }

    // MARK: Whose

    /// The one question, on the page itself until somebody answers it.
    @ViewBuilder private func whose(_ pump: AccountPump) -> some View {
        if pump.shown != nil, pump.said == nil || asksAgain {
            let words = Words.PumpQuestion(pump, use.person)
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    Text(verbatim: words.title).font(.headline).accessibilityAddTraits(.isHeader)
                    Text(verbatim: words.text).fixedSize(horizontal: false, vertical: true)
                }
                .padding(.vertical, 4)
                Button {
                    answer(pump, true)
                } label: {
                    Text(verbatim: words.same)
                }
                Button {
                    answer(pump, false)
                } label: {
                    Text(verbatim: words.other)
                }
                if pump.said != nil {
                    Button {
                        asksAgain = false
                    } label: {
                        Text(verbatim: pumpText("Leave It as It Is"))
                    }
                }
            }
        } else {
            Section {
                LabeledContent {
                    Text(verbatim: Words.whose(pump, use.person))
                } label: {
                    Text(verbatim: pumpText("Whose Pump"))
                }
                if pump.shown != nil {
                    Button {
                        asksAgain = true
                    } label: {
                        Text(verbatim: pumpText("Change"))
                    }
                }
                if use.pump != .medtrum {
                    Button(action: usePump) { Text(verbatim: pumpText("Use This Pump")) }
                }
            } footer: {
                if let why = Words.why(use) { Text(verbatim: why) }
            }
        }
    }

    private func answer(_ pump: AccountPump, _ same: Bool) {
        work.run {
            await model.pumps.answer(pump, same: same)
        } then: { answer in
            asksAgain = false
            if case .failure(let why) = answer { problem = Problem(doing: .settings, why: why) }
        }
    }

    private func usePump() {
        work.run {
            await model.pumps.choose(.medtrum)
        } then: {
            if case .failure(let why) = $0 { problem = Problem(doing: .settings, why: why) }
        }
    }

    // MARK: Its account

    private var signIn: some View {
        Section {
            Button {
                signsIn = true
            } label: {
                Text(verbatim: pumpText("Sign In to EasyView"))
            }
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                Text(
                    verbatim: pumpText(
                        "With the account of someone who follows the pump in Medtrum's EasyFollow. Sukrara shows its state, active insulin, insulin left and the patch's time."
                    ))
                Text(verbatim: Self.noBoluses)
                Text(verbatim: pumpText("It can't say whose pump it is, so Sukrara asks before it shows."))
            }
        }
    }

    static var noBoluses: String {
        pumpText("Boluses aren't shown: EasyView doesn't say which were automatic.")
    }

    @ViewBuilder private func account(_ easy: EasyViewFacts, _ now: Date) -> some View {
        Section {
            LabeledContent("Account") { Text(verbatim: easy.email).textSelection(.enabled) }
            LabeledContent {
                Text(verbatim: Words.server(easy.server))
            } label: {
                Text(verbatim: pumpText("Server"))
            }
            if easy.people.count > 1 {
                Picker(selection: Binding(get: { easy.reads }, set: { read($0, of: easy) })) {
                    if easy.people.allSatisfy({ $0.id != easy.reads }) {
                        Text(verbatim: pumpText("Not chosen")).tag(easy.reads)
                    }
                    ForEach(easy.people) { Text(verbatim: Words.person($0)).tag(Optional($0.id)) }
                } label: {
                    Text(verbatim: pumpText("It Follows"))
                }
            } else if let name = easy.name {
                LabeledContent {
                    Text(verbatim: name)
                } label: {
                    Text(verbatim: pumpText("It Follows"))
                }
            }
            LabeledContent {
                Text(verbatim: Words.state(easy, now: now))
            } label: {
                Text(verbatim: pumpText("State"))
            }
            switch easy.health {
            case .signedOut:
                Button {
                    signsIn = true
                } label: {
                    Text(verbatim: pumpText("Sign In Again"))
                }
            case .unreachable, .notShared, .noPump:
                Button {
                    model.pumps.retryEasyView()
                } label: {
                    Text(verbatim: pumpText("Try Again"))
                }
            case .off, .connecting, .live, .offline, .rateLimited, .choose: EmptyView()
            }
        } header: {
            Text(verbatim: "EasyView")
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                if let line = Words.line(easy) { Text(verbatim: line) }
                Text(verbatim: Self.noBoluses)
            }
        }
        Section {
            Button("Sign Out", role: .destructive) { isLeaving = true }
                .confirmationDialog(
                    Text(verbatim: pumpText("Sign out of EasyView?")), isPresented: $isLeaving,
                    titleVisibility: .visible
                ) {
                    Button("Sign Out", role: .destructive) { Task { await model.pumps.signOutOfEasyView() } }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(
                        verbatim: pumpText(
                            "The pump isn't shown until you sign in again. What it showed stays in the history."))
                }
        }
    }

    private func read(_ id: String?, of easy: EasyViewFacts) {
        guard let person = easy.people.first(where: { $0.id == id }), id != easy.reads else { return }
        work.run {
            await model.pumps.read(person)
        } then: {
        }
    }
}

/// A Medtrum follower account: its email, its password, its server.
struct EasyViewSignIn: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var email: String
    @State private var password = ""
    @State private var server: String
    @State private var refused: String?
    @State private var work = PageWork()
    @FocusState private var focus: Field?

    private enum Field { case email, password }

    init(email: String? = nil, server: String? = nil) {
        self.email = email ?? ""
        self.server = server ?? EasyView.defaultServer
    }

    var body: some View {
        NavigationStack {
            StartPage(
                title: Text(verbatim: pumpText("Sign in to EasyView")),
                line: Text(
                    verbatim: pumpText("With the account of someone who follows the pump in Medtrum's EasyFollow."))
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
                    Picker(selection: $server) {
                        ForEach(["eu", "fr"], id: \.self) { Text(verbatim: Words.server($0)).tag($0) }
                    } label: {
                        Text(verbatim: pumpText("Server"))
                    }
                } footer: {
                    Text(verbatim: pumpText("Sent only to Medtrum, and kept on this phone."))
                }
            } buttons: {
                Button(action: signIn) { MainLabel(title: "Sign In", isWorking: work.isRunning) }
                    .mainButton()
                    .greyed(.unless(isFilled, "\(pumpText("Type the email and the password"))"))
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
            }
        }
        .alert(
            Text(verbatim: pumpText("Not Signed In")),
            isPresented: Binding(get: { refused != nil }, set: { if !$0 { refused = nil } }), presenting: refused
        ) { _ in
            Button("OK") {}
        } message: {
            Text(verbatim: $0)
        }
        .onAppear { if !email.isEmpty { focus = .password } }
        .ends(work)
    }

    private var isFilled: Bool { !email.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty }

    private func signIn() {
        guard isFilled else { return }
        work.run {
            let answer = await model.pumps.signInToEasyView(email: email, password: password, server: server)
            // signing in here says which pump is used
            if answer == .connected { _ = await model.pumps.choose(.medtrum) }
            return answer
        } then: { answer in
            refused = Words.text(answer)
            if refused == nil { dismiss() }
        }
    }
}
