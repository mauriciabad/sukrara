// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// Whom the LibreLinkUp source reads (schema `source.libreLinkUpPatient`), set while it is the person's source.
public struct LibreLinkUpConfig: Sendable, Equatable {
    public var patient: String

    public init(patient: String) { self.patient = patient }
}

/// The answer of Connect's *Sign In* (or of *Try Again*).
public enum LluConnectResult: Equatable, Sendable {
    /// Signed in: the people the account follows; the one to read (nil = several: pick one).
    case connected(people: [LluPerson], picked: String?)
    case badCredentials
    /// New terms to accept in LibreLinkUp first.
    case terms
    case rateLimited
    /// Signed in, but no one shares with this account yet.
    case noOne
    case unreachable
    case offline
    /// LibreLinkUp refuses this client: Abbott changed it.
    case stopped
    /// LibreView is down for maintenance in the account's region (HTTP 911): nothing to fix, it comes back by itself.
    case maintenance
}

/// What the app sees of the LibreLinkUp source (one value, replaced on every change).
public struct LibreLinkUpSnapshot: Sendable, Equatable {
    /// The saved account's email ("" = no account).
    public var email: String
    /// An account is saved but can't sign in by itself (its password was refused, or what is saved is damaged).
    public var signInAgain: Bool
    /// The people the account follows (the last connections answer).
    public var people: [LluPerson]
    /// Whose readings and log this Mac holds, and their name as LibreLinkUp says it.
    public var patient: String
    public var name: String
    /// The first name alone, for what is said aloud: never a surname. nil = not known yet.
    public var firstName: String?
    /// It reads now (a person picked and LibreLinkUp the source).
    public var running: Bool
    /// The last call's outcome (nil = nothing asked yet, or off).
    public var outcome: SourceHealth.Outcome?
    /// This Mac had a network at the last call.
    public var online: Bool
    /// The last 24 hours of its readings, oldest first (live readings, and the graph's points in their gaps).
    public var readings: [Reading]
    /// LibreLinkUp answered at least once since it was switched on: from then on its readings are the card's. *No data* counts
    /// from before that, from the moment the source is set up (`AppModel.countNoData`).
    public var monitoring: Bool
    /// This Mac's treatment log (live entries, oldest first).
    public var treatments: [Treatment]
    /// Those of the log that were deleted. Only this says it, never that one isn't in `treatments` any more.
    public var deleted: [Treatment] = []
    /// When LibreLinkUp last answered.
    public var lastAnswer: Date?
    /// The sensor LibreLinkUp says is running (nil = its life is unknown).
    public var sensor: LluSensor?
    /// Which app uploads the glucose, as the last answer of this run that said it (`LluGraph.deviceType`). Never kept: an app that was
    /// changed meanwhile must not be taken for the one before (the iPhone's LibreView upload).
    public var deviceType: Int?
    /// LibreView's maintenance windows for the account's region, from Abbott's status page (the last good answer;
    /// empty = none known).
    public var windows: [MaintenanceWindow]
    /// The Keychain won't give the account now (locked, access denied): not a refused password. It is read again by itself
    /// and on Try Again.
    public var keychainUnreadable = false
    /// It won't because the person said no when macOS asked: only they (Try Again) or the next start ask again.
    public var keychainRefused = false
    /// Someone is picked to be read, and their account is no longer in the Keychain or is damaged: sign in again.
    public var accountLost = false
    /// How far this Mac's clock is behind, while that is why the newest reading is dropped (`SourceClock`); nil = it isn't.
    public var clockBehind: TimeInterval?

    public init(
        email: String = "", signInAgain: Bool = false, people: [LluPerson] = [], patient: String = "",
        name: String = "", running: Bool = false, outcome: SourceHealth.Outcome? = nil, online: Bool = true,
        readings: [Reading] = [], monitoring: Bool = false, treatments: [Treatment] = [], lastAnswer: Date? = nil,
        sensor: LluSensor? = nil, windows: [MaintenanceWindow] = []
    ) {
        self.email = email
        self.signInAgain = signInAgain
        self.people = people
        self.patient = patient
        self.name = name
        self.running = running
        self.outcome = outcome
        self.online = online
        self.readings = readings
        self.monitoring = monitoring
        self.treatments = treatments
        self.lastAnswer = lastAnswer
        self.sensor = sensor
        self.windows = windows
    }

    public static let off = LibreLinkUpSnapshot()

    /// While LibreView is down for maintenance (health `maintenance`): the end Abbott's status page gives, nil = none
    /// known (contracts/sources/librelinkup/status.json `until`).
    public func maintenanceUntil(at now: Date) -> Date? {
        health(at: now) == .maintenance ? LibreViewStatus.until(windows, now: now) : nil
    }

    /// The next maintenance window that hasn't begun (the warn-ahead), nil = none listed.
    public func upcoming(at now: Date) -> MaintenanceWindow? { LibreViewStatus.upcoming(windows, now: now) }

    /// The person picked no longer shares with the account, others still do (pick again, not "no one shares").
    public var pickedGone: Bool { !patient.isEmpty && !people.isEmpty && !people.contains { $0.id == patient } }

    /// An answer since it was switched on had a reading or a sensor in it: from then on the sensor known is now's, not one
    /// kept from the last time this source was read (#353). An answer with neither says nothing about the sensor.
    public var heard = false

