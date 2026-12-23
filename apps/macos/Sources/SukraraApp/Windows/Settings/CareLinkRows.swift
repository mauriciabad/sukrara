// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import AuthenticationServices
import Observation
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Source and setup's sign-in with MiniMed as the source (docs/51, Mac: CareLink only; schema
/// `source.careLinkCountry`, `source.careLinkPatient`, the tokens in the Keychain `source.careLinkSecret`, which only the
/// source reads and writes): the region, Medtronic's page in the browser (Sukrara never sees the password), whose
/// glucose for a care partner account, how it's going and its way out, sign out.
@Observable
public final class CareLinkModel {
    @ObservationIgnored let store: any SettingsStoring
    /// What the source said last (the app model's), `.off` when nothing feeds it.
    @ObservationIgnored var snapshot: () -> CareLinkSnapshot = { .off }
    /// This run may call the internet (false in dev, fixture and snapshot runs without the fake).
    @ObservationIgnored var available: () -> Bool = { false }
    /// The source's two halves of a sign-in, *Try Again* and *Sign Out* (nil = no source in this run).
    @ObservationIgnored var begin: (_ country: String) async -> CareLinkBegin? = { _ in nil }
    @ObservationIgnored var finish: (_ callback: URL?) async -> CareLinkConnectResult? = { _ in nil }
    @ObservationIgnored var recheckSource: (_ saved: String?) async -> CareLinkConnectResult? = { _ in nil }
    @ObservationIgnored var signOutSource: () -> Void = {}
    @ObservationIgnored var retry: () -> Void = {}
    /// Opens Medtronic's page and waits for its redirect (nil = closed): the system browser's sign-in sheet.
    @ObservationIgnored var browse: (_ page: URL) async -> URL? = { await CareLinkBrowser.open($0) }
    @ObservationIgnored var now: () -> Date = Date.init
    @ObservationIgnored var haptic: (_ ok: Bool) -> Void = { ok in
        NSHapticFeedbackManager.defaultPerformer.perform(ok ? .levelChange : .generic, performanceTime: .now)
    }

    /// A sign-in or *Try Again* on its way: `signingIn` while Medtronic's page is open.
    var busy = false
    var signingIn = false
    /// The last answer (shown until the next attempt).
    var result: CareLinkConnectResult?
    /// What stopped a sign-in before Medtronic's page (no internet, a country CareLink doesn't serve…).
    var refused: CareLinkBegin?
    /// *Change Account*: the sign-in over a signed-in account.
    var changing = false
    /// The Choose step's pick before *Choose*.
    var picked: String?
    /// Another person picked while this Mac holds someone's readings or logs: asked first.
    var confirming: CareLinkPatient?
    var signingOut = false
    private var revision = 0

    init(store: any SettingsStoring) {
        self.store = store
    }

    /// Whom a care partner account reads (schema `source.careLinkPatient`; "" = the account's own, or no one picked).
    var patient: String {
        _ = revision
        return store.value(MacSettings.careLinkPatient)
    }

    /// The country discovery is asked with (schema `source.careLinkCountry`; "" = this Mac's region).
    var country: String {
        _ = revision
        let saved = store.value(MacSettings.careLinkCountry)
        return saved.isEmpty ? Self.macCountry : saved
    }

    static var macCountry: String { Locale.current.region?.identifier ?? "GB" }

    /// The region row: CareLink's US cloud or the one outside the US.
    var us: Bool {
        get { CareLink.isUS(country) }
        set {
            let mac = Self.macCountry
            let value = newValue ? (CareLink.isUS(mac) ? mac : "US") : (CareLink.isUS(mac) ? "GB" : "")
            store.set(value, for: MacSettings.careLinkCountry)
            revision += 1
            edited()
        }
    }

    /// Signed in, and for a care partner someone picked: MiniMed can be the source.
    var connected: Bool {
        let s = snapshot()
        return !s.username.isEmpty && !s.signInAgain && (s.role != .carepartner || !patient.isEmpty)
    }

    enum Mode: Equatable { case signIn, choose, problem, connected }

    var mode: Mode {
        let s = snapshot()
        if changing || s.username.isEmpty || s.signInAgain { return .signIn }
        if s.role == .carepartner && patient.isEmpty && s.patients.count > 1 { return .choose }
        if s.role == .carepartner && (patient.isEmpty || s.health(at: now()) == .notShared) { return .problem }
        return .connected
    }

    func edited() {
        result = nil
        refused = nil
    }

