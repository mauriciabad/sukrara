// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraGraph
import SwiftUI
import UniformTypeIdentifiers

/// The Glucose Report window's state: the period (remembered in `reportDays`), the report over the wearer's readings
/// (`GlucoseReport`, every number from the renderer's stats, counted off the main thread) and what Export CSV… writes.
@Observable
final class ReportModel {
    var days: Int {
        didSet {
            store.set(days, for: MacSettings.reportDays)
            recount()
        }
    }
    /// The report last counted (nil before the first count): for `days`, or for the period chosen before while the
    /// new one is counted (the window fades it).
    private(set) var report: GlucoseReport?
    @ObservationIgnored private let store: any SettingsStoring
    @ObservationIgnored private let app: AppModel
    @ObservationIgnored private var counted: Count?
    @ObservationIgnored private var counting: Task<Void, Never>?

    init(store: any SettingsStoring, app: AppModel) {
        self.store = store
        self.app = app
        let d = store.value(MacSettings.reportDays)
        days = GlucoseReport.periods.contains(d) ? d : GlucoseReport.defaultDays
    }

    /// What a count is over: the period, its end (the 5-minute step), the settings it is written in and the history
    /// loaded. The window counts again when it changes.
    struct Count: Equatable {
        var days: Int
        var end: TimeInterval
        var unit: GlucoseUnit
        var config: GraphConfig
        var loads: Int
    }

    /// The count the window shows now (reading it observes what it depends on).
    var count: Count {
        Count(
            days: days, end: GlucoseReport.end(app.now.timeIntervalSince1970), unit: app.unit, config: app.graph,
            loads: app.historyLoads)
    }

    /// Counts the report again when `count` changed: 90 days of 1-minute readings are about 130,000, so off the main
    /// thread; a count already running for an older `count` is dropped.
    func recount() {
        let key = count
        guard key != counted else { return }
        counted = key
        counting?.cancel()
        let history = app.history, live = app.readings, now = app.now.timeIntervalSince1970
        counting = Task { [weak self] in
            let report = await Self.counted(history, live, key: key, now: now)
            guard let self, !Task.isCancelled, self.counted == key else { return }
            self.report = report
        }
    }

    /// The same count at once on this thread (snapshots, tests).
    func countNow() {
        counted = count
        report = Self.report(app.history, app.readings, key: count, now: app.now.timeIntervalSince1970)
    }

    @concurrent nonisolated private static func counted(
        _ history: [Reading], _ live: [Reading], key: Count, now: TimeInterval
    ) async -> GlucoseReport {
        report(history, live, key: key, now: now)
    }

    nonisolated private static func report(_ history: [Reading], _ live: [Reading], key: Count, now: TimeInterval)
        -> GlucoseReport
    {
        GlucoseReport.of(
            AppModel.joined(history, live).map(GraphReading.init), days: key.days, now: now, config: key.config,
            unit: key.unit)
    }

    /// The period being counted isn't the one shown yet.
    var stale: Bool { report.map { $0.days != days } ?? false }

    var hasReadings: Bool { !app.history.isEmpty || !app.readings.isEmpty }

    /// The sensor the export's "This sensor" period covers (its start and end; the wearer's serial isn't shared).
    var sensor: GlucoseCsv.Sensor? {
        app.sensor.map { GlucoseCsv.Sensor(serial: "", start: Int64($0.start), end: Int64($0.end)) }
    }

    /// The export period the save panel starts on: the report's own when the export offers it.
    var startPeriod: GlucoseCsv.Period { ReportModel.period(days: days) }

    static func period(days: Int) -> GlucoseCsv.Period {
        switch days {
        case 7: .d7
        case 14: .d14
        case 30: .d30
        case 90: .all  // no 90-day export: All time holds the 90 days
        default: .d7
        }
    }

