// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

/// Hands what home shows to the widget. Without a reading there is nothing to hand. No Live Activity is started: that
/// needs a logic that updates it with every reading, says when it turns old and ends it, also while the app is away.
struct OutsideTheApp: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        content.onChange(of: model.readings, initial: true) { handToWidget() }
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
}