    /// *Sign In to CareLink*: discovery, Medtronic's page in the browser, then the code swapped; a care partner's
    /// patients read and picked when the choice is clear.
    @MainActor func signIn() async {
        guard !busy else { return }
        busy = true
        edited()
        defer {
            busy = false
            signingIn = false
        }
        switch await begin(country) {
        case .page(let url):
            signingIn = true
            let callback = await browse(url)
            signingIn = false
            handle(await finish(callback), signedIn: true)
        case let other:
            refused = other
            if other != nil { haptic(false) }
        }
    }

    /// *Try Again* (no one shared with the care partner account): whom it follows, read again.
    @MainActor func recheck() async {
        guard !busy else { return }
        busy = true
        let answer = await recheckSource(patient.isEmpty ? nil : patient)
        busy = false
        handle(answer, signedIn: false)
    }

    private func handle(_ answer: CareLinkConnectResult?, signedIn: Bool) {
        result = answer
        guard let answer else { return }
        switch answer {
        case .connected(_, let role, let patients, let p):
            haptic(true)
            if signedIn { changing = false }
            picked = nil
            if role == .patient {
                write("")
            } else if let p {
                choose(p)
            } else if signedIn || !patients.contains(where: { $0.username == patient }) {
                write("")
            }
            AccessibilityNotification.Announcement(L10n.t("Signed in to CareLink")).post()
        case .noOne:
            haptic(false)
            changing = false
            write("")
        case .cancelled:
            // closed or cancelled on Medtronic's page: nothing saved, nothing to say
            result = nil
        default:
            haptic(false)
        }
    }

    /// Whom to read; another person than the one whose readings or logs this Mac holds is asked first.
    func choose(_ username: String) {
        let s = snapshot()
        let holds = !s.patient.isEmpty && (!s.treatments.isEmpty || !s.readings.isEmpty)
        if holds, s.patient != username {
            confirming = s.patients.first { $0.username == username } ?? CareLinkPatient(username: username, name: "")
            return
        }
        write(username)
    }

    func write(_ username: String) {
        confirming = nil
        store.set(username, for: MacSettings.careLinkPatient)
        revision += 1
    }

    /// The status's *Sign In Again*: the sign-in rows, the region kept.
    func signInAgain() {
        changing = true
        edited()
    }

    /// *Sign Out* (confirmed): the session ends, glucose stops until a new sign-in; the readings stay.
    func signOut() {
        signingOut = false
        write("")
        edited()
        changing = false
        signOutSource()
    }

    static func name(_ p: CareLinkPatient) -> String { p.name.isEmpty ? p.username : p.name }

    /// A problem a sign-in or *Try Again* met, in words (nil = none to show).
    var problem: String? {
        switch refused {
        case .offline: return L10n.t("No internet. Connect and try again.")
        case .unreachable: return L10n.t("No answer from CareLink. Try again in a moment.")
        case .unsupportedCountry: return L10n.t("CareLink doesn't serve this region. Pick the region of your account.")
        case .stopped: return Self.stopped
        case .page, nil: break
        }
        switch result {
        case .refused: return L10n.t("CareLink didn't accept the sign-in. Try again.")
        case .offline: return L10n.t("No internet. Connect and try again.")
        case .unreachable: return L10n.t("No answer from CareLink. Try again in a moment.")
        case .rateLimited: return L10n.t("CareLink asked Sukrara to wait. Try again in a few minutes.")
        case .stopped: return Self.stopped
        case .noOne: return Self.notShared
        case .connected, .cancelled, nil: return nil
        }
    }

    static var stopped: String {
        L10n.t("CareLink stopped answering Sukrara: Medtronic changed it. An update of Sukrara may bring it back.")
    }

    static var notShared: String {
        L10n.t(
            "No one shares glucose with this care partner account yet. In MiniMed Mobile: Sync to CareLink › Manage Care Partners, accept it (within 24 hours), then try again."
        )
    }
}

/// Medtronic's sign-in page in the system browser's sheet (`ASWebAuthenticationSession`, D5): its redirect to the
/// CareLink Connect app's scheme comes back here without Sukrara declaring that scheme (docs/51 E4: sandboxed and
/// direct builds); an ephemeral session, so each sign-in asks for the password as Medtronic made it.
@MainActor enum CareLinkBrowser {
    private static var session: ASWebAuthenticationSession?
    private static let anchor = Anchor()