    /// Every stored reading for *All time* (the source's store, years): read when the export panel opens, dropped
    /// when it closes (`ReportExport`); nil = not read (the history held stands in).
    @ObservationIgnored private(set) var stored: [Reading]?

    /// Reads `stored` off the main thread (kept only if the panel is still open).
    func readStored() async {
        let all = await app.storedReadings(since: .distantPast)
        if !Task.isCancelled { stored = all }
    }

    func dropStored() { stored = nil }

    /// The time range `period` covers at `now` (epoch s); nil when it has no known range (no sensor).
    func range(_ period: GlucoseCsv.Period, now: Date) -> (from: Int64, to: Int64)? {
        let first = stored?.first ?? app.history.first ?? app.readings.first
        let oldest = min(
            first.map { Int64($0.t.timeIntervalSince1970) } ?? .max, app.treatments.map(\.t).min() ?? .max)
        return period.range(
            now: Int64(now.timeIntervalSince1970), sensor: sensor, oldest: oldest == .max ? nil : oldest)
    }

    /// The file name for `period` at `now`, from its range only (the save panel renames the file on every period
    /// change; nothing is written until Save).
    func csvName(_ period: GlucoseCsv.Period, now: Date = Date()) -> String? {
        range(period, now: now).map { GlucoseCsv.fileName(from: $0.from, to: $0.to, zone: .current) }
    }

    /// The CSV for `period` at `now`, and its file name, written off the main thread (All time: `stored` when read);
    /// nil when the period has no known range (no sensor).
    func csv(_ period: GlucoseCsv.Period, now: Date = Date()) async -> (name: String, text: String)? {
        guard let range = range(period, now: now) else { return nil }
        let zone = TimeZone.current
        let readings =
            period == .all
            ? (stored ?? app.allReadings) : app.readings(since: Date(timeIntervalSince1970: TimeInterval(range.from)))
        let text = await Self.write(
            readings, app.treatments, range: range, zone: zone, now: now, sensor: sensor, unit: app.unit)
        return (GlucoseCsv.fileName(from: range.from, to: range.to, zone: zone), text)
    }

    @concurrent nonisolated private static func write(
        _ readings: [Reading], _ treatments: [Treatment], range: (from: Int64, to: Int64), zone: TimeZone, now: Date,
        sensor: GlucoseCsv.Sensor?, unit: GlucoseUnit
    ) async -> String {
        GlucoseCsv.write(
            readings: readings, treatments: treatments, from: range.from, to: range.to, zone: zone,
            generatedAt: Int64(now.timeIntervalSince1970), sensor: sensor, unit: unit)
    }
}

