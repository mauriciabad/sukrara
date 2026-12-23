// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Source and setup's Connect with Dexcom Share as the source (docs/56; schema `source.dexcomShareAccount`,
/// the account in the Keychain `source.dexcomShareSecret`, which only the source reads and writes): sign in, an account
/// without glucose and its ways out, how it's going, sign out. One tap makes one try: too many refused ones lock the
/// person's own Dexcom app.
@Observable
public final class DexcomShareModel {
    @ObservationIgnored let store: any SettingsStoring
    /// What the source said last (the app model's), `.off` when nothing feeds it.
    @ObservationIgnored var snapshot: () -> DexcomShareSnapshot = { .off }
    /// The sensor started by hand: Dexcom Share says nothing of it.
    @ObservationIgnored var sensor: () -> WearerSensor? = { nil }
    /// This run may call the internet (false in dev, fixture and snapshot runs).
    @ObservationIgnored var available: () -> Bool = { false }
    /// The source's *Sign In* and *Try Again* (nil = cancelled, or no source in this run).
    @ObservationIgnored var signIn:
        (_ region: DexcomShare.Region, _ name: String, _ password: String) async -> DexcomShareResult? = { _, _, _ in
            nil
        }
    @ObservationIgnored var checkSource: () async -> DexcomShareResult? = { nil }
    /// The answer to *Is it the same person?* (nil = *Cancel*).
    @ObservationIgnored var settle: (_ same: Bool?) async -> Void = { _ in }
    @ObservationIgnored var signOutSource: () -> Void = {}
    @ObservationIgnored var retry: () -> Void = {}
    /// "Now" for the status line (tests and snapshots pin it).
    @ObservationIgnored var now: () -> Date = Date.init
    /// Feedback that confirms or rejects (a trackpad tap; tests count them).
    @ObservationIgnored var haptic: (_ ok: Bool) -> Void = { ok in
        NSHapticFeedbackManager.defaultPerformer.perform(ok ? .levelChange : .generic, performanceTime: .now)
    }

    /// The country asked for, this Mac's own first.
    var regionDraft: DexcomShare.Region
    var nameDraft = ""
    /// Never stored here: it goes to the source, which keeps it in the Keychain only once Dexcom accepts it.
    var passwordDraft = ""
    /// A sign-in or *Try Again* on its way.
    var busy = false
    @ObservationIgnored private var task: Task<Void, Never>?
    /// The last *Sign In* / *Try Again* answer (shown until the fields change).
    var result: DexcomShareResult?
    /// *Change Account*: the form over a signed-in account (*Keep This Account* goes back).
    var changing = false
    /// The account signed in while this Mac holds another one's readings or log: *Is it the same person?* first.
    var confirming: String?
    var signingOut = false
    /// *Sign In Again* asked for the password field (it takes the focus).
    var signInRequests = 0
    private var revision = 0

    init(store: any SettingsStoring, country: String? = Locale.current.region?.identifier) {
        self.store = store
        regionDraft = DexcomShare.Region.of(country: country)
    }

    /// The account it reads (schema `source.dexcomShareAccount`; "" = none).
    var account: String {
        _ = revision
        return store.value(MacSettings.dexcomShareAccount)
    }

    /// What the step and the rows show now.
    enum Mode: Equatable { case form, noGlucose, connected }

    var mode: Mode {
        let s = snapshot()
        // the account is there, only the Keychain won't give it now: its status says so, not a sign-in form
        if !changing && s.pending == nil && s.keychainUnreadable && !account.isEmpty { return .connected }
        if changing || s.name.isEmpty { return .form }
        // a sign-in with glucose that waits for the person's word: the question is over the form
        if let waits = s.pending { return waits == .glucose ? .form : .noGlucose }
        if s.signInAgain { return .form }
        return account.isEmpty || account != s.account ? .noGlucose : .connected
    }

