// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// The Dexcom account the source reads (schema `source.dexcomShareAccount`), set while it is the person's source.
public struct DexcomShareConfig: Sendable, Equatable {
    /// `<region>:<account id>`.
    public var account: String

    public init(account: String) { self.account = account }
}

/// The answer of *Sign In* (or of *Try Again* while the account has no glucose).
public enum DexcomShareResult: Equatable, Sendable {
    /// Signed in to `identity`; `glucose`: it has readings; `other`: this Mac holds another account's readings or log, so
    /// the account waits for *Is it the same person?* (`adopt`, `drop`).
    case connected(identity: String, glucose: Bool, other: Bool)
    /// Dexcom refused it, without saying what is wrong; `again`: not the first time in a row for this name.
    case refused(again: Bool)
    /// Too many wrong tries: a new one before `until` only makes it longer.
    case locked(until: Date)
    case rateLimited
    case unreachable
    case offline
    /// Dexcom Share is gone, or refuses this client: Dexcom changed it.
    case stopped
}

/// What the app sees of the Dexcom Share source (one value, replaced on every change).
public struct DexcomShareSnapshot: Sendable, Equatable {
    /// The account's name as it was typed ("" = no account) and the region it lives in.
    public var name: String
    public var region: DexcomShare.Region?
    /// Dexcom refused the saved password: sign in again.
    public var signInAgain: Bool
    /// The signed-in account (`<region>:<account id>`, "" = none).
    public var account: String
    /// A sign-in that waits for the person's word (*Is it the same person?*, or no glucose yet): `name` is its name.
    public var pending: Pending?
    /// The account whose readings and log this Mac holds ("" = none).
    public var held: String
    /// It reads now (an account used and Dexcom Share the source).
    public var running: Bool
    /// The last round's outcome (nil = nothing asked yet, or off).
    public var outcome: SourceHealth.Outcome?
    /// This Mac had a network at the last call.
    public var online: Bool
    /// The last 24 hours of its readings, oldest first.
    public var readings: [Reading]
    /// Dexcom Share answered at least once since it was switched on: from then on its readings are the card's. *No data*
    /// counts from before that, from the moment the source is set up (`AppModel.countNoData`).
    public var monitoring: Bool
    /// This Mac's treatment log (live entries, oldest first).
    public var treatments: [Treatment]
    /// Those of the log that were deleted. Only this says it, never that one isn't in `treatments` any more.
    public var deleted: [Treatment] = []
    public var lastAnswer: Date?
    /// A locked account: *Sign In* with this name and region waits until then.
    public var locked: Locked?
    /// The Keychain won't give the account now (locked, access denied): not a refused password. It is read again by itself
    /// and on Try Again.
    public var keychainUnreadable = false
    /// It won't because the person said no when macOS asked: only they (Try Again) or the next start ask again.
    public var keychainRefused = false
    /// An account is used, and it is no longer in the Keychain or is damaged: sign in again.
    public var accountLost = false
    /// How far this Mac's clock is behind, while that is why the newest reading is dropped (`SourceClock`); nil = it isn't.
    public var clockBehind: TimeInterval?
    /// An answer since it was switched on had a reading in it (#353). One without says nothing about the sensor.
    public var heard = false

    /// Whether the account that waits has readings.
    public enum Pending: Sendable, Equatable { case glucose, noGlucose }

    public struct Locked: Sendable, Equatable {
        public var region: DexcomShare.Region
        public var name: String
        public var until: Date

        public init(region: DexcomShare.Region, name: String, until: Date) {
            self.region = region
            self.name = name
            self.until = until
        }
    }

    public init(
        name: String = "", region: DexcomShare.Region? = nil, signInAgain: Bool = false, account: String = "",
        pending: Pending? = nil, held: String = "", running: Bool = false, outcome: SourceHealth.Outcome? = nil,
        online: Bool = true, readings: [Reading] = [], monitoring: Bool = false, treatments: [Treatment] = [],
        lastAnswer: Date? = nil, locked: Locked? = nil
    ) {
        self.name = name
        self.region = region
        self.signInAgain = signInAgain
        self.account = account
        self.pending = pending
        self.held = held
        self.running = running
        self.outcome = outcome
        self.online = online
        self.readings = readings
        self.monitoring = monitoring
        self.treatments = treatments
        self.lastAnswer = lastAnswer
        self.locked = locked
    }

    public static let off = DexcomShareSnapshot()

    /// When a sign-in as `name` in `region` may be tried (nil = now).
    public func wait(region: DexcomShare.Region, name: String, at now: Date) -> Date? {
        guard let l = locked, l.until > now, l.region == region, DexcomShare.sameAccount(l.name, name) else {
            return nil
        }
        return l.until
    }

    /// The state the person sees at `now` (contracts/sources/health.json); a password refused says so first.
    /// `sensor`: the one started by hand (Dexcom Share says nothing of it), warming up while it has no reading yet.
    public func health(at now: Date, sensor: WearerSensor? = nil) -> SourceHealth.State {
        if signInAgain { return .signedOut }
        return SourceHealth.state(
            outcome: outcome, online: online, newestAge: readings.last.map { now.timeIntervalSince($0.t) },
            warmingUp: SourceHealth.warming(sensor, latest: readings.last?.t, now: now))
    }
}

