// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import UniformTypeIdentifiers

/// The Glucose Report: the shared numbers (`GlucoseReport`) of the last 1 to 90 days, to look at, share or print.
struct ReportView: View {
    let desk: FileDesk
    @Environment(AppModel.self) private var model
    @State private var days = GlucoseReport.defaultDays
    @State private var report: GlucoseReport?
    /// Nobody's readings are here: nothing to wait for.
    @State private var hasNone = false

    var body: some View {
        List {
            Section {
                Picker("Period", selection: $days) {
                    ForEach(GlucoseReport.periods, id: \.self) {
                        Text("\($0) d").tag($0).accessibilityLabel("\($0) days")
                    }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            }
            if let report {
                if report.empty {
                    ContentUnavailableView("No Readings in This Period", systemImage: "drop")
                } else {
                    Section { ReportNumbers(report: report) }.opacity(report.days == days ? 1 : 0.4)
                }
            } else if hasNone {
                ContentUnavailableView("No Readings in This Period", systemImage: "drop")
            } else {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("Glucose Report")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let report, !report.empty, report.days == days {
                ToolbarItem(placement: .primaryAction) {
                    ShareLink(item: ReportPaper(report: report, to: model.now), preview: SharePreview("Glucose Report"))
                }
            }
        }
        // counted again for another period, and as readings come
        .task(id: "\(days) \(Int(GlucoseReport.end(model.readings.last?.t ?? 0)))") {
            report = await desk.report(days: days)
            hasNone = report == nil
        }
    }
}

/// Settings › Glucose Report.
struct ReportPage: View {
    @Environment(AppModel.self) private var model
    var body: some View { if let desk = model.fileDesk { ReportView(desk: desk) } }
}

/// The numbers, on the page and on paper.
private struct ReportNumbers: View {
    let report: GlucoseReport
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .firstTextBaseline) {
                    heading
                    Spacer(minLength: 8)
                    active
                }
                VStack(alignment: .leading, spacing: 4) {
                    heading
                    active
                }
            }
            if report.note != .none {
                Label(note, systemImage: "exclamationmark.triangle").font(report.note == .quiet ? .caption : .callout)
            }
            HStack(alignment: .top, spacing: 14) {
                GeometryReader { place in
                    VStack(spacing: 2) {
                        ForEach(Array(report.bar.enumerated()), id: \.offset) { _, piece in
                            Rectangle().fill(Color(cgColor: GlucoseReport.color(piece.band, dark: scheme == .dark)))
                                .frame(
                                    height: max(
                                        1, (place.size.height - CGFloat(report.bar.count - 1) * 2) * piece.share))
                        }
                    }
                }
                .frame(width: 12)
                .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(report.rows) { row in
                        line(name(row.kind), row.range, row.share + " %", row.goal, row.met, isStrong: row.strong)
                    }
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            Divider()
            line(
                String(localized: "Average glucose"), nil, report.average.value, report.average.goal, report.average.met
            )
            line(String(localized: "GMI"), nil, report.gmi.value, report.gmi.goal, report.gmi.met)
            line(String(localized: "Variability (CV)"), nil, report.cv.value, report.cv.goal, report.cv.met)
            VStack(alignment: .leading, spacing: 4) {
                Text(.history("GMI, glucose management indicator: an estimate of HbA1c."))
                Text("Goals for type 1 and type 2 diabetes (international consensus).")
            }
            .font(.caption)
            .foregroundStyle(.secondary)
        }
        .padding(.vertical, 4)
    }

    private var heading: some View { Text("Time in Ranges").font(.headline) }
    private var active: some View {
        Text("Sensor active \(report.coverage) %").font(.caption).foregroundStyle(.secondary)
    }

    private var note: LocalizedStringKey {
        switch report.note {
        case .none, .quiet: "Readings cover \(report.coverage) % of this period"
        case .clear: "Only \(report.coverage) % of this period has readings"
        case .strong: "Too little data: \(report.coverage) % has readings, goals not marked"
        }
    }

    private func line(
        _ name: String, _ range: String?, _ value: String, _ goal: String?, _ met: Bool?, isStrong: Bool = true
    ) -> some View {
        ViewThatFits(in: .horizontal) {
            // close enough for "Por encima del rango" beside its goal on the narrowest iPhone
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                title(name, range, isStrong)
                Spacer(minLength: 0)
                figure(value, goal, met, isStrong)
            }
            // under each other, the numbers still in their column
            VStack(alignment: .leading, spacing: 2) {
                title(name, range, isStrong)
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) { figure(value, goal, met, isStrong) }
                    // the largest text: the goal above, and no number is cut
                    VStack(alignment: .trailing, spacing: 2) { figure(value, goal, met, isStrong) }
                        .multilineTextAlignment(.trailing)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder private func title(_ name: String, _ range: String?, _ isStrong: Bool) -> some View {
        Text(name).fontWeight(isStrong ? .semibold : .regular).foregroundStyle(isStrong ? .primary : .secondary)
        if let range { Text(range).font(.caption).foregroundStyle(.secondary) }
    }

    @ViewBuilder private func figure(_ value: String, _ goal: String?, _ met: Bool?, _ isStrong: Bool) -> some View {
        if let goal {
            Text((met == true ? "✓ " : "") + goal).font(.caption.weight(.semibold))
                .foregroundStyle(met == nil ? Color.secondary : met == true ? .green : .orange)
                .accessibilityLabel(
                    met == nil ? "Goal \(goal)" : met == true ? "Goal \(goal): met" : "Goal \(goal): missed")
        }
        Text(value).monospacedDigit().fontWeight(isStrong ? .semibold : .regular)
    }

    private func name(_ kind: GlucoseReport.Row.Kind) -> String {
        switch kind {
        case .veryHigh: String(localized: "Very high")
        case .high: String(localized: "High")
        case .above: String(localized: "Above range")
        case .target: String(localized: "In range")
        case .tight: String(localized: "Very good")
        case .low: String(localized: "Low")
        case .veryLow: String(localized: "Very low")
        case .below: String(localized: "Below range")
        }
    }
}

