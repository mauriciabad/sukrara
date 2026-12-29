// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// Where the Juggluco source is, in the app's words (Settings › Following and the panel).
public enum LanState: Sendable, Equatable {
    /// The switch is off (or this Mac follows someone: following wins).
    case off
    /// Sweeping the Mac's networks for Juggluco's web server.
    case looking
    /// No Juggluco answered on this Mac's networks (swept again every minute).
    case notFound
    /// The Juggluco at this address has none of the sensors this Mac has read: nothing of it is read until the person says
    /// whose it is (`LanSourcing.answer`).
    case another(String)
    /// Reading Juggluco at this address (history, then the live stream).
    case connected(String)
    /// Juggluco at this address doesn't answer (any more); retried with backoff.
    case unreachable(String)
    /// Juggluco answered 401 / 403: the API secret is missing or wrong (retried slowly).
    case unauthorized(String)
    /// The typed address isn't one this Mac contacts in plain http (not a home-network IPv4 address).
    case refused(String)
    /// macOS doesn't let Sukrara use the local network (System Settings › Privacy & Security › Local Network);
    /// tried again every minute and on Try Again.
    case localNetworkDenied
}

/// What the app sees of the Juggluco source (one value, replaced on every change).
public struct LanSnapshot: Sendable, Equatable {
    public var state: LanState
    /// The last 24 hours of its readings, oldest first.
    public var readings: [Reading]
    /// Reached Juggluco at least once since it was switched on: from then on its readings are the card's. *No data*
    /// counts from before that, from the moment it is chosen (`AppModel.countNoData`).
    public var monitoring: Bool
    /// The sensor Juggluco reads (start, end, warm-up), nil before Juggluco named one.
    public var sensor: WearerSensor?
    /// This Mac's treatment log with Juggluco (live entries, oldest first): Juggluco's web server brings none, so the
    /// treatments logged here are the log (Appendix G finding 8: never the followed phone's).
    public var treatments: [Treatment]
    /// Those of the log that were deleted: whoever has one (followers, an upload) hears of it only from here.
    public var deleted: [Treatment] = []
    /// The read-back of everything Juggluco holds (#299): what Settings › Source says of it.
    public var fill: FillStatus = .none
    /// A read-back is running: how far back it has got (nil: none runs).
    public var bringingBackTo: Date?
    /// Whose history it is (`LanPeople.read`; "" = not said yet).
    public var person = LanPeople.first
    /// With `another`: when the Juggluco that is theirs last answered, with nothing recent (nil = it isn't there). So it still
    /// says that its sensor has ended.
    public var theirsAnswered: Date?
    /// Whose readings these are, and the other sensor Juggluco reads now (#374); nil = not known.
    public var pair: JugglucoPair?
    /// With `another`: the question opens by itself (not after a *Cancel*).
    public var asks = false
    /// When theirs last answered, with a reading or without (nil = not since it was switched on). To the minute.
    public var lastAnswer: Date?

    public init(
        state: LanState, readings: [Reading], monitoring: Bool, sensor: WearerSensor? = nil,
        treatments: [Treatment] = []
    ) {
        self.state = state
        self.readings = readings
        self.monitoring = monitoring
        self.sensor = sensor
        self.treatments = treatments
    }

    fileprivate mutating func show(_ log: TreatmentLog) { (treatments, deleted) = (log.live, log.deleted) }

    public static let off: LanSnapshot = {
        var off = LanSnapshot(state: .off, readings: [], monitoring: false)
        off.person = ""
        return off
    }()
}

/// What the switch, the address field and the Keychain secret ask for.
public struct LanConfig: Sendable, Equatable {
    /// "192.168.1.23" or "192.168.1.23:17580"; blank = find it on this Mac's networks.
    public var address: String
    public var secret: String

    public init(address: String = "", secret: String = "") {
        self.address = address
        self.secret = secret
    }
}

/// The Juggluco source as the app sees it (`JugglucoLanSource`; tests use it over a fake `LanHTTP`).
public protocol LanSourcing: HistoryKeeping {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<LanSnapshot>
    /// Switches it on with `config`, or off (nil). The same config again changes nothing.
    func set(_ config: LanConfig?) async
    /// Try Again: look / connect now instead of after the backoff.
    func retry() async
    /// The person asks: a secret that was refused is tried once more, with the next look.
    func sendsSecretAgain() async
    /// *Is it the same person?* answered about the other Juggluco at `host` (`LanState.another`).
    func answer(_ answer: LanAnswer, host: String) async
    /// Its stored readings since `since`, oldest first (all kept).
    func readings(since: Date) async -> [Reading]
    /// An entry this Mac adds, changes or deletes (a tombstone) in its log; false = not taken (off).
    func write(_ treatment: Treatment) async -> Bool
    /// *Bring Back Your History*: everything Juggluco holds again, or on from where a stopped read-back got to.
    func bringBack() async
    /// *Stop* on a running read-back: it ends after its page and sticks.
    func stopBringingBack() async
    /// *Use the other now* while Juggluco reads two sensors: `serial`'s readings count from now on, while it gives them.
    func use(_ serial: String) async
}

extension LanSourcing {
    public func answer(_ answer: LanAnswer, host: String) async {}
    public func use(_ serial: String) async {}
    public func sendsSecretAgain() async {}
}

/// Plain-http GETs on the home network (`URLSessionLanHTTP`; tests use a fake that never touches the network).
public protocol LanHTTP: Sendable {
    /// The status code and body.
    func get(_ url: URL, headers: [String: String], timeout: TimeInterval) async throws -> (status: Int, body: Data)
    /// A response held open: the status code, then its body line by line until the server closes it.
    func lines(_ url: URL, headers: [String: String]) async throws -> (
        status: Int, lines: AsyncThrowingStream<String, any Error>
    )
}

