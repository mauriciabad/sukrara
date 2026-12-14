// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SwiftUI

/// Where the glucose comes from (schema `source.kind`; docs/44), as setup's two steps and Settings › Source edit it. The
/// Mac doesn't ask whose glucose (the owner, 2026-11-18): the words speak of the glucose, names come from the source.
@Observable
public final class SourceChoiceModel {
    @ObservationIgnored let store: any SettingsStoring
    /// Whether this Mac follows someone now (the answer an unanswered Mac runs on).
    @ObservationIgnored var following: () -> Bool = { false }
    /// The answer changed: the app model reads it again.
    @ObservationIgnored var changed: () -> Void = {}
    /// Settings › Source: an online source picked that waits to connect (#267), its Connect under the picker.
    var pending: SourceKind?
    private var revision = 0

    init(store: any SettingsStoring) {
        self.store = store
    }

    /// The stored answer (nil = not answered yet).
    var stored: SourceSpec? {
        _ = revision
        return SourceSpec.stored(in: store)
    }

    /// What the Mac runs on: the answer, else following → their Sukrara.
    var running: SourceSpec? { stored ?? SourceSpec.running(in: store, following: following()) }

    func choose(_ spec: SourceSpec) {
        // another Sukrara picked while nothing is followed starts a new link with *Their settings* (leaving one made
        // the settings this Mac's own); an unanswered Mac that follows keeps its answer
        if spec.stream, stored?.kind != .sukrara, !following() {
            store.set(SettingsFrom.wearer.rawValue, for: MacSettings.settingsFrom)
        }
        spec.store(in: store)
        revision += 1
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
        changed()
    }

    /// Whether picking `picked` in Settings › Source waits until it connects before it replaces `running` (#267,
    /// Android's `SetupMachine.switchesWhenConnected`): an online source not set up yet (no Nightscout site saved, no
    /// LibreLinkUp person read). Its Connect shows under the picker meanwhile and the source in use keeps running;
    /// picking the one in use again drops it.
    static func switchesWhenConnected(picked: SourceKind, running: SourceKind?, connected: Bool) -> Bool {
        guard let running, running != picked, !connected else { return false }
        return picked == .nightscout || picked == .libreLinkUp || picked == .miniMed
    }

    /// No source (*Stop following* alone): the panel's *Pick a Source…*.
    func clear() {
        SourceSpec.clear(in: store)
        revision += 1
        changed()
    }

    static func title(_ kind: SourceKind) -> String {
        switch kind {
        case .sukrara: L10n.t("Sukrara on a phone")
        case .lanJuggluco: L10n.t("Juggluco on this network")
        case .nightscout: "Nightscout"
        case .libreLinkUp: "LibreLinkUp"
        case .miniMed: "MiniMed CareLink"
        }
    }

    /// How the picker groups the sources: by what the person feels (docs/44 "Setup").
    static func groupName(_ g: SourceGroup) -> String {
        switch g {
        case .offline: L10n.t("On this Mac · works offline")
        case .network: L10n.t("On this network · works offline")
        case .online: L10n.t("Online · needs internet")
        case .sukrara: L10n.t("From another Sukrara · internet or Bluetooth nearby")
        }
    }

    static func means(_ kind: SourceKind) -> String {
        switch kind {
        case .sukrara:
            L10n.t("The phone that reads the sensor shares it here, with alerts, treatments and settings")
        case .lanJuggluco:
            L10n.t("Juggluco on a phone on this Wi-Fi reads the sensor; Sukrara reads Juggluco")
        case .nightscout:
            L10n.t("Glucose and treatments from a site · about 2 min late · nothing arrives while the site is down")
        case .libreLinkUp:
            L10n.t(
                "The Libre app shares with a LibreLinkUp account · about 30 s late · nothing arrives while Abbott's LibreView is down, maintenance included · may stop working any day"
            )
        case .miniMed:
            L10n.t("Glucose, boluses and meals · about 2 min late · nothing arrives while CareLink is down")
        }
    }
}

/// A big choice card's pick (Whose glucose, *Do you have Sukrara on your phone?*; Android's `PersonChoiceCard`): only
/// the card being picked lifts on a spring; the one left goes back to plain at once-ish, without the pick's spring or
/// lift (it moved both: one `.animation` over the pair sprang the card being left too). Reduce Motion: no lift, no
/// animation.
struct ChoiceCardMotion: ViewModifier {
    let on: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content
            .scaleEffect(on && !reduceMotion ? 1.01 : 1)
            .animation(Self.animation(picked: on, reduceMotion: reduceMotion), value: on)
    }

    /// The card being picked: the spring; the card being left: a short ease without bounce; Reduce Motion: none.
    static func animation(picked: Bool, reduceMotion: Bool) -> Animation? {
        if reduceMotion { return nil }
        return picked ? .spring(duration: 0.35, bounce: 0.25) : .easeOut(duration: 0.15)
    }
}

