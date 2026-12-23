// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Source and setup's Connect with a Nightscout site as the source (schema `source.nightscoutUrl`,
/// `source.nightscoutTreatments`, the token in the Keychain `source.nightscoutSecret`): the site, the token, how it's
/// going and its way out, treatments both ways. The words are Android's (`ds_source_nightscout_*`).
@Observable
public final class NightscoutModel {
    @ObservationIgnored let store: any SettingsStoring
    /// The Keychain (nil in a run without one: snapshots). The token is never written to the defaults.
    @ObservationIgnored var secrets: (any SecretStoring)?
    /// What the source said last (the app model's), `.off` when nothing feeds it.
    @ObservationIgnored var snapshot: () -> NightscoutSnapshot = { .off }
    /// This run may call the internet (false in dev, fixture and snapshot runs).
    @ObservationIgnored var available: () -> Bool = { false }
    @ObservationIgnored var retry: () -> Void = {}
    /// *Bring Back Your History* and *Stop* on the history row (#299, #302).
    @ObservationIgnored var bringBack: () -> Void = {}
    @ObservationIgnored var stopBringingBack: () -> Void = {}
    /// The token changed (the Keychain posts nothing): the app re-reads the config.
    @ObservationIgnored var secretChanged: (String) -> Void = { _ in }
    /// "Now" for the status line (tests and snapshots pin it).
    @ObservationIgnored var now: () -> Date = Date.init
    /// The site as typed (saved by Connect / Return).
    var siteDraft: String
    /// A new token as typed (empty = keep the saved one).
    var secretDraft = ""
    /// What's wrong with the typed address, shown under it until it changes.
    var problem: NightscoutSite.Problem?
    /// A token is saved (the field says so without showing it).
    var hasSecret = false
    /// Another site typed while one is read: its address can't say whether it is the same person's (a site that moved) or
    /// someone else's, so it is asked first.
    var confirmingSite: String?
    /// The question shows (`NightscoutWhose`). Closing it without an answer (Cancel, Escape) puts the fields back to the
    /// site that is read; the answers bring the address and token they are about (`asked`).
    var asksWhose: Bool {
        get { confirmingSite != nil }
        set {
            guard !newValue, confirmingSite != nil else { return }
            confirmingSite = nil
            siteDraft = site
            secretDraft = ""
        }
    }
    /// What the question was about, with the token typed for it: whichever of the dialog's closing and its button's action
    /// comes first, the answer has both.
    @ObservationIgnored private var asked: (root: String, token: String)?
    /// The last *Same Person* under way (tests wait for it).
    @ObservationIgnored private(set) var moving: Task<Void, Never>?
    /// The same person's site moved from one root to another: this Mac's history of it goes on under the new one (awaited
    /// before the new site is read, or it would start without it).
    @ObservationIgnored var moveSite: (_ from: String, _ to: String) async -> Void = { _, _ in }
    /// Sign in again asked for the token field (it takes the focus).
    var signInRequests = 0
    private var revision = 0

    init(store: any SettingsStoring, secrets: (any SecretStoring)? = nil) {
        self.store = store
        self.secrets = secrets
        siteDraft = store.value(MacSettings.nightscoutURL)
    }

    /// The saved site (its root), empty before Connect.
    var site: String {
        _ = revision
        return store.value(MacSettings.nightscoutURL)
    }

    var treatments: Bool {
        get {
            _ = revision
            return store.value(MacSettings.nightscoutTreatments)
        }
        set {
            store.set(newValue, for: MacSettings.nightscoutTreatments)
            revision += 1
        }
    }

    /// Loads the saved site into its field (when the pane or the step shows); the token stays unseen.
    func load() {
        siteDraft = site
        secretDraft = ""
        hasSecret = !Self.secret(secrets).isEmpty
        problem = nil
    }

    /// Setup's Connect appears: what's saved, without dropping an address being typed (going Back and forth).
    func open() {
        if siteDraft.isEmpty { siteDraft = site }
        hasSecret = !Self.secret(secrets).isEmpty
    }

    /// A pasted `…?token=` address fills the token and leaves the site (Nightscout's way of sharing a site).
    func typed(_ text: String) {
        problem = nil
        let parsed = NightscoutSite.parse(text)
        guard let token = parsed.token else { return }
        siteDraft = parsed.root
        secretDraft = token
    }

