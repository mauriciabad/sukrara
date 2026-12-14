// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraGraph
import SwiftUI

/// The Pump page's own state: the set change it just logged, which its confirmation offers to take back (*Undo*) or
/// to give another type (*Change*) for `undoSeconds`. Logging goes through the Treatments window's model, so the entry
/// travels, edits and deletes like every other.
@Observable
final class PumpPageModel {
    static let undoSeconds: TimeInterval = 10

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

    /// Her set types on this pump, and the type a change records now.
    var mine: [String] { PumpSets.mine(chosen: app.setConfig.chosen, model: app.pump.status?.model) }
    var nextType: String {
        PumpSets.next(config: app.setConfig, model: app.pump.status?.model, entries: app.siteEntries)
    }

    /// *Changed now* (`ago` = how long ago, s): a *Set changed* entry with the type `PumpSets.next` gives.
    func changed(at t: Int64) async {
        let type = nextType
        let e = Treatment(
            k: .site, a: 0, t: t, u: TreatmentsModel.millis(now()), o: .mac, st: type,
            sd: PumpSets.days(type: type, ownDays: app.setConfig.ownDays))
        logged = Logged(treatment: e, until: now().addingTimeInterval(Self.undoSeconds))
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
        await treatments.add([e])
    }

    var undoAvailable: Bool { logged.map { $0.until > now() } ?? false }

    /// Takes the logged change back (deleted like any entry: the Treatments window can undo that too).
    func undo() async {
        guard let l = logged else { return }
        logged = nil
        if let row = treatments.rows.first(where: { $0.id == l.treatment.id }) { await treatments.delete(row) }
    }

    /// *Change*: the logged change gets another of her types.
    func change(to type: String) async {
        guard let l = logged, let days = PumpSets.days(type: type, ownDays: app.setConfig.ownDays),
            let row = treatments.rows.first(where: { $0.id == l.treatment.id })
        else { return }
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

    /// The source's name ("MiniMed", "Nightscout"…).
    static func source(_ id: String) -> String {
        switch id {
        case "minimed", "carelink": "MiniMed"
        case "nightscout": "Nightscout"
        case "synthetic": L10n.t("Debug pump")
        default: id.hasPrefix("nightscout:") ? "Nightscout" : id.prefix(1).uppercased() + id.dropFirst()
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

    /// "2d", "5h", "30m" left.
    static func left(_ s: Int64) -> String {
        let m = Int(max(0, s) / 60)
        return m >= 1440 ? "\(m / 1440)d" : Durations.compact(m >= 60 ? m / 60 * 60 : m, .current)
    }
}

/// The Pump page (S3, docs/50 "Badges and parts"): opened from the card's badge stack or its active-insulin shape, and
/// from the menus. Each part with its time and its action, where the data comes from and what the active insulin
/// counts, *Changed now* for the set (with *30 min ago*, *1 h ago*, *Pick a time…*; then *Undo* and, with two or more
/// types, *Change*), *Sets I use* and *A new set is*, and the way to the pump's settings.
struct PumpPageView: View {
    let app: AppModel
    let page: PumpPageModel
    let store: any SettingsStoring
    let openSettings: () -> Void
    @State private var pickTime = false
    @State private var sets = SetConfig()
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            Form {
                status(now: context.date)
                setSection(now: context.date)
                parts(now: context.date)
                setsIUse
                Section {
                    Button(L10n.t("Pump Settings…"), action: openSettings)
                }
            }
            .formStyle(.grouped)
        }
        .frame(minWidth: 420, minHeight: 480)
        .onAppear { sets = SetConfig(store: store) }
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
            if let iob = app.cardData.pump?.iob {
                LabeledContent(L10n.t("Active insulin")) {
                    Text(PumpAmount.units(iob, locale: L10n.locale)).monospacedDigit()
                }
            }
        }
    }

    @ViewBuilder private func setSection(now: Date) -> some View {
        let nowS = Int64(now.timeIntervalSince1970)
        let params = app.pumpParams
        let site = PumpSets.site(
            parts: app.pump.parts, entries: app.siteEntries, now: nowS, fallback: page.nextType,
            ownDays: params.sets.ownDays)
        let canWrite = page.treatments.canWrite
        Section(L10n.t("Set")) {
            if let site, let life = site.lifeDays {
                let left = PumpDays.left(
                    start: site.start, lifeDays: life, now: nowS, dayStartMin: params.dayStartMin, zone: params.zone)
                LabeledContent {
                    Text(PumpPageText.setState(left: left, life: life))
                        .foregroundStyle(left < 0 ? .red : left == 0 ? .orange : .secondary)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(SetTypeLook.name(site.type))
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
                        WhenPicker(when: .now) { picked in
                            pickTime = false
                            if let picked {
                                Task {
                                    await page.changed(at: picked.resolve(now: Int64(Date().timeIntervalSince1970)))
                                }
                            }
                        }
                    }
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.capsule)
            .controlSize(.small)
        }
    }

