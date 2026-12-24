// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SwiftUI
import WidgetKit

struct GlucoseLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: GlucoseActivity.self) { context in
            HStack {
                ValueText(state: context.state).font(.system(.largeTitle, design: .rounded, weight: .bold))
                Spacer()
                Text(context.state.at, style: .time).foregroundStyle(.secondary)
            }
            .padding()
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    ValueText(state: context.state).font(.system(.title, design: .rounded, weight: .bold))
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(context.state.at, style: .time).foregroundStyle(.secondary)
                }
            } compactLeading: {
                Text(context.state.value ?? "—").bold()
            } compactTrailing: {
                Text(context.state.arrow ?? "")
            } minimal: {
                Text(context.state.value ?? "—").bold()
            }
        }
    }
}

private struct ValueText: View {
    let state: GlucoseActivity.ContentState

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(state.value ?? "—")
            Text(state.arrow ?? "")
            Text(state.unit).font(.footnote).foregroundStyle(.secondary)
        }
    }
}
