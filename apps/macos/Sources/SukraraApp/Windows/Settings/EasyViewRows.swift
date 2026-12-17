// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Source › Medtrum Nano (docs/54 I5; the account in the Keychain `pump.easyViewSecret`, which only the
/// source reads and writes): sign in with an EasyView follower account, whose pump, how it's going and its way out,
/// sign out. Android's `EasyViewPage` with the same words (`in_mt_*`).
@Observable
public final class EasyViewModel {
    /// What the source said last (the app model's), `.off` when nothing feeds it.
    @ObservationIgnored var snapshot: () -> EasyViewSnapshot = { .off }
    /// This run may call the internet (false in dev, fixture and snapshot runs).
    @ObservationIgnored var available: () -> Bool = { false }
    @ObservationIgnored var signIn:
        (_ email: String, _ password: String, _ server: String) async -> EasyViewConnectResult? =
            { _, _, _ in nil }
    @ObservationIgnored var pickSource: (_ uid: String) -> Void = { _ in }
    @ObservationIgnored var retry: () -> Void = {}
    /// The account was accepted (`SettingsModel.signedInToEasyView`).
    @ObservationIgnored var signedIn: () -> Void = {}
    @ObservationIgnored var signOutSource: () -> Void = {}
    /// "Now" for the status line (tests and snapshots pin it).
    @ObservationIgnored var now: () -> Date = Date.init
    /// Feedback that confirms or rejects (a trackpad tap).
    @ObservationIgnored var haptic: (_ ok: Bool) -> Void = { ok in
        NSHapticFeedbackManager.defaultPerformer.perform(ok ? .levelChange : .generic, performanceTime: .now)
    }

    /// Bumped by every snapshot, so the rows redraw.
    var revision = 0
    /// The sign-in sheet shows.
    var signingIn = false
    var emailDraft = ""
    /// Never stored here: it goes to the source, which keeps it in the Keychain only once EasyView accepts it.
    var passwordDraft = ""
    var serverDraft = EasyView.defaultServer
    var busy = false
    /// The last *Sign In* answer (shown until the fields change).
    var result: EasyViewConnectResult?
    var signingOut = false

    var current: EasyViewSnapshot {
        _ = revision
        return snapshot()
    }

    /// *Sign In* / *Sign In Again*: the sheet, the saved email and server filled in.
    func open() {
        let s = current
        emailDraft = s.email
        serverDraft = s.server
        passwordDraft = ""
        result = nil
        signingIn = true
    }

    func edited() { result = nil }

    @MainActor func connect() async {
        let email = emailDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !email.isEmpty, !passwordDraft.isEmpty, !busy else { return }
        busy = true
        let answer = await signIn(email, passwordDraft, serverDraft)
        busy = false
        result = answer
        if answer == .connected {
            haptic(true)
            passwordDraft = ""
            signingIn = false
            signedIn()
        } else if answer != nil {
            haptic(false)
        }
    }

    /// *Sign Out* (confirmed).
    func signOut() {
        signingOut = false
        passwordDraft = ""
        result = nil
        signOutSource()
    }

    /// A problem *Sign In* met, in words (nil = none).
    static func problem(_ r: EasyViewConnectResult?) -> String? {
        switch r {
        case .badCredentials: L10n.t("EasyView refused the email or password")
        case .rateLimited: L10n.t("EasyView asked to wait: try again later")
        case .unreachable, .offline: L10n.t("Couldn't reach EasyView")
        case .connected, nil: nil
        }
    }

    /// The server's name.
    static func serverName(_ server: String) -> String {
        server == "fr" ? L10n.t("France") : L10n.t("Europe and others")
    }
}

/// How the EasyView source is doing in words, with its symbol and the one action that helps.
struct EasyViewStatus: Equatable {
    enum Action: Equatable { case signIn, tryAgain }
    var text: String
    var symbol: String
    var action: Action?