/// The Dexcom Share source as the app sees it (`DexcomShareSource`; tests use it over a fake `DexcomShareHTTP`).
public protocol DexcomShareSourcing: HistoryKeeping {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<DexcomShareSnapshot>
    /// Switches it on with `config`, or off (nil). The same config again changes nothing.
    func set(_ config: DexcomShareConfig?) async
    /// *Sign In*: one try, saved only when Dexcom accepts it. nil = cancelled.
    func connect(region: DexcomShare.Region, name: String, password: String) async -> DexcomShareResult?
    /// *Try Again* while the account has no glucose: the readings asked for again (no new sign-in while its session holds).
    func check() async -> DexcomShareResult?
    /// The answer to *Is it the same person?*: `same`: what this Mac holds goes on with the new account; else it stays in
    /// its own folder (`KeptHistory`) and comes back when its account is read again.
    func adopt(same: Bool) async
    /// *Cancel*: the sign-in that waits is forgotten, the account read before stays.
    func drop() async
    /// Forgets the account (the readings and the log stay; while another source is read they are kept apart).
    func signOut() async
    /// Try Again (`byPerson`), or the network or the Mac came back: ask now instead of after the wait, never before one
    /// Dexcom asked for. A Keychain the person refused is asked again only by them.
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

extension DexcomShareSourcing {
    /// Try Again.
    public func retry() async { await retry(byPerson: true) }
}

/// Reads Dexcom Share (docs/56, contracts/sources/dexcomshare; Android `DexcomShareSource`): the readings the Dexcom app
/// of the phone with the sensor uploads, every 5 minutes, asked for as they are due (`DexcomSharePoll`). One round at a
/// time with at most one sign-in in it (`DexcomShareRound`): too many refused ones lock the person's own Dexcom app. The
/// session is used until it is refused; a refused password is tried once more after 15 minutes and never again; a locked
/// account waits. Those waits live with the account, so neither a restart nor the network coming back grants a new try.
///
/// The account (region, name, password, ids) lives only in the Keychain (`source.dexcomShareSecret`) and is never logged.
/// Each account's readings (all kept) and this Mac's treatment log for it live in a folder of its own under `kept`
/// (`Histories`). https only, redirects never followed; nothing is ever uploaded.
public actor DexcomShareSource: DexcomShareSourcing {
    private let http: any DexcomShareHTTP
    /// The histories opened in this run, by account (`<region>:<account id>`), and the one this Mac holds now.
    private var histories = Histories<DexcomShareState>()
    /// Where every account's folder is (`SukraraPaths.kept`).
    private let kept: URL
    /// Whose history it is, for the next start.
    private let heldFile: JSONFileStore<Held>
    private let secrets: any SecretStoring

    struct Held: Codable, Sendable, Equatable {
        var account = ""
    }

    private let clock: any TimeSource
    private let sleep: @Sendable (Double) async throws -> Void
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "dexcomshare")
    /// A reading stamped a little ahead (this Mac's clock behind) still counts.
    static let ahead = SourceClock.tolerance

    private var config: DexcomShareConfig?
    private var task: Task<Void, Never>?
    private var current = DexcomShareSnapshot.off
    private var subscribers: [UUID: AsyncStream<DexcomShareSnapshot>.Continuation] = [:]
    /// Bumped by every config change, sign-in, sign-out and Try Again: a round of an older generation stores nothing.
    private var generation = 0
    private var online = true
    /// The reading of what the last run left (`load`): one, that every call waits for.
    private var loading: Task<Void, Never>?
    private var item = Item.unread
    /// How far ahead of this Mac's clock the service's was at the last answer (`NightscoutApi.ahead`), and when that put
    /// this Mac's clock behind.
    private var serviceAhead: TimeInterval?
    private var clockSeen: SourceClock.Seen?
    /// When the whole day was last asked for.
    private var lastFull: Date?
    private var timing = DexcomSharePoll.Timing()
    /// The rounds in a row that ended in the same outcome (refusals and locks are counted with the account).
    private var streak: (outcome: DexcomShareRound.Outcome, count: Int)?
    /// The odd answers since the last good one, and when a new session was last asked for because of them (epoch s).
    private var odd = 0
    private var renewed: Int?
    /// Dexcom asked to wait (429): nothing asks before then.
    private var asked: Date?
    /// The loop's next call, after a sign-in that read the glucose already.
    private var next: Date?
    /// The sign-in that waits for the person's word, with what it read.
    private var pending: (account: Account, readings: [Reading])?
    /// The last sign-in a locked account refused, and the refused ones in a row by hand.
    private var lock: Lock?
    private var wrong: (name: String, count: Int)?

