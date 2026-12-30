// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings' first page, pushed from home: iOS's grouped list with its search at the bottom.
struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var search: String
    @State private var isSearching: Bool

    init(search: String = "", isSearching: Bool = false) {
        (_search, _isSearching) = (State(initialValue: search), State(initialValue: isSearching))
    }

    var body: some View {
        let groups = SettingsRow.groups(SettingsFacts(model), AllPlaces.settings(model))
        let found = { (rows: [SettingsRow]) in rows.flatMap { $0.found(search) } }
        let here = search.isEmpty ? [] : found(groups.here.flatMap(\.self))
        let later = search.isEmpty ? [] : found(groups.later)
        List {
            if search.isEmpty {
                EarlyVersionSection(readsSensor: model.source.readsSensor)
                ForEach(groups.here, id: \.first?.id) { rows in
                    Section { SettingsRows(found: rows.map { .init(row: $0) }, areHere: true) }
                }
                if !groups.later.isEmpty {
                    Section("Not in This Version Yet") {
                        SettingsRows(found: groups.later.map { .init(row: $0) }, areHere: false)
                    }
                }
                #if DEBUG
                    DebugSection()
                #endif
            } else {
                SettingsRows(found: here, areHere: true)
                SettingsRows(found: later, areHere: false)
            }
        }
        .listSectionSpacing(20)
        .overlay { if !search.isEmpty, here.isEmpty, later.isEmpty { ContentUnavailableView.search(text: search) } }
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.large)
        .searchable(text: $search, isPresented: $isSearching)
        .searchSuggestions { if search.isEmpty { RecentSearches(search: $search) } }
        // a search counts once it led somewhere: to a page, or to what it shows
        .onSubmit(of: .search) { remember(here + later) }
        .onDisappear { remember(here + later) }
        .navigationDestination(for: SettingsPage.self) { SettingsDestination(page: $0) }
    }
}

extension SettingsView {
    private func remember(_ found: [SettingsRow.Found]) {
        if !found.isEmpty { model.doors.settings.searched(search) }
    }
}

/// What was looked for before, while nothing is typed yet.
private struct RecentSearches: View {
    @Binding var search: String
    @Environment(AppModel.self) private var model

    var body: some View {
        let door = model.doors.settings
        if !door.kept.searches.isEmpty {
            Section {
                ForEach(door.kept.searches, id: \.self) { one in
                    Button {
                        search = one
                    } label: {
                        Label {
                            Text(verbatim: one)
                        } icon: {
                            Image(systemName: "clock.arrow.circlepath")
                        }
                    }
                    .foregroundStyle(.primary)
                }
                Button(.settings("Clear"), role: .destructive) { withAnimation { door.forgetSearches() } }
                    .accessibilityLabel(Text(.settings("Clear Recent Searches")))
            } header: {
                Text(.settings("Recent Searches"))
            }
        }
    }
}

private struct SettingsRows: View {
    let found: [SettingsRow.Found]
    let areHere: Bool
    @Environment(AppModel.self) private var model

    var body: some View {
        ForEach(found) { one in
            let label = SettingsRowLabel(found: one)
            if !areHere {
                label.greyedRow(.notYet, says: Greyed.notYet.reason)
            } else if let why = one.row.page == .report ? Greyed.noReadings(model) : one.row.why {
                label.greyedRow(why, says: why.reason)
            } else if let page = one.row.page {
                NavigationLink(value: page) { label }
            } else {
                NavigationLink(value: PlacePage(id: one.row.id)) { label }
            }
        }
    }
}

private struct SettingsRowLabel: View {
    let found: SettingsRow.Found

    var body: some View {
        let row = found.row
        Beside(spacing: 16) {
            IconTile(mark: row.mark, colour: row.colour)
            VStack(alignment: .leading, spacing: 2) {
                Text(found.inside ?? row.title)
                Text(found.inside == nil ? row.line : row.title).font(.subheadline).foregroundStyle(.secondary)
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}

/// The page behind a row.
private struct SettingsDestination: View {
    let page: SettingsPage

    var body: some View {
        switch page {
        case .alerts: AlertsView()
        case .reliability: ReliabilityView()
        case .source: SourceView()
        case .readings: ReadingsView()
        case .graph: GraphView()
        case .metrics: MetricsView()
        case .liveActivity: LiveActivityView()
        case .widgets: WidgetsView()
        case .sensor: SensorView()
        case .sharing: SharingView()
        case .apps: AppsView()
        case .about: AboutView()
        case .files: FilesView()
        case .report: ReportPage()
        case .guides: GuidePage()
        // greyed in the list
        case .profile, .pens, .pump, .set, .backup, .advanced, .help: EmptyView()
        }
    }
}
