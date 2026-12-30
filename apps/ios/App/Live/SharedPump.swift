// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// One's own pump on its way to Android's engine, which makes the followers' events of it (PROTOCOL-v2 "Pump"): `PumpFromSwift.kt`
/// reads it. The names are contracts/pump's, on both sides.
nonisolated enum SharedPump {
    private struct Said: Encodable {
        var info: PumpSourceInfo
        var data: PumpUpdate
    }

    /// The same for the same pump. nil = no pump shows.
    static func text(_ state: PumpState) -> String? {
        guard let info = state.source else { return nil }
        let data = PumpUpdate(
            status: state.status, iob: state.iob, doses: state.doses, intervals: state.intervals, modes: state.modes,
            parts: state.parts, alarms: state.alarms, maxBasal: state.maxBasal)
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return (try? encoder.encode(Said(info: info, data: data))).map { String(decoding: $0, as: UTF8.self) }
    }
}