    public init(
        http: any DexcomShareHTTP, directory: URL, kept: URL, secrets: any SecretStoring,
        clock: any TimeSource = SystemClock(),
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.http = http
        self.heldFile = JSONFileStore(
            url: directory.appending(path: "reads.json", directoryHint: .notDirectory), clock: clock)
        self.secrets = secrets
        self.kept = kept
        self.clock = clock
        self.sleep = sleep
    }

    /// The source with its own file under `directory` (`reads.json`), every account's folder under `kept`.
    public static func files(
        directory: URL, kept: URL, secrets: any SecretStoring, http: any DexcomShareHTTP = URLSessionDexcomShareHTTP()
    ) -> DexcomShareSource {
        DexcomShareSource(http: http, directory: directory, kept: kept, secrets: secrets)
    }

    public func snapshots() async -> AsyncStream<DexcomShareSnapshot> {
        await load()
        let (stream, continuation) = AsyncStream.makeStream(
            of: DexcomShareSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        subscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        continuation.yield(current)
        return stream
    }

    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }

    public func set(_ config: DexcomShareConfig?) async {
        await load()
        let config = config.flatMap { $0.account.isEmpty ? nil : $0 }
        guard config != self.config else { return }
        let was = self.config
        self.config = config
        stop()
        guard let config else {
            // what the account read until now was waiting for says nothing of the day it is read again (a sign-in just
            // made for another account keeps its own)
            if was?.account == current.held { next = nil }
            var s = current
            s.running = false
            s.outcome = nil
            s.monitoring = false
            s.clockBehind = nil
            s.accountLost = false
            publish(s)
            return
        }
        // a sign-in just made read the glucose already, and nothing newer is due
        let fresh = current.held == config.account && next.map { $0 > clock.now } ?? false
        if !fresh {
            next = nil
            (odd, renewed) = (0, nil)
            lastFull = nil
            timing = DexcomSharePoll.Timing()
        }
        // `restart`: the network may have come back while the history opened, and started a loop of its own
        if await open(config, fresh: fresh) { restart() }
    }

    // MARK: - the person's calls

    public func connect(region: DexcomShare.Region, name: String, password: String) async -> DexcomShareResult? {
        await load()
        stop()
        // a round under way goes to its end first: never two sign-ins at once
        await enter()
        defer { leave() }
        guard !Task.isCancelled else {
            restart()
            return nil
        }
        let sent = DexcomShare.accountName(name)
        if let until = current.wait(region: region, name: sent, at: clock.now) {
            restart()
            return .locked(until: until)
        }
        // a sign-in the person makes ends a wait Dexcom asked for
        asked = nil
        let typed = Account(region: region, name: sent, password: password)
        let (round, end) = await perform(
            DexcomShareRound(account: nil, session: nil), typed,
            DexcomShare.ask(now: seconds, newest: nil, lastFull: nil)
        ) { _ in }
        guard !Task.isCancelled else {
            restart()
            return nil
        }
        switch end.outcome {
        case .ok:
            var account = typed
            account.id = round.account ?? ""
            account.session = round.session
            account.sessionAt = clock.now.timeIntervalSince1970
            wrong = nil
            return await signedIn(account, end.readings)
        case .refused:
            let count = wrong?.name == sent ? (wrong?.count ?? 0) + 1 : 1
            wrong = (sent, count)
            restart()
            return .refused(again: count > 1)
        case .locked:
            let l = locked(typed)
            // the account read now is the same one: its own tries wait too
            if var saved = try? account(), saved.region == region, DexcomShare.sameAccount(saved.name, sent) {
                saved.tries = saved.tries.after(.locked, now: seconds)
                save(saved)
            } else {
                saveLock()
            }
            publishAccount()
            restart()
            return .locked(until: l)
        default:
            if end.outcome == .rateLimited { hold(end.retryAfter) }
            restart()
            return failed(end)
        }
    }

    public func check() async -> DexcomShareResult? {
        await load()
        readAgain(byPerson: true)
        stop()
        await enter()
        defer { leave() }
        let waiting = pending?.account
        guard !Task.isCancelled, let account = waiting ?? (try? account()) else {
            restart()
            return nil
        }
        if let until = heldUntil(account) {
            restart()
            return until == .distantFuture
                ? .refused(again: true) : account.tries.locks > 0 ? .locked(until: until) : .rateLimited
        }
        let (round, end) = await perform(
            DexcomShareRound(
                account: account.id, session: account.session, maySignIn: account.tries.wait(now: seconds) == 0),
            account, DexcomShare.ask(now: seconds, newest: nil, lastFull: nil)
        ) { round in if waiting == nil { self.keep(round, for: account) } }
        guard !Task.isCancelled else {
            restart()
            return nil
        }
        guard end.outcome == .ok else {
            if waiting == nil { settle(end, for: account) }
            publishAccount()
            restart()
            return failed(end)
        }
        var now = waiting ?? (try? self.account()) ?? account
        if round.session != now.session {
            now.session = round.session
            now.sessionAt = clock.now.timeIntervalSince1970
        }
        return await signedIn(now, end.readings)
    }

