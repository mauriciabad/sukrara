// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import SukraraAlerts
import SukraraCore

// Not for the repo. `AlertEngine` here is the real engine with everything it says written down: this module's name hides the
// imported one, so the repo's own ScenarioDriver.swift runs on it unchanged.

typealias RealEngine = SukraraAlerts.AlertEngine

/// Everything one timeline says, as a hash (or as text, to look at one).
final class Log {
    private var sha = SHA256()
    private(set) var text = ""
    private let keep: Bool
    var alerts = 0
    var checks = 0
    init(keep: Bool = false) { self.keep = keep }
    func line(_ s: String) {
        sha.update(data: Data((s + "\n").utf8))
        if keep { text += s + "\n" }
    }
    var sum: String { sha.finalize().prefix(12).map { String(format: "%02x", $0) }.joined() }
}

/// The scenarios run one after another; each starts a new one.
nonisolated(unsafe) var scenarioLog = Log()

struct SplitMix: RandomNumberGenerator {
    var state: UInt64
    init(_ seed: Int) { state = UInt64(bitPattern: Int64(seed)) &* 0x9E37_79B9_7F4A_7C15 &+ 1 }
    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
}

func d(_ t: Date?) -> String { t.map { String(($0.timeIntervalSince1970 * 1000).rounded()) } ?? "-" }
func d(_ g: GlucoseSample?) -> String {
    guard let g else { return "-" }
    return "\(d(g.at))/\(g.mgdl)/\(g.rate ?? .nan)/\(g.band ?? 99)/\(g.held ?? .nan)"
}
func d(_ q: QuietReason?) -> String {
    switch q {
    case nil: "-"
    case .treatment(let k, let at, let until)?: "treatment \(k) \(d(at)) \(d(until))"
    case .fallingBack(let m)?: "falling \(m)"
    case .risingBack(let m)?: "rising \(m)"
    case .sideMuted(let u)?: "side \(d(u))"
    case .allMuted(let u)?: "all \(d(u))"
    }
}
func d(_ f: AlertFiring) -> String {
    var s = "\(f.id)|\(f.kind.rawValue)|\(d(f.at))|\(d(f.reading))|\(f.threshold)|\(f.n)|\(f.treated)"
    #if NEW
        if let doubt = f.doubt { s += "|DOUBT \(doubt)" }  // never with another source
    #endif
    return s
}
func d(_ s: AlertUIState) -> String {
    let active = AlertGroup.allCases.compactMap { g in
        s.active[g].map { a -> String in
            var t = "\(g.rawValue):\(a.kind.rawValue) \(d(a.quiet)) \(d(a.firedAt)) \(a.n)"
            #if NEW
                if a.ageUnknown { t += " AGE UNKNOWN" }
            #endif
            return t
        }
    }
    let quiets = s.quiets.map { "\($0.kind.rawValue) \($0.isOn) \(d($0.quiet)) \($0.relaxMin) \($0.canRelax)" }
    let lifted = AlertSide.allCases.compactMap { side in s.lifted[side].map { "\(side.rawValue) \(d($0))" } }
    var shown = ""
    #if NEW
        if let until = s.shownUntil { shown = " SHOWN \(d(until))" }  // never with another source
    #endif
    return "\(active) \(quiets) \(d(s.muteAllUntil)) \(lifted) \(d(s.nightUntil)) \(s.isAlerting)\(shown)"
}

/// What is written to the disk, without the one word that is kept for every source and read for none but the Dexcom app's.
func saved(_ s: RealEngine.Snapshot) -> String {
    var s = s
    #if NEW
        s.endSaid = nil
    #endif
    return "SAVED " + (String(data: s.encoded(), encoding: .utf8) ?? "?")
}

struct AlertEngine {
    typealias Snapshot = RealEngine.Snapshot
    static let freshness = RealEngine.freshness

    var real: RealEngine
    var rng: SplitMix
    var log: Log
    var name: String

    init(context: AlertContext) { self.init(RealEngine(context: context), SplitMix(7), scenarioLog, "e") }
    #if NEW
        // never with another source: a line of its own if it ever comes
        func shownUntil(at t: Date) -> Date? {
            let end = real.shownUntil(at: t)
            if end != nil { log.line("SHOWN \(d(end))") }
            return end
        }
        mutating func sensorIs(_ phase: SensorPhase?) { real.sensorIs(phase) }
    #endif
    init(_ real: RealEngine, _ rng: SplitMix, _ log: Log, _ name: String) {
        (self.real, self.rng, self.log, self.name) = (real, rng, log, name)
    }

    var context: AlertContext { real.context }
    var doses: [AlertTreatment] { real.doses }
    var snapshot: Snapshot { real.snapshot }
    func showing(_ g: AlertGroup) -> AlertFiring? { real.showing(g) }
    func muteAllEnd(at t: Date) -> Date? { real.muteAllEnd(at: t) }
    func nextCheck(after t: Date) -> Date? { real.nextCheck(after: t) }
    func uiState(at t: Date) -> AlertUIState { real.uiState(at: t) }

    mutating func handle(_ input: AlertInput, at t: Date, monotonic: TimeInterval? = nil) -> [AlertEffect] {
        let fx = real.handle(input, at: t, monotonic: monotonic, using: &rng)
        said(fx, at: t)
        return fx
    }

    func said(_ fx: [AlertEffect], at t: Date) {
        let words = fx.map { e -> String in
            if case .schedule(let at) = e {
                log.checks += 1
                return "CHECK \(d(at))"
            }
            log.alerts += 1
            switch e {
            case .fire(let f): return "FIRE \(d(f))"
            case .clear(let f): return "CLEAR \(d(f))"
            case .resume(let f): return "RESUME \(d(f))"
            case .show(let f): return "SHOW \(d(f))"
            case .back(let s): return "BACK \(s.rawValue)"
            case .schedule: return ""
            }
        }
        log.line("\(name) \(d(t)) \(words.joined(separator: " ; ")) ui=\(d(real.uiState(at: t)))")
    }

    static func restore(_ s: Snapshot?, context: AlertContext, at t: Date) -> (AlertEngine, [AlertEffect]) {
        restore(s, context: context, at: t, SplitMix(11), scenarioLog, "e")
    }
    static func restore(
        _ s: Snapshot?, context: AlertContext, at t: Date, _ rng: SplitMix, _ log: Log, _ name: String
    ) -> (AlertEngine, [AlertEffect]) {
        // what is written to the disk too, letter by letter
        if let s { log.line(saved(s)) }
        let (real, fx) = RealEngine.restore(s, context: context, at: t)
        let e = AlertEngine(real, rng, log, name)
        e.said(fx, at: t)
        return (e, fx)
    }
}
