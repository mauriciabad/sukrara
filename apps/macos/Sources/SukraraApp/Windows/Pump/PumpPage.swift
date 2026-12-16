// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraGraph
import SwiftUI

/// The Pump page's own state: the set change it just logged, which its confirmation offers to take back (*Undo*) or
/// to give another type (*Change*) for `undoSeconds`, the app's Undo time (the Treatments window's). Logging goes through the Treatments window's model, so the entry
/// travels, edits and deletes like every other.
@Observable
final class PumpPageModel {
    static let undoSeconds = TreatmentsModel.undoSeconds

    struct Logged: Equatable {
        var treatment: Treatment
        var until: Date
    }

    private(set) var logged: Logged?
    @ObservationIgnored let treatments: TreatmentsModel
    @ObservationIgnored let app: AppModel
    @ObservationIgnored var now: () -> Date = Date.init

    init(treatments: TreatmentsModel, app: AppModel) {
        self.treatments = treatments
        self.app = app
    }

    /// A *Set changed* entry at `t` of the set used last, with the days it lasts her (with no set known it says neither).
    func change(at t: Int64) -> Treatment {
        let choice = app.setChoice
        return Treatment(
            k: .site, a: 0, t: t, u: TreatmentsModel.millis(now()), o: .mac, st: choice.next,
            sd: choice.days(choice.next))
    }

    /// *Changed now* (or a chip's earlier time).
    func changed(at t: Int64) async {
        let e = change(at: t)
        // said only once it is in the log
        guard await treatments.log(e) else { return }
        logged = Logged(treatment: e, until: now().addingTimeInterval(Self.undoSeconds))
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
    }

    /// Puts `set` on her list, or a changed one in its place. *Days it lasts* of the one she wears is also its change's, so
    /// its due day moves on every device (contracts/treatments SPEC "Set changed entries"); one that comes (back) onto the
    /// list while worn takes the days it was logged with.
    func put(_ set: MySet, store: any SettingsStoring) async {
        var sets = app.setConfig.sets
        let worn = newestRow
        if let i = sets.firstIndex(where: { $0.id == set.id }) {
            sets[i] = set
            save(sets, store)
            if let worn, worn.treatment.st == set.id, worn.treatment.sd != set.days {
                await treatments.edit(
                    worn, amount: 0, note: worn.treatment.n, at: worn.treatment.t, set: (set.id, set.days))
            }
        } else {
            var new = set
            if let days = worn?.treatment.sd, worn?.treatment.st == set.id { new.days = days }
            save(sets + [new], store)
        }
    }

    /// Takes the set `id` off her list; the changes logged with it stay. One she wears that only the pump reported gets its
    /// own entry first: nothing else says its days any more.
    func remove(_ id: String, store: any SettingsStoring) async {
        let nowS = Int64(now().timeIntervalSince1970)
        if let worn = app.wornSet(now: nowS), worn.type == id, treatments.canWrite,
            !app.siteEntries.contains(where: {
                !$0.deleted && $0.type == id && abs($0.t - worn.start) <= PumpSets.sameChangeS
            })
        {
            await treatments.add([
                Treatment(
                    k: .site, a: 0, t: worn.start, u: TreatmentsModel.millis(now()), o: .mac, st: id, sd: worn.lifeDays)
            ])
        }
        save(app.setConfig.sets.filter { $0.id != id }, store)
    }

    /// The newest set change of the log.
    private var newestRow: TreatmentsModel.Row? {
        treatments.rows.filter { $0.treatment.k == .site && !$0.treatment.del }.max { $0.treatment.t < $1.treatment.t }
    }

    private func save(_ sets: [MySet], _ store: any SettingsStoring) {
        let config = SetConfig(sets)
        store.set(config.json, for: MacSettings.pumpSets)
        app.setConfig = config
    }

    var undoAvailable: Bool { logged.map { $0.until > now() } ?? false }

    /// Takes the logged change back (deleted like any entry: the Treatments window can undo that too).
    func undo() async {
        guard let l = logged else { return }
        logged = nil
        if let row = treatments.rows.first(where: { $0.id == l.treatment.id }) { await treatments.delete(row) }
    }

