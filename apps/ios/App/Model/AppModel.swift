// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// What was being done when something failed.
nonisolated enum Doing: Equatable, Sendable {
    case log, undo, mute, unmute, repeating, settings, choose, invite, follow, stopFollowing, scan, signIn
}

/// Something asked for that wasn't done: a page shows it as an alert.
nonisolated struct Problem: Equatable, Sendable {
    var doing: Doing
    var why: Refusal
}

/// The log's last change made here, for *Undo*.
nonisolated struct LogChange: Equatable, Identifiable, Sendable {
    enum Kind: Equatable, Sendable { case added, edited, deleted }

    let id: UUID
    var kind: Kind
    /// The entries as they were before (edited, deleted) or as they were added.
    var entries: [Treatment]

    init(_ kind: Kind, _ entries: [Treatment]) {
        id = UUID()
        self.kind = kind
        self.entries = entries
    }

    /// The versions that take the change back, written at `ms` (epoch ms), always newer than what they replace.
    func undone(at ms: Int64) -> [Treatment] {
        entries.map { entry in
            var back = entry
            back.u = max(ms, entry.u + 2)
            back.del = kind == .added
            return back
        }
    }
}

/// THE model of the screens: the logic's states as they came, and what a person can ask for. It decides nothing about
/// alerts and stores nothing.
@Observable
final class AppModel {
    private(set) var isReady = false
    private(set) var glucose = GlucoseFacts()
    private(set) var why = WhyFacts()
    private(set) var readings: [GraphReading] = []
    private(set) var sensor: SensorInfo?
    /// Newest first, without the deleted ones.
    private(set) var treatments: [Treatment] = []
    private(set) var alerts = AlertFacts()
    private(set) var link = LinkFacts()
    private(set) var source = SourceFacts()
    private(set) var look = LookFacts()
    private(set) var phone = PhoneFacts()
    /// iOS told what it allows: until then neither the first start nor home can be right.
    private(set) var knowsPhone = false
    /// What *Undo* under the log's title takes back; it leaves by itself.
    private(set) var change: LogChange?
    /// The carbs logged in one tap during a low: that block has its own *Undo*, for as long as it shows.
    private(set) var oneTap: LogChange?
    /// The invite whose link was opened.
    var opened: InviteFacts?

    @ObservationIgnored private let logic: any Logic
    @ObservationIgnored private let device: any Phone
    @ObservationIgnored private let clock: () -> Date

    init(logic: any Logic, phone: any Phone, clock: @escaping () -> Date = { Date.now }) {
        self.logic = logic
        device = phone
        self.clock = clock
        logic.start { [weak self] in self?.take($0) }
    }

    var now: Date { clock() }

    private func take(_ fact: Fact) {
        switch fact {
        case .glucose(let it): glucose = it
        case .why(let it): why = it
        case .readings(let it): readings = it
        case .sensor(let it): sensor = it
        case .treatments(let it): treatments = it.filter { !$0.del }.sorted { ($0.t, $0.u) > ($1.t, $1.u) }
        case .alerts(let it): alerts = it
        case .link(let it): link = it
        case .source(let it): source = it
        case .look(let it): look = it
        case .ready: isReady = true
        }
    }

    // MARK: What the screens put together

    var isFollowing: Bool { glucose.whose == .theirs }

    /// Whether this phone may write in the log it shows.
    var canLog: Bool { why.state != .noLogic && (!isFollowing || link.canWrite) }

    /// Carbs in one tap: only the wearer's phone. On a follower's they would log for someone else.
    var logsInOneTap: Bool { !isFollowing }

    /// A treatment this phone may change: a follower only its own.
    func canChange(_ entry: Treatment) -> Bool { !isFollowing || (link.canWrite && entry.o == .follower) }

    /// The card's whole input at `now`.
    func card(at now: Date) -> CardData {
        CardData(
            readings: readings,
            marks: treatments.map {
                GraphMark(t: TimeInterval($0.t), k: $0.k.rawValue, a: $0.a, n: $0.n, id: $0.id)
            },
            sensor: sensor, alerts: alerts.card, now: now.timeIntervalSince1970)
    }

    /// The reading nearest to `entry`, at most 15 min away.
    func reading(at entry: Treatment) -> GraphReading? {
        let t = TimeInterval(entry.t)
        // readings come oldest first
        var low = 0
        var high = readings.count
        while low < high {
            let middle = (low + high) / 2
            if readings[middle].t < t { low = middle + 1 } else { high = middle }
        }
        let near = [low - 1, low].filter(readings.indices.contains).map { readings[$0] }
        return near.min { abs($0.t - t) < abs($1.t - t) }.flatMap { abs($0.t - t) <= 15 * 60 ? $0 : nil }
    }