/// Reads Juggluco's web server on the home network: finds it (the typed address, else a sweep of the Mac's private
/// IPv4 networks on :17580 for `status.json` saying "juggluco"), loads the history, then holds the live stream open;
/// every reading goes into the history of the person whose Juggluco it is (`LanPeople`: known by its sensors; another one
/// is asked about first, and nothing of it is read meanwhile). One with nothing recent is read only while no other answers.
/// Reconnects with backoff (5 s → 60 s). Plain http, only ever to RFC 1918 addresses: the person turns it on.
/// Once connected, everything Juggluco holds comes back by itself once (#299, `HistoryFill.plan`; docs/52
/// "Everything by itself"): every sensor it stored, newest page first, going on where it got to after the app ended,
/// a failure or a *Stop*.
/// Two sensors on at once (#374): one's readings count at a time (`TwoSensors`, `JugglucoSensors`), as on Android.
public actor JugglucoLanSource: LanSourcing {
    private let http: any LanHTTP
    /// Opens a person's history.
    private let openHistory: @Sendable (String) -> LanHistory
    /// The histories opened in this run, by the person's key: one store per file.
    private var histories: [String: LanHistory] = [:]
    /// Where the histories are (nil = nowhere to list them).
    private let kept: URL?
    /// Who has which sensors (`reads.json`; nil = kept in memory only).
    private let peopleFile: JSONFileStore<LanPeople>?
    private var people = LanPeople()
    /// The other Juggluco that waits for an answer, and its sensors.
    private var stranger: (host: String, sensors: Set<String>)?
    /// The person said that the one at this address is theirs, though it names no sensor.
    private var vouched: String?
    /// The network this is about, and where the secret was right and where it was refused without ever having been right.
    private var network: [LanInterface] = []
    private var isRight: Set<URL> = []
    private var isRefused: Set<URL> = []
    /// Juggluco's sensors in this run, and whose readings count.
    private var tracker = JugglucoSensors()
    /// This Juggluco has no list of both sensors (`stream`): its history has to tell.
    private var listless = false
    private let clock: any TimeSource
    private let interfaces: @Sendable () -> [LanInterface]
    private let sleep: @Sendable (Double) async throws -> Void
    private let backoff: Backoff
    /// The reading of what the last run left (`load`): one, that every call waits for.
    private var loading: Task<Void, Never>?
    /// Each person's memory of the read-back of everything, as last saved (read once).
    private var memories: [String: FillMemory] = [:]
    /// The wait between two read-back pages (`pagePause`).
    private let pause: @Sendable (Double) async throws -> Void
    /// The read-back running (or waiting for its next check) for this generation's connections (`backGen`).
    private var backTask: Task<Void, Never>?
    private var backGen = -1
    /// A read-back's pages are being read (never two at once).
    private var backRunning = false
    /// Where the connection of this generation reads Juggluco: the read-back's address.
    private var connectedTo: (base: URL, headers: [String: String], gen: Int)?
    /// *Stop* on a running read-back.
    private var stopAsked = false
    /// Between two read-back pages (s): 5,000 readings, about 17 days.
    public static let pagePause: TimeInterval = 1
    /// A read-back's readings go into the store this many at a time (and its place is kept then).
    static let mergeEvery = 10_000
    /// The account the memory is about: Juggluco on this network (one, whatever its address).
    static let account = "juggluco"
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "juggluco")
    /// Seconds between sweeps while nothing was found, and between tries with a refused secret.
    static let sweepAgain: Double = 60
    /// A Juggluco whose newest reading is older than this (s) has nothing recent: with no address typed, the network is
    /// looked at for another one, and again every `lookAgain` while it stays so (a new phone, with the old one still on).
    static let recent: TimeInterval = 15 * 60
    static let lookAgain: TimeInterval = 5 * 60
    /// Juggluco's list of both sensors: a day back at a connection, the last half hour while two are on (s).
    static let streamFirst: Double = 86_400
    static let streamAgain: Double = 30 * 60
    /// Probes running at once in a sweep.
    static let sweepWidth = 64

    private var config: LanConfig?
    private var task: Task<Void, Never>?
    private var current = LanSnapshot.off
    private var subscribers: [UUID: AsyncStream<LanSnapshot>.Continuation] = [:]
    /// The address the last sweep found (tried first again; forgotten after repeated failures).
    private var found: URL?
    /// Bumped by every switch, config change and Try Again: a run of an older generation publishes nothing (it may
    /// still be finishing an await after it was cancelled).
    private var generation = 0

    public init(
        http: any LanHTTP, open: @escaping @Sendable (String) -> LanHistory, kept: URL?,
        people: JSONFileStore<LanPeople>?, clock: any TimeSource = SystemClock(),
        interfaces: @escaping @Sendable () -> [LanInterface] = LanInterface.current,
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
        backoff: Backoff = Backoff(base: 5, cap: 60),
        pause: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.http = http
        self.openHistory = open
        self.kept = kept
        self.peopleFile = people
        self.pause = pause
        self.clock = clock
        self.interfaces = interfaces
        self.sleep = sleep
        self.backoff = backoff
    }

    /// The source with its own file under `directory` (`reads.json`), every person's folder under `kept`.
    public static func files(
        directory: URL, kept: URL, http: any LanHTTP = URLSessionLanHTTP(), clock: any TimeSource = SystemClock(),
        interfaces: @escaping @Sendable () -> [LanInterface] = LanInterface.current
    ) -> JugglucoLanSource {
        JugglucoLanSource(
            http: http, open: { .files($0, in: kept, clock: clock) }, kept: kept,
            people: JSONFileStore(
                url: directory.appending(path: "reads.json", directoryHint: .notDirectory), clock: clock),
            clock: clock, interfaces: interfaces)
    }

    /// The history of the person at `who`, open from now on.
    private func history(_ who: String) -> LanHistory {
        if let open = histories[who] { return open }
        let open = openHistory(who)
        histories[who] = open
        return open
    }

    public func snapshots() async -> AsyncStream<LanSnapshot> {
        await load()
        let (stream, continuation) = AsyncStream.makeStream(of: LanSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        subscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        continuation.yield(current)
        return stream
    }

    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }

    public func set(_ config: LanConfig?) async {
        await load()
        guard config != self.config else { return }
        let addressChanged = config?.address != self.config?.address
        self.config = config
        if addressChanged { found = nil }
        forgetNetwork()
        task?.cancel()
        task = nil
        generation += 1
        endBack()
        guard let config else {
            var off = LanSnapshot.off
            (off.treatments, off.deleted) = (current.treatments, current.deleted)
            off.person = people.read
            publish(off)
            return
        }
        start(config)
    }

    /// Whom it reads and their log, read once.
    private func load() async {
        if loading == nil { loading = Task { await self.readBack() } }
        await loading?.value
    }

    private func readBack() async {
        if let known = await peopleFile?.load() {
            people = known
        } else if await peopleFile?.isUnread == true {
            let id = kept.flatMap { KeptHistory.inUse(.lanJuggluco, in: $0) }
            if let who = id?.dropFirst(SourceKind.lanJuggluco.rawValue.count + 1) {
                // the folders say whom it read. Only their sensors aren't known: their Juggluco is known by its readings (`whose`)
                people.read = String(who)
            } else {
                // whose it is can't be known now: what comes is nobody's yet, never another person's (`lookAgain`)
                people.read = Self.newPerson()
                people.unnamed = [people.read]
                await savePeople()
            }
        }
        await bringAll()
        if let kept { KeptHistory.reading(KeptHistory.id(.lanJuggluco, people.read), in: kept) }
        let log = await log(people.read)
        current.person = people.read
        current.show(log)
    }

    private static func newPerson() -> String { String(UUID().uuidString.lowercased().prefix(8)) }

    /// What couldn't be read when it started (whom it reads, their log, how far back their history was read) is looked at again; once
    /// it can be, what came since joins it. False = it reads anew, as the person they are.
    private func lookAgain() async -> Bool {
        let who = people.read
        let mine = history(who)
        if let fill = mine.fill, let was = await fill.back() {
            memories[who] = memories[who].map { .joined(was, $0) }
            await fill.taken()
        }
        if let file = mine.log, await file.back() != nil {
            await file.taken()
            let log = await log(who)
            guard people.read == who else { return true }
            var s = current
            s.show(log)
            publish(s)
        }
        if await mine.readings.cameBack() { await refreshReadings(mine, gen: generation) }
        guard let was = await peopleFile?.back(), people.read == who else { return true }
        people = .joined(was, people)
        await peopleFile?.taken()
        let now = people.read
        let isNobodys = people.moved?[who] != nil
        if now == who, let turns = people.turns?[who] { tracker.turns = turns }
        await savePeople()
        if now != who {
            // Save accepted pages before moving histories. An outstanding request no longer belongs to this connection.
            let reading = backTask
            endBack()
            await reading?.value
        }
        await bringAll()
        guard now != who else { return true }
        if !isNobodys { await listed(who) }
        if let kept { KeptHistory.reading(KeptHistory.id(.lanJuggluco, now), in: kept) }
        let log = await log(now)
        guard people.read == now else { return true }
        current.person = now
        current.show(log)
        await retry()
        return false
    }

    /// What was read under a key of its own, while nobody could say whose it is, goes into that person's history. Until it is there it
    /// stays known, over a restart too: a disk that refuses it is asked again at the next start.
    private func bringAll() async {
        for (who, person) in people.moved ?? [:] where await bring(who, to: person) {
            people.moved?[who] = nil
            if people.moved?.isEmpty == true { people.moved = nil }
            await savePeople()
        }
    }

    /// The history of `who` is `person`'s; false = it couldn't be, and stays, listed as one of its own.
    private func bring(_ who: String, to person: String) async -> Bool {
        do {
            let readings = try await history(who).readings.all()
            let entries = await log(who).entries
            guard await history(who).log?.isUnread != true else { throw CocoaError(.fileReadUnknown) }
            if !readings.isEmpty { try await history(person).readings.merge(readings) }
            if !entries.isEmpty {
                var log = await log(person)
                log.merge(Array(entries.values))
                try await history(person).log?.save(log)
            }
        } catch {
            await listed(who)
            return false
        }
        await histories[who]?.empty()
        histories[who] = nil
        memories[who] = nil
        if let kept { KeptHistory.delete(KeptHistory.id(.lanJuggluco, who), in: kept) }
        return true
    }

    /// Whom it reads can't be known now, nor by which readings: a Juggluco that answers may be anybody's.
    private func isAnybodys(_ who: String, _ history: LanHistory) async -> Bool {
        guard people.sensors[who]?.isEmpty != false, await peopleFile?.isUnread == true else { return false }
        return await Self.newest(history) == nil
    }

    private func log(_ who: String) async -> TreatmentLog { await history(who).log?.load() ?? TreatmentLog() }

    /// Best effort: what isn't saved is asked again.
    private func savePeople() async { try? await peopleFile?.save(people) }

    public func write(_ treatment: Treatment) async -> Bool {
        guard config != nil else { return false }
        await load()
        let who = people.read
        let file = history(who).log
        var log = await file?.load() ?? TreatmentLog(entries: current.treatments + current.deleted)
        var t = treatment
        t.o = .here
        log.merge([t])
        // an entry this Mac couldn't store isn't in the log: the windows say so instead of showing it
        do { try await file?.save(log) } catch { return false }
        guard people.read == who else { return true }
        var s = current
        s.show(log)
        publish(s)
        return true
    }

    // MARK: - whose it is

    public func answer(_ answer: LanAnswer, host: String) async {
        guard let asked = stranger, asked.host == host else { return }
        switch answer {
        case .cancel:
            people.declined.formUnion(asked.sensors)
            var s = current
            s.asks = false
            publish(s)
            await savePeople()
            return
        case .samePerson:
            people.sensors[people.read, default: []].formUnion(asked.sensors)
            // nothing to know it by the next time: it holds for this address on this network, in this run
            if asked.sensors.isEmpty { vouched = host }
        case .someoneElse:
            guard await open(another: asked.sensors) else { return }
            if asked.sensors.isEmpty { vouched = host }
        }
        await goesOn(asked.sensors)
    }

    /// The sensors of the person it reads.
    public var sensors: Set<String> { people.sensors[people.read] ?? [] }

    /// The person says that the Juggluco with `names` is the one to read, and not the same person's as the one read until now. The
    /// one read already may be it; else a history of its own opens, and what was read before is in none of it.
    public func reads(another names: Set<String>) async {
        await load()
        guard names.isEmpty || sensors.isDisjoint(with: names) else { return }
        guard await open(another: names) else { return }
        await goesOn(names)
    }

    /// The history of whoever has `names` is the one that is read from here on; false = yet another one was said meanwhile.
    private func open(another names: Set<String>) async -> Bool {
        let before = people.read
        // someone read before comes back to their own history
        let who = people.other(with: names) ?? Self.newPerson()
        people.read = who
        people.sensors[who, default: []].formUnion(names)
        // nothing of the one before: not a round still on its way, nor what was shown
        task?.cancel()
        generation += 1
        endBack()
        var s = LanSnapshot(state: config == nil ? .off : .looking, readings: [], monitoring: false)
        s.person = who
        publish(s)
        await listed(before)
        if let kept { KeptHistory.reading(KeptHistory.id(.lanJuggluco, who), in: kept) }
        let log = await log(who)
        guard people.read == who else { return false }
        current.show(log)
        return true
    }

    /// It is said whose the one with `names` is: it is read.
    private func goesOn(_ names: Set<String>) async {
        stranger = nil
        people.declined.subtract(names)
        await savePeople()
        await retry()
    }

    /// The history of `who` stays in its folder, listed from now on.
    private func listed(_ who: String) async {
        guard let kept else { return }
        let logged = await !log(who).live.isEmpty
        KeptHistory.left(
            KeptHistory.Info(
                id: KeptHistory.id(.lanJuggluco, who), name: nil, keptAt: Int(clock.now.timeIntervalSince1970)),
            logged: logged, in: kept)
    }

    public func deleted(_ id: String) async {
        await load()
        let who = Set(histories.keys).union(people.sensors.keys).union(people.moved?.keys.map { $0 } ?? [])
            .first { KeptHistory.id(.lanJuggluco, $0) == id }
        guard let who else { return }
        let read = who == people.read
        if read {
            task?.cancel()
            generation += 1
            endBack()
        }
        people.sensors[who] = nil
        people.turns?[who] = nil
        // what was theirs under another key, too
        for (key, person) in people.moved ?? [:] where [key, person].contains(who) {
            people.moved?[key] = nil
            await histories[key]?.empty()
            if let kept { KeptHistory.delete(KeptHistory.id(.lanJuggluco, key), in: kept) }
        }
        memories[who] = nil
        await histories[who]?.empty()
        await savePeople()
        // what a round still wrote after the app took the folder
        if let kept { KeptHistory.delete(id, in: kept) }
        guard read, people.read == who else { return }
        var s = current
        s.readings = []
        s.show(TreatmentLog())
        s.fill = .none
        publish(s)
        await retry()
    }

    /// Whether the Juggluco at `base`, which answered `body` with its history, is the one of `who`.
    private enum Whose {
        /// Theirs, with these sensors.
        case theirs(Set<String>)
        /// It has no reading yet, so nothing says whose it is.
        case unsaid
        /// None of these sensors is theirs; empty = it names none, so nothing says that it is.
        case stranger(Set<String>)
    }

    /// `listsNothing`: it gave a reading, and its history still has none.
    private func whose(
        _ body: Data, _ base: URL, headers: [String: String], who: String, _ history: LanHistory, listsNothing: Bool
    ) async throws -> Whose {
        let names = JugglucoApi.sensors(body)
        let known = people.sensors[who] ?? []
        if !known.isDisjoint(with: names) { return .theirs(names) }
        // Juggluco names its sensors: one that doesn't is theirs only while none of theirs has a name, or once they said so. While the
        // file with the names can't be read, that nobody has one isn't known
        if names.isEmpty, listsNothing || !JugglucoApi.isEmptyList(body) {
            if vouched == Self.hostText(base) { return .theirs([]) }
            let hasNone = if known.isEmpty { await peopleFile?.isUnread != true } else { false }
            return hasNone ? .theirs([]) : .stranger([])
        }
        let last = await Self.newest(history)
        let isAnybodys = await isAnybodys(who, history)
        // the first one this Mac reads, unless it is somebody's who was read before
        if known.isEmpty && last == nil && !isAnybodys {
            return people.sensors.values.contains { !$0.isDisjoint(with: names) } ? .stranger(names) : .theirs(names)
        }
        if names.isEmpty { return .unsaid }
        if isAnybodys { return .stranger(names) }
        // a new sensor: the same Juggluco still has the one this Mac read last, at the time it read it
        let before = Int64((last?.t ?? clock.now).timeIntervalSince1970 + 1) * 1000
        let (status, page) = try await http.get(
            JugglucoApi.historyURL(base, beforeMs: before), headers: headers, timeout: 30)
        try Self.check(status)
        let all = names.union(JugglucoApi.sensors(page))
        if !known.isDisjoint(with: all) { return .theirs(all) }
        // read by a version that didn't keep the names: its readings are the ones on this Mac
        if known.isEmpty, let last,
            let stored = try? await history.readings.load(since: last.t.addingTimeInterval(-20 * 86_400)),
            try JugglucoApi.entries(page, now: clock.now).agree(with: stored)
        {
            return .theirs(all)
        }
        return .stranger(all)
    }

    private static func newest(_ history: LanHistory) async -> Reading? {
        (try? await history.readings.load(since: .distantPast))?.last
    }

    /// Nothing of it is read: the person says whose it is. Asked once, and any time from Settings after a *Cancel*.
    /// `theirs`: when theirs answered in the same round.
    private func ask(_ host: String, _ sensors: Set<String>, theirs: Date? = nil, gen: Int) {
        guard gen == generation else { return }
        stranger = (host, sensors)
        var s = current
        s.state = .another(host)
        // one without names isn't known again after a *Cancel*: it is answered in Settings, and never asks by itself
        s.asks = !sensors.isEmpty && people.declined.isDisjoint(with: sensors)
        s.theirsAnswered = theirs
        if s != current { publish(s) }
    }

    /// `sensors` are `who`'s too.
    private func learn(_ sensors: Set<String>, of who: String) async {
        guard !sensors.isSubset(of: people.sensors[who] ?? []) else { return }
        people.sensors[who, default: []].formUnion(sensors)
        await savePeople()
    }

    public func retry() async {
        guard let config else { return }
        task?.cancel()
        generation += 1
        endBack()
        start(config)
    }

    public func readings(since: Date) async -> [Reading] {
        await load()
        return (try? await history(people.read).readings.load(since: since)) ?? []
    }

    // `async`: a caller that holds this source itself, not `any LanSourcing`, would get the protocol's empty one else
    public func sendsSecretAgain() async { isRefused = [] }

    private func forgetNetwork() { (vouched, isRight, isRefused) = (nil, [], []) }

    /// What a request to `base` carries. Where the secret was refused it isn't sent again by itself.
    private func headers(_ secret: String, to base: URL) -> [String: String] {
        let now = interfaces()
        if now != network {
            network = now
            forgetNetwork()
        }
        return isRefused.contains(base) ? [:] : JugglucoApi.headers(secret: secret)
    }

    private func refused(_ headers: [String: String], at base: URL) {
        if !headers.isEmpty, !isRight.contains(base) { isRefused.insert(base) }
    }

    private func start(_ config: LanConfig) {
        let gen = generation
        task = Task { [weak self] in await self?.run(config, gen: gen) }
    }

    private func publish(_ snapshot: LanSnapshot) {
        current = snapshot
        for c in subscribers.values { c.yield(snapshot) }
    }

    /// Publishes for the run of generation `gen` only while it is the current one.
    private func publish(_ snapshot: LanSnapshot, gen: Int) {
        guard gen == generation else { return }
        publish(snapshot)
    }

    private func publish(state: LanState, gen: Int) {
        var s = current
        s.state = state
        publish(s, gen: gen)
    }

    /// It is there without a new reading: told once a minute.
    private func answered(gen: Int) {
        guard gen == generation, clock.now.timeIntervalSince(current.lastAnswer ?? .distantPast) >= 60 else { return }
        current.lastAnswer = clock.now
        publish(current)
    }

    // MARK: - the loop

    private func run(_ config: LanConfig, gen: Int) async {
        var attempt = 0
        var failures = 0
        // whose it is for this run: another person starts another one (`answer`)
        let who = people.read
        let mine = history(who)
        tracker = JugglucoSensors(people.turns?[who] ?? JugglucoTurns())
        // the ones that answered and aren't theirs, and theirs with nothing recent, while the rest of the network is looked at
        var strangers: [(base: URL, sensors: Set<String>, newest: Date?)] = []
        var idle: [(base: URL, newest: Date?)] = []
        // the ones that failed meanwhile
        var failed: Set<URL> = []
        // the whole network was looked at then, and this one is the best there is
        var settled: (base: URL, at: Date)?
        func old(_ newest: Date?) -> Bool { newest.map { clock.now.timeIntervalSince($0) > Self.recent } ?? true }
        /// It has nothing recent, and the rest of the network wasn't looked at for a while.
        func looksOn(_ base: URL, _ newest: Date?) -> Bool {
            guard old(newest) else { return false }
            guard let settled, settled.base == base else { return true }
            return clock.now.timeIntervalSince(settled.at) >= Self.lookAgain
        }
        // it had no reading at all, then sent one, and still lists none: not a Juggluco that can be asked whose it is
        var listsNothing = false
        var hasWaited = false
        await refreshReadings(mine, gen: gen)
        while !Task.isCancelled && gen == generation {
            guard await lookAgain() else { return }
            if !hasWaited, await isAnybodys(who, mine) {
                // most often it was only for a moment, and then nobody needs to be asked
                hasWaited = true
                publish(state: .looking, gen: gen)
                try? await sleep(StoreFiles.lookEvery)
                continue
            }
            let base: URL
            let typed = config.address.trimmingCharacters(in: .whitespaces)
            if !typed.isEmpty {
                guard let b = Self.base(typed) else {
                    publish(state: .refused(typed), gen: gen)
                    return
                }
                base = b
            } else if let found {
                base = found
            } else {
                switch current.state {
                case .notFound, .localNetworkDenied, .another: break
                // the one it has stays the source while it looks for a better one
                case .connected where !idle.isEmpty: break
                default: publish(state: .looking, gen: gen)
                }
                let sweep = await find(
                    secret: config.secret, skipping: failed.union(strangers.map(\.base) + idle.map(\.base)))
                guard let b = sweep.hit else {
                    guard !Task.isCancelled else { return }
                    // theirs, unless another one that reads now waits for its first answer
                    let asks = strangers.first {
                        !old($0.newest) && !$0.sensors.isEmpty && people.declined.isDisjoint(with: $0.sensors)
                    }
                    if asks == nil,
                        let best = idle.max(by: { ($0.newest ?? .distantPast) < ($1.newest ?? .distantPast) })
                    {
                        found = best.base
                        settled = (best.base, clock.now)
                        idle = []
                        failed = []
                        strangers = []
                        continue
                    }
                    if let other = asks ?? strangers.first {
                        ask(
                            Self.hostText(other.base), other.sensors, theirs: idle.isEmpty ? nil : clock.now, gen: gen)
                        strangers = []
                        idle = []
                        failed = []
                        try? await sleep(Self.sweepAgain)
                        continue
                    }
                    // Juggluco answered but wants a (different) API secret: say so, not "not found"; macOS refusing
                    // the local network is its own state too (every probe failed for that)
                    let state: LanState =
                        sweep.locked.map { .unauthorized(Self.hostText($0)) }
                        ?? (sweep.denied ? .localNetworkDenied : .notFound)
                    publish(state: state, gen: gen)
                    try? await sleep(Self.sweepAgain)
                    continue
                }
                found = b
                base = b
            }
            let host = Self.hostText(base)
            let headers = headers(config.secret, to: base)
            do {
                let (status, body) = try await http.get(
                    JugglucoApi.entriesURL(base, count: await historyCount(mine)), headers: headers, timeout: 15)
                try Self.check(status)
                let entries = try JugglucoApi.entries(body, now: clock.now)
                var unsaid = false
                switch try await whose(
                    body, base, headers: headers, who: who, mine, listsNothing: listsNothing)
                {
                case .theirs(let sensors): await learn(sensors, of: who)
                case .unsaid: unsaid = true
                case .stranger(let sensors):
                    guard !Task.isCancelled, gen == generation else { return }
                    if connectedTo?.base == base { endBack() }
                    if typed.isEmpty {
                        // theirs may be on this network too
                        strangers.append((base, sensors, entries.last?.t))
                        found = nil
                    } else {
                        ask(host, sensors, gen: gen)
                        try? await sleep(Self.sweepAgain)
                    }
                    continue
                }
                guard !Task.isCancelled, gen == generation else { return }
                var newest = entries.last?.t
                let link = Link(base: base, headers: headers, who: who, gen: gen)
                let counted = try await counting(entries, body, link)
                guard !Task.isCancelled, gen == generation else { return }
                if typed.isEmpty, looksOn(base, newest) {
                    try await merge(counted, into: mine, gen: gen)
                    idle.append((base, newest))
                    found = nil
                    continue
                }
                strangers = []
                idle = []
                failed = []
                stranger = nil
                try await merge(counted, into: mine, gen: gen)
                failures = 0
                if !headers.isEmpty { isRight.insert(base) }
                var s = current
                s.state = .connected(host)
                s.asks = false
                s.monitoring = true
                s.lastAnswer = clock.now
                publish(s, gen: gen)
                if !unsaid { await readSensor(link) }
                if gen == generation {
                    if let previous = connectedTo, previous.base != base { endBack() }
                    connectedTo = (base, headers, gen)
                    if !unsaid { startBack() }
                }
                let (liveStatus, lines) = try await http.lines(JugglucoApi.liveURL(base), headers: headers)
                try Self.check(liveStatus)
                var parser = SseParser()
                for try await line in lines {
                    attempt = 0
                    let read = parser.feed(line).flatMap { data in
                        JugglucoApi.live(data, now: clock.now).map { (data, $0) }
                    }
                    if let (data, r) = read {
                        if gen == generation { current.lastAnswer = clock.now }
                        newest = max(newest ?? r.t, r.t)
                        // its first reading: now its history says whose it is
                        if unsaid {
                            listsNothing = true
                            break
                        }
                        try await onLive(r, data, link)
                    } else {
                        // Juggluco sends a line every 20 s, also with nothing to say
                        answered(gen: gen)
                        guard await lookAgain() else { return }
                        // the other sensor's turn may have come
                        if tracker.due(.init(clock)) != nil { try await both(nil, link) }
                        await remember(link)
                        if typed.isEmpty, looksOn(base, newest) { break }
                    }
                }
                guard !Task.isCancelled, gen == generation else { return }
                if typed.isEmpty, looksOn(base, newest) { continue }
                Self.log.info("live stream ended")
                if unsaid, listsNothing { continue }
            } catch let error where !idle.isEmpty && error as? JugglucoError != .localNetworkDenied {
                guard !Task.isCancelled else { return }
                // theirs answers, this one doesn't
                failed.insert(base)
                found = nil
                continue
            } catch JugglucoError.unauthorized {
                guard !Task.isCancelled else { return }
                refused(headers, at: base)
                publish(state: .unauthorized(host), gen: gen)
                try? await sleep(Self.sweepAgain)
                continue
            } catch JugglucoError.localNetworkDenied {
                guard !Task.isCancelled else { return }
                publish(state: .localNetworkDenied, gen: gen)
                try? await sleep(Self.sweepAgain)
                continue
            } catch {
                guard !Task.isCancelled else { return }
                Self.log.info("juggluco: \(String(describing: error), privacy: .public)")
                failures += 1
                // the phone may have a new address: sweep again after a few misses
                if typed.isEmpty && (failures >= 3 || error as? JugglucoError == .notJuggluco) { found = nil }
            }
            guard !Task.isCancelled else { return }
            publish(state: .unreachable(host), gen: gen)
            try? await sleep(backoff.delay(attempt: attempt, jitter: Double.random(in: 0.5...1)))
            attempt += 1
        }
    }

    // MARK: - the read-back of everything (#299)

    public func bringBack() async {
        await load()
        let who = people.read
        var m = await loadMemory(who)
        m = HistoryFill.ask(m, now: clock.now)
        await saveMemory(m, who)
        publishFill(running: current.bringingBackTo != nil)
        startBack(now: true)
    }

    public func stopBringingBack() async { stopAsked = true }

    /// The memory of `who`'s, read once (another account's starts over).
    private func loadMemory(_ who: String) async -> FillMemory {
        if let memory = memories[who] { return memory }
        let m = HistoryFill.memory(await history(who).fill?.load(), for: Self.account)
        memories[who] = m
        return m
    }

    private func saveMemory(_ m: FillMemory, _ who: String) async {
        memories[who] = m
        try? await history(who).fill?.save(m)
    }

    private func publishFill(running: Bool) {
        guard let m = memories[people.read] else { return }
        var s = current
        s.fill = FillStatus.of(online: s.monitoring, running: running, memory: m)
        if s != current { publish(s) }
    }

    /// The read-back's loop for this generation: a read-back when `HistoryFill.plan` says so, then again every
    /// `minGap` (the back-off's end) until a switch or Try Again. A reconnect keeps it; `now` (the person's ask) wakes
    /// it from its wait.
    private func startBack(now: Bool = false) {
        guard let to = connectedTo, to.gen == generation else { return }
        let previous = backTask
        if let previous, !previous.isCancelled, backGen == to.gen, !now || backRunning { return }
        previous?.cancel()
        backGen = to.gen
        backTask = Task { [weak self] in
            // A cancelled request may still be saving the last accepted page. Wait here,
            // never on the live reading path, before resuming from its position.
            await previous?.value
            while !Task.isCancelled {
                await self?.readBack(to.base, headers: to.headers, gen: to.gen)
                guard let self, await self.isCurrent(to.gen) else { return }
                do { try await self.sleep(HistoryFill.minGap) } catch { return }
            }
        }
    }

    private func isCurrent(_ gen: Int) -> Bool { gen == generation && !Task.isCancelled }

    /// The connection ended (a switch, Try Again, the stream lost): its read-back keeps only pages already accepted.
    private func endBack() {
        backTask?.cancel()
        connectedTo = nil
    }

    /// One read-back when it is due: everything before where the live day starts (or where the last one got to), newest
    /// page first, `pagePause` between pages, into the store `mergeEvery` readings at a time (its place kept then).
    private func readBack(_ base: URL, headers: [String: String], gen: Int) async {
        let now = clock.now
        // the pages go to the person whose Juggluco it is, whoever is read by the time they come
        let who = people.read
        let store = history(who).readings
        var m = await loadMemory(who)
        publishFill(running: false)
        // the missing days of a source that keeps everything are its own connection's history to read
        guard !backRunning, case .whole(let to) = HistoryFill.plan(m, own: true, now: now) else { return }
        backRunning = true
        defer { backRunning = false }
        let until = min(to, now.addingTimeInterval(-HistoryFill.live))
        m = HistoryFill.reached(m, until)
        m.triedAt = now.timeIntervalSince1970
        await saveMemory(m, who)
        stopAsked = false
        Self.log.info(
            "juggluco: bringing back everything before \(HistoryFill.day(of: until, .current), privacy: .public)")
        var progress = current
        progress.bringingBackTo = until
        progress.fill = .running
        publish(progress, gen: gen)
        var upper = until
        var storedTo = until
        var pending: [Reading] = []
        var outcome = "ok"
        var pages = 0
        while true {
            if pages > 0 { try? await pause(Self.pagePause) }
            if stopAsked {
                outcome = "stopped"
                break
            }
            if gen != generation || Task.isCancelled {
                outcome = "interrupted"
                break
            }
            pages += 1
            let ms = Int64((upper.timeIntervalSince1970 * 1000).rounded())
            guard
                let (status, body) = try? await http.get(
                    JugglucoApi.historyURL(base, beforeMs: ms), headers: headers, timeout: 30),
                status == 200, let sent = (try? JSONSerialization.jsonObject(with: body)) as? [Any],
                let readings = try? JugglucoApi.entries(body, now: now)
            else {
                outcome = gen != generation || Task.isCancelled ? "interrupted" : "failed"
                break
            }
            // An address can pass to another phone while GET is suspended. A cancelled request
            // can still return a full page. Do not buffer it or move the saved position past it.
            guard isCurrent(gen), people.read == who, connectedTo?.base == base else {
                outcome = "interrupted"
                break
            }
            // As for the live list in whose(), a server that stopped naming sensors needs
            // confirmation. Older named sensors need not appear in the current live list.
            let named = JugglucoApi.named(body, now: now)
            if !readings.isEmpty, named.isEmpty, people.sensors[who]?.isEmpty == false,
                vouched != Self.hostText(base)
            {
                outcome = "failed"
                break
            }
            // never the other sensor's from the days of two (#374)
            let turns = people.turns?[who] ?? JugglucoTurns()
            let others = Set(
                named.filter { !turns.counts($0.serial, at: $0.reading.t.timeIntervalSince1970) }.map(\.reading.t))
            pending += others.isEmpty ? readings : readings.filter { !others.contains($0.t) }
            guard let oldest = readings.first?.t, sent.count >= JugglucoApi.historyPage, oldest < upper else { break }
            if pending.count >= Self.mergeEvery {
                try? await store.merge(pending)
                pending = []
                storedTo = oldest
                await saveMemory(HistoryFill.reached(await loadMemory(who), storedTo), who)
            }
            upper = oldest
            if gen == generation {
                var p = current
                p.bringingBackTo = oldest
                publish(p)
            }
        }
        if !pending.isEmpty {
            try? await store.merge(pending)
            storedTo = upper
        }
        m = await loadMemory(who)
        switch outcome {
        case "ok": m = HistoryFill.wholeDone(m)
        case "stopped":
            m = HistoryFill.reached(m, storedTo)
            m.off = true
        case "interrupted":
            // not a failure: the next connection goes on at once
            m = HistoryFill.reached(m, storedTo)
            m.triedAt = 0
        default:
            m = HistoryFill.reached(m, storedTo)
            m.failures += 1
            m.triedAt = now.timeIntervalSince1970
            Self.log.info("juggluco: bringing back failed")
        }
        await saveMemory(m, who)
        guard gen == generation else { return }
        var done = current
        done.bringingBackTo = nil
        publish(done)
        publishFill(running: false)
        await refreshReadings(history(who), gen: gen)
    }

    // MARK: - two sensors at once (#374)

    /// A connection: where, whose, and in which run.
    private struct Link {
        var base: URL
        var headers: [String: String]
        var who: String
        var gen: Int
    }

    public func use(_ serial: String) async {
        guard let to = connectedTo, to.gen == generation, tracker.pair(.init(clock))?.other == serial else { return }
        let link = Link(base: to.base, headers: to.headers, who: people.read, gen: to.gen)
        try? await change(to: serial, byHand: true, came: nil, link)
        await remember(link)
    }

    private func counts(_ e: JugglucoEntry) -> Bool {
        tracker.turns.counts(e.serial, at: e.reading.t.timeIntervalSince1970)
    }

    /// A connection's history (`readings`, from `body`): what the sensor whose turn it was gave. Juggluco answers with the one that
    /// read last, so from its first reading on the one that counts may be missing: that comes from Juggluco's list of both.
    private func counting(_ readings: [Reading], _ body: Data, _ link: Link) async throws -> [Reading] {
        let named = JugglucoApi.named(body, now: clock.now)
        // a server that doesn't name its sensors
        guard !named.isEmpty else { return readings }
        let list = await stream(link, seconds: Self.streamFirst)
        guard link.gen == generation else { return [] }
        let at = JugglucoSensors.Clock(clock)
        tracker.forgetNumbers()
        if let list, tracker.another(Set(list.map(\.serial))) { tracker.turns = JugglucoTurns() }
        let fresh = tracker.counts == nil
        if let list {
            tracker.learn(list, at)
        } else if fresh || listless {
            // no list of both: Juggluco's history names the one that read last
            tracker.learn(named, at)
        } else {
            // it didn't answer this time: no reason to change
            tracker.heard(at)
        }
        if let next = tracker.due(at) { tracker.change(to: next, at) }
        if fresh { tracker.sinceItsStart() }
        let others = Set(named.filter { !counts($0) }.map(\.reading.t))
        var out = readings.filter { !others.contains($0.t) }
        if let from = others.min() {
            let more = await stream(link, seconds: clock.now.timeIntervalSince(from) + 60)
            guard link.gen == generation else { return [] }
            // it had one a moment ago: connecting again brings what is missing
            if more == nil, list != nil { throw JugglucoError.badAnswer }
            out += (more ?? []).filter { $0.reading.t >= from && counts($0) }.map(\.reading)
        }
        await remember(link)
        return out.sorted { $0.t < $1.t }
    }

    /// What was decided is remembered and shown.
    private func remember(_ link: Link) async {
        guard link.gen == generation else { return }
        let pair = tracker.pair(.init(clock))
        if pair != current.pair {
            var s = current
            s.pair = pair
            publish(s)
        }
        if !tracker.turns.turns.isEmpty, people.turns?[link.who] != tracker.turns {
            people.turns = (people.turns ?? [:]).merging([link.who: tracker.turns]) { $1 }
            await savePeople()
        }
    }

    /// A live value: it counts, or it is the other sensor's.
    private func onLive(_ reading: Reading, _ data: Data, _ link: Link) async throws {
        guard let id = JugglucoApi.liveSensorId(data) else {
            try await merge([reading], into: history(link.who), gen: link.gen)
            return
        }
        let life = JugglucoApi.liveLife(data)
        let serial = await whose(reading, id: id, life: life, link)
        guard link.gen == generation else { return }
        let entry = JugglucoEntry(reading: reading, serial: serial, life: life)
        let at = JugglucoSensors.Clock(clock)
        if tracker.counts == nil {
            tracker.learn([entry], live: true, at)
            tracker.change(to: serial, at)
        }
        if serial == tracker.counts {
            tracker.learn([entry], live: true, at)
            // the reading first: a sensor without one would show as warming up
            try await merge([reading], into: history(link.who), gen: link.gen)
            if tracker.told != serial { await readSensor(link) }
        } else {
            try await both(entry, link)
        }
        await remember(link)
    }

    /// The sensor of a live value: by Juggluco's number for it, else Juggluco is asked which one read last, else its list.
    private func whose(_ reading: Reading, id: Int, life: Int, _ link: Link) async -> String {
        if let known = tracker.name(of: reading, id: id, life: life) { return known }
        var name: String?
        if let last = await lastSensor(link), last.life == nil || life < 0 || last.life == life { name = last.serial }
        if name == nil {
            name = await stream(link, seconds: Self.streamAgain)?
                .first { $0.life == life && $0.reading.t == reading.t }?.serial
        }
        guard link.gen == generation, let name else { return "\(JugglucoTurns.unnamed)\(id)" }
        tracker.name(id, name)
        return name
    }

    /// Two sensors are on: Juggluco's list of both, which also has what the live stream left out of the one that counts (it
    /// sends only the newest value of the two); then the other's turn may have come. `entry` = the other's value that came.
    private func both(_ entry: JugglucoEntry?, _ link: Link) async throws {
        let list = await stream(link, seconds: Self.streamAgain)
        guard link.gen == generation else { return }
        let fresh = tracker.learn(list ?? [], .init(clock))
        // also when the list lacks it
        if let entry { tracker.learn([entry], live: true, .init(clock)) }
        let mine = fresh.filter { $0.serial == tracker.counts }.map(\.reading)
        try await merge(mine, into: history(link.who), gen: link.gen)
        guard link.gen == generation, let next = tracker.due(.init(clock)) else { return }
        try await change(to: next, byHand: false, came: entry, link)
    }

    /// `serial`'s turn: its readings from there on, and its life. `came` = its value that is here already.
    private func change(to serial: String, byHand: Bool, came: JugglucoEntry?, _ link: Link) async throws {
        tracker.change(to: serial, byHand: byHand, .init(clock))
        let from = tracker.turns.turns.last?.from ?? 0
        let list = await stream(link, seconds: clock.now.timeIntervalSince1970 - from + 60)
        guard link.gen == generation else { return }
        let mine = ((list ?? []) + [came].compactMap { $0 }).filter { $0.serial == serial && counts($0) }
        try await merge(mine.map(\.reading), into: history(link.who), gen: link.gen)
        await readSensor(link)
    }

    /// Juggluco's list of every sensor's values of the last `seconds`; nil = it doesn't give one Sukrara can read.
    private func stream(_ link: Link, seconds: Double) async -> [JugglucoEntry]? {
        let now = clock.now
        let url = JugglucoApi.streamURL(
            link.base, from: now.timeIntervalSince1970 - seconds, now: now.timeIntervalSince1970)
        // a Juggluco that hangs on it must not hold the live readings up
        let timeout: TimeInterval = seconds > Self.streamFirst ? 30 : 10
        guard let (status, body) = try? await http.get(url, headers: link.headers, timeout: timeout),
            status == 200 || status == 404
        else { return nil }
        let list = status == 200 ? JugglucoApi.stream(body, now: now) : nil
        listless = list == nil
        return list
    }

    /// The sensor that read last: its name, its reading's minute and its life, as far as Juggluco says them.
    private func lastSensor(_ link: Link) async -> (serial: String?, life: Int?, sensor: WearerSensor?)? {
        guard
            let (status, body) = try? await http.get(
                JugglucoApi.sensorURL(link.base), headers: link.headers, timeout: 10),
            status == 200, link.gen == generation
        else { return nil }
        // a sensor started while this Mac was connected is the same person's
        await learn(JugglucoApi.sensors(body), of: link.who)
        let entry = JugglucoApi.named(body, now: clock.now).first
        return (entry?.serial ?? JugglucoApi.sensors(body).first, entry?.life, JugglucoApi.sensor(body))
    }

    /// The life of the sensor whose readings count (best effort: an older Juggluco or a failed request keeps the last one
    /// known; the readings go on either way, and it is asked again while another sensor read last).
    private func readSensor(_ link: Link) async {
        guard let last = await lastSensor(link), link.gen == generation else { return }
        if let serial = last.serial, let counts = tracker.counts, serial != counts { return }
        tracker.told = last.serial ?? tracker.counts
        guard let sensor = last.sensor, sensor != current.sensor else { return }
        var s = current
        s.sensor = sensor
        publish(s, gen: link.gen)
    }

    private func merge(_ readings: [Reading], into history: LanHistory, gen: Int) async throws {
        guard !readings.isEmpty else { return }
        try await history.readings.merge(readings)
        await refreshReadings(history, gen: gen)
    }

    private func refreshReadings(_ history: LanHistory, gen: Int) async {
        let day = (try? await history.readings.load(since: clock.now.addingTimeInterval(-86_400))) ?? []
        guard gen == generation, day != current.readings else { return }
        var s = current
        s.readings = day
        publish(s, gen: gen)
    }

    /// How many minutes of history to ask for: everything since the newest stored reading (a night asleep, days away),
    /// at least `againCount`, at most `gapCount` (a sensor's life); `firstCount` with nothing stored that recent.
    private func historyCount(_ history: LanHistory) async -> Int {
        let since = clock.now.addingTimeInterval(-Double(JugglucoApi.gapCount) * 60)
        guard let newest = (try? await history.readings.load(since: since))?.last else { return JugglucoApi.firstCount }
        let minutes = Int(clock.now.timeIntervalSince(newest.t) / 60) + 10
        return min(JugglucoApi.gapCount, max(JugglucoApi.againCount, minutes))
    }

    /// The first host on this Mac's networks whose status says Juggluco, or else one that refused for want of the
    /// right secret. Probed without the secret first; a secret set in Sukrara goes only to the hosts that refused.
    /// `denied`: macOS refused the local network to the probes (nothing found).
    private func find(secret: String, skipping: Set<URL> = []) async -> (hit: URL?, locked: URL?, denied: Bool) {
        let hosts = LanInterface.hosts(interfaces()).compactMap { JugglucoApi.base($0) }.filter {
            !skipping.contains($0)
        }
        Self.log.info("sweeping \(hosts.count) hosts")
        let (hit, locked, denied) = await probe(hosts, headers: [:])
        if let hit { return (hit, nil, false) }
        guard !secret.isEmpty, !locked.isEmpty else { return (nil, locked.first, denied) }
        let asked = locked.filter { !headers(secret, to: $0).isEmpty }
        guard !asked.isEmpty else { return (nil, locked.first, false) }
        let carried = JugglucoApi.headers(secret: secret)
        let retried = await probe(asked, headers: carried)
        for base in retried.locked { refused(carried, at: base) }
        return (retried.hit, retried.locked.first ?? locked.first, false)
    }

    /// One probe's answer: the status code, or nil (nothing answered there, or not Juggluco); `denied` = macOS
    /// refused the local network.
    private typealias Probe = (base: URL, status: Int?, denied: Bool)

    private func probe(_ bases: [URL], headers: [String: String]) async -> (hit: URL?, locked: [URL], denied: Bool) {
        let http = self.http
        return await withTaskGroup(of: Probe.self) { group in
            var next = 0
            var locked: [URL] = []
            var denied = false
            func add() {
                guard next < bases.count else { return }
                let base = bases[next]
                next += 1
                group.addTask {
                    do {
                        let (status, body) = try await http.get(
                            JugglucoApi.statusURL(base), headers: headers, timeout: 1.5)
                        return (base, status == 200 && !JugglucoApi.isJuggluco(status: body) ? nil : status, false)
                    } catch {
                        return (base, nil, JugglucoApi.isLocalNetworkDenied(error))
                    }
                }
            }
            for _ in 0..<Self.sweepWidth { add() }
            while let probe = await group.next() {
                if probe.status == 200 {
                    group.cancelAll()
                    return (probe.base, [], false)
                }
                if probe.status == 401 || probe.status == 403 { locked.append(probe.base) }
                denied = denied || probe.denied
                if Task.isCancelled { break }
                add()
            }
            return (nil, locked, denied)
        }
    }

    /// "192.168.1.23" or "192.168.1.23:17580" → its base URL, or nil (not a private IPv4 address, bad port).
    static func base(_ typed: String) -> URL? {
        let parts = typed.split(separator: ":", omittingEmptySubsequences: false)
        guard parts.count <= 2, let address = LanAddress(String(parts[0])) else { return nil }
        let port = parts.count == 2 ? Int(parts[1]) : JugglucoApi.port
        guard let port, (1...65535).contains(port) else { return nil }
        return JugglucoApi.base(address, port: port)
    }

    static func hostText(_ base: URL) -> String {
        let host = base.host() ?? ""
        return base.port == JugglucoApi.port ? host : "\(host):\(base.port ?? JugglucoApi.port)"
    }

    static func check(_ status: Int) throws {
        if status == 401 || status == 403 { throw JugglucoError.unauthorized }
        if status != 200 { throw JugglucoError.status(status) }
    }
}