/// The sources, one button each with what it brings, grouped by what the person feels (*On this network · works
/// offline*, *Online · needs internet*, *From another Sukrara · internet or Bluetooth nearby*): setup's source step
/// (without another Sukrara when the Mac reads it itself) and Settings › Source. A click acts (#267: no *Continue*;
/// Android's `ChoiceRow`): the source in use says *In use* with a check in the text's colour that pops in, one waiting
/// to connect says *Connecting…*. VoiceOver: a button with its state; a trackpad tap confirms; Space presses.
struct SourceKindChoice: View {
    /// The source in use (nil = none).
    var inUse: SourceKind?
    /// A source picked that waits to connect (Settings › Source).
    var pending: SourceKind? = nil
    /// The sources offered (nil = every one).
    var only: Set<SourceKind>? = nil
    var pick: (SourceKind) -> Void

    var body: some View {
        let kinds = SourceKind.offeredCases.filter { only?.contains($0) ?? true }
        VStack(alignment: .leading, spacing: 10) {
            ForEach(SourceGroup.allCases.filter { g in kinds.contains { $0.group == g } }, id: \.self) { group in
                VStack(alignment: .leading, spacing: 4) {
                    Text(SourceChoiceModel.groupName(group).uppercased())
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                        .accessibilityAddTraits(.isHeader)
                    ForEach(kinds.filter { $0.group == group }, id: \.self) { kind in
                        SourceKindRow(
                            kind: kind, state: kind == pending ? .connecting : kind == inUse ? .inUse : nil
                        ) { pick(kind) }
                    }
                }
            }
        }
    }
}

/// One source of `SourceKindChoice`: its icon, title and what it brings, its state at the end.
private struct SourceKindRow: View {
    enum State { case inUse, connecting }
    let kind: SourceKind
    let state: State?
    let action: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button {
            NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .now)
            action()
        } label: {
            // the app's or service's own icon, as Android's source rows (SourceIcon)
            HStack(spacing: 10) {
                SourceIcon(kind: kind)
                VStack(alignment: .leading, spacing: 2) {
                    Text(SourceChoiceModel.title(kind))
                    Text(SourceChoiceModel.means(kind)).font(.caption).foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 8)
                switch state {
                case .inUse:
                    Label(L10n.t("In use"), systemImage: "checkmark")
                        .font(.callout)
                        .transition(reduceMotion ? .opacity : .scale(scale: 0.4).combined(with: .opacity))
                case .connecting:
                    Text(L10n.t("Connecting…")).font(.callout).foregroundStyle(.secondary)
                case nil:
                    EmptyView()
                }
            }
            .padding(.vertical, 5)
            .padding(.horizontal, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .background(
            RoundedRectangle(cornerRadius: 8)
                .fill(state == nil ? Color.clear : Color.secondary.opacity(0.08))
        )
        .animation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.35), value: state)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(state == .inUse ? [.isButton, .isSelected] : .isButton)
    }
}

/// Where an online source's Connect shows (`NightscoutConnect`, `LibreLinkUpConnect`, `CareLinkConnect`): setup's step
/// (its text, then its fields in a columns form, the service's note under them), or Settings › Source while the source
/// picked waits to connect: rows of the section the pane gives it, inset and spaced as every other section's, the note in
/// that section's footer (#216: a form nested in the pane's grouped form drew outside the sections, at the window's
/// edge).
enum ConnectPlace { case setup, settings }

/// Settings › Source: where the glucose comes from (rows that act on click, #267), then that source's own rows: the
/// person this Mac follows (Follow…, the waiting code, Stop following…, Reconnect Now), Juggluco on this network
/// (its state, address and secret), a Nightscout site (how it's going, site, token, treatments both ways) or LibreLinkUp
/// (how it's going, account, whose glucose, sign out), then *Sensor*: the start and length where the source doesn't
/// say them (`SensorLifeRows`). A change applies at once (nothing to delete on the Mac: the readings are each
/// source's own store), except an online source not set up yet: it waits under the picker with its Connect and
/// replaces the source in use once it connects (`SourceChoiceModel.switchesWhenConnected`); the one in use again drops it.
struct SourcePane: View {
    @Bindable var model: SettingsModel
    var openFollow: () -> Void
    var reconnect: (() -> Void)?
    /// An unanswered Mac's *Answer…*: setup's two steps, preselected (nil in renders).
    var answer: (() -> Void)? = nil
    /// An online source picked that waits to connect (#267).
    private var pending: SourceKind? {
        get { model.source.pending }
        nonmutating set { model.source.pending = newValue }
    }

    /// `kind`'s site or account is set up: picking it is connecting it.
    private func connected(_ kind: SourceKind) -> Bool {
        switch kind {
        case .nightscout: !model.nightscout.site.isEmpty
        case .libreLinkUp: !model.libreLinkUp.patient.isEmpty
        case .sukrara, .lanJuggluco: true
        case .miniMed: model.careLink.connected
        }
    }

    /// A click in the picker: the one in use drops what waits; an online source not set up waits for its Connect;
    /// any other applies (or asks *Keep following?* first: one person, one link).
    private func pick(_ kind: SourceKind, running: SourceKind?) {
        if kind == running {
            pending = nil
        } else if SourceChoiceModel.switchesWhenConnected(picked: kind, running: running, connected: connected(kind)) {
            pending = kind
        } else {
            pending = nil
            model.leave.pick(kind, from: .settings)
        }
    }