    /// Connect (setup) and Return (Settings): checks the address, then saves it and a new token; the source asks the
    /// site at once. Another site than the one read asks whose it is first (`confirmingSite`); one that never answered (a
    /// mistyped address in setup) has no history to ask about.
    func connect() {
        let parsed = NightscoutSite.parse(siteDraft)
        if let p = parsed.problem {
            problem = p
            return
        }
        siteDraft = parsed.root
        asked = nil
        if !site.isEmpty, !NightscoutSite.same(site, parsed.root), !neverRead {
            confirmingSite = parsed.root
            asked = (parsed.root, secretDraft)
            return
        }
        commit(parsed.root)
    }

    /// The source reads the saved site and says it never answered (not known while the source is off).
    private var neverRead: Bool {
        let s = snapshot()
        return s.host == NightscoutSite.parse(site).host && !s.everRead
    }

    /// *Same Person* about `root`: it moved, so what this Mac holds of it goes on with the new address. The answer brings
    /// the address with it: the dialog forgets `confirmingSite` as it closes, before any task runs (#352).
    @MainActor func samePerson(_ root: String) {
        confirmingSite = nil
        moving = Task {
            await moveSite(site, root)
            commit(root, moved: true)
        }
    }

    /// Saves `root` and the typed token (after the confirmation when one was asked).
    func commit(_ root: String, moved: Bool = false) {
        confirmingSite = nil
        siteDraft = root
        let typed = asked?.root == root ? asked?.token ?? "" : secretDraft
        asked = nil
        let token = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        if !token.isEmpty, let secrets {
            try? secrets.write(Data(token.utf8), account: MacSettings.nightscoutSecretAccount)
            hasSecret = true
        }
        secretDraft = ""
        let changed = root != site
        // another site is another source: the manual sensor start was set for the old one's sensor
        if !moved, !site.isEmpty, !NightscoutSite.same(site, root) { store.set(0.0, for: MacSettings.manualStart) }
        store.set(root, for: MacSettings.nightscoutURL)
        revision += 1
        if !token.isEmpty || changed { secretChanged(Self.secret(secrets)) } else { retry() }
    }

    /// *Also saved on this Mac*'s *Forget* (Nightscout not the source): the address and the token go; the source keeps
    /// the site's readings and log apart (`NightscoutSource.forget`).
    func forget() {
        try? secrets?.delete(account: MacSettings.nightscoutSecretAccount)
        store.set("", for: MacSettings.nightscoutURL)
        siteDraft = ""
        secretDraft = ""
        hasSecret = false
        revision += 1
        secretChanged("")
    }

    /// The status card's *Sign In Again*: the token field, empty and focused, under the same site.
    func signIn() {
        siteDraft = site
        secretDraft = ""
        signInRequests += 1
    }

    /// *Open Nightscout*: the site in the browser.
    func openSite() {
        if let url = NightscoutSite.parse(site).url { NSWorkspace.shared.open(url) }
    }

    static func secret(_ secrets: (any SecretStoring)?) -> String {
        (try? readSecret(secrets)) ?? ""
    }

    /// The same ("" = none), throwing when the Keychain won't be read.
    static func readSecret(_ secrets: (any SecretStoring)?) throws -> String {
        try secrets?.read(account: MacSettings.nightscoutSecretAccount).map { String(decoding: $0, as: UTF8.self) }
            ?? ""
    }

    /// A typed address's problem in words.
    static func problemText(_ p: NightscoutSite.Problem) -> String {
        switch p {
        case .url: L10n.t("Not a web address")
        case .https: L10n.t("Use https://: the token would travel unprotected")
        }
    }
}

/// How the Nightscout source is doing in words (contracts/sources/health.json): the status card's line, its symbol in
/// the text's colour, and the one action that helps (Sign In Again, Try Again).
struct NightscoutStatus: Equatable {
    enum Action: Equatable { case signIn, tryAgain }
    var text: String
    var symbol: String
    var action: Action?

