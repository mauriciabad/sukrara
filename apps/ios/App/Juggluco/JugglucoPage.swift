// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit

/// Connecting Juggluco: in the first start, from *Change Source*, and from Settings › Source for another address or secret.
struct JugglucoPage: View {
    let whose: Whose
    /// It is the source, or takes over as soon as it gives glucose.
    let chosen: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var address = ""
    @State private var secret = ""
    @State private var trouble: SignInTrouble?
    @State private var hasNoGlucose = false
    @State private var found: FoundJuggluco?
    @State private var leaves = false
    @State private var problem: Problem?
    @State private var work = PageWork()
    @FocusState private var focus: Field?

    private enum Field { case address, secret }

    /// `trouble`, `found`: pages of the debug builds.
    init(
        whose: Whose, trouble: SignInTrouble? = nil, found: FoundJuggluco? = nil, chosen: @escaping () -> Void
    ) {
        self.found = found
        self.whose = whose
        self.chosen = chosen
        self.trouble = trouble
    }

    var body: some View {
        StartPage(
            title: Text(.running("Connect Juggluco")),
            line: Text(.running("Sukrara reads it over Wi-Fi from the phone it runs on."))
        ) {
            Section {
                Text(.running("In Juggluco, open Settings › Web server. Turn it on, and turn Local only off."))
            } header: {
                Text(.running("On That Phone"))
            }
            Section {
                TextField(text: $address, prompt: Text(.running("Found by itself"))) { Text("Address") }
                    .keyboardType(.numbersAndPunctuation)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($focus, equals: .address)
                    .submitLabel(.next)
                    .onSubmit { focus = .secret }
                SecureField(text: $secret, prompt: Text(.running("Only if it has one"))) {
                    Text(.running("API Secret"))
                }
                .focused($focus, equals: .secret)
                .submitLabel(.go)
                .onSubmit(connect)
            } header: {
                Text(.running("Its Address and API Secret"))
            } footer: {
                Text(.running("Readings travel unencrypted over this Wi-Fi."))
            }
            OnlyHereNote()
            LateNote()
        } buttons: {
            Button(action: connect) { MainLabel(title: "Connect", isWorking: work.isRunning) }.mainButton()
        }
        .onAppear { if address.isEmpty { address = model.accounts[.lanJuggluco]?.login ?? "" } }
        .alert(
            Text(verbatim: trouble.map(Words.title) ?? ""),
            isPresented: Binding(get: { trouble != nil }, set: { if !$0 { trouble = nil } }), presenting: trouble
        ) { trouble in
            if trouble == .juggluco(.networkRefused) {
                Button("Open Settings") { openSettings(with: openURL) }
                Button("Cancel", role: .cancel) {}
            } else {
                Button("OK") { if trouble == .juggluco(.secret) { focus = .secret } }
            }
        } message: {
            Text(verbatim: Words.text($0, .lanJuggluco, now: PhoneClock().now))
        }
        .alert(Text(.running("Juggluco has no reading yet")), isPresented: $hasNoGlucose) {
            Button("Use It Anyway", action: choose)
            Button("Cancel", role: .cancel) {}
        } message: {
            Text(.running("Readings come here as soon as its sensor gives one."))
        }
        .alert(
            Text(whose == .yours ? .running("Is this your Juggluco?") : .running("Is this their Juggluco?")),
            isPresented: Binding(get: { found != nil }, set: { if !$0 { found = nil } }), presenting: found
        ) { _ in
            Button(action: choose) { Text(.running("Use This One")) }.keyboardShortcut(.defaultAction)
            Button("Cancel", role: .cancel) { focus = .address }
        } message: { found in
            Text(verbatim: Words.found(found, model.look.unit, now: PhoneClock().now))
        }
        .confirmationDialog(
            "Stop following \(Words.person(model.followed))?", isPresented: $leaves, titleVisibility: .visible
        ) {
            Button("Stop Following", role: .destructive, action: use)
            Button("Cancel", role: .cancel) {}
        } message: {
            Text(
                "Their glucose goes on here until \(Words.name(.lanJuggluco)) gives glucose. To follow them again you need a new invite."
            )
        }
        .problemAlert($problem)
        .ends(work)
    }

    // MARK: What it asks

    private func connect() {
        focus = nil
        let login = SourceLogin.juggluco(address: address, secret: secret)
        work.run {
            await Self.tryOut(login, model)
        } then: {
            switch $0 {
            case .success(.noGlucose): hasNoGlucose = true
            case .success:
                let one = model.foundJuggluco
                // the one that is read already, for the same person
                let isKnown = one?.isRead == true && model.source.kind == .lanJuggluco && model.source.person == whose
                if let one, !isKnown { found = one } else { choose() }
            case .failure(.cancelled): break
            case .failure(let why): trouble = why
            }
        }
    }