    // MARK: The log

    private var stamp: Int64 { Int64(now.timeIntervalSince1970 * 1000) }
    private var origin: Treatment.Origin { isFollowing ? .follower : .phone }

    /// New entries, all at `t` (epoch s).
    func add(_ entries: [(kind: Treatment.Kind, amount: Double, note: String)], at t: Int64) async -> Problem? {
        let new = entries.map { Treatment(k: $0.kind, a: $0.amount, t: t, n: $0.note, u: stamp, o: origin) }
        if let problem = problem(.log, await logic.log(new)) { return problem }
        change = LogChange(.added, new)
        return nil
    }

    /// *15g carbs* in a low's block: saved at once.
    func logCarbs(_ grams: Double) async -> Problem? {
        let entry = Treatment(k: .carbs, a: grams, t: Int64(now.timeIntervalSince1970), u: stamp, o: origin)
        if let problem = problem(.log, await logic.log([entry])) { return problem }
        oneTap = LogChange(.added, [entry])
        return nil
    }

    func edit(_ old: Treatment, to new: Treatment) async -> Problem? {
        var entry = new
        entry.u = max(stamp, old.u + 1)
        if let problem = problem(.log, await logic.log([entry])) { return problem }
        change = LogChange(.edited, [old])
        return nil
    }

    func delete(_ entry: Treatment) async -> Problem? {
        var gone = entry
        gone.del = true
        gone.u = max(stamp, entry.u + 1)
        if let problem = problem(.log, await logic.log([gone])) { return problem }
        change = LogChange(.deleted, [entry])
        return nil
    }

    /// Takes `change` back. It stays offered when that fails.
    func undo(_ change: LogChange) async -> Problem? {
        if let problem = problem(.undo, await logic.log(change.undone(at: stamp))) { return problem }
        forget(change)
        return nil
    }

    /// *Undo*'s time is over.
    func forget(_ change: LogChange) {
        if self.change?.id == change.id { self.change = nil }
        if oneTap?.id == change.id { oneTap = nil }
    }

    // MARK: Alerts

    func mute(_ side: AlertSide, minutes: Int) async -> Problem? {
        problem(.mute, await logic.mute(side, minutes: minutes))
    }
    func unmute(_ side: AlertSide) async -> Problem? { problem(.unmute, await logic.unmute(side)) }
    func repeatLess(_ side: AlertSide) async -> Problem? { problem(.repeating, await logic.repeatLess(side)) }
    func repeatAsUsual(_ side: AlertSide) async -> Problem? { problem(.repeating, await logic.repeatAsUsual(side)) }
    func muteAll(_ mute: MuteAll) async -> Problem? { problem(.mute, await logic.muteAll(mute)) }
    func unmuteAll() async -> Problem? { problem(.unmute, await logic.unmuteAll()) }
    func set(alerts: AlertSettings) async -> Problem? { problem(.settings, await logic.set(alerts: alerts)) }

    // MARK: Whose glucose, and from where

    func choose(_ person: Whose, _ kind: SourceKind) async -> Problem? {
        problem(.choose, await logic.choose(person, kind))
    }
    func lookUp(invite: String) async -> Result<InviteFacts, Problem.Error> {
        await logic.lookUp(invite: invite).mapError { Problem.Error(problem: Problem(doing: .invite, why: $0)) }
    }
    func join(_ invite: InviteFacts, as name: String) async -> Problem? {
        problem(.follow, await logic.join(invite, as: name))
    }
    func stopFollowing() async -> Problem? { problem(.stopFollowing, await logic.stopFollowing()) }
    func scanSensor() async -> Result<ScanOutcome, Problem.Error> {
        await logic.scanSensor().mapError { Problem.Error(problem: Problem(doing: .scan, why: $0)) }
    }
    func signInToLibreView(email: String, password: String) async -> Problem? {
        problem(.signIn, await logic.signInToLibreView(email: email, password: password))
    }

    // MARK: The phone

    /// iOS never tells when a permission changes: asked at the start and each time the app comes to the front.
    func readPhone() async {
        phone = await device.facts()
        knowsPhone = true
    }

    func askToAlert(bluetooth: Bool) async {
        await device.askToAlert(bluetooth: bluetooth)
        await readPhone()
    }

    func finishSetUp() async {
        device.finishSetUp()
        await readPhone()
    }

    private func problem(_ doing: Doing, _ answer: Answer) -> Problem? {
        if case .failure(let why) = answer { Problem(doing: doing, why: why) } else { nil }
    }
}

extension Problem {
    /// `Result` wants an `Error`.
    nonisolated struct Error: Swift.Error { var problem: Problem }
}