    static func of(_ s: NightscoutSnapshot, now: Date) -> NightscoutStatus {
        let minutes = s.readings.last.map { max(0, Int(now.timeIntervalSince($0.t) / 60)) }
        let upload = L10n.t("Check the app that uploads to it.")
        if let t = SourceTrouble.status(SourceTrouble.of(s)) {
            return NightscoutStatus(text: t.text, symbol: t.symbol, action: t.tryAgain ? .tryAgain : nil)
        }
        switch s.health(at: now) {
        case .connecting:
            return NightscoutStatus(text: L10n.t("Connecting…"), symbol: "arrow.triangle.2.circlepath")
        case .live:
            return NightscoutStatus(
                text: L10n.t("Live · last reading \(ago(minutes ?? 0))"), symbol: "dot.radiowaves.up.forward")
        case .late:
            return NightscoutStatus(text: L10n.t("Late · last reading \(ago(minutes ?? 0))"), symbol: "clock")
        case .noNewReadings:
            guard let minutes else {
                return NightscoutStatus(
                    text: L10n.t("Nightscout has no glucose yet.") + " " + upload, symbol: "clock.badge.questionmark",
                    action: .tryAgain)
            }
            return NightscoutStatus(
                text: L10n.t("Nothing new from Nightscout: its last reading was \(ago(minutes)).") + " " + upload,
                symbol: "clock.badge.questionmark", action: .tryAgain)
        case .offline:
            return NightscoutStatus(
                text: L10n.t("No internet. Sukrara catches up when you're back."), symbol: "wifi.slash")
        case .unreachable:
            return NightscoutStatus(
                text: L10n.t("No answer from \(s.host). Check the address."), symbol: "network.slash",
                action: .tryAgain)
        case .signedOut:
            return NightscoutStatus(text: L10n.t("Nightscout refused the token."), symbol: "lock", action: .signIn)
        case .rateLimited:
            return NightscoutStatus(
                text: L10n.t("Nightscout asked Sukrara to wait. It tries again by itself."), symbol: "hourglass")
        case .warmingUp:
            return NightscoutStatus(text: warmup(s.sensor, now: now), symbol: "hourglass")
        // LibreLinkUp's own states: a site never reaches them
        case .actionNeeded, .notShared, .stopped, .maintenance:
            return NightscoutStatus(
                text: L10n.t("No answer from \(s.host). Check the address."), symbol: "network.slash",
                action: .tryAgain)
        }
    }

    /// An online source's sensor warming up: "Sensor warming up · ready at 19:13", or almost ready once that time has
    /// passed (Android `ds_online_warming_up` / `ds_online_almost_ready`).
    static func warmup(_ sensor: WearerSensor?, now: Date) -> String {
        guard let sensor, TimeInterval(sensor.warmupEnd) > now.timeIntervalSince1970 else {
            return L10n.t("Sensor almost ready · waiting for the first reading")
        }
        return L10n.t(
            "Sensor warming up · ready at \(Clock.time(Date(timeIntervalSince1970: TimeInterval(sensor.warmupEnd))))")
    }

    /// "just now", "9 min ago", "1 h 30 min ago" (`Durations.text`, Android's words).
    static func ago(_ minutes: Int) -> String {
        minutes < 1 ? L10n.t("just now") : L10n.t("\(Durations.text(minutes)) ago")
    }

    /// The *Treatments both ways* row's state line.
    static func treatmentsLine(on: Bool, readOnly: Bool) -> String {
        guard on else { return L10n.t("Yours stay on this Mac") }
        return readOnly
            ? L10n.t("This token can only read: your treatments stay on this Mac")
            : L10n.t("Nightscout's arrive here; yours go there")
    }
}

