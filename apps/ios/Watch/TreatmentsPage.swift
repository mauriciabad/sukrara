// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// What was logged in the last 24 hours, the newest first.
struct TreatmentsPage: View {
    let card: WidgetSnapshot
    @Environment(\.displayScale) private var scale
    @ScaledMetric(relativeTo: .body) private var badge: CGFloat = 26

    var body: some View {
        TimelineView(.everyMinute) { time in
            let now = time.date.timeIntervalSince1970
            let marks = card.data.marks.filter { $0.t > now - 86_400 && $0.t <= now + 60 }.sorted { $0.t > $1.t }
            List {
                ForEach(marks, id: \.id) { mark in
                    HStack(spacing: 10) {
                        if let image = GlucoseCard.treatmentBadge(kind: mark.k, size: badge, scale: scale, dark: true) {
                            Image(decorative: image, scale: scale)
                        }
                        VStack(alignment: .leading, spacing: 0) {
                            Text(verbatim: Self.name(mark)).lineLimit(3)
                            Text(verbatim: GlucoseCard.spokenTime(mark.t, now: now)).font(.footnote).foregroundStyle(
                                .secondary)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
                if marks.isEmpty { Text("Nothing logged").foregroundStyle(.secondary) }
            }
        }
        .navigationTitle("Last 24 hours")
        .navigationBarTitleDisplayMode(.inline)
        .containerBackground(.black, for: .tabView)
    }

    /// "40g carbs", "3.5u rapid", a note's own words.
    static func name(_ mark: GraphMark) -> String {
        let amount = GlucoseCard.amount(mark) ?? ""
        return switch mark.k {
        case "carbs": String(localized: "\(amount) carbs")
        case "rapid": String(localized: "\(amount) rapid")
        case "long": String(localized: "\(amount) long-acting")
        default: mark.n.isEmpty ? String(localized: "Note") : mark.n
        }
    }
}
