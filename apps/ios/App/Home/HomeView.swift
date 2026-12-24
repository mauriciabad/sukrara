// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// The pages home pushes.
enum HomeRoute: Hashable {
    case log, settings, sensor, following
}

/// Home, one page: the glucose, what needs an answer, the log; the actions under the thumb.
struct HomeView: View {
    @Environment(AppModel.self) private var model
    @State private var path: NavigationPath
    @State private var job: TreatmentJob?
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
            HomeContent(page: .of(isReady: model.isReady, link: model.link), path: $path, job: $job)
                .toolbar { HomeToolbar(model: model, path: $path, job: $job, plus: plus) }
                .navigationDestination(for: HomeRoute.self) { route in
                    switch route {
                    case .log: LogView()
                    case .settings: SettingsView()
                    case .sensor: NotYetView(title: "Sensor")
                    case .following: FollowingView()
                    }
                }
        }
        .task { if let first { job = first } }
        .sheet(item: $job) { job in
            TreatmentEditor(job: job).zoomed(from: job, in: plus)
        }
    }
}

extension View {
    /// The form grows out of the **+**; an entry's own form comes from below, as any sheet.
    @ViewBuilder fileprivate func zoomed(from job: TreatmentJob, in plus: Namespace.ID) -> some View {
        if case .add = job { navigationTransition(.zoom(sourceID: HomeToolbar.plusID, in: plus)) } else { self }
    }
}

private struct HomeContent: View {
    let page: HomePage
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?

    var body: some View {
        switch page {
        case .starting:
            ProgressView("Starting…").frame(maxWidth: .infinity, maxHeight: .infinity)
        case .waiting(let name, let code): WaitingView(name: name, code: code)
        case .ended(let state, let name): FollowEndedView(state: state, name: name)
        case .glucose: GlucosePage(path: $path, job: $job)
        }
    }
}

/// The card, the blocks and the log. A plain page with grey groups, so that the card has the whole width and no panel.
private struct GlucosePage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?

    var body: some View {
        TimelineView(.everyMinute) { _ in
            let now = model.now
            let blocks = HomeBlock.of(
                why: model.why, alerts: model.alerts, phone: model.phone, treatments: model.treatments,
                oneTap: model.oneTap, logsInOneTap: model.logsInOneTap, now: now)
            List {
                Section {
                    CardView(data: model.card(at: now), look: model.look, answer: answer)
                        .padding(.horizontal, 12)
                        .padding(.top, 12)
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                }
                .listSectionMargins(.horizontal, 0)
                HomeBlocks(blocks: blocks, now: now, path: $path)
                RecentLog(now: now, path: $path, job: $job)
            }
            .listStyle(.insetGrouped)
            .listSectionSpacing(16)
            .contentMargins(.top, 0, for: .scrollContent)
            .scrollEdgeEffectStyle(.soft, for: .bottom)
            .scrollContentBackground(.hidden)
            .background(.page)
            .animation(reduceMotion ? nil : .default, value: blocks)
            .onChange(of: ringing(blocks)) { _, kind in
                // an open app shows no notification: the block is the alert, so VoiceOver says that it came
                if let kind { AccessibilityNotification.Announcement(Words.alert(kind)).post() }
            }
        }
        .modifier(FollowedTitle(path: $path))
    }

    private func ringing(_ blocks: [HomeBlock]) -> AlertKind? {
        for case .alert(let kind, _, _, _) in blocks { return kind }
        return nil
    }

    private var answer: ((Treatment.Kind) -> Void)? {
        model.canLog ? { job = .add(focus: $0) } : nil
    }
}

/// Following: whose glucose it is, and when it was heard, as the page's title. Your own needs none.
private struct FollowedTitle: ViewModifier {
    @Environment(AppModel.self) private var model
    @Binding var path: NavigationPath

    func body(content: Content) -> some View {
        if model.isFollowing {
            content
                .navigationTitle(Text(verbatim: Words.person(model.glucose.name)))
                .navigationSubtitle(Text(verbatim: Words.lastHeard(model.link.heard, now: model.now)))
                .toolbarTitleDisplayMode(.inlineLarge)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            path.append(HomeRoute.following)
                        } label: {
                            PersonPicture(name: model.glucose.name, side: 40)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Following")
                    }
                    .sharedBackgroundVisibility(.hidden)
                }
        } else {
            content.toolbarVisibility(.hidden, for: .navigationBar)
        }
    }
}

/// Settings and the bell in one glass group, **+** alone and prominent at the other end, as Reminders has it.
private struct HomeToolbar: ToolbarContent {
    static let plusID = "plus"

    let model: AppModel
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?
    let plus: Namespace.ID

    var body: some ToolbarContent {
        ToolbarItemGroup(placement: .bottomBar) {
            Button("Settings", systemImage: "gearshape") { path.append(HomeRoute.settings) }
            BellMenu()
        }
        ToolbarSpacer(.flexible, placement: .bottomBar)
        if model.canLog, HomePage.of(isReady: model.isReady, link: model.link) == .glucose {
            ToolbarItem(placement: .bottomBar) {
                Button("Add Treatment", systemImage: "plus") { job = .add(focus: nil) }
                    .buttonStyle(.glassProminent)
                    .tint(.prominent)
            }
            .matchedTransitionSource(id: Self.plusID, in: plus)
        }
    }
}
