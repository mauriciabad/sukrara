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
    /// An online source picked that waits to connect (#267), on its own page (`SettingsPage.connect`).
    var pending: SourceKind?
    /// The pump chosen with the next source (`source.pump`'s values), stored together with it.
    @ObservationIgnored var pendingPump: String?
    @ObservationIgnored var takePump: (String) -> Void = { _ in }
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
        if let pump = pendingPump {
            pendingPump = nil
            takePump(pump)
        }
        revision += 1
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
        changed()
    }

    /// Whether picking `picked` in Settings › Source waits until it connects before it replaces `running` (#267,
    /// Android's `SetupMachine.switchesWhenConnected`): an online source not set up yet (no Nightscout site saved, no
    /// LibreLinkUp person or Dexcom account read). Its Connect has a page of its own meanwhile and the source in use keeps running; leaving
    /// the page drops it.
    /// Another Sukrara too, while the source in use `reads`: only the other person's answer connects it (#392, link.json
    /// `asked`).
    static func switchesWhenConnected(
        picked: SourceKind, running: SourceKind?, connected: Bool, reads: Bool = true
    ) -> Bool {
        guard let running, running != picked, !connected else { return false }
        if picked == .sukrara { return reads }
        return [.nightscout, .libreLinkUp, .dexcomShare, .miniMed].contains(picked)
    }

    /// The link becomes the source (a follow asked for beside another one was allowed): a new link starts with *Their settings*.
    func follow() {
        store.set(SettingsFrom.wearer.rawValue, for: MacSettings.settingsFrom)
        choose(.sukrara)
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
        case .dexcomShare: "Dexcom Share"
        case .miniMed: "MiniMed CareLink"
        }
    }

    /// What it brings, in the list of sources.
    static func means(_ kind: SourceKind) -> String {
        switch kind {
        case .sukrara: L10n.t("Glucose, pump, treatments and alerts")
        case .lanJuggluco: L10n.t("Only glucose, from Libre 2 and the other sensors it reads")
        case .nightscout: L10n.t("Glucose and treatments, about 2 min late. The pump too, if it has one")
        case .libreLinkUp: L10n.t("Only glucose, from the Libre app, about 30 s late")
        case .dexcomShare: L10n.t("What the Dexcom app shares, from any phone, iPhone too")
        case .miniMed: L10n.t("Glucose and pump of a MiniMed 780G, about 2 min late")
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

/// Where an online source's Connect shows (`NightscoutConnect`, `LibreLinkUpConnect`, `DexcomShareConnect`, `CareLinkConnect`): setup's step
/// (its text, then its fields in a columns form, the service's note under them), or Settings › Source's page of a source
/// that waits to connect: rows of the section the page gives it, the note in that section's footer.
enum ConnectPlace { case setup, settings }

/// Settings › Source (#315, docs/44 "The model"; Android `SourcePageContent`): *Whose Glucose*, then the sensor and the pump as
/// one thing: the map of how they reach this Mac and a row per service with what it brings and its age, each opening
/// that service's page; *Choose Pump…* and *Choose Source…* (one sheet, Cancel changes nothing); what this Mac keeps for
/// sources not in use; *See also*. All of it from `SourceNow`, the hubs' own answers. A pump that can't say whose it is asks
/// here too.
struct SourcePane: View {
    @Bindable var model: SettingsModel
    /// An unanswered Mac's *Answer…*: setup's two steps, preselected (nil in renders).
    var answer: (() -> Void)? = nil

    var body: some View {
        PagedPane(model: model) {
            Form {
                notices
                Section { WhoseGlucoseRow(now: model.sourceNow()) }
                SensorAndPumpSection(model: model)
                ChoosersSection(model: model)
                // what this Mac holds for sources it doesn't read now, each removable (Appendix G finding 12)
                AlsoSavedRows(model: model.alsoSaved)
                SeeAlsoSection(links: [
                    .pane(.pump, L10n.t("Reservoir, battery and your names for its modes"), model),
                    .pane(.infusionSet, L10n.t("Its days and your sets"), model),
                ])
            }
            .formStyle(.grouped)
        }
        .onAppear(perform: model.alsoSaved.load)
        // what waited is dropped when the pane goes
        .onDisappear {
            model.source.pending = nil
            model.source.pendingPump = nil
            model.removedPump = nil
        }
        .onChange(of: model.source.running?.kind) { model.alsoSaved.load() }
        // the source waiting connected: it replaces the one in use now (one person, one link: asked first)
        .onChange(of: model.source.pending.map(model.connected) ?? false) { _, isConnected in
            if isConnected { model.pendingConnected() }
        }
        .modifier(LeaveLinkPresenter(model: model.leave, origin: .settings))
        .modifier(PumpWhoseAlert(model: model, quiet: !model.pages.isEmpty, asking: .constant(false)))
        .modifier(JugglucoWhose(model: model.juggluco, quiet: !model.pages.isEmpty))
    }

    @ViewBuilder private var notices: some View {
        let running = model.source.running
        // PROTOCOL-v2 "Leave" still on its way after this Mac left a link for another source (or none): said until it goes
        // (with the link the follow's rows say it)
        if running?.stream != true, let untold = model.follow.untoldLeave {
            Section {
                Label(FollowingRows.untoldText(untold), systemImage: "paperplane").foregroundStyle(.secondary)
            }
        }
        if let running, !running.stream, model.follow.beside {
            Section { AskedFollowRows(follow: model.follow, source: SourceChoiceModel.title(running.kind)) }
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
        }
    }
}

/// *Whose Glucose*: the person as the source in use says it. The Mac doesn't ask (the owner, 2026-11-18), so nothing is chosen
/// here: another account, site or phone is another person.
private struct WhoseGlucoseRow: View {
    let now: SourceNow

    var body: some View {
        let whose = SourceWords.whose(now)
        LabeledContent {
            Text(whose.value).textSelection(.enabled)
        } label: {
            RowLabel(title: L10n.t("Whose Glucose"), detail: whose.detail) {
                Image(systemName: "person.crop.circle").font(.title2).frame(width: 34)
            }
        }
    }
}

/// The map, then a row per service in use.
private struct SensorAndPumpSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            TimelineView(.periodic(from: .now, by: 30)) { _ in
                let now = model.sourceNow()
                FlowLine(picture: FlowMap.of(now.flow(Int64(Date().timeIntervalSince1970))))
                    .frame(maxWidth: .infinity)
            }
            TimelineView(.periodic(from: .now, by: 30)) { _ in GlucoseRow(model: model, now: model.sourceNow()) }
            if let pump = model.sourceNow().pump, !model.sourceNow().together, pump != .sukrara {
                TimelineView(.periodic(from: .now, by: 30)) { _ in
                    PumpRow(model: model, now: model.sourceNow(), pump: pump)
                }
            }
        } header: {
            Text(L10n.t("Sensor and Pump"))
        }
    }
}

