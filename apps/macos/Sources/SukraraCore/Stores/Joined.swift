// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// How each kind of kept value joins what came while its file couldn't be read (`Joinable`). Entries by their id with the
// newer edit, a deletion too; what is only about now (a sensor, a person's name) as the living app has it.

extension StoreFiles {
    /// Settings that were changed while their file couldn't be read began as `base`, the defaults: what differs from those was
    /// chosen since, and the rest is as it was.
    public static func joined<Settings: Codable>(
        _ kept: Settings, _ newer: Settings, since base: Settings
    ) -> Settings {
        func value(_ settings: Settings) -> Any? {
            (try? JSONEncoder().encode(settings)).flatMap { try? JSONSerialization.jsonObject(with: $0) }
        }
        func pick(_ kept: Any?, _ newer: Any?, _ base: Any?) -> Any? {
            if let kept = kept as? [String: Any], let newer = newer as? [String: Any] {
                let base = base as? [String: Any]
                var all: [String: Any] = [:]
                for key in Set(kept.keys).union(newer.keys) { all[key] = pick(kept[key], newer[key], base?[key]) }
                return all
            }
            return newer as? NSObject == base as? NSObject ? kept : newer
        }
        return pick(value(kept), value(newer), value(base))
            .flatMap { try? JSONSerialization.data(withJSONObject: $0) }
            .flatMap { try? JSONDecoder().decode(Settings.self, from: $0) } ?? newer
    }
}

extension Dictionary where Key == String, Value == Treatment {
    /// Each entry's newer edit (`TreatmentMerge`), whichever log has it.
    public static func joined(_ kept: Self, _ newer: Self) -> Self {
        kept.merging(newer) { TreatmentMerge.winner($0, $1) }
    }
}

extension TreatmentLog: Joinable {
    public static func joined(_ kept: TreatmentLog, _ newer: TreatmentLog) -> TreatmentLog {
        var all = kept
        all.merge(Array(newer.entries.values))
        return all
    }
}

extension FollowedTreatments: Joinable {
    public static func joined(_ kept: FollowedTreatments, _ newer: FollowedTreatments) -> FollowedTreatments {
        FollowedTreatments(
            v: newer.v,
            entries: kept.entries.merging(newer.entries) { had, now in
                // of the same version the living one knows better how far it got
                TreatmentMerge.winner(now.treatment, had.treatment) == now.treatment ? now : had
            })
    }
}

extension WearerSensor: Joinable {
    public static func joined(_ kept: WearerSensor, _ newer: WearerSensor) -> WearerSensor { newer }
}

extension MirroredSettings: Joinable {
    public static func joined(_ kept: MirroredSettings, _ newer: MirroredSettings) -> MirroredSettings {
        kept.u > newer.u ? kept : newer
    }
}

extension FillMemory: Joinable {
    /// How far back the history was read stays known, so that it isn't all asked for again.
    public static func joined(_ kept: FillMemory, _ newer: FillMemory) -> FillMemory {
        guard kept.account == newer.account else { return newer }
        var all = newer
        all.settled = kept.settled.merging(newer.settled) { $1 }
        all.asked = kept.asked.merging(newer.asked) { max($0, $1) }
        all.whole = kept.whole || newer.whole
        all.off = kept.off || newer.off
        all.triedAt = max(kept.triedAt, newer.triedAt)
        if all.whole {
            all.wholeTo = 0
        } else if kept.wholeTo > 0 {
            all.wholeTo = newer.wholeTo > 0 ? min(kept.wholeTo, newer.wholeTo) : kept.wholeTo
        }
        return all
    }
}

extension LibreLinkUpState: Joinable {
    public static func joined(_ kept: LibreLinkUpState, _ newer: LibreLinkUpState) -> LibreLinkUpState {
        var all = newer
        if all.name.isEmpty { (all.name, all.firstName) = (kept.name, kept.firstName) }
        all.sensor = newer.sensor ?? kept.sensor
        all.entries = .joined(kept.entries, newer.entries)
        return all
    }
}

extension DexcomShareState: Joinable {
    public static func joined(_ kept: DexcomShareState, _ newer: DexcomShareState) -> DexcomShareState {
        var all = newer
        if all.name.isEmpty { all.name = kept.name }
        all.entries = .joined(kept.entries, newer.entries)
        return all
    }
}
