// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraAlerts
    import SwiftUI

    /// A page behind home, opened at the start for its picture: `-scene ordinary -page log`.
    enum DebugPage: String, CaseIterable {
        case add, edit, log, settings, alerts, lowAlert, reliability, following, muteUntil, source, sensor, sensorEnd,
            whose, readings, graph, metrics, liveActivity, widgets
        case night, lowAtNight, veryLowAtNight, afterInsulin, afterCarbs, sound, soundPack
        case followSomeone, otherPhone, follow, silentLow, permissions, permissionsWithSensor, permissionsOff
        case whereFrom, scanSensor, libreAppHasIt, stopLibreApp, levels
        case files, imported, importing, importingSettings, importingOther, export, report

        static var atLaunch: DebugPage? {
            UserDefaults.standard.string(forKey: "page").flatMap(DebugPage.init)
        }

        /// The steps of the first start that lead to it; nil = not one of them.
        var steps: [StartStep]? {
            switch self {
            case .followSomeone: [.followSomeone(.theirs)]
            case .otherPhone: [.followSomeone(.yours)]
            case .follow:
                [.follow(InviteFacts(link: "https://sukrara.mauri.app/join#example", by: "Ana", of: "ana"), .theirs)]
            case .silentLow: [.silentLow]
            case .permissions, .permissionsWithSensor: [.permissions]
            case .permissionsOff: [.permissionsOff]
            case .whereFrom: [.whereFrom]
            case .scanSensor: [.sensor(.scan(atOnce: false))]
            case .libreAppHasIt: [.sensor(.libreAppHasIt)]
            case .stopLibreApp: [.sensor(.stopLibreApp)]
            case .levels: [.levels]
            case .add, .edit, .log, .settings, .alerts, .lowAlert, .reliability, .following, .muteUntil, .source,
                .sensor, .sensorEnd, .whose, .readings, .graph, .metrics, .liveActivity, .widgets,
                .night, .lowAtNight, .veryLowAtNight, .afterInsulin, .afterCarbs, .sound, .soundPack,
                .files, .imported, .importing, .importingSettings, .importingOther, .export, .report:
                nil
            }
        }
    }

    struct DebugPageView: View {
        let page: DebugPage
        @Environment(AppModel.self) private var model

        var body: some View {
            if let steps = page.steps {
                StartView(path: steps)
                    .task {
                        if page == .permissionsOff { await model.askToAlert(bluetooth: false) }
                        if page == .permissionsWithSensor { _ = await model.choose(.yours, .sensor) }
                    }
            } else {
                switch page {
                case .add: HomeView(job: .add(focus: nil))
                case .edit: HomeView(job: model.treatments.first.map(TreatmentJob.edit))
                case .log: HomeView(route: .log)
                case .settings: HomeView(route: .settings)
                case .following: HomeView(route: .following)
                case .source: HomeView(route: .source)
                case .sensor: NavigationStack { SensorView() }
                case .readings: NavigationStack { ReadingsView() }
                case .graph: NavigationStack { GraphView() }
                case .metrics: NavigationStack { MetricsView() }
                case .liveActivity: NavigationStack { LiveActivityView() }
                case .widgets: NavigationStack { WidgetsView() }
                case .sensorEnd: NavigationStack { SensorEndView() }
                case .whose: HomeView().sheet(isPresented: .constant(true)) { ChangeSourceFlow(start: .whose) }
                case .alerts: NavigationStack { AlertsView() }
                case .night: alerts(.night)
                case .lowAtNight: alerts(.night, .atNight(.low))
                case .veryLowAtNight: alerts(.night, .atNight(.veryLow))
                case .afterInsulin: alerts(.mute(.afterInsulin))
                case .afterCarbs: alerts(.mute(.afterCarbs))
                case .sound: alerts(.byDay(.low), .sound(.low))
                case .soundPack: alerts(.sound(nil))
                case .files, .imported, .importing, .importingSettings, .importingOther: ExampleFiles(page: page)
                case .export: NavigationStack { if let desk = model.fileDesk { ExportView(desk: desk) } }
                case .report: NavigationStack { ReportPage() }
                case .lowAlert: NavigationStack { AlertView(kind: .low, draft: AlertsDraft(model)) }
                case .reliability: NavigationStack { ReliabilityView() }
                case .muteUntil: HomeView().sheet(isPresented: .constant(true)) { MuteUntilView(model.alerts.muteAll) }
                default: EmptyView()
                }
            }
        }

        private func alerts(_ pages: AlertsPage...) -> some View {
            NavigationStack(path: .constant(pages)) { AlertsView() }
        }
    }
#endif