    /// Signed in: at once the account this Mac reads, or, while it holds another one's data, waiting for the person's word.
    private func signedIn(_ account: Account, _ readings: [Reading]) async -> DexcomShareResult {
        var holds = false
        if let held = histories.current, histories.key != account.identity {
            holds = held.log.holds
            // one that can't be read now holds something
            if !holds { holds = (try? await held.readings.all())?.isEmpty != true }
        }
        if holds {
            pending = (account, readings)
            publishAccount()
            restart()
        } else {
            pending = nil
            await take(account, readings, same: false)
        }
        return .connected(identity: account.identity, glucose: !readings.isEmpty, other: holds)
    }

    public func adopt(same: Bool) async {
        await enter()
        defer { leave() }
        guard let (account, readings) = pending else { return }
        pending = nil
        stop()
        await take(account, readings, same: same)
    }

    public func drop() async {
        guard pending != nil else { return }
        pending = nil
        publishAccount()
    }

    /// `account` is the one this Mac reads from now on: saved, with what it brought; the history held goes on with it
    /// (`same`) or stays in its own folder.
    private func take(_ account: Account, _ readings: [Reading], same: Bool) async {
        var account = account
        account.tries = DexcomShareTries()
        // Dexcom took it: no lock of its own is left
        if lock?.isOf(account) == true { lock = nil }
        save(account)
        streak = nil
        asked = nil
        (odd, renewed) = (0, nil)
        timing = DexcomSharePoll.Timing()
        let identity = account.identity
        if histories.key != identity {
            if same { await move(from: histories.key, to: identity) } else { shelve() }
        }
        await holds(identity, await opened(identity))
        if var log = histories[identity]?.log, log.name != account.name {
            log.name = account.name
            histories.setLog(log, of: identity)
            try? await histories[identity]?.file.save(log)
        }
        await add(readings, to: identity)
        lastFull = clock.now
        let day = await day(identity)
        var snap = current
        snap.held = identity
        snap.treatments = histories[identity]?.log.live ?? []
        snap.deleted = histories[identity]?.log.deleted ?? []
        snap.readings = day
        snap.heard = !readings.isEmpty
        snap.clockBehind = clockBehind(newest: readings.map(\.t).max())
        snap.outcome = .ok
        snap.online = true
        snap.lastAnswer = clock.now
        // another account than the one used until now: monitored once it is the one used (`set`), so the alerts of the
        // person before end first
        if let config { snap.monitoring = config.account == identity }
        online = true
        // one change: never this account's readings beside what was wrong with the one before
        current = snap
        publishAccount(always: true)
        // the loop goes on when the next reading is due (it starts with `set` when another account is used from now)
        let wait = DexcomSharePoll.after(
            .ok, now: seconds, newest: snap.readings.last.map(Self.seconds), timing: timing)
        next = clock.now.addingTimeInterval(Double(wait ?? DexcomSharePoll.margin))
        if config?.account == identity { restart() }
    }

    public func signOut() async {
        await load()
        let running = config != nil
        stop()
        await enter()
        defer { leave() }
        try? secrets.delete(account: MacSettings.dexcomShareSecretAccount)
        item = .read(nil)
        pending = nil
        streak = nil
        asked = nil
        next = nil
        var snap = current
        if !running {
            // signed out while another source is read (*Also saved on this Mac*): the account's history is listed there with
            // its *Delete*
            shelve()
            histories.readNobody()
            // the person's own word: what the file had doesn't come back, if it couldn't be read until now
            await heldFile.remove()
            snap = current
            snap.held = ""
            snap.treatments = []
            snap.deleted = []
            snap.readings = []
        }
        // off until a new sign-in (the app clears the setting too)
        config = nil
        snap.running = false
        snap.outcome = nil
        snap.monitoring = false
        snap.clockBehind = nil
        publish(snap)
        publishAccount()
    }

    public func retry(byPerson: Bool) async {
        next = nil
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
        if back { await retry(byPerson: false) }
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
        (try? await histories.current?.readings.load(since: since)) ?? []
    }

    public func deleted(_ id: String) async {
        let keys = histories.keys(of: id, .dexcomShare)
        guard !keys.isEmpty else { return }
        let read = config != nil && keys.contains(histories.key)
        if read { stop() }
        for key in keys {
            histories.setLog(DexcomShareState(identity: key), of: key)
            await histories[key]?.empty()
        }
        // what a round still wrote after the app took the folder
        KeptHistory.delete(id, in: kept)
        // the account read is read on, into a new one: its whole day again
        guard read, let config, await open(config, fresh: false) else { return }
        lastFull = nil
        next = nil
        restart()
    }

