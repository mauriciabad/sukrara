// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// The pages home pushes.
enum HomeRoute: Hashable {
    case log, settings, following, source, sharing
    case sensor(SensorStep)
    case pump(PumpPage)
    case upload(UploadPlace)
}

/// Home, one page: the glucose, what needs an answer, the log; the actions under the thumb.
struct HomeView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var path: NavigationPath
    @State private var job: TreatmentJob?
    @State private var isInvited = false
    @State private var problem: Problem?
    @Namespace private var plus

    /// The form to open once home is there.
    private let first: TreatmentJob?

    /// Opens on `route` or with a form when given.
    init(route: HomeRoute? = nil, job: TreatmentJob? = nil) {
        first = job
        path = NavigationPath(route.map { [$0] } ?? [])
        self.job = nil
    }

    var body: some View {
        NavigationStack(path: $path) {
            // ages, times left and what mutes: all of home goes by one clock
            EveryMinute { now in
                HomeContent(
                    page: .of(isReady: model.isReady, link: model.link, source: model.source), now: now, path: $path,
                    job: $job
                )
                .toolbar { HomeToolbar(model: model, now: now, path: $path, job: $job, plus: plus) }
            }
            .navigationDestination(for: HomeRoute.self) { route in
                switch route {
                case .log: LogView()
                case .settings: SettingsView()
                case .following: FollowingView()
                case .source: SourceView()
                case .sharing: SharingView()
                case .pump(let page): PumpPageView(page: page)
                case .upload(let place): UploadPage(place: place)
                case .sensor(let step):
                    SensorStepPage(step: step) { answer in
                        switch answer {
                        case .next(let next): path.append(HomeRoute.sensor(next))
                        // home says how it is then
                        case .paired, .left: path = NavigationPath()
                        }
                    }
                }
            }
            .navigationDestination(for: PlacePage.self) { PlacePageView(page: $0) }
        }
        .modifier(ShakeToUndo())
        .readsPen(Bindable(model.doors.pens).asksToRead)
        .modifier(OpensSharing(path: $path))
        .task { if let first { job = first } }
        .onChange(of: model.doors.pump.opens, initial: true) {
            guard let page = model.doors.pump.opens else { return }
            model.doors.pump.opens = nil
            path.append(HomeRoute.pump(page))
        }
        .onChange(of: model.doors.sending.opens, initial: true) {
            guard let place = model.doors.sending.opens else { return }
            model.doors.sending.opens = nil
            path.append(HomeRoute.upload(place))
        }
        .onChange(of: model.answersAlert, initial: true) {
            guard let kind = model.answersAlert else { return }
            model.answersAlert = nil
            job = .add(focus: kind == .carbs ? .carbs : .rapid)
        }
        .onChange(of: model.doors.siri.opensEntry, initial: true) {
            guard let entry = model.doors.siri.opensEntry else { return }
            model.doors.siri.opensEntry = nil
            job = .edit(entry)
        }
        // chosen on a notification; a form that is open is finished first
        .asksToForgetSensor(
            Binding {
                model.asksToForgetSensor && job == nil && !isInvited
            } set: {
                model.asksToForgetSensor = $0
            }, $problem
        )
        .problemAlert($problem)
        // its link was opened; a form that is open is finished first
        .onChange(of: model.openedInvite, initial: true) {
            if model.openedInvite != nil, !model.isChangingSource { isInvited = true }
        }
        .sheet(isPresented: $isInvited) { ChangeSourceFlow(start: .invite) }
        .sheet(item: $job) { job in
            TreatmentSheet(job: job).zoomed(from: reduceMotion ? nil : job, in: plus)
        }
    }
}

extension View {
    /// The form grows out of the **+**; an entry's own form comes from below, as any sheet, and so does everything with
    /// Reduce Motion (nil).
    @ViewBuilder fileprivate func zoomed(from job: TreatmentJob?, in plus: Namespace.ID) -> some View {
        if case .add = job { navigationTransition(.zoom(sourceID: HomeToolbar.plusID, in: plus)) } else { self }
    }
}

private struct HomeContent: View {
    let page: HomePage
    let now: Date
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?
    @Environment(AppModel.self) private var model

