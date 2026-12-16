// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraApp
    import SukraraCore

    /// `sukrara-snap pump <dir>`: every state of the synthetic pump (contracts/pump/synthetic.json) as the pump hub
    /// reads it, one line each (`SyntheticPump.describe`), for both kinds: `pump.txt` and on stdout. No pump surface
    /// is drawn yet (docs/54 A2); the G milestones add pictures here.
    enum PumpSnapshots {
        static func render(to dir: URL) throws -> Int {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let now = Int64(Date().timeIntervalSince1970)
            var lines: [String] = []
            for kind in SyntheticPump.Kind.allCases {
                for state in SyntheticPump.states {
                    let p = SyntheticPump(kind: kind, states: [state])
                    var hub = PumpHub()
                    hub.attach(p.info)
                    hub.apply(SyntheticPump.day(now, kind: kind, states: [state]), from: p.info.id, now: now)
                    let s = hub.state(now, glucose: nil, madeUp: [p.info.id])
                    lines.append("\(kind.rawValue) \(state): " + SyntheticPump.describe(s, now: now))
                }
            }
            let text = lines.joined(separator: "\n") + "\n"
            try text.write(to: dir.appending(path: "pump.txt"), atomically: true, encoding: .utf8)
            print(text, terminator: "")
            return lines.count
        }
    }
#endif