    public func write(_ treatment: Treatment) async -> Bool {
        // only into the log of the account read (another's may still be opening)
        guard let account = config?.account, histories.key == account, let history = histories.current else {
            return false
        }
        var s = history.log
        if let have = s.entries[treatment.id], have.u >= treatment.u { return true }
        var t = treatment
        t.o = .here
        let before = s.entries[t.id]
        s.entries[t.id] = t
        // in memory first: another write meanwhile goes on from this one
        histories.setLog(s, of: account)
        do { try await history.file.save(s) } catch {
            // an entry this Mac couldn't store isn't in the log: the windows say so instead of showing it
            if var now = histories[account]?.log {
                now.entries[t.id] = before
                histories.setLog(now, of: account)
            }
            return false
        }
        guard histories.key == account else { return true }
        var snap = current
        snap.treatments = s.live
        snap.deleted = s.deleted
        publish(snap)
        return true
    }

    // MARK: - one round at a time

    private var busy = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    private func enter() async {
        if !busy {
            busy = true
            return
        }
        await withCheckedContinuation { waiting.append($0) }
    }

    private func leave() {
        if waiting.isEmpty { busy = false } else { waiting.removeFirst().resume() }
    }

    /// The calls of `round` in order for `account`, asking for the readings of `ask`; `keep` is told of a new session (or
    /// that the old one ended) before anything is asked with it.
    private func perform(
        _ start: DexcomShareRound, _ account: Account, _ ask: DexcomShare.Ask, keep: (DexcomShareRound) -> Void
    ) async -> (DexcomShareRound, DexcomShareRound.End) {
        var round = start
        var step = round.next()
        while true {
            switch step {
            case .end(let end): return (round, end)
            case .ask(let call):
                let session = round.session
                step = round.next(await send(call, round, account, ask))
                if round.session != session { keep(round) }
            }
        }
    }

    private func send(
        _ call: DexcomShare.Call, _ round: DexcomShareRound, _ account: Account, _ ask: DexcomShare.Ask
    ) async -> DexcomShareAnswer {
        let password = account.password ?? ""
        let request =
            switch call {
            case .authenticate: DexcomShareApi.authenticate(account.region, name: account.name, password: password)
            case .login: DexcomShareApi.login(account.region, account: round.account ?? "", password: password)
            case .read: DexcomShareApi.read(account.region, session: round.session ?? "", ask: ask)
            }
        do {
            let a = try await http.send(request)
            serviceAhead = NightscoutApi.ahead(a.headers, now: clock.now)
            return DexcomShare.answer(
                call, code: a.status, body: a.body, retryAfter: NightscoutApi.retryAfter(a.headers, now: clock.now))
        } catch {
            if NightscoutApi.isOffline(error) { online = false }
            return .network
        }
    }

    // MARK: - the loop

    private func stop() {
        task?.cancel()
        task = nil
        generation += 1
    }

    private func restart() {
        stop()
        if let config { start(config) }
    }

    /// The loop for `config`: never before a wait Dexcom asked for, or one its refusals ask for.
    private func start(_ config: DexcomShareConfig) {
        let gen = generation
        task = Task { [weak self] in await self?.run(config, gen: gen) }
    }

    private func run(_ config: DexcomShareConfig, gen: Int) async {
        var unread = 0
        while !Task.isCancelled && gen == generation {
            let account: Account
            do {
                guard let saved = try self.account(), saved.identity == config.account else {
                    // no account, or another one's: nothing to ask with
                    publishAccount()
                    return show(.refused)
                }
                account = saved
            } catch {
                publishAccount()
                switch error {
                case .damaged: return show(.refused)
                case .unreadable(let refused):
                    // nothing is asked of Dexcom: the Keychain again, as for the follower key; not after a refusal
                    guard !refused else { return }
                    do { try await sleep(FollowerRuntime.keychainBackoff.delay(attempt: unread, jitter: 1)) } catch {
                        return
                    }
                    guard gen == generation else { return }
                    unread += 1
                    readAgain()
                    continue
                }
            }
            if current.keychainUnreadable { publishAccount() }
            unread = 0
            var first = next ?? clock.now
            if let held = heldUntil(account) {
                show(account.tries.refusals > 0 || account.password == nil ? .refused : .rateLimited)
                // only the person can go on: *Sign In Again*
                if held == .distantFuture { return }
                first = max(first, held)
            }
            let wait = first.timeIntervalSince(clock.now)
            if wait > 0 {
                do { try await sleep(wait) } catch { return }
            }
            await enter()
            guard !Task.isCancelled, gen == generation else { return leave() }
            // a round goes to its end whatever stops the loop: a sign-in cut short would still count at Dexcom
            await Task { await self.round(config, gen: gen) }.value
            leave()
        }
    }

