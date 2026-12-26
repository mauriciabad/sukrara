// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import SukraraAlerts
import SukraraCore

/// What the watch offers to log, worked out on the iPhone (`WatchLogging`; the same rules as Garmin's `log`,
/// contracts/watchface/payload). Pure.
nonisolated enum WatchOffer {
    static let days: Int64 = 30

    /// Whose log it is, without saying who.
    static func whose(_ history: String?) -> String? {
        history.map { SHA256.hash(data: Data($0.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined() }
    }

    static func of(
        _ log: [Treatment], history: String?, lock: LogLock?, inOneTap: Bool, locked: Set<String>, facts: KindFacts,
        now: Int64
    ) -> WatchLogging {
        let recent = log.filter { !$0.del && $0.t <= now + 60 && now - $0.t <= days * 86_400 }
        let no: WatchLogging.No? =
            switch lock {
            case .notAllowed(let who)?: .notAllowed(name: who.name)
            case nil: nil
            default: .noSource
            }
        return WatchLogging(
            whose: whose(history), no: no,
            kinds: KindOrder.of(facts, now: now).map { kind in
                let mine = recent.filter { $0.k == kind }
                return .init(k: kind, last: mine.max { $0.t < $1.t }.map(WatchAct.Entry.init), usual: usual(mine))
            },
            inOneTap: inOneTap,
            fixed: recent.filter { now - $0.t <= 86_400 && locked.contains($0.id) }.map(\.id).sorted())
    }

    /// The amounts logged most often, of as many the one logged last; the smallest first.
    private static func usual(_ entries: [Treatment]) -> [Double] {
        Dictionary(grouping: entries, by: \.a)
            .map { (a: $0.key, count: $0.value.count, last: $0.value.map(\.t).max() ?? 0) }
            .sorted { ($0.count, $0.last) > ($1.count, $1.last) }
            .prefix(3).map(\.a).sorted()
    }

    /// The facts the order goes by, as the Mac's.
    static func facts(
        reading: (t: TimeInterval, mgdl: Int)?, alerts: AlertFacts, hasPump: Bool, now: Date,
        zone: TimeZone = .current
    ) -> KindFacts {
        let fresh = reading.flatMap { now.timeIntervalSince1970 - $0.t <= AlertEngine.freshness ? $0.mgdl : nil }
        return KindFacts(
            reading: fresh, lowBelow: alerts.rules.at(now, in: zone)[.low].threshold,
            ringing: Set(alerts.active.map(\.kind.rawValue)), pump: hasPump)
    }

    /// What it is now.
    @MainActor static func of(_ model: AppModel) -> WatchLogging {
        var offer = of(
            model.treatments, history: model.glucose.history, lock: model.logLock, inOneTap: model.logsInOneTap,
            locked: Set(model.locks.keys),
            facts: facts(
                reading: model.readings.last.map { ($0.t, $0.sgv) }, alerts: model.alerts,
                hasPump: model.pump.source != nil, now: model.now),
            now: Int64(model.now.timeIntervalSince1970))
        // as on the iPhone's first page: with lows quiet for less, the alert is back for more by then
        offer.oneTapMin = Int(min(15, model.alerts.rules.muteAfterCarbs.min))
        return offer
    }
}