    final class Anchor: NSObject, ASWebAuthenticationPresentationContextProviding {
        func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
            MainActor.assumeIsolated { NSApp.keyWindow ?? NSApp.windows.first { $0.isVisible } ?? NSWindow() }
        }
    }

    /// The redirect Medtronic's page answered with, nil when the person closed it.
    static func open(_ page: URL) async -> URL? {
        await withCheckedContinuation { (c: CheckedContinuation<URL?, Never>) in
            let s = ASWebAuthenticationSession(url: page, callback: .customScheme(CareLink.scheme)) { url, _ in
                c.resume(returning: url)
                Task { @MainActor in session = nil }
            }
            s.presentationContextProvider = anchor
            s.prefersEphemeralWebBrowserSession = true
            session = s
            if !s.start() {
                session = nil
                c.resume(returning: nil)
            }
        }
    }
}

/// How CareLink is doing in words (contracts/sources/health.json; docs/51 "States and exits"): the status line, its
/// symbol in the text's colour, and the one action that helps.
struct CareLinkStatus: Equatable {
    enum Action: Equatable { case signIn, tryAgain, recheck, pickAgain }
    var text: String
    var symbol: String
    var action: Action?

    static func of(_ s: CareLinkSnapshot, now: Date) -> CareLinkStatus {
        let minutes = s.readings.last.map { max(0, Int(now.timeIntervalSince($0.t) / 60)) }
        if let t = SourceTrouble.of("CareLink", unreadable: s.keychainUnreadable, behind: nil) {
            return CareLinkStatus(text: t.text, symbol: t.symbol, action: .tryAgain)
        }
        switch s.health(at: now) {
        case .connecting:
            return CareLinkStatus(text: L10n.t("Connecting…"), symbol: "arrow.triangle.2.circlepath")
        case .live:
            return CareLinkStatus(
                text: L10n.t("Live · last reading \(NightscoutStatus.ago(minutes ?? 0))"),
                symbol: "dot.radiowaves.up.forward")
        case .late:
            return CareLinkStatus(
                text: L10n.t("Late · last reading \(NightscoutStatus.ago(minutes ?? 0))"), symbol: "clock")
        case .noNewReadings:
            guard let since = s.quietSince else {
                return CareLinkStatus(
                    text: L10n.t("CareLink has no glucose yet. MiniMed Mobile sends it once the pump's sensor runs."),
                    symbol: "clock.badge.questionmark", action: .tryAgain)
            }
            return CareLinkStatus(
                text: L10n.t(
                    "Nothing new from CareLink since \(SukraraCore.Clock.time(since)): MiniMed Mobile hasn't uploaded. It catches up when it's online."
                ), symbol: "clock.badge.questionmark", action: .tryAgain)
        case .offline:
            return CareLinkStatus(
                text: L10n.t("No internet. Sukrara catches up when you're back."), symbol: "wifi.slash")
        case .unreachable:
            return CareLinkStatus(
                text: L10n.t("No answer from CareLink. Sukrara tries again by itself."), symbol: "network.slash",
                action: .tryAgain)
        case .signedOut:
            return CareLinkStatus(
                text: L10n.t("CareLink signed Sukrara out. Another device may have signed in with this login."),
                symbol: "lock", action: .signIn)
        case .rateLimited:
            return CareLinkStatus(
                text: L10n.t("CareLink asked Sukrara to wait. It tries again by itself."), symbol: "hourglass")
        case .notShared:
            if s.pickedGone {
                return CareLinkStatus(
                    text: L10n.t("The person picked stopped sharing glucose with this account."),
                    symbol: "person.crop.circle.badge.questionmark", action: .pickAgain)
            }
            return CareLinkStatus(
                text: CareLinkModel.notShared, symbol: "person.crop.circle.badge.questionmark", action: .recheck)
        case .stopped, .actionNeeded, .maintenance:
            return CareLinkStatus(text: CareLinkModel.stopped, symbol: "xmark.octagon", action: .tryAgain)
        case .warmingUp:
            return CareLinkStatus(
                text: L10n.t("Sensor warming up. Readings start when the pump's warm-up ends."), symbol: "hourglass")
        }
    }
}

