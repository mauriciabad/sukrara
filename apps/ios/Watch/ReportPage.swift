// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The report's main numbers, counted on the iPhone over all it keeps.
struct ReportPage: View {
    let report: [GlucoseReport.Counted]
    let card: WidgetSnapshot
    @State private var days = 7

    var body: some View {
        ScrollView {
            VStack(spacing: 5) {
                HStack(spacing: 4) {
                    ForEach(WatchMessage.periods, id: \.self) { period in
                        Button {
                            days = period
                        } label: {
                            Text("\(period)d").font(.footnote.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.6)
                                .frame(maxWidth: .infinity, minHeight: 32)
                                .background(period == days ? AnyShapeStyle(.tint) : AnyShapeStyle(.fill), in: .capsule)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("\(period) days")
                        .accessibilityAddTraits(period == days ? .isSelected : [])
                    }
                }
                if let counted = report.first(where: { $0.days == days }) {
                    ReportNumbers(report: .of(counted, config: card.config, unit: card.unit))
                } else {
                    Text("Your iPhone counts them. They come in a moment").font(.footnote).foregroundStyle(.secondary)
                        .multilineTextAlignment(.center).padding(.top, 12)
                }
            }
            .scenePadding(.horizontal)
        }
        .pageName(Text("Report"))
        .containerBackground(.black, for: .tabView)
    }
}

private struct ReportNumbers: View {
    let report: GlucoseReport
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        if report.empty {
            Text("No readings in this period").font(.footnote).foregroundStyle(.secondary).padding(.top, 12)
        } else {
            GeometryReader { place in
                HStack(spacing: 1.5) {
                    // low first, as one reads
                    ForEach(Array(report.bar.reversed().enumerated()), id: \.offset) { _, piece in
                        Rectangle().fill(Color(cgColor: GlucoseReport.color(piece.band, dark: true)))
                            .frame(width: max(2, (place.size.width - CGFloat(report.bar.count) * 1.5) * piece.share))
                    }
                }
            }
            .frame(height: 13)
            .clipShape(.capsule)
            .accessibilityHidden(true)
            VStack(spacing: 0) {
                line("Above range", .above, .high)
                line("In range", .target, .tight)
                line("Below range", .below, .low)
            }
            // each as wide as it needs: "variabilidad" beside "GMI"
            let isLarge = typeSize.isAccessibilitySize
            let layout =
                isLarge
                ? AnyLayout(VStackLayout(spacing: 6))
                : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 4))
            layout {
                number(report.average.short, "average")
                if !isLarge { Spacer(minLength: 0) }
                number(report.gmi.short, "GMI")
                if !isLarge { Spacer(minLength: 0) }
                number(report.cv.short, "variability")
            }
            if report.lowCoverage {
                Text("Readings for \(report.coverage) % of the time").font(.caption2).foregroundStyle(.secondary)
            }
        }
    }

    private func line(_ name: LocalizedStringKey, _ kind: GlucoseReport.Row.Kind, _ band: Band) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(name).font(.body)
            Spacer(minLength: 4)
            Text(verbatim: (report.rows.first { $0.kind == kind }?.share ?? "0") + "%")
                .font(.system(.body, design: .rounded).weight(.semibold))
                .foregroundStyle(Color(cgColor: GlucoseReport.color(band, dark: true)))
        }
        .accessibilityElement(children: .combine)
    }

    private func number(_ value: String, _ name: LocalizedStringKey) -> some View {
        VStack(spacing: 0) {
            Text(verbatim: value.replacing("\u{a0}%", with: "%").replacing(" %", with: "%"))
                .font(.system(.title3, design: .rounded).weight(.semibold))
            Text(name).font(.caption2).foregroundStyle(.secondary)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.7)
        .accessibilityElement(children: .combine)
    }
}
