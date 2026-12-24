// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

@main
struct SukraraApp: App {
    @State private var model = PhoneModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            HomeView(model: model)
        }
        // the system starts a Live Activity only for the app in front
        .onChange(of: phase, initial: true) { if phase == .active { model.showActivity() } }
    }
}

/// What the screen shows. A release build has no source yet, so it has no value: made-up readings exist only in debug
/// builds.
@Observable
final class PhoneModel {
    private(set) var snapshot: WidgetSnapshot?

    init() {
        #if DEBUG
            let now = Date.now.timeIntervalSince1970
            let data = CardData(readings: RealisticSynthetic.readings(until: now, days: 7), now: now)
            snapshot = WidgetSnapshot(writtenAt: now, data: data, config: GraphConfig(), unit: .mgdl)
            handToWidget()
        #endif
    }

    /// The widget reads nothing but this file.
    private func handToWidget() {
        guard let snapshot, let url = SukraraPaths.appGroupSnapshot(), let bytes = try? snapshot.encoded() else {
            return
        }
        try? bytes.write(to: url, options: .atomic)
        WidgetCenter.shared.reloadAllTimelines()
    }

    /// The value on the Lock Screen and in the Dynamic Island.
    func showActivity() {
        guard let snapshot, let latest = snapshot.data.latest else { return }
        let look = GlucoseCard.face(snapshot.data, unit: snapshot.unit, surface: .test)
        let state = GlucoseActivity.ContentState(
            value: look.text, arrow: look.arrowText, unit: snapshot.unit.symbol,
            at: Date(timeIntervalSince1970: latest.t))
        let content = ActivityContent(state: state, staleDate: nil)
        Task { @concurrent in
            for old in Activity<GlucoseActivity>.activities { await old.end(nil, dismissalPolicy: .immediate) }
            _ = try? Activity.request(attributes: GlucoseActivity(), content: content)
        }
    }
}