/// The service that brings the glucose (and the pump, when they come together).
private struct GlucoseRow: View {
    let model: SettingsModel
    let now: SourceNow

    var body: some View {
        if let kind = now.kind {
            let line = SourceWords.glucose(now, at: Date(), why: model.glucoseWhy(now))
            ServiceRow(title: SourceWords.title(now, kind), line: line) {
                model.open(.service(kind))
            } picture: {
                SourceIcon(kind: kind)
            }
        }
    }
}

/// The pump with a way of its own. One that doesn't show is dimmed: it never looks in use.
private struct PumpRow: View {
    let model: SettingsModel
    let now: SourceNow
    let pump: PumpSystem

    var body: some View {
        ServiceRow(title: pump.title, line: SourceWords.pump(now, at: Date())) {
            switch pump {
            case .medtrum: model.open(.medtrum)
            // read only as the glucose's source: there it is chosen
            case .miniMed, .nightscout: model.choose(.source)
            // nothing of it arrives: its set is what Sukrara keeps
            default: model.pane = .infusionSet
            }
        } picture: {
            PumpPictureView(pump: pump).opacity(now.held != nil || pump.unread ? 0.5 : 1)
        }
    }
}

/// A service in use: its icon, its name, what it brings and how fresh that is (what stopped, in red), a chevron.
private struct ServiceRow<Picture: View>: View {
    let title: String
    let line: SourceWords.Line
    let open: () -> Void
    @ViewBuilder var picture: () -> Picture
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(action: open) {
            HStack(spacing: 10) {
                picture().frame(width: 34, height: 34).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    Text(line.text).font(.callout)
                        .foregroundStyle(line.broken ? AnyShapeStyle(.red) : AnyShapeStyle(.secondary))
                        .contentTransition(reduceMotion ? .identity : .numericText())
                }
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                Image(systemName: "chevron.right").font(.callout.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .animation(reduceMotion ? nil : .snappy, value: line)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/// *Choose Pump…*, first (it decides how the glucose can arrive), and *Choose Source…*; a pump just taken off with its way
/// back.
private struct ChoosersSection: View {
    let model: SettingsModel

    var body: some View {
        let now = model.sourceNow()
        Section {
            if let removed = model.removedPump {
                HStack {
                    Label(L10n.t("\(removed.title) stops showing"), systemImage: "checkmark.circle")
                    Spacer()
                    Button(L10n.t("Undo"), action: model.undoRemovedPump)
                }
            }
            ChoosePumpRow(model: model, detail: pump(now), brands: now.pump == nil, greyed: comes(now))
            ChooserRow(title: L10n.t("Source"), detail: source(now), button: L10n.t("Choose Source…")) {
                model.choose(.source)
            }
        }
    }

    /// Their pump comes with their glucose.
    private func comes(_ now: SourceNow) -> Greyed? {
        guard now.kind == .sukrara, now.together, now.pumpAt != nil else { return nil }
        return Greyed(
            reason: now.name.map { L10n.t("Comes with \($0)'s glucose") } ?? L10n.t("Comes with their glucose"))
    }

    private func pump(_ now: SourceNow) -> String {
        if now.pump == nil || now.kind == .sukrara {
            return L10n.t("Its active insulin and status, beside the glucose")
        }
        return now.together
            ? L10n.t("Another one, or none. The glucose comes with this one") : L10n.t("Another one, or none")
    }

    private func source(_ now: SourceNow) -> String {
        switch now.kind {
        case nil: L10n.t("A phone, an app or an online account")
        case .sukrara: now.name.map { L10n.t("Another way to get \($0)'s glucose") } ?? L10n.t("Another way to get it")
        case .nightscout where now.together: L10n.t("Nightscout brings the glucose and the pump")
        case .miniMed where now.together: L10n.t("The pump brings the glucose")
        default: L10n.t("Another phone, app or account")
        }
    }
}