    /// One round for the account in use, and when the next one goes (`next`, or the account's own wait).
    private func round(_ config: DexcomShareConfig, gen: Int) async {
        await lookAgain(config.account)
        guard let account = try? account(), account.identity == config.account else { return }
        next = nil
        let newest = current.readings.last.map(Self.seconds)
        let ask = DexcomShare.ask(
            now: seconds, newest: newest, lastFull: lastFull.map { Int($0.timeIntervalSince1970) })
        let asked = clock.now
        // the person met a lock in the form while the session still reads: were it to end now, no sign-in follows
        let maySignIn = account.tries.wait(now: seconds) == 0
        let renew = maySignIn && DexcomSharePoll.renews(odd: odd, now: seconds, renewed: renewed)
        if renew {
            renewed = seconds
            Self.log.info("\(self.odd) odd answers: a new session")
        }
        let (_, end) = await perform(
            DexcomShareRound(account: account.id, session: account.session, maySignIn: maySignIn, renew: renew),
            account,
            ask
        ) { self.keep($0, for: account) }
        settle(end, for: account)
        // the account or the source changed meanwhile: nothing of the old one is stored
        guard gen == generation else { return }
        if end.odd { odd += 1 } else if end.outcome == .ok { odd = 0 }
        let count = streak?.outcome == end.outcome ? (streak?.count ?? 0) + 1 : 1
        streak = (end.outcome, count)
        if end.outcome == .ok {
            if ask == DexcomShare.ask(now: 0, newest: nil, lastFull: nil) { lastFull = asked }
            // each answer goes into the history of the account it was asked for
            await add(end.readings, to: config.account)
            guard gen == generation else { return }
            let found = end.readings.last { $0.t <= clock.now.addingTimeInterval(Self.ahead) }.map(Self.seconds)
            timing = timing.learned(now: seconds, before: newest, found: found)
            let day = await day(config.account)
            guard gen == generation else { return }
            var snap = current
            snap.readings = day
            snap.outcome = .ok
            snap.online = true
            snap.monitoring = true
            snap.heard = snap.heard || !end.readings.isEmpty
            snap.lastAnswer = clock.now
            snap.clockBehind = clockBehind(newest: end.readings.map(\.t).max())
            online = true
            publish(snap)
            if let found, let last = snap.readings.last, found > newest ?? 0 {
                Self.log.info("reading after \(Int(self.clock.now.timeIntervalSince(last.t))) s")
            }
        } else {
            Self.log.info("round: \(end.outcome.rawValue, privacy: .public)")
            show(end.outcome.health)
        }
        publishAccount()
        // refused and locked wait with the account (`heldUntil`), asked to wait in `hold`
        if let wait = DexcomSharePoll.after(
            end.outcome, failures: count, now: seconds, newest: current.readings.last.map(Self.seconds), timing: timing,
            retryAfter: end.retryAfter)
        {
            next = clock.now.addingTimeInterval(Double(wait))
        }
    }

    private func show(_ outcome: SourceHealth.Outcome) {
        guard current.outcome != outcome || current.online != online else { return }
        var s = current
        s.outcome = outcome
        s.online = online
        publish(s)
    }

    /// What a round's end means for the account's own waits (`DexcomShareTries`): a sign-in accepted ends them, a refused
    /// or locked one counts.
    private func settle(_ end: DexcomShareRound.End, for account: Account) {
        if end.outcome == .rateLimited { hold(end.retryAfter) }
        guard var a = try? self.account(), a.same(as: account) else { return }
        let was = a
        a.tries = a.tries.after(end, now: seconds)
        // never tried again by itself: more tries lock the account
        if end.outcome == .refused, a.tries.wait(now: seconds) == nil { a.password = nil }
        if end.outcome == .locked { _ = locked(a) }
        if end.signedIn, lock?.isOf(a) == true { lock = nil }
        if a != was { save(a) }
    }

    /// Asked to wait `retryAfter` (nil = no time given: the contract's minimum).
    private func hold(_ retryAfter: TimeInterval?) {
        let wait = DexcomSharePoll.after(.rateLimited, retryAfter: retryAfter) ?? 0
        asked = clock.now.addingTimeInterval(Double(wait))
    }

    /// Until when `account` isn't tried: nil = now, `.distantFuture` = only the person can go on.
    private func heldUntil(_ account: Account) -> Date? {
        var until: [Date] = []
        if let asked { until.append(asked) }
        // a session that still works needs no sign-in
        if account.session == nil {
            guard account.password != nil, let wait = account.tries.wait(now: seconds) else { return .distantFuture }
            until.append(clock.now.addingTimeInterval(Double(wait)))
        }
        return until.max().flatMap { $0 > clock.now ? $0 : nil }
    }

    /// The form's wait for a locked account, from now.
    private func locked(_ a: Account) -> Date {
        let l = Lock(region: a.region, name: a.name, at: clock.now.timeIntervalSince1970)
        lock = l
        return l.until
    }

    private func failed(_ end: DexcomShareRound.End) -> DexcomShareResult {
        switch end.outcome {
        case .refused: .refused(again: false)
        case .locked: .locked(until: lock?.until ?? clock.now)
        case .rateLimited: .rateLimited
        case .retired: .stopped
        case .network: online ? .unreachable : .offline
        case .ok, .server: .unreachable
        }
    }

    // MARK: - the readings and the log

    private var seconds: Int { Int(clock.now.timeIntervalSince1970) }

    private static func seconds(_ r: Reading) -> Int { Int(r.t.timeIntervalSince1970) }

