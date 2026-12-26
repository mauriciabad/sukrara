// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings' first page, pushed from home: iOS's grouped list with its search at the bottom.
struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""

    var body: some View {
        let groups = SettingsRow.groups(SettingsFacts(model))
        let found = { (rows: [SettingsRow]) in rows.filter { $0.matches(search) } }
        let here = search.isEmpty ? [] : found(groups.here.flatMap(\.self))
        let later = search.isEmpty ? [] : found(groups.later)
        List {
            if search.isEmpty {
                EarlyVersionSection(readsSensor: model.source.readsSensor)
                ForEach(groups.here, id: \.first?.id) { rows in
                    Section { SettingsRows(rows: rows, areHere: true) }
                }
                Section("Not in This Version Yet") { SettingsRows(rows: groups.later, areHere: false) }
                #if DEBUG
                    DebugSection()
                #endif
            } else {
                SettingsRows(rows: here, areHere: true)
                SettingsRows(rows: later, areHere: false)
            }
        }
        .listSectionSpacing(20)
        .overlay { if !search.isEmpty, here.isEmpty, later.isEmpty { ContentUnavailableView.search(text: search) } }
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.large)
        .searchable(text: $search)
        .navigationDestination(for: SettingsPage.self) { SettingsDestination(page: $0) }
    }
}

private struct SettingsRows: View {
    let rows: [SettingsRow]
    let areHere: Bool
    @Environment(AppModel.self) private var model

    var body: some View {
        ForEach(rows) { row in
            if row.page == .report, let why = Greyed.noReadings(model) {
                SettingsRowLabel(row: row).opacity(0.45).greyed(why)
            } else if areHere {
                NavigationLink(value: row.page) { SettingsRowLabel(row: row) }
            } else {
                SettingsRowLabel(row: row).opacity(0.45).greyed(.notYet)
            }
        }
    }
}

private struct SettingsRowLabel: View {
    let row: SettingsRow

    var body: some View {
        HStack(spacing: 16) {
            IconTile(mark: row.mark, colour: row.colour)
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title)
                Text(row.line).font(.subheadline).foregroundStyle(.secondary)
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
        case .pump: PumpView()
        case .set: SetView()
        case .about: AboutView()
        case .files: FilesView()
        case .report: ReportPage()
        // greyed in the list
        case .profile, .pens, .apps, .backup, .advanced, .guides, .help: EmptyView()
        }
    }
}
