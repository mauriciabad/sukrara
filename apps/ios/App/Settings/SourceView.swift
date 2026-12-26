// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Settings › Source: where the glucose comes from and how that does, the way to another one, and the way to none.
struct SourceView: View {
    @Environment(AppModel.self) private var model
    @State private var picksPerson = false
    @State private var change: ChangeSourceFlow.Start?
    @State private var problem: Problem?
    @State private var isStopping = false
    @State private var deletes: KeptPerson?
    @State private var work = PageWork()

    /// A page behind it.
    enum SourcePage: Hashable {
        case account(SourceKind, login: String?)
        case whose(SourceKind)
        case following
    }

    var body: some View {
        EveryMinute { now in
            List {
                if let kind = model.source.kind { current(kind, now) }
                if let next = model.source.next { waiting(next, now) }
                if model.cannotReadFile {
                    Section {
                        Text(
                            "A saved file can't be read. What comes now is kept beside it, and Sukrara keeps trying."
                        )
                    }
                }
                PumpSection(now: now)
                Section {
                    Button(model.source.kind == nil ? "Choose Source" : "Change Source") { change = .whose }
                } footer: {
                    // the one that waits says it already
                    if model.source.kind != nil, model.source.next == nil {
                        Text("The one in use goes on, with its alerts, until the new one gives glucose.")
                    }
                }
                kept(now)
                if let kind = model.source.kind { stop(kind) }
            }
        }
        .navigationTitle("Source")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(for: SourcePage.self) { destination($0) }
        .navigationDestination(isPresented: $picksPerson) {
            if let kind = model.source.kind { WhosePeopleView(kind: kind) }
        }
        .sheet(item: $change) { ChangeSourceFlow(start: $0) }
        .problemAlert($problem)
        .ends(work)
    }

    // MARK: Its sections

