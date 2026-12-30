// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings, first start, help: on the screens.
enum SettingsPlaces: Places {
    static let finds = SettingsFinds.rows

    static func settings(_ model: AppModel) -> [SettingsRow] {
        let left = model.setUpFacts().open
        return
            (left.isEmpty
            ? []
            : [
                SettingsRow(
                    "finishSetUp", .after(.profile), title: .settings("Finish Setting Up"), line: Self.names(left),
                    mark: .symbol("checklist"), colour: .tileRed
                ) { FinishSetUpView() }
            ]) + [
                SettingsRow(
                    "advanced", .at(.advanced), title: "Advanced", line: "Relays, recent activity, statistics",
                    mark: .symbol("ellipsis"), colour: .tileGrey,
                    inside: [
                        .settings("Relays"), .settings("Reconnect Now"), .settings("Recent Activity"),
                        .settings("Statistics"),
                    ]
                ) { AdvancedView() },
                SettingsRow(
                    "help", .at(.help), title: .settings("Help and Feedback"),
                    line: .settings("Report a problem, ideas"),
                    mark: .symbol("questionmark.circle.fill"), colour: .tileBlue,
                    inside: [
                        .settings("Report a Problem"), .settings("Suggest an Idea"), .settings("Last Crash"),
                    ]
                ) { HelpView() },
            ]
    }

    /// The first two by name: "Check Your Alert Levels, Night Alerts, and 2 more".
    private static func names(_ left: [SetUpItem]) -> LocalizedStringResource {
        let first = String(localized: left[0].title)
        guard left.count > 1 else { return .settings("\(first)") }
        let second = String(localized: left[1].title)
        return left.count == 2
            ? .settings("\(first), \(second)") : .settings("\(first), \(second), and \(left.count - 2) more")
    }

    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        let door = model.doors.settings
        guard door.isKnown, model.isReady else { return [] }
        var cards: [HomeCard] = []
        if model.setUpFacts().asksOnHome(at: now) { cards.append(HomeCard("levels") { LevelsCard() }) }
        if let crash = door.crashOnHome(at: now) {
            cards.append(HomeCard("crash", .afterLog) { CrashCard(crash: crash) })
        }
        return cards
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
                "everyPlace": AnyView(NavigationStack { EveryPlacePage() }), "everyPage": AnyView(EveryPage()),
                "reportProblem": AnyView(NavigationStack { WriteReportPage(kind: .problem) }),
                "suggestIdea": AnyView(NavigationStack { WriteReportPage(kind: .idea) }),
                "aboutPart": AnyView(ReportPartPicture(part: .about)),
                "activityPart": AnyView(ReportPartPicture(part: .activity)),
                "cover": AnyView(ReportPartPicture(part: .cover)),
                "finishSetUp": AnyView(NavigationStack { FinishSetUpView() }),
                "recentActivity": AnyView(NavigationStack { RecentActivityPage() }),
                "graphLines": AnyView(NavigationStack { GraphLinesView() }),
                "graphTreatments": AnyView(NavigationStack { GraphTreatmentsView() }),
                "about": AnyView(NavigationStack { AboutView() }),
                "fineTuning": AnyView(NavigationStack { FineTuningView(draft: AlertsDraft(model)) }),
                "lowWaits": AnyView(LowWaitsPicture()),
                "nightscoutSource": AnyView(
                    NavigationStack { SourceView() }.task {
                        _ = await model.signIn(.nightscout(address: "https://ana.example.com", token: ""))
                        _ = await model.choose(.yours, .nightscout)
                    }),
                "sensorLife": AnyView(
                    NavigationStack { SensorView() }.task {
                        _ = await model.signIn(.dexcomShare(region: .ous, name: "example", password: "example"))
                        _ = await model.choose(.yours, .dexcomShare)
                    }),
                "search": AnyView(NavigationStack { SettingsView(search: String(localized: .settings("night"))) }),
                "recentSearches": AnyView(NavigationStack { SettingsView(isSearching: true) }),
            ]
        }
    #endif
}

#if DEBUG
    /// What a longer wait before a low asks.
    private struct LowWaitsPicture: View {
        @Environment(AppModel.self) private var model
        @State private var draft: AlertsDraft?

        var body: some View {
            NavigationStack { if let draft { FineTuningView(draft: draft) } }.task {
                let draft = AlertsDraft(model)
                self.draft = draft
                try? await Task.sleep(for: .seconds(1))
                var rules = draft.rules
                rules.persistence.lowMin = 15
                draft.change(to: rules, by: nil)
            }
        }
    }

    /// A part of a report by itself, for a picture.
    private struct ReportPartPicture: View {
        enum Part { case about, activity, cover }

        let part: Part
        @Environment(AppModel.self) private var model
        @State private var desk: ReportDesk?

        var body: some View {
            NavigationStack {
                if part == .cover, let picture {
                    CoverPage(picture: picture) { _ in }
                } else if let desk {
                    if part == .about { AboutPart(desk: desk) } else { ActivityPart(desk: desk) }
                }
            }
            .task {
                desk = Help.desk(.problem, model)
                desk?.readActivity()
            }
        }

        private var picture: CGImage? {
            ImageRenderer(
                content: VStack(alignment: .leading, spacing: 24) {
                    Text(verbatim: "Example data").font(.title.bold())
                    Text(verbatim: "112 mg/dL").font(.system(size: 60, weight: .bold))
                    Text(verbatim: "Somebody's name").font(.title2)
                }
                .padding(40).frame(width: 390, height: 700, alignment: .topLeading).background(.white)
                .foregroundStyle(.black)
            ).cgImage
        }
    }
#endif
