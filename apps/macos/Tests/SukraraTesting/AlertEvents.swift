// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare

extension EscalationWatch.Event {
    /// As the wearer's phone sends it (PROTOCOL-v2 "Alerts").
    public func payload(now: Date) throws -> AlertPayload {
        func json(_ f: AlertFiring, _ state: String, esc: Int? = nil) -> String {
            var o =
                #"{"v":\#(Wire.version),"type":"alert","k":"\#(f.kind.rawValue)","state":"\#(state)","id":"\#(f.id)","#
                + #""at":\#(Int(f.at.timeIntervalSince1970)),"th":\#(f.threshold),"n":\#(f.n),"tr":\#(f.treated)"#
            if let r = f.reading {
                o += #","t":\#(Int(r.at.timeIntervalSince1970)),"sgv":\#(Int(r.mgdl))"#
                if let rate = r.rate { o += #","r":\#(rate)"# }
            }
            if let esc { o += #","esc":\#(esc)"# }
            return o + "}"
        }
        let sent =
            switch self {
            case .fire(let f, let esc): json(f, "fire", esc: esc)
            case .show(let f): json(f, "show")
            case .clear(let f): json(f, "clear")
            case .answered(let kind, let id):
                json(
                    AlertFiring(id: id, kind: kind, at: now, reading: nil, threshold: 0, n: 1, treated: 0), "answered")
            }
        return try AlertPayload.decode(sent)
    }
}