    /// "Set changed 20:14 · Extended, 7 days" with *Undo* and, with two or more types, *Change*.
    private func confirmation(_ l: PumpPageModel.Logged) -> some View {
        let at = Clock.time(Date(timeIntervalSince1970: TimeInterval(l.treatment.t)))
        let what = SetTypeLook.typeAndLength(type: l.treatment.st, days: l.treatment.sd) ?? ""
        let mine = page.mine
        return HStack {
            Label(L10n.t("Set changed \(at) · \(what)"), systemImage: "checkmark.circle.fill")
                .foregroundStyle(.green)
            Spacer()
            if mine.count > 1 {
                Menu(L10n.t("Change")) {
                    ForEach(mine, id: \.self) { type in
                        Button(SetTypeLook.name(type)) { Task { await page.change(to: type) } }
                    }
                }
                .fixedSize()
            }
            Button(L10n.t("Undo")) { Task { await page.undo() } }
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.95)))
        .task(id: l.until) {
            try? await Task.sleep(for: .seconds(PumpPageModel.undoSeconds))
            if page.logged?.until == l.until { page.dismiss() }
        }
    }

    @ViewBuilder private func parts(now: Date) -> some View {
        let list = (app.cardData.pump?.parts ?? []).filter { $0.kind != .site }
        if !list.isEmpty {
            Section(L10n.t("Parts")) {
                ForEach(Array(list.enumerated()), id: \.offset) { _, p in
                    partRow(p, now: now)
                }
            }
        }
    }

    @ViewBuilder private func partRow(_ p: PumpCard.Part, now: Date) -> some View {
        let start = app.pump.parts.filter { $0.kind == p.kind }.max { $0.start < $1.start }?.start
        let name: String =
            switch p.kind {
            case .insulin: L10n.t("Insulin")
            case .battery: L10n.t("Pump battery")
            case .controller: L10n.t("Phone battery")
            case .site: L10n.t("Set")
            }
        let value: String = {
            switch p.kind {
            case .insulin:
                let amount =
                    p.units.map { "\(Int(max(0, $0).rounded(.down)))u" } ?? p.atLeast.map { ">\(Int($0))u" } ?? ""
                return [amount, p.leftS.map(PumpPageText.left)].compactMap { $0 }.filter { !$0.isEmpty }
                    .joined(separator: " · ")
            default:
                let pct = "\(Int(max(0, p.pct ?? 0).rounded(.down))) %"
                return p.charging ? L10n.t("\(pct) · charging") : pct
            }
        }()
        LabeledContent {
            Text(value).monospacedDigit()
                .foregroundStyle(p.alarm == .error ? .red : p.alarm == .warning ? .orange : .secondary)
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

    /// *Sets I use* (the maker's types, then her own with its length) and *A new set is* (with two or more types).
    @ViewBuilder private var setsIUse: some View {
        let model = app.pump.status?.model
        let offered = PumpSets.offered(model: model)
        let mine = PumpSets.mine(chosen: sets.chosen, model: model)
        Section(L10n.t("Sets I Use")) {
            ForEach(offered, id: \.self) { type in
                Toggle(isOn: chosen(type, mine: mine)) {
                    HStack {
                        Text(SetTypeLook.name(type))
                        if let d = PumpSets.type(type)?.days {
                            Text(SetTypeLook.days(d)).foregroundStyle(.secondary)
                        }
                    }
                }
                // the last type she uses can't be turned off: one type is always in use
                .disabled(mine == [type])
            }
            if mine.contains(PumpSets.own) {
                NumberSettingRow(
                    label: L10n.t("Your own set lasts"), format: MacSettings.pumpSetOwnDays.format,
                    value: Binding(
                        get: { Double(sets.ownDays) },
                        set: {
                            store.set($0, for: MacSettings.pumpSetOwnDays.spec)
                            reload()
                        }))
            }
            if mine.count > 1 {
                Picker(L10n.t("A new set is"), selection: rule) {
                    Text(L10n.t("The same as last time")).tag(SetNew.last)
                    Text(L10n.t("Always the default")).tag(SetNew.default)
                }
                if sets.rule == .default {
                    Picker(L10n.t("Default"), selection: defaultType(mine)) {
                        ForEach(mine, id: \.self) { Text(SetTypeLook.name($0)).tag($0) }
                    }
                }
            }
        }
    }

    private func chosen(_ type: String, mine: [String]) -> Binding<Bool> {
        Binding(
            get: { mine.contains(type) },
            set: { on in
                var next = mine
                if on { next.append(type) } else { next.removeAll { $0 == type } }
                store.set(
                    PumpSets.types.map(\.id).filter(next.contains).joined(separator: ","), for: MacSettings.pumpSets)
                reload()
            })
    }

    private var rule: Binding<SetNew> {
        Binding(
            get: { sets.rule },
            set: {
                store.set($0.rawValue, for: MacSettings.pumpSetNew)
                reload()
            })
    }

    private func defaultType(_ mine: [String]) -> Binding<String> {
        Binding(
            get: { mine.contains(sets.default) ? sets.default : mine[0] },
            set: {
                store.set($0, for: MacSettings.pumpSetDefault)
                reload()
            })
    }

    /// The page's settings again, and the app's (the card's site and the next type follow at once).
    private func reload() {
        sets = SetConfig(store: store)
        app.setConfig = sets
    }
}