/// The status card: the state in words with its action, cross-fading as it changes (a fade with Reduce Motion), read
/// once by VoiceOver when it changes.
struct NightscoutStatusRow: View {
    @Bindable var model: NightscoutModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            let status = NightscoutStatus.of(model.snapshot(), now: model.now())
            HStack(alignment: .firstTextBaseline) {
                Label(status.text, systemImage: status.symbol)
                    .fixedSize(horizontal: false, vertical: true)
                    .id(status.symbol)
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .leading)))
                Spacer()
                switch status.action {
                case .signIn: Button(L10n.t("Sign In Again"), action: model.signIn)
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

/// *Is it the same person?*, asked wherever the address is typed (Settings › Source, setup's Connect) before another
/// site is read. Each answer holds the address it is about.
struct NightscoutWhose: ViewModifier {
    @Bindable var model: NightscoutModel

    func body(content: Content) -> some View {
        // joining two people's histories can't be undone: no answer on Return
        let question = model.confirmingSite.map { root in
            Question(
                title: L10n.t("Is it the same person?"),
                text: L10n.t(
                    "This Mac reads \(NightscoutSite.parse(model.site).host) now. If \(NightscoutSite.parse(root).host) is the same person's, the history on this Mac goes on with it. If it's someone else's, the history stays apart, and comes back if the first site is read again."
                ),
                answers: [
                    .init(title: L10n.t("Same Person")) { model.samePerson(root) },
                    .init(title: L10n.t("Someone Else")) { model.commit(root) },
                ])
        }
        return content.question(question, isPresented: $model.asksWhose)
    }
}

/// The site and token fields (Settings › Source and setup's Connect), with the address problem and the help under them.
struct NightscoutFields: View {
    @Bindable var model: NightscoutModel
    /// Return in a field saves (Settings); setup's Connect button does it there.
    var submits = true
    @FocusState private var tokenFocused: Bool

    var body: some View {
        LabeledContent {
            VStack(alignment: .leading, spacing: 4) {
                TextInput(label: L10n.t("Site address"), text: $model.siteDraft)
                    .onChange(of: model.siteDraft) { _, new in model.typed(new) }
                    .onSubmit { if submits { model.connect() } }
                if let p = model.problem { Notice(NightscoutModel.problemText(p), tone: .error) }
            }
        } label: {
            ServiceLabel(L10n.t("Site address"), service: .nightscout)
        }
        LabeledContent {
            VStack(alignment: .leading, spacing: 4) {
                TextInput(label: L10n.t("Access token or API secret"), text: $model.secretDraft, secure: true)
                    .focused($tokenFocused)
                    .onSubmit { if submits { model.connect() } }
                if model.hasSecret && model.secretDraft.isEmpty {
                    Text(L10n.t("Saved. Leave it empty to keep it.")).font(.caption).foregroundStyle(.secondary)
                }
            }
        } label: {
            ServiceLabel(L10n.t("Access token or API secret"), symbol: "key")
        }
        .onChange(of: model.signInRequests) { _, _ in tokenFocused = true }
        Text(
            L10n.t(
                "In Nightscout › Admin tools › Subjects, a token with the careportal role reads glucose and sends treatments; readable only reads."
            )
        )
        .font(.caption)
        .foregroundStyle(.secondary)
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// Settings › Source with Nightscout: how it's going, the site and token, treatments both ways, Open Nightscout.
struct NightscoutRows: View {
    @Bindable var model: NightscoutModel
    let back: () -> Void

    var body: some View {
        Section {
            if !model.available() {
                Text(L10n.t("Not available in this run (development or test build).")).foregroundStyle(.secondary)
            } else if !model.site.isEmpty {
                NightscoutStatusRow(model: model)
            }
            NightscoutFields(model: model)
        } header: {
            PageHeader(title: SourceChoiceModel.title(.nightscout), service: .nightscout, back: back)
        }
        .modifier(NightscoutWhose(model: model))
        Section {
            let snap = model.snapshot()
            Toggle(isOn: $model.treatments) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.t("Treatments both ways"))
                    Text(NightscoutStatus.treatmentsLine(on: model.treatments, readOnly: snap.readOnly))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .contentTransition(.opacity)
                }
            }
            if !model.site.isEmpty {
                HStack {
                    Spacer()
                    Button(L10n.t("Open Nightscout"), action: model.openSite)
                        .help(L10n.t("Open the site in the browser"))
                }
            }
        }
        if !model.site.isEmpty { Section { NightscoutHistoryRow(model: model) } }
    }
}

/// The Nightscout source's history row (#299, #302): `HistoryRow` with the site's words.
struct NightscoutHistoryRow: View {
    @Bindable var model: NightscoutModel

    var body: some View {
        let snap = model.snapshot()
        HistoryRow(
            fill: snap.fill, to: snap.bringingBackTo, idle: L10n.t("Every reading your site has, never twice"),
            retrying: L10n.t("Your site didn't answer: it tries again later"),
            help: L10n.t("Read every reading your site has again, never twice"), bringBack: model.bringBack,
            stop: model.stopBringingBack)
    }
}

/// Setup's Connect for Nightscout (and Settings › Source's while it waits to connect, `ConnectPlace`): the fields and *Connect*, then where it stands: connecting (a spinner), refused or
/// unreachable (the reason inline, the fields to fix it), *Waiting for the first reading*, *Reading received* (a check
/// that pops in with a trackpad tap and a VoiceOver announcement; Reduce Motion: it fades in).
struct NightscoutConnect: View {
    @Bindable var model: NightscoutModel
    var place: ConnectPlace = .setup
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var received = false

