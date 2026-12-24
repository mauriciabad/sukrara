// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraAlerts
    import SwiftUI

    /// A page behind home, opened at the start for its picture: `-scene ordinary -page log`.
    enum DebugPage: String, CaseIterable {
        case add, edit, log, settings, alerts, lowAlert, reliability, following, muteUntil
        case followSomeone, follow, silentLow, permissions, permissionsWithSensor, permissionsOff
        case whereFrom, scanSensor, libreAppHasIt, stopLibreApp, levels

        static var atLaunch: DebugPage? {
            UserDefaults.standard.string(forKey: "page").flatMap(DebugPage.init)
        }

        /// The steps of the first start that lead to it; nil = not one of them.
        var steps: [StartStep]? {
            switch self {
            case .followSomeone: [.followSomeone]
            case .follow: [.follow(InviteFacts(link: "https://sukrara.mauri.app/join#example", by: "Ana"))]
            case .silentLow: [.silentLow(.theirs)]
            case .permissions: [.permissions(.theirs)]
            case .permissionsWithSensor: [.permissions(.yours)]
            case .permissionsOff: [.permissionsOff(.theirs)]
            case .whereFrom: [.whereFrom]
            case .scanSensor: [.scanSensor]
            case .libreAppHasIt: [.libreAppHasIt]
            case .stopLibreApp: [.stopLibreApp]
            case .levels: [.levels]
            case .add, .edit, .log, .settings, .alerts, .lowAlert, .reliability, .following, .muteUntil: nil
            }
        }
    }

    struct DebugPageView: View {
        let page: DebugPage
        @Environment(AppModel.self) private var model

        var body: some View {
            if let steps = page.steps {
                StartView(path: steps)
                    .task { if page == .permissionsOff { await model.askToAlert(bluetooth: false) } }
            } else {
                switch page {
                case .add: HomeView(job: .add(focus: nil))
                case .edit: HomeView(job: model.treatments.first.map(TreatmentJob.edit))
                case .log: HomeView(route: .log)
                case .settings: HomeView(route: .settings)
                case .following: HomeView(route: .following)
                case .alerts: NavigationStack { AlertsView() }
                case .lowAlert: NavigationStack { AlertView(kind: .low, draft: AlertsDraft(model)) }
                case .reliability: NavigationStack { ReliabilityView() }
                case .muteUntil: MuteUntilView()
                default: EmptyView()
                }
            }
        }
    }
#endif