    var body: some View {
        let choice = model.source
        let running = choice.running
        Form {
            // PROTOCOL-v2 "Leave" still on its way after this Mac left a link for another source (or none): said
            // until it goes (with the link the follow's rows say it)
            if running?.stream != true, let untold = model.follow.untoldLeave {
                Section {
                    Label(FollowingRows.untoldText(untold), systemImage: "paperplane")
                        .foregroundStyle(.secondary)
                }
            }
            if running == nil {
                Section {
                    HStack(alignment: .firstTextBaseline) {
                        Label(
                            L10n.t("No source: Sukrara reads nothing until you pick where the glucose comes from."),
                            systemImage: "info.circle")
                        Spacer()
                        if let answer { Button(L10n.t("Answer…"), action: answer) }
                    }
                }
                Section {
                    SourceKindChoice(inUse: nil) { model.leave.pick($0, from: .settings) }
                } header: {
                    Text(L10n.t("Where it comes from"))
                }
            }
            if let running {
                Section {
                    // another source picked while following asks first (one person, one link)
                    SourceKindChoice(inUse: running.kind, pending: pending) { pick($0, running: running.kind) }
                } header: {
                    Text(L10n.t("Where it comes from"))
                }
                if let pending {
                    // the source picked connects here; the one in use keeps running until it does
                    Section {
                        switch pending {
                        case .nightscout: NightscoutConnect(model: model.nightscout, place: .settings)
                        case .libreLinkUp: LibreLinkUpConnect(model: model.libreLinkUp, place: .settings)
                        case .miniMed: CareLinkConnect(model: model.careLink, place: .settings)
                        case .sukrara, .lanJuggluco: EmptyView()
                        }
                    } header: {
                        Text(SourceChoiceModel.title(pending))
                    } footer: {
                        // the service's own note, as its section says it once connected, then what waits
                        VStack(alignment: .leading, spacing: 6) {
                            switch pending {
                            case .libreLinkUp: Text(LibreLinkUpNote.text).formFooter()
                            case .miniMed: Text(CareLinkNote.text).formFooter()
                            case .nightscout, .sukrara, .lanJuggluco: EmptyView()
                            }
                            Text(
                                L10n.t(
                                    "Nothing changes until this connects: the glucose keeps coming from \(SourceChoiceModel.title(running.kind))."
                                )
                            )
                            .formFooter()
                        }
                    }
                }
                switch running.kind {
                case .sukrara:
                    Section {
                        FollowingRows(
                            follow: model.follow, openFollow: openFollow,
                            stopFollowing: { model.leave.stopFollowing(from: .settings) })
                    }
                    if case .following = model.follow.status, let reconnect {
                        Section {
                            HStack {
                                Spacer()
                                Button(L10n.t("Reconnect Now"), action: reconnect)
                                    .help(L10n.t("Reconnect over the internet and to the phone over Bluetooth now"))
                            }
                        }
                    }
                case .lanJuggluco:
                    Section {
                        JugglucoRows(model: model.juggluco)
                    } header: {
                        Text(verbatim: "Juggluco")
                    } footer: {
                        Text(
                            L10n.t(
                                "In Juggluco: Settings › Web server, with Local only off. Plain http on your home network only: readings travel unencrypted between the phone and this Mac."
                            )
                        )
                        .formFooter()
                    }
                    .onAppear(perform: model.juggluco.load)
                    .onDisappear {
                        model.juggluco.saveAddress()
                        model.juggluco.saveSecret()
                    }
                    if model.juggluco.available() { Section { JugglucoHistoryRow(model: model.juggluco) } }
                case .nightscout:
                    NightscoutRows(model: model.nightscout)
                        .onAppear(perform: model.nightscout.load)
                case .libreLinkUp:
                    LibreLinkUpRows(model: model.libreLinkUp)
                case .miniMed:
                    CareLinkRows(model: model.careLink)
                }
                // the sensor's start and length where the source doesn't say them (docs/44 decision 10)
                if running.kind.wear != nil {
                    SensorLifeRows(model: model.sensorLife, kind: running.kind)
                }
            }
            // what this Mac holds for sources it doesn't read now, each removable (Appendix G finding 12)
            AlsoSavedRows(model: model.alsoSaved)
        }
        .formStyle(.grouped)
        .onAppear(perform: model.alsoSaved.load)
        // what waited is dropped when the pane goes, as a click on the source in use does
        .onDisappear { pending = nil }
        .onChange(of: running?.kind) { model.alsoSaved.load() }
        // the source waiting connected: it replaces the one in use now (one person, one link: asked first)
        .onChange(of: pending.map(connected) ?? false) { _, isConnected in
            guard isConnected, let kind = pending else { return }
            pending = nil
            model.leave.pick(kind, from: .settings)
        }
        .modifier(LeaveLinkPresenter(model: model.leave, origin: .settings))
    }
}