    /// Another account is used already: *Keep This Account* leaves the form, or the sign-in that waits.
    var keeps: Bool {
        let s = snapshot()
        return !account.isEmpty && !s.signInAgain && (changing || s.pending != nil)
    }

    /// How it's going, in the states every online source has.
    var health: SourceHealth.State { snapshot().health(at: now(), sensor: sensor()) }

    /// When the typed account may be tried again (nil = now): Dexcom locked it.
    var wait: Date? {
        _ = revision
        return snapshot().wait(region: regionDraft, name: nameDraft, at: now())
    }

    /// Waits for the lock's end, then *Sign In* works again (cancelled with the form, or by another account typed).
    @MainActor func unlocks(at end: Date?) async {
        guard let end else { return }
        while now() < end {
            // the wall clock, looked at again: a Mac that slept through it finds it over
            do { try await Task.sleep(for: .seconds(min(10, max(1, end.timeIntervalSince(now()))))) } catch { return }
        }
        revision += 1
    }

    /// The form appears: the saved country and name filled in (a password is never shown).
    func open() {
        guard nameDraft.isEmpty else { return }
        let s = snapshot()
        nameDraft = s.name
        if let region = s.region { regionDraft = region }
    }

    /// A field changed: the last answer goes.
    func edited() { if !busy { result = nil } }

    /// *Sign In*: one try.
    @MainActor func connect() {
        let name = nameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, !passwordDraft.isEmpty, !busy, wait == nil else { return }
        let (region, password) = (regionDraft, passwordDraft)
        run { [signIn] in await signIn(region, name, password) }
    }

    /// *Try Again* on an account without glucose: it is asked again, with no password.
    @MainActor func check() {
        guard !busy else { return }
        run { [checkSource] in await checkSource() }
    }

    @MainActor private func run(_ ask: @escaping () async -> DexcomShareResult?) {
        busy = true
        result = nil
        task = Task {
            let answer = await ask()
            // *Cancel* went back to the form already
            guard !Task.isCancelled else { return }
            busy = false
            task = nil
            handle(answer)
        }
    }

    /// The try on its way, awaited by tests.
    @MainActor func settled() async { await task?.value }

    /// *Cancel* while signing in: the fields stay as they were typed.
    @MainActor func cancel() {
        task?.cancel()
        task = nil
        busy = false
    }

    private func handle(_ answer: DexcomShareResult?) {
        result = answer
        guard let answer else { return }
        guard case .connected(let identity, let glucose, let other) = answer else { return haptic(false) }
        haptic(glucose)
        passwordDraft = ""
        changing = false
        if glucose {
            if other { confirming = identity } else { write(identity) }
        } else if !other, account != identity {
            // the account read before is gone, and this one has nothing to read yet
            write("")
        }
    }

    /// *Use It Anyway* on an account without glucose: its readings come once there are some.
    func useAnyway() {
        let s = snapshot()
        if s.pending != nil { confirming = s.account } else { write(s.account) }
    }

    /// The answer to *Is it the same person?* The account is taken at once: the dialog clears `confirming` as it closes.
    @MainActor func answer(same: Bool) {
        guard let identity = confirming else { return }
        confirming = nil
        task = Task {
            await settle(same)
            // somebody else's sensor started some other time
            if !same { store.set(0.0, for: MacSettings.manualStart) }
            write(identity)
        }
    }

    /// *Cancel*, or *Keep This Account*: the sign-in that waits is forgotten, the account used stays.
    @MainActor func keep() async {
        confirming = nil
        result = nil
        passwordDraft = ""
        let kept = !account.isEmpty
        changing = !kept
        await settle(nil)
        nameDraft = snapshot().name
        if let region = snapshot().region { regionDraft = region }
        changing = false
    }

    /// Saves the account to read: the app hands it to the source.
    private func write(_ identity: String) {
        store.set(identity, for: MacSettings.dexcomShareAccount)
        revision += 1
    }