    @ViewBuilder private func current(_ kind: SourceKind, _ now: Date) -> some View {
        let account = model.accounts[kind]
        Section {
            ArrivesMap(now: now)
            HStack(spacing: 14) {
                ServiceLogo(kind: kind)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: Self.title(model)).font(.headline)
                    Text(verbatim: state(kind, account, now)).font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
            if kind == .sukrara, model.link.state == .following {
                NavigationLink(value: SourcePage.following) { Text("Following") }
            }
            if let account {
                if kind == .lanJuggluco {
                    JugglucoRows(account: account)
                } else {
                    LabeledContent(kind == .nightscout ? "Address" : "Account") {
                        Text(verbatim: account.login).textSelection(.enabled)
                    }
                }
                if account.careLink?.isCarePartner == true {
                    LabeledContent {
                        Text(.careLink("Care partner"))
                    } label: {
                        Text(.careLink("Kind"))
                    }
                }
                if account.people.count > 1 || account.state == .trouble(.personGone) {
                    NavigationLink(value: SourcePage.whose(kind)) {
                        LabeledContent("Whose Glucose") {
                            Text(verbatim: account.person.map(Words.person) ?? String(localized: "Not chosen"))
                        }
                    }
                }
                if let bothWays = account.bothWays {
                    BothWaysRow(isOn: bothWays, problem: $problem)
                }
                if account.isReadOnly, account.bothWays != false {
                    Text("The token can only read: what you log stays on this iPhone.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                if case .trouble(let trouble) = account.state { fix(trouble, kind, account) }
            }
        } footer: {
            if case .trouble(let trouble) = account?.state {
                Text(verbatim: Words.line(trouble, kind))
            } else if kind == .careLink {
                Text(verbatim: Words.careLinkNote)
            }
        }
    }

    @ViewBuilder private func fix(_ trouble: AccountTrouble, _ kind: SourceKind, _ account: Account) -> some View {
        switch trouble {
        case .signedOut:
            NavigationLink(value: SourcePage.account(kind, login: account.login)) {
                Text("Sign In Again").foregroundStyle(.tint)
            }
        // the row above it is the way
        case .personGone: EmptyView()
        case .terms, .notShared:
            Button("Try Again") { again(kind) }
        case .silent, .unreachable, .stopped, .locked, .clockBehind: Button("Try Again") { model.retry(kind) }
        // asking sooner only makes it longer; Juggluco's rows have their own
        case .busy, .juggluco: EmptyView()
        }
    }

    /// Who shares with the account now: a new answer may bring someone else.
    private func again(_ kind: SourceKind) {
        work.run {
            await model.signInAgain(kind)
        } then: {
            if case .success(.choose) = $0 { picksPerson = true }
        }
    }

    @ViewBuilder private func waiting(_ kind: SourceKind, _ now: Date) -> some View {
        Section {
            HStack(spacing: 14) {
                ServiceLogo(kind: kind)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: Words.name(kind)).font(.headline)
                    Text(verbatim: waitingLine(kind, now)).font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
            if kind == .sukrara, case .requested(let code?) = model.link.state {
                LabeledContent("Code, if They Ask") {
                    Text(verbatim: code).monospacedDigit().speechSpellsOutCharacters()
                }
            }
            if kind == .sensor, model.source.pairing != .paired {
                Button("Scan Your Sensor") { change = .sensor }
            }
            Button(kind == .sukrara ? "Cancel Request" : "Don't Change") {
                Task { problem = await model.keepCurrentSource() }
            }
        } header: {
            Text("Next")
        } footer: {
            Text("\(Self.title(model)) goes on until this one gives glucose.")
        }
    }

    private func waitingLine(_ kind: SourceKind, _ now: Date) -> String {
        if kind == .sukrara {
            switch model.link.state {
            case .requested:
                let who = Followed(whose: model.source.nextPerson ?? .theirs, name: model.link.name)
                return String(localized: "Waiting for \(Words.person(who)) to allow you")
            case .declined: return String(localized: "They didn't allow this phone")
            case .inviteUsed: return String(localized: "Another device used this invite")
            case .inviteExpired: return String(localized: "This invite is too old")
            case .none, .following, .revoked, .broken: break
            }
        }
        if kind == .sensor, model.source.pairing != .paired { return String(localized: "No sensor paired yet") }
        if let account = model.accounts[kind], case .trouble = account.state {
            return Words.state(account, kind, now: now)
        }
        return String(localized: "Waiting for its first reading")
    }

    @ViewBuilder private func kept(_ now: Date) -> some View {
        if !model.accounts.kept.isEmpty {
            Section {
                ForEach(model.accounts.kept) { kept in
                    HStack(spacing: 14) {
                        ServiceLogo(kind: kept.kind)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: kept.name ?? Words.name(kept.kind))
                            Text("Until \(kept.since.formatted(date: .abbreviated, time: .omitted))")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .accessibilityElement(children: .combine)
                    .swipeActions { deleteButton(kept) }
                    .contextMenu { deleteButton(kept) }
                    .confirmationDialog(
                        "Delete these readings?",
                        isPresented: Binding(get: { deletes == kept }, set: { if !$0 { deletes = nil } }),
                        titleVisibility: .visible
                    ) {
                        Button("Delete", role: .destructive) { Task { await model.delete(kept) } }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text("Its readings and treatments go from this iPhone. This can't be undone.")
                    }
                }
            } header: {
                Text("Also Kept on This iPhone")
            } footer: {
                Text("From before. They show again when you read the same person here.")
            }
        }
    }

    /// Not `role: .destructive`: iOS would take the row away before the person has answered.
    private func deleteButton(_ kept: KeptPerson) -> some View {
        Button("Delete", systemImage: "trash") { deletes = kept }.tint(.red)
    }

    @ViewBuilder private func stop(_ kind: SourceKind) -> some View {
        switch kind {
        // *Stop Following* is on its page; a sensor is let go of on its own
        case .sukrara, .sensor: EmptyView()
        case .libreLinkUp, .dexcomShare, .careLink, .nightscout, .lanJuggluco:
            let isSite = kind == .nightscout || kind == .lanJuggluco
            Section {
                Button(isSite ? "Disconnect" : "Sign Out", role: .destructive) { isStopping = true }
                    .confirmationDialog(
                        "Stop reading \(Words.name(kind))?", isPresented: $isStopping, titleVisibility: .visible
                    ) {
                        Button(isSite ? "Disconnect" : "Sign Out", role: .destructive) {
                            Task { problem = await model.signOut(kind) }
                        }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text(
                            "Glucose and alerts stop here until you choose another source. The readings stay on this iPhone."
                        )
                    }
            }
        }
    }

    // MARK: Words

    /// "LibreLinkUp", "Ana's Sukrara".
    static func title(_ model: AppModel) -> String {
        guard model.source.kind == .sukrara else { return Words.name(model.source.kind) }
        if model.source.person == .yours { return String(localized: "Your Other Phone") }
        return model.link.name.map { String(localized: "\($0)'s Sukrara") } ?? String(localized: "Another Sukrara")
    }

    private func state(_ kind: SourceKind, _ account: Account?, _ now: Date) -> String {
        if let account { return Words.state(account, kind, now: now) }
        if kind == .sukrara {
            if case .requested = model.link.state {
                return String(localized: "Waiting for \(Words.person(model.followed)) to allow you")
            }
            return Words.lastHeard(model.link.heard, now: now)
        }
        if model.source.lacksSensor { return String(localized: "No sensor paired yet") }
        guard model.why.state == .live, let newest = model.readings.last else {
            return Words.noReadings(model.why.state, model.followed, kind)
        }
        let last = Words.lastReading(Date(timeIntervalSince1970: newest.t), now: now)
        return last.prefix(1).localizedUppercase + last.dropFirst()
    }

    // MARK: What it opens

    @ViewBuilder private func destination(_ page: SourcePage) -> some View {
        switch page {
        case .account(.lanJuggluco, _): JugglucoAgainPage()
        case .account(let kind, let login): SignInAgainPage(kind: kind, login: login)
        case .whose(let kind): WhosePeopleView(kind: kind)
        case .following: FollowingView()
        }
    }
}

/// The account in use, its password given anew.
private struct SignInAgainPage: View {
    let kind: SourceKind
    let login: String?
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        AccountPage(kind: kind, whose: model.source.person ?? .yours, login: login) { dismiss() }
    }
}

/// The people who share with the account, the one who is read checked.
struct WhosePeopleView: View {
    let kind: SourceKind
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var problem: Problem?
    @State private var work = PageWork()
    @State private var asked: Account.Person?

