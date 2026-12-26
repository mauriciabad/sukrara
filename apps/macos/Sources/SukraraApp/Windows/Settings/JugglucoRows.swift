// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Source with Juggluco on this network as the source (schema `source.kind` lanJuggluco,
/// `source.jugglucoAddress`, the secret in the Keychain `source.jugglucoSecret`): where it stands and its exits.
@Observable
public final class JugglucoModel {
    @ObservationIgnored let store: any SettingsStoring
    /// The Keychain (nil in a run without one: snapshots). The secret is never written to the defaults.
    @ObservationIgnored var secrets: (any SecretStoring)?
    /// The source's state (the app model's), `.off` when nothing feeds it.
    @ObservationIgnored var state: () -> LanState = { .off }
    /// The source's snapshot (its read-back of everything: the history row).
    @ObservationIgnored var snapshot: () -> LanSnapshot = { .off }
    /// *Bring Back Your History* and *Stop* on the history row (#299).
    @ObservationIgnored var bringBack: () -> Void = {}
    @ObservationIgnored var stopBringingBack: () -> Void = {}
    /// This run may read the network (false in dev, fixture and snapshot runs: the switch is dimmed).
    @ObservationIgnored var available: () -> Bool = { false }
    @ObservationIgnored var retry: () -> Void = {}
    /// *Use the Other Now* while Juggluco reads two sensors (#374).
    @ObservationIgnored var useOther: (String) -> Void = { _ in }
    /// The answer about the other Juggluco at that address (`LanState.another`).
    @ObservationIgnored var answer: (LanAnswer, String) -> Void = { _, _ in }
    /// *Answer…* opened the question.
    var asking = false
    /// The question about this address was closed without an answer: *Answer…* opens it again.
    var closed: String?
    /// The secret changed (the Keychain posts nothing): the app re-reads the config.
    @ObservationIgnored var secretChanged: (String) -> Void = { _ in }
    private var revision = 0
    /// The fields as typed, saved on Return or when the pane closes.
    var addressDraft: String
    var secretDraft: String

    init(store: any SettingsStoring, secrets: (any SecretStoring)? = nil) {
        self.store = store
        self.secrets = secrets
        addressDraft = store.value(MacSettings.jugglucoAddress)
        secretDraft = ""
    }

    /// Loads the stored secret into its field (when the pane shows).
    func load() {
        addressDraft = store.value(MacSettings.jugglucoAddress)
        secretDraft = Self.secret(secrets)
    }

    func saveAddress() {
        let typed = addressDraft.trimmingCharacters(in: .whitespaces)
        guard typed != store.value(MacSettings.jugglucoAddress) else { return }
        store.set(typed, for: MacSettings.jugglucoAddress)
        revision += 1
    }

    func saveSecret() {
        guard let secrets, secretDraft != Self.secret(secrets) else { return }
        if secretDraft.isEmpty {
            try? secrets.delete(account: MacSettings.jugglucoSecretAccount)
        } else {
            try? secrets.write(Data(secretDraft.utf8), account: MacSettings.jugglucoSecretAccount)
        }
        secretChanged(secretDraft)
    }

    /// *Also saved on this Mac*'s *Forget* (Juggluco not the source): the phone's address and the API secret go.
    func forget() {
        try? secrets?.delete(account: MacSettings.jugglucoSecretAccount)
        store.set("", for: MacSettings.jugglucoAddress)
        addressDraft = ""
        secretDraft = ""
        revision += 1
        secretChanged("")
    }

    static func secret(_ secrets: (any SecretStoring)?) -> String {
        (try? readSecret(secrets)) ?? ""
    }

    /// The same ("" = none), throwing when the Keychain won't be read.
    static func readSecret(_ secrets: (any SecretStoring)?) throws -> String {
        try secrets?.read(account: MacSettings.jugglucoSecretAccount).map { String(decoding: $0, as: UTF8.self) } ?? ""
    }

    /// The state line: words, a symbol, whether Try Again helps and whether the Local Network setting may be why
    /// (Open System Settings…).
    static func line(_ state: LanState) -> (text: String, symbol: String, retry: Bool, localNetwork: Bool) {
        switch state {
        case .off: (L10n.t("Starting…"), "antenna.radiowaves.left.and.right", false, false)
        case .looking: (L10n.t("Looking for Juggluco on this network…"), "magnifyingglass", false, false)
        case .notFound:
            // macOS doesn't always say a refusal is one: the hint stays here too
            (
                L10n.t(
                    "Not found. Check that Juggluco's web server is on with Local only off and that Sukrara may use the local network (System Settings › Privacy & Security › Local Network), or type its address."
                ),
                "exclamationmark.triangle", true, true
            )
        case .connected(let host): (L10n.t("Reading Juggluco at \(host)"), "checkmark.circle", false, false)
        case .another(let host):
            (
                L10n.t(
                    "Another Juggluco answers at \(host). Nothing of it is read until you say if it's the same person's."
                ),
                "person.crop.circle.badge.questionmark", false, false
            )
        case .unreachable(let host):
            (L10n.t("Can't reach Juggluco at \(host). Retrying…"), "exclamationmark.triangle", true, false)
        case .unauthorized:
            (L10n.t("Juggluco refused the API secret. Type the one set in Juggluco."), "lock", true, false)
        case .refused(let typed):
            (
                L10n.t("\(typed) isn't a home-network address (like 192.168.1.23). Fix it or leave it blank."),
                "exclamationmark.triangle", false, false
            )
        case .localNetworkDenied:
            (
                L10n.t(
                    "macOS doesn't let Sukrara use the local network. Turn Sukrara on in System Settings › Privacy & Security › Local Network."
                ),
                "hand.raised", true, true
            )
        }
    }