    /// *Change Account*: the form, its fields as the account has them.
    func change() {
        nameDraft = ""
        open()
        result = nil
        changing = true
    }

    /// The status's *Sign In Again*: the form with the country and the name, the password field focused.
    func signInAgain() {
        passwordDraft = ""
        change()
        signInRequests += 1
    }

    /// *Sign Out* (confirmed): the account goes, no glucose arrives until a new sign-in; the readings stay.
    func signOut() {
        signingOut = false
        write("")
        nameDraft = ""
        passwordDraft = ""
        result = nil
        changing = false
        signOutSource()
    }

    static func country(_ region: DexcomShare.Region) -> String {
        switch region {
        case .us: L10n.t("United States")
        case .jp: L10n.t("Japan")
        case .ous: L10n.t("Another country")
        }
    }

    /// A problem *Sign In* or *Try Again* met, in words (nil = none to show; a locked account says so by its time).
    static func problem(_ r: DexcomShareResult?) -> String? {
        switch r {
        case .refused(let again):
            let what = L10n.t(
                "Dexcom refused it and doesn't say what is wrong: check the country, the username and the password. Some accounts only take the username, not the email."
            )
            return again
                ? what + " " + L10n.t("More wrong tries lock the account for a while, in the Dexcom app too.") : what
        case .rateLimited: return L10n.t("Dexcom asks to wait after too many sign-ins. Try again in a few minutes.")
        case .unreachable: return L10n.t("Dexcom doesn't answer. Try again in a moment.")
        case .offline: return L10n.t("No internet. Connect and try again.")
        case .stopped: return DexcomShareStatus.stopped
        case .connected, .locked, nil: return nil
        }
    }
}

/// How Dexcom Share is doing in words (contracts/sources/health.json, docs/56 "Texts"): the status line, its symbol in
/// the text's colour, and the one action that helps.
struct DexcomShareStatus: Equatable {
    enum Action: Equatable { case signIn, tryAgain }
    var text: String
    var symbol: String
    var action: Action?
    /// Dexcom's own page says whether it is down for everybody.
    var page = false

    /// Dexcom's page of outages (dexcom.com links it as *System Status*).
    static let statusPage = URL(string: "https://status.dexcom.com")!

    static var stopped: String {
        L10n.t("Dexcom Share stopped answering Sukrara: Dexcom changed it. An update of Sukrara may bring it back.")
    }

    static func of(_ s: DexcomShareSnapshot, sensor: WearerSensor?, now: Date) -> DexcomShareStatus {
        let ago = s.readings.last.map { NightscoutStatus.ago(max(0, Int(now.timeIntervalSince($0.t) / 60))) }
        if let t = SourceTrouble.status(SourceTrouble.of(s)) {
            return DexcomShareStatus(
                text: t.text, symbol: t.symbol, action: t.tryAgain ? .tryAgain : s.accountLost ? .signIn : nil)
        }
        switch s.health(at: now, sensor: sensor) {
        case .connecting:
            return DexcomShareStatus(text: L10n.t("Connecting…"), symbol: "arrow.triangle.2.circlepath")
        case .live:
            return DexcomShareStatus(
                text: L10n.t("Live · last reading \(ago ?? "")"), symbol: "dot.radiowaves.up.forward")
        case .late:
            return DexcomShareStatus(text: L10n.t("Late · last reading \(ago ?? "")"), symbol: "clock")
        case .noNewReadings:
            guard let ago else {
                return DexcomShareStatus(
                    text: L10n.t(
                        "Dexcom Share has no glucose. In the Dexcom app, Connections › Share must be on with at least one follower."
                    ), symbol: "clock.badge.questionmark", action: .tryAgain)
            }
            return DexcomShareStatus(
                text: L10n.t(
                    "Nothing new from Dexcom Share: its last reading was \(ago). Check that the phone with the Dexcom app is on and has internet."
                ), symbol: "clock.badge.questionmark", action: .tryAgain)
        case .offline:
            return DexcomShareStatus(
                text: L10n.t("No internet. Sukrara catches up when you're back."), symbol: "wifi.slash")
        case .signedOut:
            return DexcomShareStatus(
                text: L10n.t("Dexcom refused the password. Sign in again."), symbol: "lock", action: .signIn)
        case .rateLimited:
            return DexcomShareStatus(
                text: L10n.t("Dexcom asked Sukrara to wait after too many sign-ins. It tries again by itself."),
                symbol: "hourglass")
        case .stopped:
            return DexcomShareStatus(text: stopped, symbol: "xmark.octagon", action: .tryAgain)
        case .warmingUp:
            return DexcomShareStatus(text: NightscoutStatus.warmup(sensor, now: now), symbol: "hourglass")
        case .unreachable, .actionNeeded, .notShared, .maintenance:
            return DexcomShareStatus(
                text: L10n.t("Dexcom doesn't answer. Sukrara tries again by itself."), symbol: "network.slash",
                action: .tryAgain, page: true)
        }
    }
}