/// `LanHTTP` over URLSession (ephemeral: no cookies, cache or credentials kept). Plain http to home-network addresses
/// only (callers build every URL with `JugglucoApi.base`).
public final class URLSessionLanHTTP: LanHTTP {
    private let session: URLSession
    private let stream: URLSession

    public init() {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.waitsForConnectivity = false
        // unencrypted: never into a phone company's network
        cfg.allowsCellularAccess = false
        // as every other client here: only addresses that were checked are asked
        session = URLSession(configuration: cfg, delegate: NoRedirects(), delegateQueue: nil)
        let live = URLSessionConfiguration.ephemeral
        live.allowsCellularAccess = false
        live.timeoutIntervalForRequest = 60  // Juggluco sends a heartbeat every 20 s
        live.timeoutIntervalForResource = .infinity
        stream = URLSession(configuration: live, delegate: NoRedirects(), delegateQueue: nil)
    }

    deinit {
        session.invalidateAndCancel()
        stream.invalidateAndCancel()
    }

    public func get(_ url: URL, headers: [String: String], timeout: TimeInterval) async throws -> (
        status: Int, body: Data
    ) {
        var request = URLRequest(url: url, timeoutInterval: timeout)
        for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
        do {
            let (data, response) = try await session.data(for: request)
            return ((response as? HTTPURLResponse)?.statusCode ?? 0, data)
        } catch let error where JugglucoApi.isLocalNetworkDenied(error) {
            throw JugglucoError.localNetworkDenied
        }
    }

    public func lines(_ url: URL, headers: [String: String]) async throws -> (
        status: Int, lines: AsyncThrowingStream<String, any Error>
    ) {
        var request = URLRequest(url: url)
        request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
        for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
        let bytes: URLSession.AsyncBytes
        let response: URLResponse
        do {
            (bytes, response) = try await stream.bytes(for: request)
        } catch let error where JugglucoApi.isLocalNetworkDenied(error) {
            throw JugglucoError.localNetworkDenied
        }
        let lines = AsyncThrowingStream<String, any Error> { continuation in
            let task = Task {
                do {
                    for try await line in bytes.lines { continuation.yield(line) }
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
        return ((response as? HTTPURLResponse)?.statusCode ?? 0, lines)
    }
}