    var body: some View {
        switch page {
        case .starting:
            ProgressView("Starting…").frame(maxWidth: .infinity, maxHeight: .infinity)
        case .waiting(let name, let code):
            WaitingView(who: Followed(whose: model.glucose.whose, name: name), code: code)
        case .ended(let state, let name):
            FollowEndedView(state: state, who: Followed(whose: model.glucose.whose, name: name))
        case .glucose: GlucosePage(now: now, path: $path, job: $job)
        }
    }
}

/// The card, the blocks and the log. A plain page with grey groups, so that the card has the whole width and no panel.
private struct GlucosePage: View {
    let now: Date
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var phase
    @State private var isLogTitleInSight = true
    @State private var problem: Problem?

    var body: some View {
        // what was just logged or muted is newer than the minute's beginning: "15 min left", not 16
        let now = max(now, model.now)
        let blocks = HomeBlock.of(
            why: model.why, alerts: model.alerts, phone: model.phone, source: model.source,
            treatments: model.treatments, oneTap: model.oneTap, logsInOneTap: model.logsInOneTap, now: now)
        // the carbs of a low's block too, once no block has their *Undo* any more
        let cards = AllPlaces.home(model, now: now)
        let undos = [blocks.contains { $0.undo != nil } ? nil : model.oneTap, model.change].compactMap(\.self)
        List {
            Section {
                CardView(
                    data: model.card(at: now), look: model.look, graph: model.graph, actions: mutes(blocks),
                    answer: answer
                )
                .padding(.horizontal, 12)
                .padding(.top, 12)
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }
            .listSectionMargins(.horizontal, 0)
            HomeBlocks(blocks: blocks, now: now, scan: scan) {
                path.append(HomeRoute.sensor(.noAnswer))
            } openSource: {
                path.append(HomeRoute.source)
            }
            if BetaBuild.needsUpdate(at: now) {
                Section {
                    Label(
                        "This build expires soon. Check TestFlight. After updating, no alarms will ring until you open Sukrara.",
                        systemImage: "calendar.badge.exclamationmark")
                }
            }
            HomeCards(cards: cards, place: .afterBlocks)
            WaitingFile(isOnWhite: true)
            SharingSignRow(now: now)
            RecentLog(now: now, undos: undos, isTitleInSight: $isLogTitleInSight, path: $path, job: $job)
            HomeCards(cards: cards, place: .afterLog)
        }
        .undoBar(isLogTitleInSight ? nil : undos.last, seconds: 10)
        .listStyle(.insetGrouped)
        .listSectionSpacing(16)
        .contentMargins(.top, 0, for: .scrollContent)
        .scrollEdgeEffectStyle(.soft, for: .bottom)
        .scrollContentBackground(.hidden)
        .background(.page)
        .animation(reduceMotion ? nil : .default, value: blocks)
        .animation(reduceMotion ? nil : .default, value: cards.map(\.id))
        .modifier(IgnoresSecondTap(key: blocks.map(\.buttons)))
        .onChange(of: phase, initial: true) {
            if phase == .background { model.graph.left(at: model.now) }
            if phase == .active { model.graph.cameBack(at: model.now) }
        }
        // both here and not on the card, which isn't there while the list is further down. What this phone logs is seen,
        // whichever day was looked at
        .onChange(of: model.logged) { _, new in
            if let new { model.graph.show(new.t, loggedAt: new.at, reach(now)) }
        }
        .onChange(of: ringing(blocks)) { old, new in
            if !new.isSubset(of: old) { model.graph.alertRings(reach(now)) }
        }
        // here and not in the block, which goes in the same moment
        .sensoryFeedback(.success, trigger: model.oneTap?.id) { _, new in new != nil }
        .onChange(of: model.oneTap) { _, tap in
            guard let tap else { return }
            let what = tap.entries.map(Words.treatment).joined(separator: ", ")
            AccessibilityNotification.Announcement(String(localized: "\(what) logged")).post()
        }
        .onChange(of: blocks.compactMap(spoken)) { old, new in
            // an open app shows no notification: the block is the alert, so VoiceOver says that it came
            for text in new where !old.contains(text) { AccessibilityNotification.Announcement(text).post() }
        }
        .problemAlert($problem)
        .modifier(FollowedTitle(now: now, path: $path))
    }