    /// The state the person sees at `now` (contracts/sources/health.json); a password refused says so first.
    public func health(at now: Date) -> SourceHealth.State {
        if signInAgain { return .signedOut }
        return SourceHealth.state(
            outcome: outcome, online: online, newestAge: readings.last.map { now.timeIntervalSince($0.t) },
            warmingUp: SourceHealth.warming(sensor?.sensor, latest: readings.last?.t, now: now))
    }
}

/// The LibreLinkUp source as the app sees it (`LibreLinkUpSource`; tests use it over a fake `LibreLinkUpHTTP`).
public protocol LibreLinkUpSourcing: HistoryKeeping {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<LibreLinkUpSnapshot>
    /// Switches it on with `config`, or off (nil). The same config again changes nothing. Another person: their own
    /// history is opened, the one before's stays in its folder (`KeptHistory`).
    func set(_ config: LibreLinkUpConfig?) async
    /// Signs in (Connect): saved only when LibreLinkUp accepts it; whom the account follows, and whom to read (the
    /// only connection, the account's own included; several: the person picks).
    func connect(email: String, password: String) async -> LluConnectResult
    /// *Try Again* after no one shared or new terms: whom the saved account follows, the pick kept while shared.
    func recheck(saved: String?) async -> LluConnectResult
    /// Forgets the account (the readings and the log stay; while another source is read they are kept apart).
    func signOut() async
    /// Try Again (`byPerson`), or the network or the Mac came back: ask now instead of after the wait. A Keychain the
    /// person refused is asked again only by them.
    func retry(byPerson: Bool) async
    /// Whether this Mac has a network (the path monitor).
    func network(online: Bool) async
    /// This Mac's clock was changed: a source that found it behind looks again, and asks at once when it is right.
    func timeChanged() async
    /// Its stored readings since `since`, oldest first (all kept).
    func readings(since: Date) async -> [Reading]
    /// An entry this Mac adds, changes or deletes (a tombstone); false = not taken (off).
    func write(_ treatment: Treatment) async -> Bool
}

extension LibreLinkUpSourcing {
    /// Try Again.
    public func retry() async { await retry(byPerson: true) }
}

