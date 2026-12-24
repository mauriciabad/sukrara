// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

/// Hands what home shows to the widget and the Live Activity. Without a reading there is nothing to hand.
struct OutsideTheApp: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase

    func body(content: Content) -> some View {
        content
            .onChange(of: model.readings, initial: true) { handToWidget() }
            // the system starts a Live Activity only for the app in front
            .onChange(of: phase, initial: true) { if phase == .active { showActivity() } }
    }

    /// The widget reads nothing but this file.
    private func handToWidget() {
        guard let url = SukraraPaths.appGroupSnapshot() else { return }
        if model.readings.isEmpty {
            try? FileManager.default.removeItem(at: url)
        } else {
            let now = model.now
            let snapshot = WidgetSnapshot(
                writtenAt: now.timeIntervalSince1970, data: model.card(at: now), config: model.look.config,
                unit: model.look.unit)
            guard let bytes = try? snapshot.encoded() else { return }
            try? bytes.write(to: url, options: .atomic)
        }
        WidgetCenter.shared.reloadAllTimelines()
    }

    /// The value on the Lock Screen and in the Dynamic Island.
    private func showActivity() {
        let data = model.card(at: model.now)
        guard let latest = data.latest else { return }
        let face = GlucoseCard.face(data, unit: model.look.unit, surface: .test)
        let state = GlucoseActivity.ContentState(
            value: face.text, arrow: face.arrowText, unit: model.look.unit.symbol,
            at: Date(timeIntervalSince1970: latest.t))
        let content = ActivityContent(state: state, staleDate: nil)
        Task { @concurrent in
            for old in Activity<GlucoseActivity>.activities { await old.end(nil, dismissalPolicy: .immediate) }
            _ = try? Activity.request(attributes: GlucoseActivity(), content: content)
        }
    }
}