    static func of(_ s: EasyViewSnapshot, now: Date) -> EasyViewStatus? {
        switch s.signInAgain && s.health == .off ? .signedOut : s.health {
        case .off: return nil
        case .connecting: return EasyViewStatus(text: L10n.t("Connecting…"), symbol: "arrow.triangle.2.circlepath")
        case .live:
            let minutes = s.lastData.map { max(0, Int(now.timeIntervalSince($0) / 60)) } ?? 0
            return EasyViewStatus(
                text: L10n.t("Last pump data \(NightscoutStatus.ago(minutes))"), symbol: "dot.radiowaves.up.forward")
        case .offline:
            return EasyViewStatus(
                text: L10n.t("No internet on this Mac: it catches up when it's back"), symbol: "wifi.slash")
        case .unreachable:
            return EasyViewStatus(
                text: L10n.t("EasyView doesn't answer: Sukrara tries again by itself"), symbol: "network.slash",
                action: .tryAgain)
        case .signedOut:
            return EasyViewStatus(
                text: L10n.t("EasyView refused the password: sign in again"), symbol: "lock", action: .signIn)
        case .rateLimited:
            return EasyViewStatus(
                text: L10n.t("EasyView asked to wait: Sukrara tries again later"), symbol: "hourglass")
        case .notShared:
            return EasyViewStatus(
                text: L10n.t("No one with a Medtrum pump shares with this account"),
                symbol: "person.crop.circle.badge.questionmark", action: .tryAgain)
        case .choose:
            return EasyViewStatus(
                text: L10n.t("Several people share with this account: pick whose pump"),
                symbol: "person.2.circle")
        case .noPump:
            return EasyViewStatus(
                text: L10n.t("Their account has no pump data"), symbol: "clock.badge.questionmark", action: .tryAgain)
        }
    }
}

/// Settings › Source › *Medtrum Nano*: whether the pump shows and whose it is (`PumpWhoseSection`), the EasyView account it
/// is read from, whom that follows, how it's going and its way out (*Sign Out…*, confirmed).
struct MedtrumPage: View {
    let model: SettingsModel

    var body: some View {
        Form {
            PumpWhoseSection(model: model) {
                PageHeader(title: SettingsPage.medtrum.title, pump: .medtrum, back: model.back)
            }
            EasyViewSection(model: model.easyView)
        }
        .formStyle(.grouped)
    }
}

private struct EasyViewSection: View {
    @Bindable var model: EasyViewModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let s = model.current
        Section {
            LabeledContent {
                if s.email.isEmpty {
                    Button(L10n.t("Sign In…")) { model.open() }
                        .greyed(
                            .unless(model.available(), L10n.t("Not available in this run (development or test build)."))
                        )
                } else {
                    Text(s.email).foregroundStyle(.secondary).textSelection(.enabled)
                }
            } label: {
                ServiceLabel(L10n.t("Account"), service: .easyView)
            }
            if !s.email.isEmpty {
                LabeledContent {
                    Text(EasyViewModel.serverName(s.server))
                } label: {
                    ServiceLabel(L10n.t("Server"), symbol: "globe")
                }
                let pumps = s.people.filter(\.pump)
                if pumps.count > 1 {
                    Picker(selection: Binding(get: { s.picked }, set: { model.pickSource($0) })) {
                        if !pumps.contains(where: { $0.uid == s.picked }) {
                            Text(L10n.t("Pick someone")).tag(s.picked)
                        }
                        ForEach(pumps, id: \.uid) { p in Text(p.name.isEmpty ? p.uid : p.name).tag(p.uid) }
                    } label: {
                        ServiceLabel(L10n.t("The account follows"), symbol: "person.crop.circle")
                    }
                } else if !s.name.isEmpty {
                    LabeledContent {
                        Text(s.name)
                    } label: {
                        ServiceLabel(L10n.t("The account follows"), symbol: "person.crop.circle")
                    }
                }
                if let status = EasyViewStatus.of(s, now: model.now()) {
                    EasyViewStatusRow(model: model, status: status)
                }
            }
        } header: {
            Text(verbatim: "EasyView")
        } footer: {
            VStack(alignment: .leading, spacing: 4) {
                Text(
                    L10n.t(
                        "Sign in with an EasyView follower account (the one EasyFollow uses). Sukrara shows the pump's state, active insulin, insulin left and the patch's time."
                    ))
                Text(
                    L10n.t(
                        "Read the way EasyFollow reads it. Boluses aren't shown: EasyView doesn't say which were automatic."
                    ))
            }
            .formFooter()
        }
        .sheet(isPresented: $model.signingIn) { EasyViewSignIn(model: model) }
        if !s.email.isEmpty {
            Section {
                HStack {
                    Spacer()
                    Button(L10n.t("Sign Out of EasyView…")) { model.signingOut = true }
                }
            }
            .confirmationDialog(L10n.t("Sign out of EasyView?"), isPresented: $model.signingOut) {
                Button(L10n.t("Sign Out"), role: .destructive) { model.signOut() }
                Button(L10n.t("Cancel"), role: .cancel) { model.signingOut = false }
            } message: {
                Text(L10n.t("The pump stops showing until you sign in again. What it showed stays in the history."))
            }
        }
    }
}