    /// iOS asks for the local network at the first try, and fails that one while its question is up: once it is answered,
    /// Juggluco is looked for again.
    private static func tryOut(_ login: SourceLogin, _ model: AppModel) async -> Result<SignedIn, SignInTrouble> {
        let first = await model.signIn(login)
        guard case .failure(.juggluco(let why)) = first, why == .networkRefused || why == .notHere else { return first }
        try? await Task.sleep(for: .seconds(0.7))
        let app = UIApplication.shared
        guard app.applicationState == .inactive else { return first }
        while app.applicationState != .active, !Task.isCancelled { try? await Task.sleep(for: .seconds(0.3)) }
        return Task.isCancelled ? .failure(.cancelled) : await model.signIn(login)
    }

    /// One person, one link: reading Juggluco ends following, which only a new invite brings back. So it is asked.
    private func choose() {
        if model.source.kind == .sukrara, model.link.state == .following { leaves = true } else { use() }
    }

    private func use() {
        work.run {
            await model.choose(whose, .lanJuggluco)
        } then: {
            problem = $0
            if $0 == nil { chosen() }
        }
    }
}

/// Its page from Settings › Source, for whom it reads already.
struct JugglucoAgainPage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        JugglucoPage(whose: model.source.person ?? .yours) { dismiss() }
    }
}

/// What no other source has: it ends at the door.
private struct OnlyHereNote: View {
    var body: some View {
        Section {
        } footer: {
            Text(.running("Away from the Wi-Fi of that phone no readings come, and nothing here warns of a low."))
                // `.primary` would be the footer's own grey
                .foregroundStyle(Color.primary)
        }
    }
}

private func openSettings(with open: OpenURLAction) {
    if let url = URL(string: UIApplication.openSettingsURLString) { open(url) }
}

/// Juggluco's rows in Settings › Source: where it is, what only the person can end, and the two sensors it may read.
struct JugglucoRows: View {
    let account: Account
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var asks: String?
    @State private var changesTo: String?

    var body: some View {
        NavigationLink(value: SourceView.SourcePage.account(.lanJuggluco, login: account.login)) {
            LabeledContent("Address") { address }
        }
        if case .trouble(.juggluco(let trouble)) = account.state { fix(trouble) }
        if let counts = account.juggluco?.counts, let other = account.juggluco?.other { two(counts, other) }
    }

    @ViewBuilder private var address: some View {
        if let host = account.juggluco?.host ?? (account.login.isEmpty ? nil : account.login) {
            Text(verbatim: host)
        } else {
            Text(.running("Found by itself"))
        }
    }

    @ViewBuilder private func fix(_ trouble: JugglucoTrouble) -> some View {
        switch trouble {
        case .notHere: Button("Try Again") { model.retry(.lanJuggluco) }
        case .networkRefused: Button("Open Settings") { openSettings(with: openURL) }
        // the row above opens the page with both
        case .secret, .notHomeAddress: EmptyView()
        case .another(let host):
            Button {
                asks = host
            } label: {
                Text(.running("Answer…"))
            }
            .confirmationDialog(
                Text(.running("Is it the same person?")),
                isPresented: Binding(get: { asks != nil }, set: { if !$0 { asks = nil } }),
                titleVisibility: .visible, presenting: asks
            ) { host in
                Button {
                    say(.samePerson, host)
                } label: {
                    Text(.running("Same Person"))
                }
                Button {
                    say(.someoneElse, host)
                } label: {
                    Text(.running("Someone Else"))
                }
                Button("Cancel", role: .cancel) { say(.notNow, host) }
            } message: { host in
                if model.source.person == .yours {
                    Text(
                        .running(
                            "The Juggluco at \(host) has none of the sensors this iPhone has read. If it is yours, on a new phone for example, your history goes on with it. If it is someone else's, Sukrara shows their glucose and keeps it apart, and stops sending yours to followers and apps."
                        ))
                } else {
                    Text(
                        .running(
                            "The Juggluco at \(host) has none of the sensors this iPhone has read. If it is the same person's, on a new phone for example, their history goes on with it. If it is someone else's, it is kept apart."
                        ))
                }
            }
        }
    }

    private func say(_ whose: JugglucoAsk.Whose, _ host: String) {
        Task { await model.tellJuggluco(.answer(whose, host: host)) }
    }

    @ViewBuilder private func two(_ counts: String, _ other: String) -> some View {
        Text(.running("Juggluco reads two sensors. Sukrara uses \(counts) until it stops, then \(other)."))
            .font(.subheadline)
            .foregroundStyle(.secondary)
        Button {
            changesTo = other
        } label: {
            Text(.running("Use the Other Now"))
        }
        .confirmationDialog(
            Text(.running("Use \(changesTo ?? other) now?")),
            isPresented: Binding(get: { changesTo != nil }, set: { if !$0 { changesTo = nil } }),
            titleVisibility: .visible, presenting: changesTo
        ) { sensor in
            Button {
                Task { await model.tellJuggluco(.use(sensor)) }
            } label: {
                Text(.running("Use It Now"))
            }
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text(
                .running(
                    "Two sensors never read quite the same. For some minutes after the change the arrow can be wrong, and so can Falling Fast and Rising Fast."
                ))
        }
    }
}