/// Reads LibreLinkUp (docs/44 step 2, contracts/sources/librelinkup; Android `LibreLinkUpSource`): the person the
/// account follows, their live reading each minute (its arrow as the sensor's rate) and the graph's 5-minute points of
/// the last 12 hours, which only fill gaps (`LibreLinkUp.merge`); whom the account follows every 30 minutes; the
/// sensor's serial and start as its life. The account (email, password, token, region) lives only in the Keychain
/// (`source.libreLinkUpSecret`); the token is reused until 5 minutes before it expires (each login counts towards
/// LibreLinkUp's lockout), a token refused early signs in again once, a refused password is never retried by itself,
/// new terms are never accepted for the person. Each person's readings (live and graph apart, all kept) and this Mac's
/// treatment log for them live in their own folder under `kept` (`Histories`). HTTPS only, redirects never
/// followed; nothing is ever uploaded.
public actor LibreLinkUpSource: LibreLinkUpSourcing {
    private let http: any LibreLinkUpHTTP
    /// Abbott's status page (nil = never asked: tests, offline runs).
    private let status: (any LibreLinkUpHTTP)?
    /// When the status page was last asked (nil = not yet).
    private var statusAsked: Date?
    /// The histories opened in this run, by patient id, and the one read now.
    private var histories = Histories<LibreLinkUpState>()
    /// Where every person's folder is (`SukraraPaths.kept`).
    private let kept: URL
    /// Whom it reads and whom the account follows, for the next start.
    private let accountFile: JSONFileStore<Reads>
    private var reads = Reads()

    struct Reads: Codable, Sendable, Equatable {
        /// Whose history was read last ("" = nobody's).
        var patient = ""
        /// The people the account followed at the last connections answer (a pick that's gone lists them).
        var people: [LluPerson] = []
    }

    private let secrets: any SecretStoring
    private let clock: any TimeSource
    private let sleep: @Sendable (Double) async throws -> Void
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "librelinkup")
    /// A gap after which the whole graph is read again.
    static let gap: TimeInterval = 300
    /// Each call keeps a little before the newest reading known (a late graph point).
    static let overlap: TimeInterval = 1200
    /// A reading stamped a little ahead (this Mac's clock behind) still counts.
    static let ahead = SourceClock.tolerance

    private var config: LibreLinkUpConfig?
    private var task: Task<Void, Never>?
    private var current = LibreLinkUpSnapshot.off
    private var subscribers: [UUID: AsyncStream<LibreLinkUpSnapshot>.Continuation] = [:]
    /// Bumped by every config change, sign-in, sign-out and Try Again: a run of an older generation publishes nothing.
    private var generation = 0
    private var online = true
    /// The reading of what the last run left (`load`): one, that every call waits for.
    private var loading: Task<Void, Never>?
    /// When whom the account follows was last read (nil = not yet in this run).
    private var peopleChecked: Date?
    /// The version header sent; raised by a 403 that names a minimum (kept with the account, poll.json `versions`).
    private var version = LibreLinkUp.version
    /// LibreLinkUp asked to wait (429): nothing calls it before then, whatever asks (the network back, Try Again,
    /// another person picked: each call may lengthen the lockout); a sign-in the person makes ends it.
    private var holdUntil: Date?
    private var item = Item.unread
    /// How far ahead of this Mac's clock the service's was at the last answer (`NightscoutApi.ahead`), and when that put
    /// this Mac's clock behind.
    private var serviceAhead: TimeInterval?
    private var clockSeen: SourceClock.Seen?

    private var holding: Bool { holdUntil.map { clock.now < $0 } ?? false }

    /// Asked to wait `wait` (nil = no time given: the contract's minimum).
    private func hold(_ wait: TimeInterval?) {
        holdUntil = clock.now.addingTimeInterval(LluPoll.wait(failures: 1, rateLimited: wait ?? 0) ?? 0)
    }

    public init(
        http: any LibreLinkUpHTTP, directory: URL, kept: URL, secrets: any SecretStoring,
        clock: any TimeSource = SystemClock(),
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
        status: (any LibreLinkUpHTTP)? = nil
    ) {
        self.http = http
        self.status = status
        self.accountFile = JSONFileStore(
            url: directory.appending(path: "reads.json", directoryHint: .notDirectory), clock: clock)
        self.secrets = secrets
        self.kept = kept
        self.clock = clock
        self.sleep = sleep
    }

    /// The source with its own file under `directory` (`reads.json`), every person's folder under `kept`.
    public static func files(
        directory: URL, kept: URL, secrets: any SecretStoring, http: any LibreLinkUpHTTP = URLSessionLibreLinkUpHTTP(),
        status: (any LibreLinkUpHTTP)? = URLSessionLibreLinkUpHTTP()
    ) -> LibreLinkUpSource {
        LibreLinkUpSource(http: http, directory: directory, kept: kept, secrets: secrets, status: status)
    }

    public func snapshots() async -> AsyncStream<LibreLinkUpSnapshot> {
        await load()
        let (stream, continuation) = AsyncStream.makeStream(
            of: LibreLinkUpSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        subscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        continuation.yield(current)
        return stream
    }

    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }

    public func set(_ config: LibreLinkUpConfig?) async {
        await load()
        guard config != self.config else { return }
        self.config = config
        stop()
        guard let config, !config.patient.isEmpty else {
            self.config = nil
            var s = current
            s.running = false
            s.outcome = nil
            s.monitoring = false
            s.clockBehind = nil
            s.accountLost = false
            publish(s)
            return
        }
        peopleChecked = nil
        // `restart`: the network may have come back while the history opened, and started a loop of its own
        if await open(config) { restart() }
    }

    public func connect(email: String, password: String) async -> LluConnectResult {
        stop()
        // a sign-in the person makes ends a wait LibreLinkUp asked for
        holdUntil = nil
        // the account's region may be another: its windows are asked again
        statusAsked = nil
        let email = email.trimmingCharacters(in: .whitespacesAndNewlines)
        let saved = try? account()
        let same = saved?.email.caseInsensitiveCompare(email) == .orderedSame
        let region = same ? saved?.region : nil
        // the same account signing in again (Sign In Again) keeps the person it reads while they still share
        let held = same && !current.patient.isEmpty ? current.patient : nil
        let result: LluConnectResult
        switch await signIn(email: email, password: password, region: region, gen: generation) {
        case .ready(let s): result = await pick(s, saved: held)
        case let other: result = Self.result(other)
        }
        publishAccount()
        resume(after: result)
        return result
    }

    public func recheck(saved: String?) async -> LluConnectResult {
        // asked to wait: not even Try Again calls before then
        if holding { return .rateLimited }
        readAgain(byPerson: true)
        stop()
        let result: LluConnectResult
        switch await session(gen: generation) {
        case .ready(let s): result = await pick(s, saved: saved)
        case let other: result = Self.result(other)
        }
        publishAccount()
        resume(after: result)
        return result
    }

    /// The loop again after a sign-in or Try Again, which already read whom the account follows: the graph at once
    /// only when the same person is read on (another person picked starts through `set`, so one graph call either
    /// way), else after the wait the answer calls for.
    private func resume(after result: LluConnectResult) {
        let outcome: SourceHealth.Outcome? =
            switch result {
            case .connected(_, let picked): picked != nil && picked == config?.patient ? nil : .ok
            case .badCredentials: .refused
            case .terms: .terms
            case .rateLimited: .rateLimited
            case .noOne: .notShared
            case .unreachable: .server
            case .offline: .network
            case .stopped: .retired
            case .maintenance: .maintenance
            }
        restart(after: outcome.flatMap { LluPoll.next(outcome: $0, failures: 1) } ?? 0)
    }

    public func signOut() async {
        await load()
        let running = config != nil
        stop()
        try? secrets.delete(account: MacSettings.libreLinkUpSecretAccount)
        item = .read(nil)
        version = LibreLinkUp.version
        peopleChecked = nil
        reads.people = []
        if !running {
            // signed out while another source is read (*Also saved on this Mac*): the person's history is listed there with
            // its *Delete*
            leave()
            histories.readNobody()
            reads.patient = ""
            var snap = current
            snap.patient = ""
            (snap.name, snap.firstName) = ("", nil)
            snap.treatments = []
            snap.deleted = []
            snap.sensor = nil
            snap.readings = []
            current = snap
        }
        // the person's own word: what the file had doesn't come back, if it couldn't be read until now
        await accountFile.remove()
        await saveReads()
        // off until a new sign-in picks whom to read (the app clears the pick too)
        config = nil
        var snap = current
        snap.people = []
        snap.running = false
        snap.outcome = nil
        snap.monitoring = false
        snap.windows = []
        statusAsked = nil
        publish(snap)
        publishAccount()
    }

    public func retry(byPerson: Bool) async {
        // asked to wait: the loop asks by itself when the time LibreLinkUp gave is up
        guard !holding else { return }
        readAgain(byPerson: byPerson)
        restart()
    }

    public func network(online: Bool) async {
        let back = online && !self.online
        self.online = online
        guard config != nil else { return }
        if current.online != online {
            var s = current
            s.online = online
            publish(s)
        }
        if back && !holding { await retry(byPerson: false) }
    }

    public func timeChanged() async {
        guard current.clockBehind != nil, let clockSeen else { return }
        var s = current
        s.clockBehind = clockSeen.left(now: clock.now, monotonic: clock.monotonic)
        guard s.clockBehind != current.clockBehind else { return }
        publish(s)
        // right again: the readings dropped meanwhile come now
        if s.clockBehind == nil { await retry(byPerson: false) }
    }

    public func readings(since: Date) async -> [Reading] {
        await Self.readings(histories.current, since: since)
    }

    private static func readings(_ history: OpenHistory<LibreLinkUpState>?, since: Date) async -> [Reading] {
        guard let history else { return [] }
        let live = (try? await history.readings.load(since: since)) ?? []
        let graph = (try? await history.graph.load(since: since)) ?? []
        return LibreLinkUp.merge(live: live, graph: graph)
    }

    public func deleted(_ id: String) async {
        let keys = histories.keys(of: id, .libreLinkUp)
        guard !keys.isEmpty else { return }
        let read = config != nil && keys.contains(histories.key)
        if read { stop() }
        for key in keys {
            histories.setLog(LibreLinkUpState(patient: key), of: key)
            await histories[key]?.empty()
        }
        // what a round still wrote after the app took the folder
        KeptHistory.delete(id, in: kept)
        // the person read is read on, into a new one
        guard read, let config, await open(config) else { return }
        restart()
    }

    public func write(_ treatment: Treatment) async -> Bool {
        // only into the log of whoever is read (another person's may still be opening)
        guard let patient = config?.patient, histories.key == patient, let history = histories.current else {
            return false
        }
        var s = history.log
        if let have = s.entries[treatment.id], have.u >= treatment.u { return true }
        var t = treatment
        t.o = .here
        let before = s.entries[t.id]
        s.entries[t.id] = t
        // in memory first: another write meanwhile goes on from this one
        histories.setLog(s, of: patient)
        do { try await history.file.save(s) } catch {
            // an entry this Mac couldn't store isn't in the log: the windows say so instead of showing it
            if var now = histories[patient]?.log {
                now.entries[t.id] = before
                histories.setLog(now, of: patient)
            }
            return false
        }
        guard histories.key == patient else { return true }
        var snap = current
        snap.treatments = s.live
        snap.deleted = s.deleted
        publish(snap)
        return true
    }

    // MARK: - the loop

    private func stop() {
        task?.cancel()
        task = nil
        generation += 1
    }

    private func restart(after delay: TimeInterval = 0) {
        stop()
        if let config { start(config, after: delay) }
    }

    /// The loop for `config`, its first call after `delay` and never before a wait LibreLinkUp asked for.
    private func start(_ config: LibreLinkUpConfig, after delay: TimeInterval = 0) {
        let gen = generation
        let first = max(delay, holdUntil.map { $0.timeIntervalSince(clock.now) } ?? 0)
        task = Task { [weak self] in await self?.run(config, gen: gen, after: first) }
    }

    /// Whom it read last, whom the account follows and the account, read once.
    private func load() async {
        if loading == nil { loading = Task { await self.readBack() } }
        await loading?.value
    }

    private func readBack() async {
        reads = await accountFile.load() ?? Reads()
        var snap = current
        snap.people = reads.people
        if !reads.patient.isEmpty {
            let history = await opened(reads.patient)
            histories.read(reads.patient, history)
            snap.patient = reads.patient
            (snap.name, snap.firstName) = (history.log.name, history.log.firstName)
            snap.treatments = history.log.live
            snap.deleted = history.log.deleted
            snap.sensor = history.log.sensor
        }
        current = snap
        publishAccount()
    }

    /// `config`'s person's own history from now on; false = another person or a sign-out came meanwhile.
    private func open(_ config: LibreLinkUpConfig) async -> Bool {
        let patient = config.patient
        let history = await opened(patient)
        guard self.config == config else { return false }
        if histories.key != patient { leave() }
        histories.read(patient, history)
        KeptHistory.reading(KeptHistory.id(.libreLinkUp, patient), in: kept)
        if var log = histories[patient]?.log, log.name.isEmpty,
            let name = reads.people.first(where: { $0.id == patient })?.name
        {
            log.name = name
            histories.setLog(log, of: patient)
        }
        if reads.patient != patient {
            reads.patient = patient
            await saveReads()
        }
        let day = await Self.readings(histories[patient], since: clock.now.addingTimeInterval(-86_400))
        guard self.config == config, let log = histories[patient]?.log else { return false }
        var snap = current
        snap.patient = patient
        (snap.name, snap.firstName) = (log.name, log.firstName)
        snap.people = reads.people
        snap.sensor = log.sensor
        snap.treatments = log.live
        snap.deleted = log.deleted
        snap.running = true
        // asked to wait: it still is (no call before then), not "connecting"
        snap.outcome = holding ? .rateLimited : nil
        snap.monitoring = false
        snap.heard = false
        snap.deviceType = nil
        snap.clockBehind = nil
        snap.online = online
        snap.readings = day
        publish(snap)
        return true
    }

    /// `patient`'s history: open already in this run, else its folder's.
    private func opened(_ patient: String) async -> OpenHistory<LibreLinkUpState> {
        if let history = histories[patient] { return history }
        return await .open(
            KeptHistory.id(.libreLinkUp, patient), new: LibreLinkUpState(patient: patient), in: kept, clock: clock)
    }

    /// Whom it reads, or the log of `patient`'s history, couldn't be read when it was opened: once it can be, it and the one of since
    /// are one.
    private func lookAgain(_ patient: String) async {
        if let was = await accountFile.back() {
            reads = .joined(was, reads)
            await accountFile.taken()
        }
        guard let file = histories[patient]?.file, let kept = await file.back() else { return }
        histories.join(kept, of: patient)
        await file.taken()
        guard histories.key == patient, let log = histories[patient]?.log else { return }
        var snap = current
        snap.treatments = log.live
        snap.deleted = log.deleted
        publish(snap)
    }

    /// Whoever was read stays in their folder, listed from now on.
    private func leave() {
        guard let log = histories.current?.log else { return }
        KeptHistory.left(
            KeptHistory.Info(
                id: KeptHistory.id(.libreLinkUp, histories.key), name: log.name.isEmpty ? nil : log.name,
                keptAt: Int(clock.now.timeIntervalSince1970)),
            logged: log.holds, in: kept)
    }

    /// Best effort: whom it reads comes with `set` again, whom the account follows with the next answer.
    private func saveReads() async { try? await accountFile.save(reads) }

    private func run(_ config: LibreLinkUpConfig, gen: Int, after first: TimeInterval) async {
        if first > 0 {
            do { try await sleep(first) } catch { return }
        }
        var failures = 0
        var unread = 0
        // the newest live reading of this run and the calls' timing to the next one (poll.json `timed`)
        var newest: Date?
        var timing = LluPoll.Timing()
        while !Task.isCancelled && gen == generation {
            let before = current.outcome
            let c = await cycle(config.patient, gen: gen)
            guard !Task.isCancelled, gen == generation else { return }
            if c.keychain {
                // nothing was asked of LibreLinkUp: the Keychain again, as for the follower key; not after a refusal
                publishAccount()
                guard !current.keychainRefused else { return }
                do { try await sleep(FollowerRuntime.keychainBackoff.delay(attempt: unread, jitter: 1)) } catch {
                    return
                }
                unread += 1
                readAgain()
                continue
            }
            unread = 0
            failures = c.outcome == .ok ? 0 : failures + 1
            if let outcome = c.outcome, outcome != .ok {
                Self.log.info("librelinkup: \(outcome.rawValue, privacy: .public)")
                var s = current
                s.outcome = outcome
                s.online = online
                publish(s)
            }
            publishAccount()
            // LibreView's maintenance windows: at once on entering one (for its end), then now and then
            let maintenance = c.outcome == .maintenance
            await askStatus(now: before != .maintenance && maintenance, maintenance: maintenance)
            guard !Task.isCancelled, gen == generation else { return }
            let now = clock.now
            if c.outcome == .ok {
                // the margin follows how soon LibreLinkUp has the readings
                timing = LluPoll.timing(timing, now: now, before: newest, found: c.live)
                if let found = c.live, found > newest ?? .distantPast { newest = found }
            }
            let wait = LluPoll.next(
                outcome: c.outcome, failures: failures, retryAfter: c.retryAfter, now: now, newest: newest,
                margin: timing.margin, until: LibreViewStatus.until(current.windows, now: now))
            // asked to wait: nothing calls LibreLinkUp before then (each call may lengthen the lockout)
            holdUntil = c.outcome == .rateLimited ? wait.map { clock.now.addingTimeInterval($0) } : nil
            // nil: only the person acts (a refused password: Sign In Again; retries lock the account)
            guard let wait else { return }
            do { try await sleep(wait) } catch { return }
        }
    }

    /// Abbott's status page for the account's region (contracts/sources/librelinkup/status.json): `now` at once (a
    /// maintenance just began), else every `maintenanceEvery` while in one, every `every` otherwise. GET only, no
    /// account, no cookies, redirects never followed; a failure or an answer that isn't the page's keeps what was known
    /// and says nothing.
    private func askStatus(now: Bool, maintenance: Bool) async {
        guard let status else { return }
        let at = clock.now
        let every = maintenance ? LibreViewStatus.maintenanceEvery : LibreViewStatus.every
        if !now, let asked = statusAsked, at.timeIntervalSince(asked) < every { return }
        statusAsked = at
        guard let region = (try? account())?.region else { return }
        var r = URLRequest(
            url: LibreViewStatus.url, cachePolicy: .reloadIgnoringLocalCacheData,
            timeoutInterval: LibreViewStatus.timeout)
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let a = try? await status.send(r), a.status == 200,
            let o = (try? JSONSerialization.jsonObject(with: a.body)) as? [String: Any],
            o["scheduled_maintenances"] is [Any]
        else { return }
        let windows = LibreViewStatus.windows(o, region: region)
        guard windows != current.windows else { return }
        var snap = current
        snap.windows = windows
        publish(snap)
    }

    struct Cycle {
        var outcome: SourceHealth.Outcome?
        var retryAfter: TimeInterval?
        /// The live reading in the answer (nil = none): the calls are timed to the next one.
        var live: Date?
        /// The account can't be read from the Keychain now: LibreLinkUp wasn't asked.
        var keychain = false
    }

    static func outcome(_ o: LluCallOutcome) -> SourceHealth.Outcome {
        switch o {
        case .ok: .ok
        case .expired: .refused  // a second refusal right after a new sign-in
        case .rateLimited: .rateLimited
        case .terms: .terms
        case .version, .retired: .retired
        case .server: .server
        case .network: .network
        case .maintenance: .maintenance
        }
    }

    /// One round: the session, whom the account follows (now and then), then the graph.
    private func cycle(_ patient: String, gen: Int) async -> Cycle {
        await lookAgain(patient)
        let first = await session(gen: gen)
        guard case .ready(var ready) = first else { return Self.failed(first) }
        let now = clock.now
        let checked = peopleChecked.map { now.timeIntervalSince($0) < LluPoll.connectionsEvery } ?? false
        if !checked {
            let (end, again) = await shared(patient, ready, gen: gen, now: now)
            if let end { return end }
            ready = again
        }
        let (r, again) = await call(LibreLinkUp.graphPath(patient), ready, gen: gen)
        guard r.outcome == .ok, let body = r.body else {
            // LibreLinkUp refuses this person's graph: they may have stopped sharing (Pick Again), said now, not in an
            // hour as "stopped"
            if r.outcome == .retired, checked, let end = await shared(patient, again, gen: gen, now: now).0 {
                return end
            }
            return Cycle(outcome: Self.outcome(r.outcome), retryAfter: r.retryAfter)
        }
        // each answer goes into the history of the person it was asked for
        guard gen == generation, let history = histories[patient] else { return Cycle(outcome: nil) }
        guard let g = LibreLinkUp.graph(body) else { return Cycle(outcome: .server) }
        let known = current.readings.last?.t
        // the whole 12 hours at the first call and after a gap, else only what's new (old graph points don't change)
        let from = known.flatMap { now.timeIntervalSince($0) > Self.gap ? nil : $0.addingTimeInterval(-Self.overlap) }
        let batch = g.readings.filter { p in
            p.reading.t > (from ?? .distantPast) && p.reading.t <= now.addingTimeInterval(Self.ahead)
        }
        let liveBatch = batch.filter(\.live).map { GlucoseRange.normalised($0.reading) }
        let graphBatch = batch.filter { !$0.live }.map { GlucoseRange.normalised($0.reading) }
        if !liveBatch.isEmpty { try? await history.readings.merge(liveBatch) }
        if !graphBatch.isEmpty { try? await history.graph.merge(graphBatch) }
        // the log as it is now, with no wait before it is set: a treatment written meanwhile stays
        guard gen == generation, var s = histories[patient]?.log else { return Cycle(outcome: nil) }
        if !g.name.isEmpty { (s.name, s.firstName) = (g.name, g.firstName) }
        if let sensor = g.sensor { s.sensor = sensor }
        histories.setLog(s, of: patient)
        try? await history.file.save(s)
        let day = await Self.readings(history, since: now.addingTimeInterval(-86_400))
        guard gen == generation else { return Cycle(outcome: nil) }
        var snap = current
        snap.readings = day
        (snap.name, snap.firstName) = (s.name, s.firstName)
        snap.sensor = s.sensor
        snap.deviceType = g.deviceType ?? snap.deviceType
        snap.outcome = .ok
        snap.online = true
        online = true
        snap.monitoring = true
        snap.heard = snap.heard || g.sensor != nil || !g.readings.isEmpty
        snap.lastAnswer = now
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        snap.accountLost = false
        snap.clockBehind = clockBehind(newest: g.readings.map(\.reading.t).max())
        publish(snap)
        return Cycle(outcome: .ok, live: g.readings.filter(\.live).map(\.reading.t).max())
    }

    /// Whether this Mac's clock is behind, from the newest date in an answer and the service's own time.
    private func clockBehind(newest: Date?) -> TimeInterval? {
        let now = clock.now
        let behind = SourceClock.behind(ahead: serviceAhead, newest: newest, now: now)
        clockSeen = behind.map { SourceClock.Seen(behind: $0, now: now, monotonic: clock.monotonic) }
        return behind
    }

    /// Whom the account follows, read again: nil while `patient` is still shared, else the round's end (not shared, or
    /// the call's failure); the session the call ended with.
    private func shared(_ patient: String, _ ready: Ready, gen: Int, now: Date) async -> (Cycle?, Ready) {
        let (r, ready) = await call(LibreLinkUp.connectionsPath, ready, gen: gen)
        guard r.outcome == .ok, let body = r.body else {
            return (Cycle(outcome: Self.outcome(r.outcome), retryAfter: r.retryAfter), ready)
        }
        guard gen == generation else { return (Cycle(outcome: nil), ready) }
        guard let people = LibreLinkUp.people(body) else { return (Cycle(outcome: .server), ready) }
        peopleChecked = now
        reads.people = people
        await saveReads()
        if current.people != people {
            var snap = current
            snap.people = people
            publish(snap)
        }
        return (people.contains { $0.id == patient } ? nil : Cycle(outcome: .notShared), ready)
    }

    /// A session that isn't ready, as the health reads it.
    static func failed(_ s: Session) -> Cycle {
        switch s {
        case .ready: Cycle(outcome: .server)
        case .signedOut: Cycle(outcome: .refused)
        case .unreadable: Cycle(outcome: nil, keychain: true)
        case .terms: Cycle(outcome: .terms)
        case .rateLimited(let wait): Cycle(outcome: .rateLimited, retryAfter: wait)
        case .retired: Cycle(outcome: .retired)
        case .maintenance: Cycle(outcome: .maintenance)
        case .failed: Cycle(outcome: .network)
        }
    }

    static func result(_ s: Session) -> LluConnectResult {
        switch s {
        case .ready, .unreadable: .unreachable
        case .signedOut: .badCredentials
        case .terms: .terms
        case .rateLimited: .rateLimited
        case .retired: .stopped
        case .maintenance: .maintenance
        case .failed(let offline): offline ? .offline : .unreachable
        }
    }

    /// Whom the account follows after a sign-in, and whom to read (connections.json); a pick that's gone picks again.
    private func pick(_ session: Ready, saved: String?) async -> LluConnectResult {
        let (r, _) = await call(LibreLinkUp.connectionsPath, session, gen: generation)
        guard r.outcome == .ok, let body = r.body else {
            switch r.outcome {
            case .terms: return .terms
            case .rateLimited:
                hold(r.retryAfter)
                return .rateLimited
            case .expired: return .badCredentials
            case .retired, .version: return .stopped
            case .maintenance: return .maintenance
            case .network: return online ? .unreachable : .offline
            default: return .unreachable
            }
        }
        // LibreLinkUp answered: no longer asked to wait
        holdUntil = nil
        guard let people = LibreLinkUp.people(body) else { return .unreachable }
        var p = LibreLinkUp.pick(people, saved: saved)
        if p.state == .gone { p = LibreLinkUp.pick(people, saved: nil) }
        peopleChecked = clock.now
        reads.people = people
        await saveReads()
        var snap = current
        snap.people = people
        publish(snap)
        return p.state == .none ? .noOne : .connected(people: people, picked: p.pick)
    }

    // MARK: - the account

    /// The Keychain item (schema `source.libreLinkUpSecret`): never logged, never in the defaults.
    struct Account: Codable, CustomStringConvertible {
        var email: String
        /// nil: LibreLinkUp refused it; sign in again.
        var password: String?
        var accountId = ""
        var region: String?
        var token = ""
        var expires: TimeInterval = 0
        /// The version LibreLinkUp asked for, once raised.
        var version: String?

        var description: String { "Account(***)" }
    }

    struct Ready: Sendable {
        var accountId: String
        var token: String
        var region: String?
    }

    enum Session {
        case ready(Ready)
        /// No account saved, or the password was refused: sign in (again).
        case signedOut
        /// The Keychain won't give the account now: tried again.
        case unreadable
        case terms
        case rateLimited(TimeInterval?)
        case retired
        /// LibreView is down for maintenance (HTTP 911): the account is kept as it is.
        case maintenance
        /// No answer, or one Sukrara can't read (`offline`: this Mac has no network).
        case failed(offline: Bool)
    }

    /// The Keychain item as last read or written: read once (macOS may ask the person each time it is), and again only when
    /// it couldn't be (`readAgain`).
    private enum Item {
        case unread
        case read(Account?)
        case damaged
        case unreadable(refused: Bool)
    }

    private enum AccountError: Error {
        /// What is saved can't be decoded.
        case damaged
        /// The Keychain won't give it now (`refused`: the person said no).
        case unreadable(refused: Bool)
    }

    /// The saved account (nil = none); throws when the Keychain item can't be read.
    private func account() throws(AccountError) -> Account? {
        if case .unread = item { item = readItem() }
        switch item {
        case .read(let a): return a
        case .unread, .damaged: throw .damaged
        case .unreadable(let refused): throw .unreadable(refused: refused)
        }
    }

    private func readItem() -> Item {
        let data: Data?
        do { data = try secrets.read(account: MacSettings.libreLinkUpSecretAccount) } catch {
            return .unreadable(refused: KeychainError.isRefusal(error))
        }
        guard let data else { return .read(nil) }
        guard let a = try? JSONDecoder().decode(Account.self, from: data) else { return .damaged }
        // a version LibreLinkUp asked for, unless this build (or this run) already sends a newer one
        if let v = a.version, LibreLinkUp.newer(v, than: version) { version = v }
        return .read(a)
    }

    /// The next round reads an account the Keychain wouldn't give; one the person refused only when they ask.
    private func readAgain(byPerson: Bool = false) {
        guard case .unreadable(let refused) = item, byPerson || !refused else { return }
        item = .unread
    }

    private func save(_ a: Account) {
        item = .read(a)
        guard let data = try? JSONEncoder().encode(a) else { return }
        try? secrets.write(data, account: MacSettings.libreLinkUpSecretAccount)
    }

    /// The account's email and whether it can sign in by itself, into the snapshot.
    private func publishAccount() {
        var snap = current
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        do {
            let a = try account()
            snap.email = a?.email ?? ""
            snap.signInAgain = a != nil && a?.password == nil
            snap.accountLost = config != nil && a == nil
        } catch {
            switch error {
            case .damaged:
                snap.email = ""
                snap.signInAgain = true
                snap.accountLost = config != nil
            case .unreadable(let refused):
                // the account is there, only not readable now: never "the password was refused"
                snap.signInAgain = false
                snap.accountLost = false
                snap.keychainUnreadable = true
                snap.keychainRefused = refused
            }
        }
        if snap != current { publish(snap) }
    }

    /// A token that works now: the saved one, or (`signIn`) a new login with the saved password.
    private func session(gen: Int) async -> Session {
        let a: Account
        do {
            guard let saved = try account() else { return .signedOut }
            a = saved
        } catch {
            switch error {
            case .damaged: return .signedOut
            case .unreadable: return .unreadable
            }
        }
        let now = clock.now.timeIntervalSince1970
        if !a.token.isEmpty, !a.accountId.isEmpty, a.expires - LluPoll.renewBefore > now {
            return .ready(Ready(accountId: a.accountId, token: a.token, region: a.region))
        }
        guard let password = a.password else { return .signedOut }
        return await signIn(email: a.email, password: password, region: a.region, gen: gen)
    }

    /// The token stopped working before its time: the next session signs in again.
    private func expire() {
        guard var a = try? account() else { return }
        a.token = ""
        a.expires = 0
        save(a)
    }

    /// One sign-in: the region redirect followed, a version LibreLinkUp asks for sent once. Saved only when
    /// LibreLinkUp accepts it (and nothing newer happened meanwhile); a refusal of the saved account forgets its
    /// password (the email stays for the form).
    private func signIn(email: String, password: String, region start: String?, gen: Int) async -> Session {
        var region = start
        var raised = false
        for _ in 0..<3 {
            let answer: (status: Int, body: Data, headers: [String: String])
            do {
                answer = try await http.send(
                    LibreLinkUpApi.login(email: email, password: password, region: region, version: version))
            } catch {
                return .failed(offline: NightscoutApi.isOffline(error) || !online)
            }
            guard gen == generation else { return .failed(offline: false) }
            let login = LibreLinkUp.parseLogin(
                code: answer.status, body: answer.body,
                retryAfter: NightscoutApi.retryAfter(answer.headers, now: clock.now))
            switch login {
            case .account(let id, let token, let expires):
                save(
                    Account(
                        email: email, password: password, accountId: id, region: region, token: token,
                        expires: expires, version: version == LibreLinkUp.version ? nil : version))
                return .ready(Ready(accountId: id, token: token, region: region))
            case .redirect(let r): region = r
            case .version(let minimum):
                // asked once per sign-in; the same version refused again: Abbott changed more than the version
                if raised || minimum == version { return .retired }
                raised = true
                version = minimum
            case .badCredentials:
                // never retried by itself: retries lock the account
                if var saved = try? account(), saved.email == email {
                    saved.password = nil
                    saved.token = ""
                    saved.expires = 0
                    save(saved)
                }
                return .signedOut
            case .terms: return .terms
            case .rateLimited(let wait): return .rateLimited(wait)
            case .retired: return .retired
            case .maintenance: return .maintenance
            case .failed: return .failed(offline: false)
            }
        }
        return .failed(offline: false)
    }

    /// One authenticated call (calls.json): a version LibreLinkUp asks for is sent from then on and the call made again
    /// once; a token that stopped working before its time signs in again once with the saved password and the call is
    /// made again. A sign-in that fails then answers as the call's outcome. The session the call ended with.
    private func call(_ path: String, _ first: Ready, gen: Int) async -> (LluCall, Ready) {
        var ready = first
        var r = await get(path, ready)
        if r.outcome == .version, raise(r.minimumVersion) { r = await get(path, ready) }
        guard r.outcome == .expired else { return (r, ready) }
        expire()
        let again = await session(gen: gen)
        guard case .ready(let s) = again else { return (Self.call(again), ready) }
        ready = s
        r = await get(path, ready)
        if r.outcome == .version, raise(r.minimumVersion) { r = await get(path, ready) }
        return (r, ready)
    }

    /// A sign-in that failed in the middle of a call, as the call's answer.
    static func call(_ s: Session) -> LluCall {
        switch s {
        case .ready: LluCall(.server)
        case .signedOut: LluCall(.expired)
        case .unreadable: LluCall(.network)
        case .terms: LluCall(.terms)
        case .rateLimited(let wait): LluCall(.rateLimited, retryAfter: wait)
        case .retired: LluCall(.retired)
        case .maintenance: LluCall(.maintenance)
        case .failed: LluCall(.network)
        }
    }

    /// A call refused this client's version: `minimum` is sent from now on and kept with the account (a restart and a
    /// new sign-in send it too). False when it is sent already (refused as well: Abbott changed more than the version).
    private func raise(_ minimum: String?) -> Bool {
        guard let minimum, minimum != version, LibreLinkUp.isVersion(minimum) else { return false }
        version = minimum
        if var a = try? account() {
            a.version = minimum
            save(a)
        }
        return true
    }

    /// One authenticated GET.
    private func get(_ path: String, _ s: Ready) async -> LluCall {
        let request = LibreLinkUpApi.get(
            path, region: s.region, token: s.token, accountId: s.accountId, version: version)
        do {
            let a = try await http.send(request)
            serviceAhead = NightscoutApi.ahead(a.headers, now: clock.now)
            return LibreLinkUp.parseCall(
                code: a.status, body: a.body, retryAfter: NightscoutApi.retryAfter(a.headers, now: clock.now))
        } catch {
            if NightscoutApi.isOffline(error) { online = false }
            return LluCall(.network)
        }
    }

    // MARK: - publishing

    private func publish(_ snapshot: LibreLinkUpSnapshot) {
        current = snapshot
        for c in subscribers.values { c.yield(snapshot) }
    }
}