/// The report as one page of PDF, made when the share sheet asks for it: sent, or printed from there. No name on it.
nonisolated struct ReportPaper: Transferable, Sendable {
    let report: GlucoseReport
    let to: Date

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .pdf) { try await $0.pdf() }
            .suggestedFileName { "sukrara-report-\($0.to.formatted(.iso8601.year().month().day())).pdf" }
    }

    struct CantDraw: Error {}

    /// A4, light, at the standard text size, whatever the iPhone is set to.
    @MainActor func pdf() throws -> Data {
        let from = to.addingTimeInterval(-Double(report.days) * 86_400)
        let page = CGSize(width: 595, height: 842)
        let view = VStack(alignment: .leading, spacing: 20) {
            VStack(alignment: .leading, spacing: 4) {
                Text("Glucose Report").font(.title.bold())
                Text((from..<to).formatted(.interval.day().month(.wide).year())).foregroundStyle(.secondary)
            }
            ReportNumbers(report: report)
            Spacer()
            Text("Made with Sukrara · sukrara.mauri.app").font(.caption).foregroundStyle(.secondary)
        }
        .padding(48)
        .frame(width: page.width, height: page.height, alignment: .topLeading)
        .background(.white)
        .environment(\.colorScheme, .light)
        .dynamicTypeSize(.large)
        let out = NSMutableData()
        var box = CGRect(origin: .zero, size: page)
        guard let into = CGDataConsumer(data: out), let pdf = CGContext(consumer: into, mediaBox: &box, nil) else {
            throw CantDraw()
        }
        ImageRenderer(content: view).render { _, draw in
            pdf.beginPDFPage(nil)
            draw(pdf)
            pdf.endPDFPage()
        }
        pdf.closePDF()
        return out as Data
    }
}