    /// Juggluco reads two sensors now (#374): the one whose readings these are, and the other.
    var two: (counts: String, other: String)? {
        guard case .connected = state(), let pair = snapshot().pair, let other = pair.other else { return nil }
        return (pair.counts, other)
    }

    /// The address *Is it the same person?* is about now: asked by itself once, then by *Answer…*.
    var asked: String? {
        guard case .another(let host) = state(), asking || (snapshot().asks && closed != host) else { return nil }
        return host
    }

    /// The question went without an answer (its window closed too).
    func close(_ host: String?) {
        asking = false
        closed = host
    }

    static func question(_ host: String, answer: @escaping (LanAnswer, String) -> Void) -> Question {
        Question(
            title: L10n.t("Is it the same person?"),
            text: L10n.t(
                "Another Juggluco answers at \(host), and it has none of the sensors this Mac has read. If it's the same person's, on a new phone for example, the history on this Mac goes on with it. If it's someone else's, the history stays apart."
            ),
            answers: [
                .init(title: L10n.t("Same Person")) { answer(.samePerson, host) },
                .init(title: L10n.t("Someone Else")) { answer(.someoneElse, host) },
            ], cancelled: { answer(.cancel, host) })
    }

    /// Two sensors never read quite the same, and a change by hand leaves no gap between them.
    static func change(to other: String, _ use: @escaping (String) -> Void) -> Question {
        Question(
            title: L10n.t("Use \(other) now?"),
            text: L10n.t(
                "Two sensors never read quite the same. For some minutes after the change the arrow can be wrong, and so can Falling fast and Rising fast."
            ), answers: [.init(title: L10n.t("Use It Now")) { use(other) }])
    }

    /// System Settings › Privacy & Security › Local Network.
    static func openLocalNetworkSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork") {
            NSWorkspace.shared.open(url)
        }
    }
}

/// The Source section's rows.
struct JugglucoRows: View {
    @Bindable var model: JugglucoModel
    /// *Use the Other Now* asks about this sensor.
    @State private var changingTo: String?

    var body: some View {
        if !model.available() {
            Text(L10n.t("Not available in this run (development or test build).")).foregroundStyle(.secondary)
        } else {
            do {
                let line = JugglucoModel.line(model.state())
                HStack {
                    Label(line.text, systemImage: line.symbol)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer()
                    if line.retry { Button(L10n.t("Try Again"), action: model.retry) }
                    if case .another = model.state() { Button(L10n.t("Answer…")) { model.asking = true } }
                }
                .accessibilityElement(children: .combine)
                if line.localNetwork {
                    Button(L10n.t("Open System Settings…"), action: JugglucoModel.openLocalNetworkSettings)
                }
                if let two = model.two {
                    HStack {
                        Label(
                            L10n.t(
                                "Juggluco reads two sensors. Sukrara uses \(two.counts) until it stops, then \(two.other)."
                            ), systemImage: "2.circle"
                        )
                        .fixedSize(horizontal: false, vertical: true)
                        Spacer()
                        Button(L10n.t("Use the Other Now")) { changingTo = two.other }
                    }
                    .accessibilityElement(children: .contain)
                    .question(
                        changingTo.map { JugglucoModel.change(to: $0, model.useOther) },
                        isPresented: Binding(get: { changingTo != nil }, set: { if !$0 { changingTo = nil } }))
                }
            }
            LabeledContent {
                TextInput(label: L10n.t("Address"), text: $model.addressDraft).onSubmit(model.saveAddress)
            } label: {
                ServiceLabel(L10n.t("Address"), service: .juggluco)
            }
            LabeledContent {
                TextInput(label: L10n.t("API secret"), text: $model.secretDraft, secure: true)
                    .onSubmit(model.saveSecret)
            } label: {
                ServiceLabel(L10n.t("API secret"), symbol: "key")
            }
            Text(L10n.t("Blank address: Sukrara finds Juggluco by itself. Blank secret: Juggluco asks for none."))
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// *Is it the same person?* about another Juggluco on the network (#323), wherever its page or Settings › Source is open.
/// `quiet`: another view of the window asks now.
struct JugglucoWhose: ViewModifier {
    @Bindable var model: JugglucoModel
    var quiet = false

    func body(content: Content) -> some View {
        let host = quiet ? nil : model.asked
        return content.question(
            host.map { JugglucoModel.question($0, answer: model.answer) },
            isPresented: Binding(get: { host != nil }, set: { if !$0 { model.close(host) } }))
    }
}

/// Juggluco's history row (#299): everything Juggluco holds comes back by itself once (`HistoryRow`, Juggluco's words).
struct JugglucoHistoryRow: View {
    @Bindable var model: JugglucoModel

    var body: some View {
        let snap = model.snapshot()
        HistoryRow(
            fill: snap.fill, to: snap.bringingBackTo, idle: L10n.t("Every reading Juggluco has, never twice"),
            fills: L10n.t("Juggluco's history comes back by itself"),
            retrying: L10n.t("Juggluco didn't answer: it tries again later"),
            help: L10n.t("Read every reading Juggluco has again, never twice"), bringBack: model.bringBack,
            stop: model.stopBringingBack)
    }
}