    /// Whether this Mac's clock is behind, from the newest date in an answer and the service's own time.
    private func clockBehind(newest: Date?) -> TimeInterval? {
        let now = clock.now
        let behind = SourceClock.behind(ahead: serviceAhead, newest: newest, now: now)
        clockSeen = behind.map { SourceClock.Seen(behind: $0, now: now, monotonic: clock.monotonic) }
        return behind
    }

    /// Whose history it held last and the account, read once.
    private func load() async {
        if loading == nil { loading = Task { await self.readBack() } }
        await loading?.value
    }

    private func readBack() async {
        let held = await heldFile.load() ?? Held()
        if !held.account.isEmpty {
            let history = await opened(held.account)
            histories.read(held.account, history)
            current.held = held.account
            current.treatments = history.log.live
            current.deleted = history.log.deleted
        }
        publishAccount()
    }

    /// `config`'s account's own history from now on; false = another one or a sign-out came meanwhile.
    private func open(_ config: DexcomShareConfig, fresh: Bool) async -> Bool {
        let account = config.account
        let history = await opened(account)
        guard self.config == config else { return false }
        if histories.key != account { shelve() }
        await holds(account, history)
        if var log = histories[account]?.log, log.name.isEmpty, let a = try? self.account(), a.identity == account {
            log.name = a.name
            histories.setLog(log, of: account)
        }
        let day = await day(account)
        guard self.config == config else { return false }
        var snap = current
        snap.held = account
        snap.treatments = histories[account]?.log.live ?? []
        snap.deleted = histories[account]?.log.deleted ?? []
        snap.running = true
        snap.outcome = fresh ? .ok : nil
        snap.monitoring = fresh
        snap.heard = fresh && snap.heard
        if !fresh { snap.clockBehind = nil }
        snap.online = online
        snap.readings = day
        publish(snap)
        return true
    }

    /// `account`'s history: open already in this run, else its folder's.
    private func opened(_ account: String) async -> OpenHistory<DexcomShareState> {
        if let history = histories[account] { return history }
        var history = await OpenHistory.open(
            KeptHistory.id(.dexcomShare, account), new: DexcomShareState(identity: account), in: kept, clock: clock)
        history.log.identity = account
        return history
    }

    /// The log of `account`'s history couldn't be read when it was opened: once it can be, it and the one of since are one.
    private func lookAgain(_ account: String) async {
        // whose it holds now is known better here
        if await heldFile.back() != nil { await heldFile.taken() }
        guard let file = histories[account]?.file, let kept = await file.back() else { return }
        histories.join(kept, of: account)
        await file.taken()
        guard histories.key == account, let log = histories[account]?.log else { return }
        var snap = current
        snap.treatments = log.live
        snap.deleted = log.deleted
        publish(snap)
    }

    /// This Mac holds `account`'s history from now on.
    private func holds(_ account: String, _ history: OpenHistory<DexcomShareState>) async {
        let changed = histories.key != account
        histories.read(account, history)
        KeptHistory.reading(KeptHistory.id(.dexcomShare, account), in: kept)
        // best effort: the account comes with `set` again
        if changed { try? await heldFile.save(Held(account: account)) }
    }

    /// The account held stays in its folder, listed from now on.
    private func shelve() {
        guard let log = histories.current?.log else { return }
        KeptHistory.left(
            KeptHistory.Info(
                id: KeptHistory.id(.dexcomShare, histories.key), name: log.name.isEmpty ? nil : log.name,
                keptAt: Int(clock.now.timeIntervalSince1970)),
            logged: log.holds, in: kept)
    }

    /// The same person's other account: the folder of the one before takes its name, with what this Mac already had of
    /// it. A disk that refuses it (full) leaves both as they are: the new account starts its own history, and the
    /// earlier one is listed with *Also saved on this Mac*.
    private func move(from old: String, to new: String) async {
        let (oldID, newID) = (KeptHistory.id(.dexcomShare, old), KeptHistory.id(.dexcomShare, new))
        guard FileManager.default.fileExists(atPath: KeptHistory.folder(oldID, in: kept).path) else { return }
        let was = await opened(old)
        let had = await opened(new)
        do {
            let there = try await had.readings.all()
            guard await !had.file.isUnread else { throw CocoaError(.fileReadUnknown) }
            if !there.isEmpty { try await was.readings.merge(there) }
            // the log as it is now: a treatment written meanwhile stays
            var log = histories[old]?.log ?? was.log
            log.identity = new
            log.add(had.log.entries)
            try await was.file.save(log)
            // from here on the earlier history has both, whether the folder takes its new name or not
            histories.setLog(log, of: old)
            try KeptHistory.rename(oldID, to: newID, in: kept)
            histories.close { $0 == old || $0 == new }
        } catch {
            Self.log.error("a history couldn't go on with the new account")
            shelve()
        }
    }