/// How the account is doing, with the one action that helps; read once by VoiceOver when it changes.
private struct EasyViewStatusRow: View {
    let model: EasyViewModel
    let status: EasyViewStatus
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            let status = EasyViewStatus.of(model.current, now: model.now()) ?? status
            HStack(alignment: .firstTextBaseline) {
                Label(status.text, systemImage: status.symbol)
                    .fixedSize(horizontal: false, vertical: true)
                    .id(status.symbol)
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .leading)))
                Spacer()
                switch status.action {
                case .signIn: Button(L10n.t("Sign In Again")) { model.open() }
                case .tryAgain: Button(L10n.t("Try Again"), action: model.retry)
                case nil: EmptyView()
                }
            }
            .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35), value: status)
            .accessibilityElement(children: .combine)
            .onChange(of: status.symbol) { _, _ in
                AccessibilityNotification.Announcement(status.text).post()
            }
        }
    }
}

/// The sign-in sheet: email and password (AutoFill offers a saved sign-in), the server, *Sign In* with its progress,
/// a problem said once, *Cancel*.
struct EasyViewSignIn: View {
    @Bindable var model: EasyViewModel
    @FocusState private var passwordFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(L10n.t("Sign in to EasyView")).font(.headline)
            Form {
                TextInput(label: L10n.t("Email"), text: $model.emailDraft, content: .username)
                    .onChange(of: model.emailDraft) { _, _ in model.edited() }
                    .onSubmit { passwordFocused = true }
                VStack(alignment: .leading, spacing: 4) {
                    TextInput(label: L10n.t("Password"), text: $model.passwordDraft, secure: true, content: .password)
                        .focused($passwordFocused)
                        .onChange(of: model.passwordDraft) { _, _ in model.edited() }
                        .onSubmit { Task { await model.connect() } }
                    Text(L10n.t("Sent only to Medtrum")).font(.caption).foregroundStyle(.secondary)
                }
                Picker(L10n.t("Server"), selection: $model.serverDraft) {
                    Text(L10n.t("Europe and others")).tag("eu")
                    Text(L10n.t("France")).tag("fr")
                }
            }
            if model.busy {
                Label(L10n.t("Signing in…"), systemImage: "arrow.triangle.2.circlepath").foregroundStyle(.secondary)
            } else if let p = EasyViewModel.problem(model.result) {
                Notice(p, tone: model.result == .badCredentials ? .error : .warning)
            }
            DialogButtons(
                L10n.t("Sign In"),
                greyed: .during(model.busy)
                    ?? .unless(
                        !model.passwordDraft.isEmpty
                            && !model.emailDraft.trimmingCharacters(in: .whitespaces).isEmpty,
                        L10n.t("Type your email and password")),
                cancel: { model.signingIn = false }
            ) { Task { await model.connect() } }
        }
        .padding(20)
        .frame(width: 400)
    }
}