/// "Glucose Report": the period, the report, Export CSV… (a save panel with the export's own Period).
struct ReportView: View {
    @Bindable var model: ReportModel
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Picker(L10n.t("Period"), selection: $model.days) {
                ForEach(GlucoseReport.periods, id: \.self) { d in
                    Text(d == 1 ? L10n.t("1 day") : L10n.t("\(d) days")).tag(d)
                }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .frame(maxWidth: .infinity)
            if let report = model.report {
                numbers(report)
                    .opacity(model.stale ? 0.4 : 1)
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.15), value: model.stale)
            } else {
                Color.clear.frame(height: 120)
            }
            HStack {
                Spacer()
                Button(L10n.t("Export CSV…")) { ReportExport.run(model) }
                    .disabled(!model.hasReadings)
                    .help(model.hasReadings ? "" : L10n.t("No readings to export yet."))
            }
        }
        .padding(20)
        .frame(width: 420)
        // counted when the window shows, then again for a new period, 5-minute step, unit, range or history
        .task(id: model.count) { model.recount() }
    }

    /// The report's numbers (or why there are none).
    @ViewBuilder private func numbers(_ report: GlucoseReport) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text(L10n.t("Time in ranges")).font(.headline)
                Spacer()
                if !report.empty {
                    Text(L10n.t("Sensor active \(report.coverage + " %")")).font(.caption).foregroundStyle(.secondary)
                }
            }
            if report.empty {
                Text(L10n.t("No readings in this period yet."))
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, minHeight: 120)
            } else {
                CoverageNoteView(note: report.note, coverage: report.coverage)
                ranges(report)
                Divider()
                metric(L10n.t("Average glucose"), report.average)
                metric(L10n.t("GMI"), report.gmi)
                metric(L10n.t("Variability (CV)"), report.cv)
                Text(L10n.t("Goals for type 1 and type 2 diabetes (international consensus)."))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private func ranges(_ report: GlucoseReport) -> some View {
        HStack(alignment: .top, spacing: 12) {
            // the stacked bar, very high on top, each band's share of the height
            GeometryReader { geo in
                VStack(spacing: 2) {
                    ForEach(Array(report.bar.enumerated()), id: \.offset) { _, piece in
                        Rectangle()
                            .fill(Color(cgColor: GlucoseReport.color(piece.band, dark: scheme == .dark)))
                            .frame(
                                height: max(
                                    1,
                                    (geo.size.height - CGFloat(report.bar.count - 1) * 2) * CGFloat(piece.share)))
                    }
                    Spacer(minLength: 0)
                }
            }
            .frame(width: 10)
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                ForEach(report.rows) { row in
                    rangeRow(row)
                    if row.kind == .above || row.kind == .tight { Divider() }
                }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func rangeRow(_ row: GlucoseReport.Row) -> some View {
        HStack(spacing: 8) {
            Text(Self.label(row.kind))
                .fontWeight(row.strong ? .semibold : .regular)
                .foregroundStyle(row.strong ? .primary : .secondary)
                .frame(width: 96, alignment: .leading)
            Text(row.range).font(.caption).foregroundStyle(.secondary).frame(width: 70, alignment: .leading)
            Text(row.share + "%")
                .font(row.strong ? .body.bold().monospacedDigit() : .callout.monospacedDigit())
                .frame(width: 54, alignment: .trailing)
            Spacer(minLength: 0)
            if let goal = row.goal { GoalChip(text: goal, met: row.met) }
        }
        .accessibilityElement(children: .combine)
    }

    private func metric(_ label: String, _ m: GlucoseReport.Metric) -> some View {
        HStack {
            Text(label).fontWeight(.semibold).frame(width: 120, alignment: .leading)
            Text(m.value).monospacedDigit()
            Spacer(minLength: 0)
            GoalChip(text: m.goal, met: m.met)
        }
        .accessibilityElement(children: .combine)
    }

    static func label(_ kind: GlucoseReport.Row.Kind) -> String {
        switch kind {
        case .veryHigh: L10n.t("Very high")
        case .high: L10n.t("High")
        case .above: L10n.t("Above range")
        case .target: L10n.t("Target")
        case .tight: L10n.t("Very good")
        case .low: L10n.t("Low")
        case .veryLow: L10n.t("Very low")
        case .below: L10n.t("Below range")
        }
    }
}

/// A goal: green with ✓ when met, orange when missed (VoiceOver says which); with no verdict (too little data) the
/// goal alone, in the secondary text's colour.
private struct GoalChip: View {
    let text: String
    let met: Bool?

    private var color: Color {
        switch met {
        case true?: .green
        case false?: .orange
        case nil: .secondary
        }
    }

    var body: some View {
        Text((met == true ? "✓ " : "") + text)
            .font(.caption.weight(.semibold))
            .padding(.horizontal, 5)
            .padding(.vertical, 1)
            .foregroundStyle(color)
            .background(RoundedRectangle(cornerRadius: 4).fill(color.opacity(0.15)))
            .accessibilityLabel(
                met.map { $0 ? L10n.t("Goal \(text): met") : L10n.t("Goal \(text): missed") } ?? L10n.t("Goal \(text)"))
    }
}

/// The coverage note, louder the less of the period has data (contracts/graph/report `notes`), one short line each (the
/// owner, 2026-12-13: "the warnings have too much text!"): quiet, small and secondary; clear, the text's own colour and
/// size; strong, *Too little data* on the notice surface ("the too little data should have a background color"). The
/// shared `Notice` in its `note` tone: the mark takes the text's colour, never an accent.
private struct CoverageNoteView: View {
    let note: GlucoseReport.CoverageNote
    let coverage: String

    var body: some View {
        let share = coverage + "\u{00A0}%"
        switch note {
        case .none:
            EmptyView()
        case .quiet:
            Notice(L10n.t("Readings cover \(share) of this period"), tone: .note).font(.caption).foregroundStyle(
                .secondary)
        case .clear:
            Notice(L10n.t("Only \(share) of this period has readings"), tone: .note).font(.callout)
        case .strong:
            Notice(
                L10n.t("Too little data"), text: L10n.t("\(share) has readings · goals not marked"), tone: .note,
                boxed: true
            )
            .font(.headline)
        }
    }
}

/// Export CSV…: a save panel with a Period pop-up (This sensor when known, 7 / 14 / 30 days, All time), starting on
/// the report's period; the file name follows the period.
@MainActor
enum ReportExport {
    static func run(_ model: ReportModel) {
        let panel = NSSavePanel()
        panel.allowedContentTypes = [.commaSeparatedText]
        panel.canCreateDirectories = true
        let periods = GlucoseCsv.Period.offered(sensor: model.sensor)
        let popup = NSPopUpButton(frame: .zero, pullsDown: false)
        for p in periods { popup.addItem(withTitle: title(p)) }
        let start = periods.firstIndex(of: model.startPeriod) ?? 0
        popup.selectItem(at: start)
        let label = NSTextField(labelWithString: L10n.t("Period:"))
        let row = NSStackView(views: [label, popup])
        row.orientation = .horizontal
        row.edgeInsets = NSEdgeInsets(top: 8, left: 12, bottom: 8, right: 12)
        panel.accessoryView = row
        panel.nameFieldStringValue = model.csvName(periods[start]) ?? "sukrara-glucose.csv"
        let follower = PopupFollower { index in
            if let name = model.csvName(periods[index]) { panel.nameFieldStringValue = name }
        }
        popup.target = follower
        popup.action = #selector(PopupFollower.changed(_:))
        // All time's first day names the file: the whole store is read while the panel is open
        let reading = Task {
            await model.readStored()
            if periods[popup.indexOfSelectedItem] == .all, let name = model.csvName(.all) {
                panel.nameFieldStringValue = name
            }
        }
        NSApp.activate()
        panel.begin { response in
            _ = follower  // kept alive while the panel is open
            let period = periods[popup.indexOfSelectedItem]
            guard response == .OK, let url = panel.url else {
                reading.cancel()
                model.dropStored()
                return
            }
            Task {
                await reading.value
                defer { model.dropStored() }
                guard let csv = await model.csv(period) else { return }
                do {
                    try Data(csv.text.utf8).write(to: url, options: .atomic)
                } catch {
                    let alert = NSAlert(error: error)
                    alert.runModal()
                }
            }
        }
    }

    static func title(_ p: GlucoseCsv.Period) -> String {
        switch p {
        case .sensor: L10n.t("This sensor")
        case .d7: L10n.t("Last 7 days")
        case .d14: L10n.t("Last 14 days")
        case .d30: L10n.t("Last 30 days")
        case .all: L10n.t("All time")
        }
    }
}

/// The Period pop-up's target: renames the file for the chosen period.
private final class PopupFollower: NSObject {
    let onChange: (Int) -> Void
    init(_ onChange: @escaping (Int) -> Void) { self.onChange = onChange }
    @objc func changed(_ sender: NSPopUpButton) { onChange(sender.indexOfSelectedItem) }
}
