// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare

/// The alerts as whoever follows this iPhone gets them: the same rules once more, without this phone's Mute and Remind Less
/// (contracts/alerts/SPEC.md §2 and §4), so that a muted phone doesn't quiet anybody else's. With them goes the word that nobody
/// answers a very low here (`EscalationWatch`). It hears what the phone's own rules hear (`AlertController.beside`), after them.
final class FollowersAlerts {
    /// Kept: iOS ends the app at any moment, and an alert that is up goes on.
    nonisolated struct Kept: Codable, Equatable, Sendable {
        var v = 1
        var history: String
        var engine: AlertEngine.Snapshot
        var watch: EscalationWatch
    }

    private let history: String
    /// While it can't be read these rules begin anew, as this iPhone's own do (`AlertStateFile`).
    private var file: KeptFile<Kept>
    private let clock: any TimeSource
    private let wake: any WakeScheduling
    private let zone: () -> TimeZone
    private let send: (String) -> Void
    /// That they were told of a very low nobody answered here, and of its answer (`PastAlerts`).
    var onNote: ((AlertNote) -> Void)?
    private var engine: AlertEngine
    private var watch = EscalationWatch()

    /// `answered`: somebody was here before these rules were, and that comes before what they find over or due.
    init(
        of history: String, settings: AlertSettings, answered: Bool, file: URL, clock: any TimeSource,
        wake: any WakeScheduling,
        zone: @escaping () -> TimeZone, sending send: @escaping (String) -> Void
    ) {
        (self.history, self.clock, self.wake, self.zone, self.send) = (history, clock, wake, zone, send)
        self.file = KeptFile(
            file,
            decode: {
                // damaged, with a number that can't be true, it isn't taken: a very low would never have reached them after it
                guard StoreFiles.makesSense($0) else { throw CocoaError(.coderInvalidValue) }
                return try JSONDecoder().decode(Kept.self, from: $0)
            }, encode: { try JSONEncoder().encode($0) }, join: { $1 })
        let kept = self.file.read(now: clock.now)
        let mine = kept.flatMap { $0.history == history ? $0 : nil }
        let (engine, effects) = AlertEngine.restore(
            mine?.engine, context: AlertContext(settings: settings, timeZone: zone()), at: clock.now)
        self.engine = engine
        watch = mine?.watch ?? EscalationWatch()
        guard mine != nil else { return }
        // no data counts from what the phone's rules hear next, as there: the source is asked first
        _ = self.engine.takeSource()
        // what is up is up on their phones too. What is over meanwhile goes there, and the wait for an answer with it: these rules
        // have forgotten it, so nothing after this would take it away (#406)
        tell(effects, answer: answered)
        after()
    }

    func take(_ news: AlertController.Beside) {
        observe()
        switch news {
        case .heard(let input): hear(input)
        case .answered(let side):
            if side == nil || side == .low { tell([], answer: true) }
        case .slept(let time): engine.slept(time, until: clock.now)
        case .reset:
            engine = AlertEngine(context: AlertContext(settings: engine.settings, timeZone: zone()))
            watch = EscalationWatch()
        }
        after()
    }

    func end() { wake.schedule(at: nil) {} }

    private func observe() {
        engine.timeZone = zone()
        let back = engine.observeClock(clock.now, monotonic: clock.monotonic)
        if back > 0 { watch.shiftBack(back) }
    }

    private func hear(_ input: AlertInput) {
        let effects = engine.handle(input, at: clock.now, monotonic: clock.monotonic)
        var isAnswer = false
        if case .treatments = input { isAnswer = watch.answeredBy(engine.doses) }
        tell(effects, answer: isAnswer)
    }

    private func tell(_ effects: [AlertEffect], answer: Bool) {
        let now = clock.now
        for event in watch.step(
            shared: effects, answer: answer, newest: engine.showing(.level), settings: engine.settings.escalation,
            at: now)
        {
            send(Self.json(event, last: engine.context.latest, at: now))
            switch event {
            case .fire(let f, let esc?): onNote?(AlertNote(.escalated, f.kind, at: now, minutes: esc))
            case .answered(let kind, _): onNote?(AlertNote(.answered, kind, at: now))
            case .fire, .show, .clear: break
            }
        }
    }

    private func after() {
        let kept = Kept(history: history, engine: engine.snapshot, watch: watch)
        // a disk that refuses costs an alert told twice after a restart, never one that isn't told
        _ = try? file.save(kept, now: clock.now)
        let next = [engine.nextCheck(after: clock.now), watch.due(engine.settings.escalation)].compactMap { $0 }.min()
        wake.schedule(at: next) { [weak self] in self?.take(.heard(.tick)) }
    }

    /// As it travels (PROTOCOL-v2 "Alerts").
    nonisolated static func json(_ event: EscalationWatch.Event, last: GlucoseSample?, at now: Date) -> String {
        func unix(_ t: Date) -> Int { Int(t.timeIntervalSince1970) }
        var o: [String: Any] = ["v": Wire.version, "type": "alert", "at": unix(now), "n": 0, "tr": 0]
        func put(_ r: GlucoseSample?) {
            guard let r else { return }
            o["t"] = unix(r.at)
            o["sgv"] = Int(r.mgdl.rounded())
            if let rate = r.rate { o["r"] = rate }
        }
        func put(_ f: AlertFiring, _ state: String) {
            (o["id"], o["k"], o["state"]) = (f.id, f.kind.rawValue, state)
        }
        func whole(_ f: AlertFiring, _ state: String) {
            put(f, state)
            put(f.reading)
            (o["at"], o["th"], o["n"], o["tr"]) = (unix(f.at), f.threshold, f.n, f.treated)
        }
        switch event {
        case .fire(let f, let esc):
            whole(f, "fire")
            if let esc { o["esc"] = esc }
        case .show(let f): whole(f, "show")
        case .clear(let f):
            put(f, "clear")
            put(last)
        case .answered(let kind, let id): (o["id"], o["k"], o["state"]) = (id, kind.rawValue, "answered")
        }
        let data = (try? JSONSerialization.data(withJSONObject: o, options: [.sortedKeys])) ?? Data()
        return String(decoding: data, as: UTF8.self)
    }
}