    /// *Change*: the logged change gets another of her sets.
    func change(to type: String) async {
        guard let l = logged, let row = treatments.rows.first(where: { $0.id == l.treatment.id }) else { return }
        let days = app.setChoice.days(type)
        var t = l.treatment
        t.st = type
        t.sd = days
        logged = Logged(treatment: t, until: now().addingTimeInterval(Self.undoSeconds))
        await treatments.edit(row, amount: 0, note: row.treatment.n, at: row.treatment.t, set: (type, days))
    }

    func dismiss() { logged = nil }
}

/// The words of the Pump page.
enum PumpPageText {
    /// "Day 2 of 3", "Due today", "1 day late".
    static func setState(left: Int, life: Int) -> String {
        if left > 0 { return L10n.t("Day \(life - left) of \(life)") }
        if left == 0 { return L10n.t("Due today") }
        return -left == 1 ? L10n.t("1 day late") : L10n.t("\(-left) days late")
    }

    /// "Changed Mon 20:14", "Changed today 20:14".
    static func changed(_ t: Int64, now: Date) -> String {
        let d = Date(timeIntervalSince1970: TimeInterval(t))
        let cal = Calendar.current
        if cal.isDate(d, inSameDayAs: now) { return L10n.t("Changed today \(Clock.time(d))") }
        if let y = cal.date(byAdding: .day, value: -1, to: now), cal.isDate(d, inSameDayAs: y) {
            return L10n.t("Changed yesterday \(Clock.time(d))")
        }
        return L10n.t(
            "Changed \(d.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))) \(Clock.time(d))")
    }

    /// The source's name, one per source and the same as Android's Pump page ("CareLink", "Nightscout", "Medtrum
    /// EasyView"…); an unknown source its id.
    static func source(_ id: String) -> String {
        switch id {
        case "minimed", "carelink": "CareLink"
        case "medtrum": "Medtrum EasyView"
        case "sukrara": "Sukrara"
        case "tidepool": "Tidepool"
        case "tandem-source": "Tandem Source"
        case "synthetic": L10n.t("the test pump")
        default: id == "nightscout" || id.hasPrefix("nightscout:") ? "Nightscout" : id
        }
    }

    /// What the pump's active insulin counts.
    static func counts(_ c: IobCounts) -> String {
        switch c {
        case .bolus: L10n.t("boluses only")
        case .net: L10n.t("net of basal")
        case .delivered: L10n.t("all insulin")
        }
    }

    /// "From MiniMed · boluses only · 2 min ago".
    static func line(_ state: PumpState, now: Date) -> String? {
        guard let src = state.source else { return nil }
        var parts = [L10n.t("From \(source(src.id))")]
        if let c = state.status?.iob?.counts { parts.append(counts(c)) }
        if let t = state.status?.t {
            let m = max(0, Int(now.timeIntervalSince1970) - Int(t)) / 60
            parts.append(m < 1 ? L10n.t("just now") : L10n.t("\(Durations.compact(m, .current)) ago"))
        }
        return parts.joined(separator: " · ")
    }
}

/// *Pick a Time…*: when the set went in, with the treatment window's time (`WhenPicker`), from today at the present time.
private struct PickTime: View {
    /// The time, or nil for Cancel.
    let done: (Int64?) -> Void
    @State private var when: TreatmentForm.When = {
        var when = TreatmentForm.When()
        when.move(to: TreatmentForm.Day(Date()), now: Int64(Date().timeIntervalSince1970))
        return when
    }()

    var body: some View {
        TimelineView(.everyMinute) { _ in
            VStack(alignment: .leading, spacing: 12) {
                Text(L10n.t("When?")).font(.headline)
                WhenPicker(when: $when, now: Date(), submit: confirm)
                DialogButtons(
                    L10n.t("OK"), greyed: .unless(at != nil, L10n.t("Can't be in the future")),
                    cancel: { done(nil) }, confirm: confirm)
            }
        }
        .padding(14)
        .frame(width: 360)
    }