/// The status line with its action, cross-fading as it changes (a fade with Reduce Motion), read once by VoiceOver
/// when it changes.
struct DexcomShareStatusRow: View {
    @Bindable var model: DexcomShareModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            let status = DexcomShareStatus.of(model.snapshot(), sensor: model.sensor(), now: model.now())
            HStack(alignment: .firstTextBaseline) {
                Label {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(status.text)
                        if status.page { DexcomStatusPageLink() }
                    }
                } icon: {
                    Image(systemName: status.symbol)
                }
                .fixedSize(horizontal: false, vertical: true)
                .id(status.symbol)
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .leading)))
                Spacer()
                switch status.action {
                case .signIn: Button(L10n.t("Sign In Again"), action: model.signInAgain)
                case .tryAgain: Button(L10n.t("Try Again"), action: model.retry)
                case nil: EmptyView()
                }
            }
            .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35), value: status)
            .onChange(of: status.symbol) { _, _ in
                AccessibilityNotification.Announcement(status.text).post()
            }
        }
    }
}

/// *Dexcom's status page*, in the browser.
private struct DexcomStatusPageLink: View {
    var body: some View {
        Link(L10n.t("Dexcom's status page"), destination: DexcomShareStatus.statusPage).font(.callout)
    }
}

/// The country, the name and the password (AutoFill offers a saved sign-in), *Sign In* with its progress and *Cancel*,
/// and a refused or locked account under the fields (`DexcomShareTrouble` says the other problems).
struct DexcomShareForm: View {
    @Bindable var model: DexcomShareModel
    /// In setup's columns, not among the rows of Settings.
    var inSetup = false
    @FocusState private var passwordFocused: Bool

