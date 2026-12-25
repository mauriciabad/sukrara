// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SwiftUI
import WidgetKit

/// Nothing starts it yet (`OutsideTheApp`). Whoever does gives each content a `staleDate`: from then on there is no
/// number here, for one without its age would stand as current.
struct GlucoseLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: GlucoseActivity.self) { context in
            HStack {
                ValueText(state: context.state, isOld: context.isStale).font(
                    .system(.largeTitle, design: .rounded, weight: .bold))
                Spacer()
                Text(context.state.at, style: .time).foregroundStyle(.secondary)
            }
            .padding()
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    ValueText(state: context.state, isOld: context.isStale).font(
                        .system(.title, design: .rounded, weight: .bold))
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(context.state.at, style: .time).foregroundStyle(.secondary)
                }
            } compactLeading: {
                Text(verbatim: context.shownValue).bold()
            } compactTrailing: {
                Text(verbatim: context.isStale ? "" : context.state.arrow ?? "")
            } minimal: {
                Text(verbatim: context.shownValue).bold()
            }
        }
    }
}

extension ActivityViewContext<GlucoseActivity> {
    fileprivate var shownValue: String { isStale ? "—" : state.value ?? "—" }
}

private struct ValueText: View {
    let state: GlucoseActivity.ContentState
    let isOld: Bool

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(verbatim: isOld ? "—" : state.value ?? "—")
            Text(verbatim: isOld ? "" : state.arrow ?? "")
            Text(verbatim: state.unit).font(.footnote).foregroundStyle(.secondary)
        }
    }
}
