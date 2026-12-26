// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraAlerts
    import SwiftUI

    /// A page behind home, opened at the start for its picture: `-scene ordinary -page log`.
    enum DebugPage: String, CaseIterable {
        case add, edit, log, settings, alerts, lowAlert, reliability, following, muteUntil, source, sensor, sensorEnd,
            forget, whose, readings, graph, metrics, liveActivity, widgets
        case night, lowAtNight, veryLowAtNight, afterInsulin, afterCarbs, sound, soundPack
        case sharing, follower, invite, inviteCode, request
        case sharingNearby, besideYou, requestNearby, findNearby, nearbyCode
        case apps, libreView, libreViewSignIn
        case followSomeone, otherPhone, follow, silentLow, permissions, permissionsWithSensor, permissionsOff
        case whereFrom, scanSensor, libreAppHasIt, stopLibreApp, noAnswer, levels
        case pump, set, rings, addSet, setChange, pumpLog
        case widgetsSmall, widgetsLock, widgetsLarge, widgetsPage, activityForms
        case files, imported, importing, importingSettings, importingOther, export, report
        case guide, trendArrow, metric, pumpStatus, lastTreatment, metricsShown, metricsOrder, ring,
            chooseSensor

        static var atLaunch: DebugPage? {
            UserDefaults.standard.string(forKey: "page").flatMap(DebugPage.init)
        }

        /// The steps of the first start that lead to it; nil = not one of them.
        var steps: [StartStep]? {
            switch self {
            case .followSomeone: [.followSomeone(.theirs)]
            case .findNearby: [.followSomeone(.theirs), .findNearby(.theirs)]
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
            case .noAnswer: [.sensor(.noAnswer)]
            case .levels: [.levels]
            case .add, .edit, .log, .settings, .alerts, .lowAlert, .reliability, .following, .muteUntil, .source,
                .sensor, .sensorEnd, .forget, .whose, .readings, .graph, .metrics, .liveActivity, .widgets,
                .night, .lowAtNight, .veryLowAtNight, .afterInsulin, .afterCarbs, .sound, .soundPack,
                .sharingNearby, .besideYou, .requestNearby, .nearbyCode,
                .sharing, .follower, .invite, .inviteCode, .request,
                .apps, .libreView, .libreViewSignIn,
                .pump, .set, .rings, .addSet, .setChange, .pumpLog,
                .widgetsSmall, .widgetsLock, .widgetsLarge, .widgetsPage, .activityForms,
                .files, .imported, .importing, .importingSettings, .importingOther, .export, .report,
                .guide, .trendArrow, .metric, .pumpStatus, .lastTreatment, .metricsShown, .metricsOrder,
                .ring,
                .chooseSensor:
                nil
            }
        }
    }

    /// `-page` with a name of a package's: its row of Settings, or one of its pictures.
    struct PlacePicture: View {
        let name: String
        @Environment(AppModel.self) private var model

        static var atLaunch: String? { DebugPage.atLaunch == nil ? UserDefaults.standard.string(forKey: "page") : nil }

        var body: some View {
            if let picture = AllPlaces.picture(name, model) {
                picture
            } else {
                NavigationStack { PlacePageView(page: PlacePage(id: name)) }
            }
        }
    }

    struct DebugPageView: View {
        let page: DebugPage
        @Environment(AppModel.self) private var model
        @State private var invite: InviteSheet.Start?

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
                case .pump: HomeView(route: .pump)
                case .set: HomeView(route: .set)
                case .rings: HomeView(route: .rings)
                case .addSet: NavigationStack { AddSetPage() }
                case .setChange: HomeView(route: .set).sheet(isPresented: .constant(true)) { SetChangeSheet() }
                case .pumpLog: HomeView(route: .log)
                case .readings: NavigationStack { ReadingsView() }
                case .graph: NavigationStack { GraphView() }
                case .metrics: NavigationStack { MetricsView() }
                case .liveActivity: NavigationStack { LiveActivityView() }
                case .widgets: NavigationStack { WidgetsView() }
                case .widgetsSmall: WidgetGallery(shelf: .small)
                case .widgetsLock: WidgetGallery(shelf: .lock)
                case .widgetsLarge: WidgetGallery(shelf: .large)
                case .widgetsPage: WidgetGallery(shelf: .page)
                case .activityForms: WidgetGallery(shelf: .activity)
                // as if *Forget This Sensor* had been chosen on a notification
                case .forget: HomeView().task { model.asksToForgetSensor = true }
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
                case .sharing: HomeView(route: .sharing)
                case .sharingNearby: NavigationStack { SharingNearbyPage() }
                case .besideYou: NavigationStack { BesideYouPage { _ in } }
                case .requestNearby: beginning { _ in .request(.beside) }
                case .nearbyCode: HomeView().modifier(ComparesNearbyCode())
                case .follower: NavigationStack { FollowerView(id: "f1") }
                case .apps: NavigationStack { AppsView() }
                case .libreView: NavigationStack { LibreViewUploadView() }
                case .libreViewSignIn: NavigationStack { LibreViewSignInPage(email: "") {} }
                case .invite: beginning { _ in .invite }
                case .inviteCode: beginning { $0.invites.first.map(InviteSheet.Start.again) }
                case .request: beginning { $0.requests.last.map(InviteSheet.Start.request) }
                case .files, .imported, .importing, .importingSettings, .importingOther: ExampleFiles(page: page)
                case .export: NavigationStack { if let desk = model.fileDesk { ExportView(desk: desk) } }
                case .report: NavigationStack { ReportPage() }
                case .guide: NavigationStack { GuidePage() }
                case .trendArrow: NavigationStack { TrendArrowPage() }
                case .metric: NavigationStack { MetricPage(slot: .second) }
                case .pumpStatus: NavigationStack { PumpStatusPage() }
                case .lastTreatment: NavigationStack { LastTreatmentPage() }
                case .metricsShown: NavigationStack { MetricsShownPage() }
                case .metricsOrder: NavigationStack { MetricsOrderPage() }
                case .ring: NavigationStack { RingPage() }
                case .chooseSensor: NavigationStack { ChooseSensorPage() }
                case .lowAlert: NavigationStack { AlertView(kind: .low, draft: AlertsDraft(model)) }
                case .reliability: NavigationStack { ReliabilityView() }
                case .muteUntil: HomeView().sheet(isPresented: .constant(true)) { MuteUntilView(model.alerts.muteAll) }
                default: EmptyView()
                }
            }
        }

        /// The sheet stays when what it began with is answered.
        private func beginning(_ start: @escaping (SharingFacts) -> InviteSheet.Start?) -> some View {
            HomeView(route: .sharing)
                .sheet(item: $invite) { InviteSheet(start: $0) }
                .onAppear { invite = model.sharing.flatMap(start) }
        }

        private func alerts(_ pages: AlertsPage...) -> some View {
            NavigationStack(path: .constant(pages)) { AlertsView() }
        }
    }
#endif