    var body: some View {
        List {
            Section {
                ForEach(model.accounts[kind]?.people ?? []) { person in
                    Button {
                        if person.id != model.accounts[kind]?.reads { asked = person }
                    } label: {
                        HStack {
                            Text(verbatim: Words.person(person))
                            Spacer()
                            if person.id == model.accounts[kind]?.reads {
                                Image(systemName: "checkmark").foregroundStyle(Color.accentColor).fontWeight(.semibold)
                            }
                        }
                        .contentShape(.rect)
                    }
                    .tint(.primary)
                    .accessibilityAddTraits(person.id == model.accounts[kind]?.reads ? .isSelected : [])
                    .confirmationDialog(
                        "Show \(Words.person(person))'s glucose?",
                        isPresented: Binding(get: { asked == person }, set: { if !$0 { asked = nil } }),
                        titleVisibility: .visible
                    ) {
                        Button("Show") { read(person) }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text(
                            "Readings, treatments and alerts are theirs from then on. The ones from before are kept apart."
                        )
                    }
                }
            } footer: {
                Text("The people who share with this account.")
            }
        }
        .navigationTitle("Whose Glucose")
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        .ends(work)
    }

    private func read(_ person: Account.Person) {
        work.run { () -> Problem? in
            if let problem = await model.read(person, from: kind) { return problem }
            return await model.choose(model.source.person ?? .theirs, kind)
        } then: { answer in
            problem = answer
            if answer == nil { dismiss() }
        }
    }
}