    /// Where the step stands (`stage(…)`).
    enum Stage: Equatable {
        case form, connecting, failed(NightscoutStatus), waiting(String?), received
    }

    /// The step's stage from what the source says: nothing saved yet → the form; then as the site answers.
    static func stage(_ s: NightscoutSnapshot, site: String, now: Date) -> Stage {
        guard !site.isEmpty, !s.host.isEmpty else { return .form }
        let status = NightscoutStatus.of(s, now: now)
        switch s.health(at: now) {
        case .connecting: return .connecting
        case .offline, .unreachable, .signedOut, .rateLimited, .actionNeeded, .notShared, .stopped, .maintenance:
            return .failed(status)
        // received: a reading that is now's (an old one, or a sensor warming up, says what it waits for)
        case .live, .late: return .received
        case .noNewReadings, .warmingUp: return .waiting(status.text)
        }
    }

    var body: some View {
        let stage = Self.stage(model.snapshot(), site: model.site, now: model.now())
        switch place {
        case .setup:
            VStack(alignment: .leading, spacing: 12) {
                Form { NightscoutFields(model: model, submits: true) }
                    .formStyle(.columns)
                HStack(spacing: 10) {
                    connectButton(stage)
                    progress(stage)
                }
                .animation(stageAnimation, value: stage)
                .accessibilityElement(children: .combine)
            }
            .modifier(Effects(model: model, received: $received, isIn: stage == .received))
            .modifier(NightscoutWhose(model: model))
        case .settings:
            // rows of Settings › Source's section, as `NightscoutRows`; Connect at the trailing edge as the pane's
            // other buttons
            NightscoutFields(model: model, submits: true)
            HStack(spacing: 10) {
                progress(stage)
                Spacer(minLength: 8)
                connectButton(stage)
            }
            .animation(stageAnimation, value: stage)
            .accessibilityElement(children: .combine)
            .modifier(Effects(model: model, received: $received, isIn: stage == .received))
            .modifier(NightscoutWhose(model: model))
        }
    }

    private var stageAnimation: Animation {
        reduceMotion ? .easeInOut(duration: 0.25) : .spring(duration: 0.4, bounce: 0.35)
    }

    private func connectButton(_ stage: Stage) -> some View {
        // Return connects until the site answers; then it is the step's Continue
        Button(L10n.t("Connect"), action: model.connect)
            .keyboardShortcut(model.snapshot().monitoring ? nil : .defaultAction)
            .greyed(
                .during(stage == .connecting)
                    ?? .unless(
                        !model.siteDraft.trimmingCharacters(in: .whitespaces).isEmpty,
                        L10n.t("Type the address")))
    }

    @ViewBuilder private func progress(_ stage: Stage) -> some View {
        switch stage {
        case .form: EmptyView()
        case .connecting:
            ProgressView().controlSize(.small)
            Text(L10n.t("Connecting…")).foregroundStyle(.secondary)
        case .failed(let status):
            Label(status.text, systemImage: status.symbol)
                .fixedSize(horizontal: false, vertical: true)
        case .waiting(let note):
            VStack(alignment: .leading, spacing: 2) {
                Label(L10n.t("Waiting for the first reading"), systemImage: "hourglass")
                if let note, model.snapshot().health(at: model.now()) == .noNewReadings {
                    Text(note).font(.caption).foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        case .received:
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.t("Reading received"))
                    Text(L10n.t("The glucose is in the menu bar now.")).font(.caption)
                        .foregroundStyle(.secondary)
                }
            } icon: {
                Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                    .scaleEffect(received || reduceMotion ? 1 : 0.4)
            }
            .opacity(received ? 1 : 0)
        }
    }

    /// The form shown fills the saved site in; *Reading received* pops in once, with a trackpad tap and a VoiceOver
    /// announcement. On one view only (in Settings a row: a modifier on several rows runs once per row).
    private struct Effects: ViewModifier {
        let model: NightscoutModel
        @Binding var received: Bool
        let isIn: Bool
        @Environment(\.accessibilityReduceMotion) private var reduceMotion

        func body(content: Content) -> some View {
            content
                .onAppear(perform: model.open)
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
}