    /// New readings into `account`'s store, a reading sent again never twice (two uploads of one are seconds apart).
    private func add(_ readings: [Reading], to account: String) async {
        guard let store = histories[account]?.readings else { return }
        let latest = clock.now.addingTimeInterval(Self.ahead)
        let batch = readings.filter { $0.t <= latest }.map(GlucoseRange.normalised)
        guard let first = batch.first else { return }
        let held = (try? await store.load(since: first.t.addingTimeInterval(-ReadingRank.slot))) ?? []
        let new = ReadingRank.freshSlots(stored: held, incoming: batch)
        if !new.isEmpty { try? await store.merge(new) }
    }

    /// `account`'s last 24 hours.
    private func day(_ account: String) async -> [Reading] {
        (try? await histories[account]?.readings.load(since: clock.now.addingTimeInterval(-86_400))) ?? []
    }

    // MARK: - the account

    /// The Keychain item (schema `source.dexcomShareSecret`): never logged, never in the defaults. The lock is of the
    /// name last tried, which may not be the account read.
    struct Secret: Codable {
        var account: Account?
        var lock: Lock?
    }

    struct Account: Codable, Equatable, CustomStringConvertible {
        var region: DexcomShare.Region
        /// As it is sent.
        var name: String
        /// nil: Dexcom refused it twice; sign in again.
        var password: String?
        var id = ""
        var session: String?
        /// When the session began (epoch s).
        var sessionAt: TimeInterval = 0
        /// The source's own sign-ins, and a lock the person met for it in the form.
        var tries = DexcomShareTries()

        var identity: String { "\(region.rawValue):\(id)" }
        var description: String { "Account(***)" }

        /// The same sign-in: another one made meanwhile is never overwritten.
        func same(as other: Account) -> Bool { identity == other.identity && password == other.password }
    }

    struct Lock: Codable, Equatable, CustomStringConvertible {
        var region: DexcomShare.Region
        var name: String
        var at: TimeInterval

        var until: Date { Date(timeIntervalSince1970: at + Double(DexcomSharePoll.lockedForm)) }
        var description: String { "Lock(***)" }

        func isOf(_ a: Account) -> Bool { region == a.region && DexcomShare.sameAccount(name, a.name) }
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
        do { data = try secrets.read(account: MacSettings.dexcomShareSecretAccount) } catch {
            return .unreadable(refused: KeychainError.isRefusal(error))
        }
        guard let data else { return .read(nil) }
        guard let saved = try? JSONDecoder().decode(Secret.self, from: data) else { return .damaged }
        if lock == nil { lock = saved.lock.flatMap { $0.until > clock.now ? $0 : nil } }
        // a lock that is over leaves no name behind
        if saved.lock != nil, lock == nil { write(Secret(account: saved.account)) }
        return .read(saved.account)
    }

    /// The next round reads an account the Keychain wouldn't give; one the person refused only when they ask.
    private func readAgain(byPerson: Bool = false) {
        guard case .unreadable(let refused) = item, byPerson || !refused else { return }
        item = .unread
    }

    private func save(_ a: Account) {
        item = .read(a)
        write(Secret(account: a, lock: lock))
    }

    /// The lock alone, beside the account as it is saved. One that can't be read stays as it is: the lock is known until
    /// Sukrara quits.
    private func saveLock() {
        do { write(Secret(account: try account(), lock: lock)) } catch {}
    }

    private func write(_ secret: Secret) {
        guard let data = try? JSONEncoder().encode(secret) else { return }
        try? secrets.write(data, account: MacSettings.dexcomShareSecretAccount)
    }

    /// The session a round has now, before anything is asked with it (nil = the old one was refused).
    private func keep(_ round: DexcomShareRound, for account: Account) {
        guard var a = try? self.account(), a.same(as: account) else { return }
        let now = clock.now.timeIntervalSince1970
        if round.session == nil, a.sessionAt > 0 {
            Self.log.info("session ended after \(Durations.text(Int((now - a.sessionAt) / 60)))")
        }
        a.session = round.session
        a.sessionAt = round.session == nil ? 0 : now
        save(a)
    }

    /// The account's name and whether it can sign in by itself, into the snapshot.
    private func publishAccount(always: Bool = false) {
        var snap = current
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        var saved: Account?
        do {
            saved = try account()
            snap.signInAgain = saved.map { $0.tries.refusals > 0 || ($0.password == nil && $0.session == nil) } ?? false
            snap.accountLost = config != nil && saved == nil
        } catch {
            switch error {
            case .damaged:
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
        if let a = pending?.account ?? saved {
            (snap.name, snap.region, snap.account) = (a.name, a.region, a.identity)
        } else if !snap.keychainUnreadable {
            (snap.name, snap.region, snap.account) = ("", nil, "")
        }
        snap.pending = pending.map { $0.readings.isEmpty ? .noGlucose : .glucose }
        snap.locked = lock.map { DexcomShareSnapshot.Locked(region: $0.region, name: $0.name, until: $0.until) }
        if always || snap != current { publish(snap) }
    }

    // MARK: - publishing

    private func publish(_ snapshot: DexcomShareSnapshot) {
        current = snapshot
        for c in subscribers.values { c.yield(snapshot) }
    }
}