    var body: some View {
        Picker(selection: $model.regionDraft) {
            ForEach([DexcomShare.Region.us, .jp, .ous], id: \.self) { Text(DexcomShareModel.country($0)).tag($0) }
        } label: {
            ServiceLabel(L10n.t("Country of residence"), symbol: "globe")
        }
        .onChange(of: model.regionDraft) { _, _ in model.edited() }
        .greyed(.during(model.busy))
        LabeledContent {
            VStack(alignment: .leading, spacing: 4) {
                TextInput(label: L10n.t("Username, email or phone"), text: $model.nameDraft, content: .username)
                    .onChange(of: model.nameDraft) { _, _ in model.edited() }
                    .onSubmit { passwordFocused = true }
                    .greyed(.during(model.busy))
                Text(L10n.t("A phone number starts with + and the country code"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        } label: {
            ServiceLabel(L10n.t("Username, email or phone"), service: .dexcom)
        }
        let wait = model.wait
        LabeledContent {
            VStack(alignment: .leading, spacing: 8) {
                TextInput(label: L10n.t("Password"), text: $model.passwordDraft, secure: true, content: .password)
                    .focused($passwordFocused)
                    .onChange(of: model.passwordDraft) { _, _ in model.edited() }
                    .onSubmit(model.connect)
                    .greyed(.during(model.busy))
                // setup's columns: as a row of its own the notice makes the form wider than its window
                if inSetup { refusal(wait) }
            }
        } label: {
            ServiceLabel(L10n.t("Password"), symbol: "key")
        }
        .onChange(of: model.signInRequests, initial: true) { _, asked in if asked > 0 { passwordFocused = true } }
        if !inSetup { refusal(wait) }
        // the lock ends by itself: the button comes back without a click
        buttons(wait).task(id: wait) { await model.unlocks(at: wait) }
    }

    /// What the account's own problem is: locked (until when is under the button), or refused.
    @ViewBuilder private func refusal(_ wait: Date?) -> some View {
        if wait != nil {
            Notice(
                L10n.t(
                    "Dexcom locked this account for a while after too many wrong tries. Each new try makes it longer.")
            )
        } else if case .refused = model.result, let p = DexcomShareModel.problem(model.result) {
            Notice(p, tone: .error)
        }
    }

    private func buttons(_ wait: Date?) -> some View {
        LabeledContent {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                // Return signs in while the form shows (the step's Continue waits for the first answer)
                Button(model.busy ? L10n.t("Signing In…") : L10n.t("Sign In"), action: model.connect)
                    .keyboardShortcut(.defaultAction)
                    .greyed(greyed(wait), reason: wait == nil ? .onClick : .under)
                if model.busy {
                    ProgressView().controlSize(.small)
                    Button(L10n.t("Cancel"), role: .cancel, action: model.cancel)
                } else if model.keeps {
                    Button(L10n.t("Keep This Account")) { Task { await model.keep() } }
                }
            }
        } label: {
            EmptyView()
        }
    }

    private func greyed(_ wait: Date?) -> Greyed? {
        if let wait { return Greyed(reason: L10n.t("Wait until \(SukraraCore.Clock.time(wait))")) }
        return .during(model.busy)
            ?? .unless(
                !model.passwordDraft.isEmpty && !model.nameDraft.trimmingCharacters(in: .whitespaces).isEmpty,
                L10n.t("Type your name and password"))
    }
}

/// A problem that isn't the account's (no answer, no internet, asked to wait, stopped), under the form.
struct DexcomShareTrouble: View {
    let model: DexcomShareModel

    var body: some View {
        if case .refused = model.result {
        } else if let p = DexcomShareModel.problem(model.result) {
            Notice(p) {
                if model.result == .unreachable { DexcomStatusPageLink() }
            }
        }
    }
}

/// Which account the form takes, and what must be on in the Dexcom app.
struct DexcomShareIntro: View {
    var body: some View {
        Text(
            L10n.t(
                "Use the account of the Dexcom app on the phone with the sensor. In that app, Connections › Share must be on with at least one follower: you can invite yourself. A Dexcom Follow account doesn't work here."
            )
        )
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// The note every Dexcom Share place carries once: Dexcom's terms don't allow it, and Share may change or stop (docs/56 D9).
struct DexcomShareNote: View {
    static var text: String {
        L10n.t(
            "Dexcom's terms don't allow other apps to sign in, and it can change or stop Share any day. Sukrara tells you if it does."
        )
    }

    var body: some View {
        Text(Self.text)
            .font(.caption)
            .foregroundStyle(.secondary)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// *Is it the same person?*, before another account's glucose replaces what this Mac holds: Dexcom Share says no name,
/// so only the person knows. Nothing is deleted (`KeptHistory`).
struct DexcomShareConfirm: ViewModifier {
    @Bindable var model: DexcomShareModel

    func body(content: Content) -> some View {
        content.question(
            Self.question(model),
            isPresented: Binding(get: { model.confirming != nil }, set: { if !$0 { model.confirming = nil } }))
    }

    static func question(_ model: DexcomShareModel) -> Question {
        Question.whose(
            L10n.t(
                "The readings on this Mac came from another Dexcom account. If this one is the same person's, the history goes on with it. If it's someone else's, the history stays apart, and comes back if the first account is read again."
            ), same: { model.answer(same: true) }, another: { model.answer(same: false) },
            cancelled: { Task { await model.keep() } })
    }
}

/// Signed in, and the account has no glucose: what to look at in the Dexcom app, and the ways on.
struct DexcomShareNoGlucose: View {
    @Bindable var model: DexcomShareModel

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(L10n.t("Signed in, but no glucose yet"), systemImage: "clock.badge.questionmark").font(.headline)
            Text(model.snapshot().name).foregroundStyle(.secondary).textSelection(.enabled)
            VStack(alignment: .leading, spacing: 6) {
                point(L10n.t("In the Dexcom app, Connections › Share is on with at least one follower"))
                point(L10n.t("It is the account of the phone with the sensor"))
                point(L10n.t("The sensor is running and that phone has internet"))
            }
            if let p = DexcomShareModel.problem(model.result) { Notice(p) }
            HStack {
                Button(model.busy ? L10n.t("Trying…") : L10n.t("Try Again"), action: model.check)
                    .greyed(.during(model.busy))
                Button(L10n.t("Use It Anyway"), action: model.useAnyway).greyed(.during(model.busy))
                Button(L10n.t("Change Account"), action: model.change).greyed(.during(model.busy))
                if model.keeps {
                    Button(L10n.t("Keep This Account")) { Task { await model.keep() } }.greyed(.during(model.busy))
                }
            }
        }
    }

    private func point(_ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(verbatim: "•").accessibilityHidden(true)
            Text(text).fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// Settings › Source with Dexcom Share: how it's going, the account (*Change Account…*, the form while signed out),
/// *Sign Out of Dexcom Share…* (confirmed). The password is never shown.
struct DexcomShareRows: View {
    @Bindable var model: DexcomShareModel
    let back: () -> Void

    var body: some View {
        let snap = model.snapshot()
        Section {
            if !model.available() {
                Text(L10n.t("Not available in this run (development or test build).")).foregroundStyle(.secondary)
            }
            switch model.mode {
            case .form:
                if (snap.signInAgain || snap.accountLost) && model.result == nil && !model.busy {
                    Notice(DexcomShareStatus.of(snap, sensor: model.sensor(), now: model.now()).text)
                }
                // nobody signed in here yet: which account, as in Connect
                if snap.name.isEmpty { DexcomShareIntro() }
                DexcomShareForm(model: model)
                DexcomShareTrouble(model: model)
            case .noGlucose: DexcomShareNoGlucose(model: model)
            case .connected:
                DexcomShareStatusRow(model: model)
                LabeledContent {
                    HStack {
                        Text(snap.name).textSelection(.enabled)
                        Button(L10n.t("Change Account…"), action: model.change)
                    }
                } label: {
                    ServiceLabel(L10n.t("Account"), service: .dexcom)
                }
            }
        } header: {
            PageHeader(title: SourceChoiceModel.title(.dexcomShare), service: .dexcom, back: back)
        } footer: {
            Text(DexcomShareNote.text).formFooter()
        }
        .onAppear(perform: model.open)
        .modifier(DexcomShareConfirm(model: model))
        if !snap.name.isEmpty {
            Section {
                HStack {
                    Spacer()
                    Button(L10n.t("Sign Out of Dexcom Share…")) { model.signingOut = true }
                }
            }
            .confirmationDialog(L10n.t("Sign out of Dexcom Share?"), isPresented: $model.signingOut) {
                Button(L10n.t("Sign Out")) { model.signOut() }
                Button(L10n.t("Cancel"), role: .cancel) { model.signingOut = false }
            } message: {
                Text(
                    L10n.t(
                        "Sukrara gets no glucose until you sign in again or choose another source. The readings already here stay."
                    ))
            }
        }
    }
}

/// Setup's Connect for Dexcom Share (Settings › Source's while it waits to connect, `ConnectPlace`): sign in, then
/// *Signed in as …* with how it's going, and *Reading received* (a check that pops in with a trackpad tap and a VoiceOver
/// announcement; Reduce Motion: it fades in), or what to look at when the account has no glucose. No value shows here.
struct DexcomShareConnect: View {
    @Bindable var model: DexcomShareModel
    var place: ConnectPlace = .setup
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var received = false

    /// *Reading received*: one that is now's (live or late), not the last sensor's before a warm-up.
    static func received(_ model: DexcomShareModel) -> Bool {
        model.mode == .connected && !model.snapshot().readings.isEmpty && [.live, .late].contains(model.health)
    }

    var body: some View {
        let mode = model.mode
        let effects = Effects(model: model, received: $received, isIn: Self.received(model))
        switch place {
        case .setup:
            VStack(alignment: .leading, spacing: 12) {
                switch mode {
                case .form:
                    DexcomShareIntro()
                    Form { DexcomShareForm(model: model, inSetup: true) }.formStyle(.columns)
                    DexcomShareTrouble(model: model)
                case .noGlucose: DexcomShareNoGlucose(model: model)
                case .connected: connected
                }
                DexcomShareNote()
            }
            .animation(modeAnimation, value: mode)
            .modifier(effects)
        case .settings:
            // rows of Settings › Source's section, as `DexcomShareRows` (the note in its footer); the effects on the
            // first row only
            Group {
                switch mode {
                case .form:
                    DexcomShareIntro().modifier(effects)
                    DexcomShareForm(model: model)
                    DexcomShareTrouble(model: model)
                case .noGlucose: DexcomShareNoGlucose(model: model).modifier(effects)
                case .connected: connected.modifier(effects)
                }
            }
            .animation(modeAnimation, value: mode)
        }
    }

    private var modeAnimation: Animation {
        reduceMotion ? .easeInOut(duration: 0.25) : .spring(duration: 0.4, bounce: 0.2)
    }

    /// The form shown fills the saved name in; *Is it the same person?* over it; *Reading received* pops in once, with a
    /// trackpad tap and a VoiceOver announcement. On one view only (in Settings a row: a modifier on several rows runs
    /// once per row).
    private struct Effects: ViewModifier {
        let model: DexcomShareModel
        @Binding var received: Bool
        let isIn: Bool
        @Environment(\.accessibilityReduceMotion) private var reduceMotion

        func body(content: Content) -> some View {
            content
                .onAppear(perform: model.open)
                .modifier(DexcomShareConfirm(model: model))
                .onChange(of: isIn, initial: true) { _, isIn in
                    guard isIn, !received else { return }
                    NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
                    AccessibilityNotification.Announcement(L10n.t("Reading received")).post()
                    withAnimation(reduceMotion ? .easeIn(duration: 0.3) : .spring(duration: 0.45, bounce: 0.4)) {
                        received = true
                    }
                }
        }
    }

    private var connected: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Label(
                    L10n.t("Signed in as \(model.snapshot().name)"), systemImage: "person.crop.circle.badge.checkmark")
                Spacer()
                Button(L10n.t("Change Account"), action: model.change)
            }
            if Self.received(model) {
                Label {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(L10n.t("Reading received"))
                        Text(L10n.t("The glucose is in the menu bar now.")).font(.caption).foregroundStyle(.secondary)
                    }
                } icon: {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                        .scaleEffect(received || reduceMotion ? 1 : 0.4)
                }
                .opacity(received ? 1 : 0)
                .accessibilityElement(children: .combine)
            } else if model.health == .connecting {
                HStack(spacing: 8) {
                    ProgressView().controlSize(.small)
                    Text(L10n.t("Waiting for the first reading from Dexcom Share…")).foregroundStyle(.secondary)
                }
            } else {
                DexcomShareStatusRow(model: model)
            }
        }
    }
}
