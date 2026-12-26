// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The small form, which CarPlay's Dashboard and the Apple Watch share: what a driver can read at a glance and nothing else
/// (`WidgetSnapshot.atAGlance`), the value and its arrow over more than half of it, the graph beside them.
struct SmallActivityView: View {
    let shown: ActivityLook?

    var body: some View {
        if let shown {
            if shown.waits { waiting(shown) } else { card(shown) }
        } else {
            Text("Not updated any more", tableName: "Widgets").font(.footnote).foregroundStyle(.secondary).padding(10)
        }
    }

    private func card(_ shown: ActivityLook) -> some View {
        let glance = shown.snapshot.atAGlance()
        return GeometryReader { geo in
            VStack(spacing: 2) {
                // whose it is, where there is a line for it (CarPlay's tall form)
                if let name = glance.name, geo.size.height >= 74 {
                    Text(verbatim: name).font(.caption2).fontWeight(.semibold).lineLimit(1)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                HStack(spacing: 8) {
                    CardPicture(
                        snapshot: glance, data: data(glance, shown), surface: .activitySmall, part: .value, dark: true
                    )
                    .frame(width: ((geo.size.width - 8) * Self.valueShare).rounded())
                    CardPicture(
                        snapshot: glance, data: data(glance, shown), surface: .activitySmall, part: .graph, dark: true)
                }
            }
        }
        .padding(8)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(shown.spoken)
    }

    /// The value's share of the width.
    static let valueShare = 0.54

    private func data(_ glance: WidgetSnapshot, _ shown: ActivityLook) -> CardData {
        var data = glance.data
        data.now = shown.data.now
        return data
    }

    private func waiting(_ shown: ActivityLook) -> some View {
        HStack(spacing: 8) {
            if let warmUp = shown.warmUp { WarmUpRing(warmUp: warmUp).frame(width: 28, height: 28) }
            VStack(alignment: .leading, spacing: 1) {
                Group {
                    if shown.needsOpenApp {
                        Text("Looking for the sensor", tableName: "Widgets")
                    } else if shown.warmUp != nil {
                        Text("Sensor warming up", tableName: "Widgets")
                    } else {
                        Text("Waiting for the first reading", tableName: "Widgets")
                    }
                }
                .font(.footnote).fontWeight(.semibold)
                if shown.warmUp != nil, let ready = shown.ready {
                    Text("Ready at \(Text(ready, style: .time))", tableName: "Widgets")
                        .font(.caption2).foregroundStyle(.secondary)
                }
            }
            .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .padding(10)
    }
}