/// The status line with its action, cross-fading as it changes (a fade with Reduce Motion), read once by VoiceOver
/// when it changes.
struct CareLinkStatusRow: View {
    @Bindable var model: CareLinkModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            let status = CareLinkStatus.of(model.snapshot(), now: model.now())
            HStack(alignment: .firstTextBaseline) {
                Label(status.text, systemImage: status.symbol)
                    .fixedSize(horizontal: false, vertical: true)
                    .id(status.symbol)
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .leading)))
                Spacer()
                switch status.action {
                case .signIn: Button(L10n.t("Sign In Again"), action: model.signInAgain)
                case .tryAgain: Button(L10n.t("Try Again"), action: model.retry)
                case .recheck:
                    Button(L10n.t("Try Again")) { Task { await model.recheck() } }.greyed(.during(model.busy))
                case .pickAgain:
                    Button(L10n.t("Pick Again")) { Task { await model.recheck() } }.greyed(.during(model.busy))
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

/// The sign-in: the region, the one-login note, who should use CareLink here (D8), and *Sign In to CareLink…* that opens
/// Medtronic's page (*Signing in…* while it is open; a problem said once under it).
struct CareLinkSignInRows: View {
    @Bindable var model: CareLinkModel

    var body: some View {
        LabeledContent {
            Picker(selection: $model.us) {
                Text(L10n.t("Outside the US")).tag(false)
                Text(L10n.t("United States")).tag(true)
            } label: {
                EmptyView()
            }
            .labelsHidden()
            .fixedSize()
        } label: {
            ServiceLabel(L10n.t("Region"), symbol: "globe")
        }
        LabeledContent {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 10) {
                    Button(model.signingIn ? L10n.t("Signing In…") : L10n.t("Sign In to CareLink…")) {
                        Task { await model.signIn() }
                    }
                    .keyboardShortcut(.defaultAction)
                    .greyed(.during(model.busy))
                    if model.busy { ProgressView().controlSize(.small) }
                    if model.changing && !model.snapshot().username.isEmpty && !model.snapshot().signInAgain {
                        Button(L10n.t("Keep This Account")) {
                            model.changing = false
                            model.edited()
                        }
                    }
                }
                if let p = model.problem { Notice(p, tone: model.result == .refused ? .error : .warning) }
            }
        } label: {
            EmptyView()
        }
        CareLinkWhoNote()
    }
}

/// Who signs in here (D8, J2, J5): a login no other device uses (a new sign-in ends the older one); someone following
/// a wearer uses a care partner account; a wearer whose phone runs Sukrara follows the phone instead.
struct CareLinkWhoNote: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(
                L10n.t("Use a login no other device or app uses: a new sign-in ends the older one."),
                systemImage: "person.badge.key")
            Label(
                L10n.t(
                    "Following someone? Use a care partner account just for Sukrara: they accept it in MiniMed Mobile › Sync to CareLink › Manage Care Partners (up to 5)."
                ), systemImage: "person.2")
            Label(
                L10n.t(
                    "Your own pump, and Sukrara on your phone? Pick Sukrara on a phone instead: this Mac gets everything from your phone, CareLink's glucose included, with no second sign-in."
                ), systemImage: "iphone")
        }
        .font(.callout)
        .foregroundStyle(.secondary)
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// The note every CareLink place carries once: it isn't Sukrara's and may change or stop.
struct CareLinkNote: View {
    static var text: String {
        L10n.t(
            "CareLink is Medtronic's and isn't made for Sukrara: it may change or stop any day. Sukrara tells you when it does."
        )
    }

    var body: some View {
        Text(Self.text).font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
    }
}

/// *Whose glucose?* among the people a care partner account follows: radio rows (setup) or a pop-up menu (Settings).
struct CareLinkPeople: View {
    @Bindable var model: CareLinkModel
    var menu = false

    var body: some View {
        let people = model.snapshot().patients
        if menu {
            Picker(selection: Binding(get: { model.patient }, set: { model.choose($0) })) {
                if !people.contains(where: { $0.username == model.patient }) {
                    Text(L10n.t("Pick someone")).tag(model.patient)
                }
                ForEach(people, id: \.username) { p in Text(CareLinkModel.name(p)).tag(p.username) }
            } label: {
                ServiceLabel(L10n.t("Person"), symbol: "person.crop.circle")
            }
        } else {
            Picker(selection: $model.picked) {
                ForEach(people, id: \.username) { p in Text(CareLinkModel.name(p)).tag(Optional(p.username)) }
            } label: {
                EmptyView()
            }
            .pickerStyle(.radioGroup)
            .labelsHidden()
        }
    }
}

/// The confirmation before another person's glucose replaces the one this Mac reads (nothing is deleted: the person
/// read now is kept apart and comes back when picked again, `KeptHistory`).
struct CareLinkConfirm: ViewModifier {
    @Bindable var model: CareLinkModel