    private func spoken(_ block: HomeBlock) -> String? {
        switch block {
        case .alert(let kind, _, _, _): Words.alert(kind)
        case .noReadings(let state, _, _): Words.noReadings(state, model.followed, model.source.kind)
        case .cantRing: String(localized: "Alerts may not ring")
        case .alertsOff: String(localized: "Alerts are off")
        case .treated, .sideMuted, .muted, .warmUp, .noSensor, .noLogic: nil
        }
    }

    /// The graph's hours, for what isn't a touch.
    private func reach(_ now: Date) -> GraphReach {
        let now = now.timeIntervalSince1970
        return GraphReach(
            first: model.graph.first(now: now), now: now, usual: CardView.usual(model.look.config), left: 0, width: 1)
    }

    /// The alerts that ring: a new one brings the graph back to now.
    private func ringing(_ blocks: [HomeBlock]) -> Set<AlertKind> {
        Set(blocks.compactMap { if case .alert(let kind, _, _, _) = $0 { kind } else { nil } })
    }

    private func scan() { path.append(HomeRoute.sensor(.scan)) }

    private func answer(_ pill: CardPill) -> (() -> Void)? {
        switch pill {
        case .treatment(let kind):
            guard model.canLog else { return nil }
            return { job = .add(focus: kind) }
        case .newSensor:
            guard model.source.readsSensor else { return nil }
            return { scan() }
        }
    }

    /// *Mute* and *Unmute* as VoiceOver's actions on the card: what the blocks and the bell have.
    private func mutes(_ blocks: [HomeBlock]) -> [CardAction] {
        blocks.flatMap { block -> [CardAction] in
            switch block {
            case .alert(let kind, _, _, _):
                AlertLimits.mutePresets.map { minutes in
                    action(String(localized: "Mute for \(Durations.text(minutes))")) {
                        await model.mute(kind.side, minutes: minutes)
                    }
                }
            case .treated(let kind, _, _, _), .sideMuted(let kind, _):
                [
                    action(String(localized: "Unmute: \(Words.alert(kind))")) { await model.unmute(kind.side) }
                ]
            case .muted: [action(String(localized: "Unmute")) { await model.unmuteAll() }]
            case .alertsOff, .noReadings, .warmUp, .noSensor, .cantRing, .noLogic: []
            }
        }
    }

    private func action(_ title: String, _ work: @escaping () async -> Problem?) -> CardAction {
        CardAction(title: title) { Task { problem = await work() } }
    }
}

/// Whose glucose it is, as the page's title, and when it was heard, or through what it comes. Your own that this phone reads
/// itself needs none.
private struct FollowedTitle: ViewModifier {
    let now: Date
    @Binding var path: NavigationPath
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        if model.source.isLinked {
            content
                .navigationTitle(Text(verbatim: Words.pageTitle(model.followed)))
                .navigationSubtitle(Text(verbatim: Words.lastHeard(model.link.heard, now: now)))
                .toolbarTitleDisplayMode(.inlineLarge)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            path.append(HomeRoute.following)
                        } label: {
                            PersonPicture(name: model.glucose.name, picture: model.link.picture, side: 40)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Following")
                    }
                    .sharedBackgroundVisibility(.hidden)
                }
        } else if model.isFollowing, let name = model.glucose.name {
            content
                .navigationTitle(Text(verbatim: name))
                .navigationSubtitle(Text(verbatim: Words.name(model.source.kind)))
                .toolbarTitleDisplayMode(.inlineLarge)
        } else {
            content.toolbarVisibility(.hidden, for: .navigationBar)
        }
    }
}

/// Settings and the bell in one glass group, **+** alone and prominent at the other end, as Reminders has it.
private struct HomeToolbar: ToolbarContent {
    static let plusID = "plus"

    let model: AppModel
    let now: Date
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?
    let plus: Namespace.ID

    var body: some ToolbarContent {
        ToolbarItemGroup(placement: .bottomBar) {
            Button("Settings", systemImage: "gearshape") { path.append(HomeRoute.settings) }
            BellMenu(now: now)
        }
        ToolbarSpacer(.flexible, placement: .bottomBar)
        if HomePage.of(isReady: model.isReady, link: model.link, source: model.source) == .glucose {
            ToolbarItem(placement: .bottomBar) {
                AddTreatmentButton(why: Greyed(model.logLock)) { job = .add(focus: nil) }
            }
            .matchedTransitionSource(id: Self.plusID, in: plus)
        }
    }
}
