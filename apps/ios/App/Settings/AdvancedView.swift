// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Advanced: how sharing and following go over the internet, what Sukrara did lately, and what is stored here.
struct AdvancedView: View {
    @Environment(AppModel.self) private var model
    /// Asked just now: a tap that changes nothing in sight would be tried again and again.
    @State private var asked = false

    var body: some View {
        let ways = RelayWay.all(model)
        List {
            Section {
                ForEach(ways) { way in
                    LabeledContent {
                        Text(way.state)
                    } label: {
                        Text(way.title)
                        if let line = way.line { Text(line) }
                    }
                }
                Button(asked ? .settings("Reconnecting…") : .settings("Reconnect Now")) {
                    asked = true
                    model.doors.settings.hub?.reconnect()
                    if model.source.kind == .sukrara { model.retry(.sukrara) }
                }
                .greyed(
                    .unless(!ways.isEmpty, .settings("Needs sharing with a follower, or following someone"))
                        ?? .unless(!asked, .settings("Asked a moment ago")))
            } header: {
                Text(.settings("Relays"))
            } footer: {
                Text(
                    .settings(
                        "Relays pass on what you share or follow, encrypted: they can't read it. Sukrara uses \(Self.relays)."
                    ))
            }
            Section {
                NavigationLink {
                    RecentActivityPage()
                } label: {
                    Text(.settings("Recent Activity"))
                    Text(.settings("What Sukrara did lately, without your data"))
                }
            }
            StatisticsSection()
        }
        .navigationTitle(Text("Advanced"))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: asked) {
            guard asked else { return }
            try? await Task.sleep(for: .seconds(5))
            asked = false
        }
    }

    private static let relays = Wire.defaultRelays.compactMap { URL(string: $0)?.host() }.formatted(.list(type: .and))
}

/// One way over the relays: to your followers, or from the person you follow.
struct RelayWay: Identifiable {
    enum ID: Hashable { case followers, followed }

    let id: ID
    let title: LocalizedStringResource
    let state: LocalizedStringResource
    var line: LocalizedStringResource?

    @MainActor static func all(_ model: AppModel) -> [RelayWay] {
        var ways: [RelayWay] = []
        if let sharing = model.sharing, sharing.state == .sharing {
            let state: LocalizedStringResource =
                switch sharing.reach {
                case .off: .settings("Off")
                case .connecting: .settings("Connecting…")
                case .connected: .settings("Connected")
                }
            ways.append(
                RelayWay(
                    id: .followers, title: .settings("To Your Followers"), state: state,
                    line: sharing.taken.map { .settings("Last sent \(Clock.time($0))") }))
        }
        if model.link.state == .following {
            let state: LocalizedStringResource =
                switch model.link.path {
                case .internet: .settings("Connected")
                case .nearby: .settings("Not needed: over Bluetooth now")
                case .offline: .settings("Not connected")
                }
            ways.append(
                RelayWay(
                    id: .followed,
                    title: model.link.name.map { .settings("From \($0)") } ?? .settings("From the person you follow"),
                    state: state, line: model.link.heard.map { .settings("Last heard \(Clock.time($0))") }))
        }
        return ways
    }
}

/// What is stored here: counts, nothing personal.
private struct StatisticsSection: View {
    @Environment(AppModel.self) private var model
    @State private var stored: StoredHere?

    var body: some View {
        Section {
            LabeledContent {
                if let stored { Text(stored.readings, format: .number) } else { ProgressView() }
            } label: {
                Text(.settings("Readings on This iPhone"))
                if let since = stored?.since {
                    Text(.settings("Since \(since.formatted(date: .abbreviated, time: .omitted))"))
                }
            }
        } header: {
            Text(.settings("Statistics"))
        }
        .task {
            // a made-up scene has nobody to ask
            let hub = model.doors.settings.hub
            stored =
                await hub?.stored()
                ?? StoredHere(
                    readings: model.readings.count,
                    since: model.readings.first.map { Date(timeIntervalSince1970: $0.t) })
        }
    }
}

/// Settings › Advanced › Recent Activity: the lines that a report would send, by the same rules.
struct RecentActivityPage: View {
    @Environment(AppModel.self) private var model
    @State private var desk: ReportDesk?

    var body: some View {
        List {
            if let lines = desk?.activity {
                if !lines.isEmpty {
                    Section {
                        // the newest first: what just happened is why somebody looks
                        ForEach(Array(lines.enumerated().reversed()), id: \.offset) { ActivityLine(text: $0.element) }
                    } footer: {
                        Text(
                            .settings(
                                "Newest first. No glucose, no names and no keys are in it; its lines are in English."))
                    }
                    .environment(\.defaultMinListRowHeight, 1)
                }
            } else {
                ProgressView().frame(maxWidth: .infinity).listRowBackground(Color.clear)
            }
        }
        .overlay {
            if desk?.activity?.isEmpty == true {
                ContentUnavailableView(
                    String(localized: .settings("Nothing noted yet")), systemImage: "list.bullet.rectangle")
            }
        }
        .navigationTitle(Text(.settings("Recent Activity")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let lines = desk?.activity, !lines.isEmpty { ShareLink(item: lines.joined(separator: "\n")) }
        }
        .refreshable { desk?.readActivity() }
        .onAppear {
            guard desk == nil else { return }
            desk = Help.desk(.problem, model)
            desk?.readActivity()
        }
    }
}
