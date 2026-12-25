// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraAlerts
    import SwiftUI

    /// A page behind home, opened at the start for its picture: `-scene ordinary -page log`.
    enum DebugPage: String, CaseIterable {
        case add, edit, log, settings, alerts, lowAlert, reliability, following, muteUntil
        case followSomeone, otherPhone, follow, silentLow, permissions, permissionsWithSensor, permissionsOff
        case whereFrom, scanSensor, libreAppHasIt, stopLibreApp, levels

        static var atLaunch: DebugPage? {
            UserDefaults.standard.string(forKey: "page").flatMap(DebugPage.init)
        }

        /// The steps of the first start that lead to it; nil = not one of them.
        var steps: [StartStep]? {
            switch self {
            case .followSomeone: [.followSomeone(.theirs)]
            case .otherPhone: [.followSomeone(.yours)]
            case .follow: [.follow(InviteFacts(link: "https://sukrara.mauri.app/join#example", by: "Ana"), .theirs)]
            case .silentLow: [.silentLow]
            case .permissions, .permissionsWithSensor: [.permissions]
            case .permissionsOff: [.permissionsOff]
            case .whereFrom: [.whereFrom]
            case .scanSensor: [.sensor(.scan(atOnce: false))]
            case .libreAppHasIt: [.sensor(.libreAppHasIt)]
            case .stopLibreApp: [.sensor(.stopLibreApp)]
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
                case .alerts: NavigationStack { AlertsView() }
                case .lowAlert: NavigationStack { AlertView(kind: .low, draft: AlertsDraft(model)) }
                case .reliability: NavigationStack { ReliabilityView() }
                case .muteUntil: HomeView().sheet(isPresented: .constant(true)) { MuteUntilView(model.alerts.muteAll) }
                default: EmptyView()
                }
            }
        }
    }
#endif
