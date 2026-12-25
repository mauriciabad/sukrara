// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings' first page, pushed from home: iOS's grouped list with its search at the bottom.
struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""
    @State private var page: SettingsPage?

    var body: some View {
        let groups = SettingsRow.groups(SettingsFacts(model))
        let found = search.isEmpty ? [] : groups.joined().filter { $0.matches(search) }
        List {
            if search.isEmpty {
                EarlyVersionSection(readsSensor: model.source.readsSensor)
                Section {
                    NavigationLink(value: SettingsPage.profile) {
                        ProfileRow(name: model.link.me, isFollowing: model.isFollowing)
                    }
                }
                ForEach(groups, id: \.first?.id) { rows in
                    Section { SettingsRows(rows: rows) { page = $0 } }
                }
                #if DEBUG
                    DebugSection()
                #endif
            } else {
                SettingsRows(rows: found) { page = $0 }
            }
        }
        .listSectionSpacing(20)
        .overlay { if !search.isEmpty, found.isEmpty { ContentUnavailableView.search(text: search) } }
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.large)
        .searchable(text: $search)
        .navigationDestination(for: SettingsPage.self) { SettingsDestination(page: $0) }
        .navigationDestination(item: $page) { SettingsDestination(page: $0) }
    }
}

private struct SettingsRows: View {
    let rows: [SettingsRow]
    let open: (SettingsPage) -> Void

    var body: some View {
        ForEach(rows) { row in
            if let needs = row.needs {
                SettingsRowLabel(row: row)
                    .greyedRow(
                        Greyed(
                            reason: "\(String(localized: row.title)) needs an insulin pump.",
                            fix: .init(label: "Choose Pump") { open(.source) }), says: needs)
            } else {
                NavigationLink(value: row.page) { SettingsRowLabel(row: row) }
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

private struct ProfileRow: View {
    let name: String?
    let isFollowing: Bool

    var body: some View {
        HStack(spacing: 14) {
            PersonPicture(name: name, look: .you, side: 56)
            VStack(alignment: .leading, spacing: 2) {
                Group {
                    if let name { Text(verbatim: name) } else { Text("Your Name") }
                }
                .font(.title3.weight(.semibold))
                Text(isFollowing ? "What the person you follow sees" : "What your followers see")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

/// The page behind a row. The ones not written yet say so.
private struct SettingsDestination: View {
    let page: SettingsPage

    var body: some View {
        switch page {
        case .alerts: AlertsView()
        case .reliability: ReliabilityView()
        case .profile: NotYetView(title: "How You Appear")
        case .source: SourceView()
        case .readings: NotYetView(title: "Readings")
        case .graph: NotYetView(title: "Graph")
        case .metrics: NotYetView(title: "Metrics")
        case .liveActivity: NotYetView(title: "Live Activity")
        case .widgets: NotYetView(title: "Widgets")
        case .sensor: SensorView()
        case .pens: NotYetView(title: "Insulin Pens")
        case .pump: NotYetView(title: "Insulin Pump")
        case .set: NotYetView(title: "Infusion Set")
        case .sharing: NotYetView(title: "Sharing")
        case .apps: NotYetView(title: "Share with Apps")
        case .backup: NotYetView(title: "Backup")
        case .files: NotYetView(title: "Import and Export")
        case .advanced: NotYetView(title: "Advanced")
        case .guides: NotYetView(title: "Guides")
        case .help: NotYetView(title: "Help and Feedback")
        case .about: AboutView()
        }
    }
}

/// A page that isn't written yet.
struct NotYetView: View {
    let title: LocalizedStringKey

    var body: some View {
        ContentUnavailableView(
            "Not in This Version Yet", systemImage: "hammer",
            description: Text("This page comes with a later version of Sukrara for iPhone.")
        )
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
    }
}
