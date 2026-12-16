// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What a follower knows of the wearer's pump alarms now (contracts/alerts/SPEC.md §8; Android's PumpAlarmsNow the
/// same): the newest pump event's alarms open at its `t` (the source's last contact), old from `staleS` after it
/// (`PumpFresh.staleAfterS`, the moment the card strikes the pump). `pump` false = the wearer has no pump any more
/// (`{"v":5,"type":"pump"}`). The newest event is the whole truth of now: an alarm it doesn't list as open is over.
public struct PumpAlarmsNow: Equatable, Sendable {
    public var t: Int64
    public var staleS: Int64
    public var open: [PumpAlarm]
    public var pump: Bool

    public init(t: Int64, staleS: Int64, open: [PumpAlarm] = [], pump: Bool = true) {
        self.t = t
        self.staleS = staleS
        self.open = open
        self.pump = pump
    }

    /// Fresh at `now`: not old yet (a time in the future counts as now).
    public func fresh(_ now: Int64) -> Bool { pump && now - min(t, now) < staleS }

    public static let noPump = PumpAlarmsNow(t: 0, staleS: 0, pump: false)

    /// A follower's: the wearer's pump event as one update (`FollowerPumpFeed.update`) from the source `info`: its
    /// rows' alarms and the status's without `clr`, its `t`, old by the source's cadence. nil = no status (a chunk).
    public static func of(_ u: PumpUpdate, info: PumpSourceInfo) -> PumpAlarmsNow? {
        guard let st = u.status else { return nil }
        var open = u.alarms.filter { $0.cleared == nil }
        if let a = st.alarm, a.cleared == nil, !open.contains(where: { $0.kind == a.kind && $0.t == a.t }) {
            open.append(a)
        }
        return PumpAlarmsNow(
            t: st.t, staleS: PumpFresh.staleAfterS(everyS: info.everyS, delayS: info.delayS), open: open)
    }
}