    private var at: Int64? { when.resolve(now: Int64(Date().timeIntervalSince1970)) }

    private func confirm() {
        WhenPicker.endTyping()
        if let at { done(at) }
    }
}

/// The Pump page (S3, docs/50 "Badges and parts"): opened from the card's badge stack or its active-insulin shape, and
/// from the menus. Each part with its time and its action, where the data comes from and what the active insulin
/// counts, *Changed now* for the set (with *30 min ago*, *1 h ago*, *Pick a time…*; then *Undo* and, with two or more
/// sets, *Change*), *My infusion sets*, and the way to the pump's settings.
struct PumpPageView: View {
    let app: AppModel
    let page: PumpPageModel
    let store: any SettingsStoring
    let openSettings: () -> Void
    @State private var pickTime = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            Form {
                status(now: context.date)
                setSection(now: context.date)
                parts(now: context.date)
                mySets
                Section {
                    Button(L10n.t("Pump Settings…"), action: openSettings)
                }
            }
            .formStyle(.grouped)
        }
        .frame(minWidth: 420, minHeight: 480)
        .animation(reduceMotion ? nil : .snappy, value: page.logged)
    }

    // MARK: sections

    @ViewBuilder private func status(now: Date) -> some View {
        Section {
            if let line = PumpPageText.line(app.pump, now: now) {
                Label(line, systemImage: "antenna.radiowaves.left.and.right")
            } else {
                Label(L10n.t("No pump linked"), systemImage: "antenna.radiowaves.left.and.right.slash")
            }
            // as the card has it: struck when old (the line above says how old), gone when lost
            if let g = GlucoseCard.pumpGlance(app.cardData.pump, now: Int64(now.timeIntervalSince1970)),
                let iob = g.beside
            {
                LabeledContent(L10n.t("Active insulin")) {
                    Text(iob).strikethrough(g.struck).monospacedDigit()
                }
            }
        }
    }

    @ViewBuilder private func setSection(now: Date) -> some View {
        let nowS = Int64(now.timeIntervalSince1970)
        let params = app.pumpParams
        let site = app.wornSet(now: nowS)
        let canWrite = page.treatments.canWrite
        Section(L10n.t("Infusion set")) {
            if let site, let life = site.lifeDays {
                let left = PumpDays.left(
                    start: site.start, lifeDays: life, now: nowS, dayStartMin: params.dayStartMin, zone: params.zone)
                LabeledContent {
                    // as the card's badge colours it: due today the warning, late the error
                    Text(PumpPageText.setState(left: left, life: life))
                        .foregroundStyle(levelStyle(left < 0 ? .error : left == 0 ? .warning : .ok))
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(SetTypeLook.name(site.type, mine: params.sets.sets))
                        Text(PumpPageText.changed(site.start, now: now)).font(.callout).foregroundStyle(.secondary)
                    }
                }
                .accessibilityElement(children: .combine)
            } else {
                Text(L10n.t("No set change logged yet")).foregroundStyle(.secondary)
            }
            if let l = page.logged, page.undoAvailable {
                confirmation(l)
            } else if canWrite {
                changedNow(nowS)
            } else if let reason = AddTreatmentAvailability(app).reason {
                Text(reason).font(.callout).foregroundStyle(.secondary)
            }
        }
    }

    /// *Changed now* and the chips for a change a little earlier.
    private func changedNow(_ nowS: Int64) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                Task { await page.changed(at: nowS) }
            } label: {
                Label(L10n.t("Changed Now"), systemImage: "checkmark.circle").frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            HStack(spacing: 6) {
                Button(L10n.t("30 min ago")) { Task { await page.changed(at: nowS - 1800) } }
                Button(L10n.t("1 h ago")) { Task { await page.changed(at: nowS - 3600) } }
                Button(L10n.t("Pick a Time…")) { pickTime = true }
                    .popover(isPresented: $pickTime, arrowEdge: .bottom) {
                        PickTime { at in
                            pickTime = false
                            if let at { Task { await page.changed(at: at) } }
                        }
                    }
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.capsule)
            .controlSize(.small)
        }
    }

    /// "Set changed 20:14 · Extended, 7 days" with *Undo* and, with two or more sets, *Change*.
    private func confirmation(_ l: PumpPageModel.Logged) -> some View {
        let at = Clock.time(Date(timeIntervalSince1970: TimeInterval(l.treatment.t)))
        let mine = app.setChoice.sets
        let what = SetTypeLook.typeAndLength(type: l.treatment.st, days: l.treatment.sd, mine: mine)
        return HStack {
            Label(
                what.map { L10n.t("Set changed \(at) · \($0)") } ?? L10n.t("Set changed \(at)"),
                systemImage: "checkmark.circle.fill"
            )
            .foregroundStyle(.green)
            Spacer()
            if mine.count > 1 {
                Menu(L10n.t("Change")) {
                    ForEach(mine) { set in
                        Button(SetTypeLook.name(set.id, mine: mine)) { Task { await page.change(to: set.id) } }
                    }
                }
                .fixedSize()
            }
            Button(L10n.t("Undo")) { Task { await page.undo() } }
                .keyboardShortcut("z", modifiers: .command)
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.95)))
        .task(id: l.until) {
            try? await Task.sleep(for: .seconds(PumpPageModel.undoSeconds))
            if page.logged?.until == l.until { page.dismiss() }
        }
    }

    /// A level's colour as the card's badge has it (`PumpPartLine.color`); ok = secondary.
    private func levelStyle(_ level: CareLevel) -> Color {
        PumpPartLine.color(level, dark: scheme == .dark).map { Color(cgColor: $0) } ?? .secondary
    }

    @ViewBuilder private func parts(now: Date) -> some View {
        // each part as the card's badge says it (PumpPartLine: the same text, level and words)
        let list = PumpPartLine.of(app.cardData.pump?.parts ?? []).filter { $0.kind != .site }
        if !list.isEmpty {
            Section(L10n.t("Parts")) {
                ForEach(Array(list.enumerated()), id: \.offset) { _, p in
                    partRow(p, now: now)
                }
            }
        }
    }

    @ViewBuilder private func partRow(_ p: PumpPartLine, now: Date) -> some View {
        let start = app.pump.parts.filter { $0.kind == p.kind }.max { $0.start < $1.start }?.start
        let name: String =
            switch p.kind {
            case .insulin: L10n.t("Insulin")
            case .battery: L10n.t("Pump battery")
            case .controller: L10n.t("Phone battery")
            case .site: L10n.t("Infusion set")
            }
        LabeledContent {
            Text(p.text).monospacedDigit()
                .foregroundStyle(levelStyle(p.level))
                .accessibilityLabel(p.spoken)
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                if let start, p.kind != .controller {
                    Text(PumpPageText.changed(start, now: now)).font(.callout).foregroundStyle(.secondary)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    /// *My infusion sets* (her own first, then her pump's): each on or off. The whole catalogue, custom sets and their days
    /// are the Infusion set pane's.
    @ViewBuilder private var mySets: some View {
        let mine = app.setConfig.sets
        let offered =
            mine
            + PumpSets.forPump(model: app.pump.status?.model ?? app.pump.source?.model).filter { s in
                !mine.contains { $0.id == s.id }
            }.map { MySet(id: $0.id, days: $0.days) }
        if !app.followsSomeoneElse, !offered.isEmpty {
            Section(L10n.t("My Infusion Sets")) {
                ForEach(offered) { set in
                    Toggle(isOn: used(set)) {
                        HStack {
                            Text(SetTypeLook.name(set.id, mine: mine))
                            Text(SetTypeLook.days(set.days)).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
    }

    private func used(_ set: MySet) -> Binding<Bool> {
        Binding(
            get: { app.setConfig.sets.contains { $0.id == set.id } },
            set: { on in
                Task { if on { await page.put(set, store: store) } else { await page.remove(set.id, store: store) } }
            })
    }
}
