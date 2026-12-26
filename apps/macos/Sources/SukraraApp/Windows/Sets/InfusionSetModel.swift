// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore
import SukraraGraph

/// Her infusion sets as Settings › Infusion Set has them: the one she wears with its days (as the card counts it), *My
/// Infusion Sets* (`pump.sets`, this Mac's own) and the change to correct. Logging goes through the treatment window.
@Observable
public final class InfusionSetModel {
    @ObservationIgnored let app: AppModel
    @ObservationIgnored let treatments: TreatmentsModel
    @ObservationIgnored let store: any SettingsStoring
    @ObservationIgnored var now: () -> Date = HeardClock.rightNow
    /// *Log Change…* and *Edit…*: the treatment window on its set side, for a new change or the one it corrects.
    @ObservationIgnored var logChange: () -> Void = {}
    @ObservationIgnored var editChange: (Treatment) -> Void = { _ in }

    /// What opens over the pane: the catalogue, a custom set (a new one, or hers to change), one of the catalogue's.
    enum Sheet: Equatable, Identifiable {
        case add, custom(MySet?), set(MySet)

        var id: String {
            switch self {
            case .add: "add"
            case .custom(let set): "custom-" + (set?.id ?? "")
            case .set(let set): set.id
            }
        }
    }
    var sheet: Sheet?

    init(app: AppModel, treatments: TreatmentsModel, store: any SettingsStoring) {
        self.app = app
        self.treatments = treatments
        self.store = store
    }

    private var nowS: Int64 { Int64(now().timeIntervalSince1970) }

    /// The person shown is someone else: their sets are on their phone.
    var theirs: Bool { app.followsSomeoneElse }
    var mine: [MySet] { theirs ? [] : app.setConfig.sets }
    /// Why a change can't be logged here; nil = it can.
    var logBlocked: String? {
        treatments.canWrite
            ? nil : AddTreatmentAvailability(app).reason ?? L10n.t("Only they can add treatments")
    }

    /// The set she wears, as the card counts it; nil = no change known.
    var worn: PumpPart? { app.wornSet(now: nowS) }

    /// Whole days `set` has left (0 = due today, below 0 late); nil = no length known.
    func left(_ set: PumpPart) -> Int? {
        let p = app.pumpParams
        return set.lifeDays.map {
            PumpDays.left(start: set.start, lifeDays: $0, now: nowS, dayStartMin: p.dayStartMin, zone: p.zone)
        }
    }

    /// The day it is due (epoch day).
    func due(_ set: PumpPart) -> Int64? {
        let p = app.pumpParams
        return set.lifeDays.map {
            PumpDays.due(start: set.start, lifeDays: $0, dayStartMin: p.dayStartMin, zone: p.zone)
        }
    }

    /// The log's newest change when it is the set she wears (the pump's own report of it at most some hours apart) and this
    /// Mac may change it.
    var last: Treatment? {
        guard let worn, let row = newestRow, abs(row.treatment.t - worn.start) <= PumpSets.sameChangeS else {
            return nil
        }
        return treatments.canChange(row) ? row.treatment : nil
    }

    /// The pump's sets to offer first.
    var pumpModel: String? { app.pump.status?.model ?? app.pump.source?.model }

    /// "Extended · 5 days left", or only its name; nil = no set known (the Insulin Pump pane's row).
    var summary: String? {
        guard let worn else { return nil }
        let name = SetTypeLook.name(worn.type, mine: mine)
        // a set nobody can name is *Infusion Set*, which the row says already
        let named = worn.type != nil && SetTypeLook.picture(worn.type, mine: mine) != nil ? name : nil
        let left = left(worn).map(SetWords.left)
        guard let named else { return left.map(SetWords.sentence) }
        return [named, left].compactMap { $0 }.joined(separator: " · ")
    }

    // MARK: her list

    /// Puts `set` on her list, or a changed one in its place. *Days it lasts* of the one she wears is also its change's, so
    /// its due day moves on every device (contracts/treatments SPEC "Set changed entries"); one that comes (back) onto the
    /// list while worn takes the days it was logged with.
    func put(_ set: MySet) async {
        var sets = app.setConfig.sets
        let worn = newestRow
        if let i = sets.firstIndex(where: { $0.id == set.id }) {
            sets[i] = set
            save(sets)
            if let worn, worn.treatment.st == set.id, worn.treatment.sd != set.days {
                await treatments.edit(
                    worn, amount: 0, note: worn.treatment.n, at: worn.treatment.t, set: (set.id, set.days))
            }
        } else {
            var new = set
            if let days = worn?.treatment.sd, worn?.treatment.st == set.id { new.days = days }
            save(sets + [new])
        }
    }

    /// Takes the set `id` off her list; the changes logged with it stay. One she wears that only the pump reported gets its
    /// own entry first: nothing else says its days any more. `undo`: ⌘Z puts the list back as it was.
    func remove(_ id: String, undo: UndoManager? = nil) async {
        let before = app.setConfig.sets
        guard before.contains(where: { $0.id == id }) else { return }
        if let worn, worn.type == id, treatments.canWrite,
            !app.siteEntries.contains(where: {
                !$0.deleted && $0.type == id && abs($0.t - worn.start) <= PumpSets.sameChangeS
            })
        {
            await treatments.add([
                Treatment(
                    k: .site, a: 0, t: worn.start, u: TreatmentsModel.millis(now()), o: .mac, st: id, sd: worn.lifeDays)
            ])
        }
        save(before.filter { $0.id != id })
        undo?.registerUndo(withTarget: self) { model in MainActor.assumeIsolated { model.save(before) } }
        undo?.setActionName(L10n.t("Remove Set"))
    }

    /// A catalogue's set added, or taken out again.
    func toggle(_ set: CatalogSet) async {
        if mine.contains(where: { $0.id == set.id }) {
            await remove(set.id)
        } else {
            await put(MySet(id: set.id, days: set.days))
        }
    }

    /// The newest set change of the log.
    private var newestRow: TreatmentsModel.Row? {
        treatments.rows.filter { $0.treatment.k == .site && !$0.treatment.del }.max { $0.treatment.t < $1.treatment.t }
    }

    private func save(_ sets: [MySet]) {
        let config = SetConfig(sets)
        store.set(config.json, for: MacSettings.pumpSets)
        app.setConfig = config
    }
}