    func body(content: Content) -> some View {
        let who = model.confirming.map(CareLinkModel.name) ?? ""
        content.confirmationDialog(
            L10n.t("Read \(who)'s glucose?"),
            isPresented: Binding(get: { model.confirming != nil }, set: { if !$0 { model.confirming = nil } })
        ) {
            Button(L10n.t("Read \(who)'s Glucose")) {
                if let u = model.confirming?.username { model.write(u) }
            }
            Button(L10n.t("Cancel"), role: .cancel) { model.confirming = nil }
        } message: {
            Text(
                L10n.t(
                    "This Mac then shows \(who)'s glucose and alerts on it. The readings and treatments it holds now stay here, apart, and come back if that person is read again."
                ))
        }
    }
}

/// Settings › Source with MiniMed (CareLink): how it's going, the account (*Change Account…*, the sign-in while signed
/// out), whose glucose (a care partner account), *Sign Out of CareLink…* (confirmed).
struct CareLinkRows: View {
    @Bindable var model: CareLinkModel
    let back: () -> Void

    var body: some View {
        let snap = model.snapshot()
        let mode = model.mode
        Section {
            if !model.available() {
                Text(L10n.t("Not available in this run (development or test build).")).foregroundStyle(.secondary)
            }
            if mode == .signIn {
                if snap.signInAgain && model.result == nil {
                    Notice(L10n.t("CareLink signed Sukrara out. Another device may have signed in with this login."))
                }
                CareLinkSignInRows(model: model)
            } else {
                if mode == .problem {
                    Notice(CareLinkModel.notShared) {
                        Button(model.busy ? L10n.t("Trying…") : L10n.t("Try Again")) {
                            Task { await model.recheck() }
                        }
                        .greyed(.during(model.busy))
                    }
                } else {
                    CareLinkStatusRow(model: model)
                }
                LabeledContent {
                    HStack {
                        VStack(alignment: .trailing, spacing: 1) {
                            Text(snap.username).textSelection(.enabled)
                            if snap.role == .carepartner {
                                Text(L10n.t("Care partner")).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        Button(L10n.t("Change Account…"), action: model.signInAgain)
                    }
                } label: {
                    ServiceLabel(L10n.t("Account"), service: .careLink)
                }
                LabeledContent {
                    Text(model.us ? L10n.t("United States") : L10n.t("Outside the US"))
                } label: {
                    ServiceLabel(L10n.t("Region"), symbol: "globe")
                }
                if snap.role == .carepartner, !snap.patients.isEmpty {
                    CareLinkPeople(model: model, menu: true)
                }
            }
        } header: {
            PageHeader(title: SourceChoiceModel.title(.miniMed), service: .careLink, back: back)
        } footer: {
            Text(CareLinkNote.text).formFooter()
        }
        .modifier(CareLinkConfirm(model: model))
        .animation(.easeInOut(duration: 0.25), value: mode)
        if !snap.username.isEmpty {
            Section {
                HStack {
                    Spacer()
                    Button(L10n.t("Sign Out of CareLink…")) { model.signingOut = true }
                }
            }
            .confirmationDialog(L10n.t("Sign out of CareLink?"), isPresented: $model.signingOut) {
                Button(L10n.t("Sign Out")) { model.signOut() }
                Button(L10n.t("Cancel"), role: .cancel) { model.signingOut = false }
            } message: {
                Text(
                    L10n.t(
                        "Sukrara ends its CareLink session and gets no glucose until you sign in again or choose another source. The readings already here stay."
                    ))
            }
        }
    }
}

/// Setup's sign-in for MiniMed (and Settings › Source's while it waits to connect, `ConnectPlace`): the region and
/// Medtronic's page, then *Whose glucose?* for a care partner following several people, then *Signed in as …* with how
/// it's going (*Waiting for the first reading* → *Reading received*: a check that pops in with a trackpad tap and a
/// VoiceOver announcement; Reduce Motion: it fades in). No glucose value shows here.
struct CareLinkConnect: View {
    @Bindable var model: CareLinkModel
    var place: ConnectPlace = .setup
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var received = false

    static func received(_ s: CareLinkSnapshot, now: Date) -> Bool {
        !s.readings.isEmpty && [.live, .late].contains(s.health(at: now))
    }

    var body: some View {
        let snap = model.snapshot()
        let mode = model.mode
        let effects = Effects(
            model: model, received: $received, isIn: Self.received(snap, now: model.now()) && mode == .connected)
        switch place {
        case .setup:
            VStack(alignment: .leading, spacing: 12) {
                switch mode {
                case .signIn:
                    intro
                    Form { CareLinkSignInRows(model: model) }.formStyle(.columns)
                case .choose:
                    whose
                    CareLinkPeople(model: model)
                    chooseButtons
                case .problem: problem(snap)
                case .connected: connected(snap)
                }
                CareLinkNote()
            }
            .animation(modeAnimation, value: mode)
            .modifier(effects)
        case .settings:
            // rows of Settings › Source's section, as `CareLinkRows` (the note in its footer); the effects on the
            // first row only
            Group {
                switch mode {
                case .signIn:
                    intro.modifier(effects)
                    CareLinkSignInRows(model: model)
                case .choose:
                    whose.modifier(effects)
                    CareLinkPeople(model: model)
                    HStack {
                        Spacer()
                        chooseButtons
                    }
                case .problem: problem(snap).modifier(effects)
                case .connected: connected(snap).modifier(effects)
                }
            }
            .animation(modeAnimation, value: mode)
        }
    }

    private var modeAnimation: Animation {
        reduceMotion ? .easeInOut(duration: 0.25) : .spring(duration: 0.4, bounce: 0.2)
    }

    private var intro: some View {
        Text(
            L10n.t(
                "Sign in with your CareLink login on Medtronic's page: Sukrara never sees the password. MiniMed Mobile uploads the pump's glucose there; Sukrara reads it about 2 minutes late, 24 hours back, with the boluses and meals given on the pump."
            )
        )
        .fixedSize(horizontal: false, vertical: true)
    }

    private var whose: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(L10n.t("Whose glucose?")).font(.headline)
                .accessibilityAddTraits(.isHeader)
            Text(
                L10n.t(
                    "This care partner account follows several people. Pick the one Sukrara shows; you can change it in Settings › Source."
                )
            )
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var chooseButtons: some View {
        HStack {
            Button(L10n.t("Change Account"), action: model.signInAgain)
            Button(L10n.t("Choose")) { if let p = model.picked { model.choose(p) } }
                .keyboardShortcut(.defaultAction)
                .greyed(.unless(model.picked != nil, L10n.t("Pick one first")))
        }
    }

    private func problem(_ snap: CareLinkSnapshot) -> some View {
        Notice(L10n.t("Signed in as \(snap.username)"), text: CareLinkModel.notShared) {
            HStack {
                Button(model.busy ? L10n.t("Trying…") : L10n.t("Try Again")) {
                    Task { await model.recheck() }
                }
                .greyed(.during(model.busy))
                Button(L10n.t("Change Account"), action: model.signInAgain)
            }
        }
    }

    /// Another person's glucose asked first; *Reading received* pops in once, with a trackpad tap and a VoiceOver
    /// announcement. On one view only (in Settings a row: a modifier on several rows runs once per row).
    private struct Effects: ViewModifier {
        let model: CareLinkModel
        @Binding var received: Bool
        let isIn: Bool
        @Environment(\.accessibilityReduceMotion) private var reduceMotion

        func body(content: Content) -> some View {
            content
                .modifier(CareLinkConfirm(model: model))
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

    @ViewBuilder private func connected(_ snap: CareLinkSnapshot) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Label(L10n.t("Signed in as \(snap.username)"), systemImage: "person.crop.circle.badge.checkmark")
                Spacer()
                Button(L10n.t("Change Account"), action: model.signInAgain)
            }
            if !snap.name.isEmpty {
                Text(L10n.t("Reading \(snap.name)'s glucose.")).foregroundStyle(.secondary)
            }
            if !Self.received(snap, now: model.now()) {
                let health = snap.health(at: model.now())
                if health == .connecting || (health == .noNewReadings && snap.readings.isEmpty) || !snap.running {
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.small)
                        Text(L10n.t("Waiting for the first reading from CareLink…")).foregroundStyle(.secondary)
                    }
                } else {
                    CareLinkStatusRow(model: model)
                }
            } else {
                Label {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(L10n.t("Reading received"))
                        Text(
                            L10n.t(
                                "\(snap.readings.count) readings from the last 24 hours. The glucose is in the menu bar now."
                            )
                        )
                        .font(.caption).foregroundStyle(.secondary)
                    }
                } icon: {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                        .scaleEffect(received || reduceMotion ? 1 : 0.4)
                }
                .opacity(received ? 1 : 0)
                .accessibilityElement(children: .combine)
            }
        }
    }
}
