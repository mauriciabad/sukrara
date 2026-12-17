// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// The answer of *Sign In* (Settings › Pump › Medtrum EasyView).
public enum EasyViewConnectResult: Equatable, Sendable {
    case connected
    case badCredentials
    case rateLimited
    case unreachable
    case offline
}

/// What the app sees of the Medtrum pump source (one value, replaced on every change).
public struct EasyViewSnapshot: Sendable, Equatable {
    /// How it is going, in the words the Pump pane says (contracts/sources/medtrum/poll.json's outcomes).
    public enum Health: String, Sendable, Equatable {
        /// No account, or this run can't call EasyView.
        case off
        case connecting
        case live
        case offline
        case unreachable
        case signedOut
        case rateLimited
        /// Nobody with a pump shares with the account.
        case notShared
        /// Several people with a pump share with it: she picks.
        case choose
        /// The person read has no pump data.
        case noPump
    }

    /// The saved account's email ("" = none).
    public var email: String
    /// The server picked ("eu" / "fr").
    public var server: String
    /// An account is saved but can't sign in by itself (its password was refused, or the Keychain item is unreadable).
    public var signInAgain: Bool
    /// The people the account follows (the last status answer).
    public var people: [EasyView.Person]
    /// Whose pump is read (a uid; "" = nobody yet) and their name.
    public var picked: String
    public var name: String
    public var health: Health
    /// When the pump last spoke (its `updateTime`).
    public var lastData: Date?
    /// The newest pump update and its sequence number (the app feeds the pump hub each new one once).
    public var pump: PumpUpdate?
    public var pumpSeq: Int
    /// Bumped each time the pump read is another person's than the one before (whose is kept in `state.json`, so also
    /// across a restart and a sign-out): the app drops the source's stored rows before this person's first update.
    /// Never goes down within a run.
    public var personSeq: Int

    public init(
        email: String = "", server: String = EasyView.defaultServer, signInAgain: Bool = false,
        people: [EasyView.Person] = [], picked: String = "", name: String = "", health: Health = .off,
        lastData: Date? = nil, pump: PumpUpdate? = nil, pumpSeq: Int = 0, personSeq: Int = 0
    ) {
        self.email = email
        self.server = server
        self.signInAgain = signInAgain
        self.people = people
        self.picked = picked
        self.name = name
        self.health = health
        self.lastData = lastData
        self.pump = pump
        self.pumpSeq = pumpSeq
        self.personSeq = personSeq
    }

    public static let off = EasyViewSnapshot()

    /// An account that reads (or tries to): the pump source belongs in the hub.
    public var signedIn: Bool { !email.isEmpty && !signInAgain }

    /// The pump read, as the hub knows it (`PumpPerson`: an account's shows once somebody says whose it is); nil = none.
    public var pumpId: String? { signedIn && !picked.isEmpty ? EasyViewPumpMap.id(email: email, uid: picked) : nil }
}

/// What the source keeps between runs (`state.json`): whose pump the memory is for, and the mapping's memory (an open
/// pause or stop closes after a restart).
public struct EasyViewState: Codable, Sendable, Equatable {
    public var whose: String?
    public var memory: EasyViewPumpMemory

    public init(whose: String? = nil, memory: EasyViewPumpMemory = EasyViewPumpMemory()) {
        self.whose = whose
        self.memory = memory
    }
}

/// The Medtrum pump source as the app sees it (`EasyViewPumpSource`; tests use it over a fake `EasyViewHTTP`).
public protocol EasyViewSourcing: Sendable {
    func snapshots() async -> AsyncStream<EasyViewSnapshot>
    /// On: reads while an account is saved (the app turns it on once its launch plan allows the network).
    func set(on: Bool) async
    func connect(email: String, password: String, server: String) async -> EasyViewConnectResult
    /// Whose pump among the people the account follows.
    func pick(_ uid: String) async
    func retry() async
    func signOut() async
    func network(online: Bool) async
}

/// Medtrum EasyView as a pump source (docs/54 I5; contracts/sources/medtrum; Android's `EasyViewChannel`): a follower
/// account in the Keychain (schema `pump.easyViewSecret`), the status every 120 s with the failures' backoff, the
/// session cookie reused until EasyView refuses it (then one sign-in with the saved password), a refused password
/// forgotten and never retried by itself. Each answer's picked `pump_status` goes through `EasyViewPumpMap` into the
/// snapshot's `pump`.
public actor EasyViewPumpSource: EasyViewSourcing {
    private let http: any EasyViewHTTP
    private let state: JSONFileStore<EasyViewState>
    private let secrets: any SecretStoring
    private let clock: any TimeSource
    private let sleep: @Sendable (Double) async throws -> Void
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "easyview")

    private var on = false
    private var online = true
    private var task: Task<Void, Never>?
    private var current = EasyViewSnapshot.off
    private var subscribers: [UUID: AsyncStream<EasyViewSnapshot>.Continuation] = [:]
    /// Bumped by every switch, sign-in, sign-out, pick and Try Again: a run of an older generation publishes nothing.
    private var generation = 0
    /// EasyView asked to wait (429): nothing calls it before then; a sign-in the person makes ends it.
    private var holdUntil: Date?

    public init(
        http: any EasyViewHTTP, state: JSONFileStore<EasyViewState>, secrets: any SecretStoring,
        clock: any TimeSource = SystemClock(),
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.http = http
        self.state = state
        self.secrets = secrets
        self.clock = clock
        self.sleep = sleep
    }

    /// The source over `directory/state.json`.
    public static func files(
        directory: URL, secrets: any SecretStoring, http: any EasyViewHTTP = URLSessionEasyViewHTTP()
    ) -> EasyViewPumpSource {
        EasyViewPumpSource(
            http: http,
            state: JSONFileStore(url: directory.appending(path: "state.json", directoryHint: .notDirectory)),
            secrets: secrets)
    }

    public func snapshots() async -> AsyncStream<EasyViewSnapshot> {
        let (stream, continuation) = AsyncStream.makeStream(
            of: EasyViewSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        subscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        publishAccount()
        continuation.yield(current)
        return stream
    }

    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }

    public func set(on: Bool) async {
        guard on != self.on else { return }
        self.on = on
        stop()
        if on {
            publishAccount()
            start()
        } else {
            var s = current
            s.health = .off
            publish(s)
        }
    }

    public func connect(email: String, password: String, server: String) async -> EasyViewConnectResult {
        stop()
        holdUntil = nil
        let email = email.trimmingCharacters(in: .whitespacesAndNewlines)
        let server = EasyView.hosts[server] == nil ? EasyView.defaultServer : server
        let gen = generation
        let (outcome, cookie, retry) = await login(email: email, password: password, server: server)
        guard gen == generation else { return .unreachable }
        switch outcome {
        case .ok:
            let saved = try? account()
            let same = saved?.email.caseInsensitiveCompare(email) == .orderedSame
            save(
                Account(
                    email: email, password: password, server: server, cookie: cookie, uid: same ? saved?.uid : nil,
                    name: same ? saved?.name : nil))
            var s = current
            s.health = .connecting
            publish(s)
            publishAccount()
            if on { start() } else { await names() }
            return .connected
        case .refused:
            // never retried by itself; a saved account with this email can't sign in by itself any more
            if var a = try? account(), a.email.caseInsensitiveCompare(email) == .orderedSame {
                a.password = nil
                a.cookie = nil
                save(a)
                publishAccount()
            }
            if on { start() }
            return .badCredentials
        case .rateLimited:
            hold(retry)
            if on { start() }
            return .rateLimited
        default:
            if on { start() }
            return online ? .unreachable : .offline
        }
    }

    /// Whom the account follows, read once after a sign-in while the pump isn't (nobody said whose it is): the question
    /// names them. `health` says what is missing for it: nobody with a pump, several, no answer (*Try Again*); else it is
    /// off, as nothing is read.
    private func names() async {
        guard var a = try? account(), let cookie = a.cookie else { return }
        let gen = generation
        let (o, body, retry) = await status(server: a.server, cookie: cookie)
        guard gen == generation else { return }
        guard o == .ok, let body else {
            if o == .rateLimited { hold(retry) }
            _ = failed(o == .refused || o == .expired ? .server : o, retry: retry, account: a)
            return
        }
        let people = EasyView.people(body)
        if let uid = EasyView.pick(people, saved: a.uid) {
            a.uid = uid
            a.name = people.first { $0.uid == uid }?.name
            save(a)
        }
        publishAccount()
        var s = current
        s.people = people
        s.health = !s.picked.isEmpty ? .off : people.filter(\.pump).count > 1 ? .choose : .notShared
        publish(s)
    }

    public func pick(_ uid: String) async {
        guard var a = try? account(), a.uid != uid else { return }
        a.uid = uid
        a.name = current.people.first { $0.uid == uid }?.name
        save(a)
        publishAccount()
        restart()
    }

    public func retry() async {
        if let holdUntil, clock.now < holdUntil { return }
        restart()
        if !on { await names() }
    }

    /// The account goes; whose pump and the memory stay (`state.json`): signing in again ends a pause or stop that was
    /// open then (never stuck paused), and another person's pump starts its memory over.
    public func signOut() async {
        stop()
        try? secrets.delete(account: MacSettings.easyViewSecretAccount)
        holdUntil = nil
        publish(.off)
    }

    public func network(online: Bool) async {
        let back = online && !self.online
        self.online = online
        if back, current.health == .offline || current.health == .unreachable { await retry() }
    }

    // MARK: - the run

    private func stop() {
        generation += 1
        task?.cancel()
        task = nil
    }

    private func restart() {
        stop()
        start()
    }

    private func start() {
        guard on, let a = try? account(), a.password != nil || a.cookie != nil else { return }
        let gen = generation
        let first = holdUntil.map { max(0, $0.timeIntervalSince(clock.now)) } ?? 0
        task = Task { await self.run(gen: gen, after: first) }
    }

    private func run(gen: Int, after first: TimeInterval) async {
        if first > 0 {
            do { try await sleep(first) } catch { return }
        }
        var failures = 0
        while gen == generation, !Task.isCancelled {
            let (outcome, retry) = await round(gen: gen)
            guard gen == generation else { return }
            failures = outcome == "ok" || outcome == "notShared" ? 0 : failures + 1
            if outcome == "rateLimited" { hold(retry) }
            guard let wait = EasyViewPoll.wait(outcome: outcome, failures: failures, retryAfter: retry) else { return }
            do { try await sleep(wait) } catch { return }
        }
    }

    private func hold(_ retry: TimeInterval?) {
        holdUntil = clock.now.addingTimeInterval(
            EasyViewPoll.wait(outcome: "rateLimited", failures: 1, retryAfter: retry) ?? 0)
    }

    /// One round: sign in when there's no cookie, the status, whose pump, its update. The outcome as poll.json names
    /// it, and a 429's Retry-After.
    private func round(gen: Int) async -> (String, TimeInterval?) {
        guard var a = try? account() else { return signedOut() }
        if a.cookie == nil {
            guard let password = a.password else { return signedOut() }
            let (o, cookie, retry) = await login(email: a.email, password: password, server: a.server)
            guard gen == generation else { return ("ok", nil) }
            if o != .ok { return failed(o, retry: retry, account: a) }
            a.cookie = cookie
            save(a)
        }
        var (o, body, retry) = await status(server: a.server, cookie: a.cookie ?? "")
        guard gen == generation else { return ("ok", nil) }
        if o == .expired {
            // the cookie stopped working: one sign-in with the saved password, then the status again
            a.cookie = nil
            save(a)
            guard let password = a.password else { return signedOut() }
            let (lo, cookie, lretry) = await login(email: a.email, password: password, server: a.server)
            guard gen == generation else { return ("ok", nil) }
            if lo != .ok { return failed(lo, retry: lretry, account: a) }
            a.cookie = cookie
            save(a)
            (o, body, retry) = await status(server: a.server, cookie: cookie ?? "")
            guard gen == generation else { return ("ok", nil) }
            if o == .expired { return failed(.server, retry: nil, account: a) }
        }
        guard o == .ok, let body else { return failed(o, retry: retry, account: a) }
        let people = EasyView.people(body)
        var s = current
        s.people = people
        guard let uid = EasyView.pick(people, saved: a.uid) else {
            s.health = people.filter(\.pump).count > 1 ? .choose : .notShared
            publish(s)
            return ("notShared", nil)
        }
        if a.uid != uid || a.name != people.first(where: { $0.uid == uid })?.name {
            a.uid = uid
            a.name = people.first { $0.uid == uid }?.name
            save(a)
        }
        s.picked = uid
        s.name = a.name ?? ""
        var kept = await state.load() ?? EasyViewState()
        // another person's pump (with data or not yet): the memory of the one before doesn't carry over, and the app
        // drops their rows (also when the one before was read in an earlier run); kept in `current` at once, so any
        // next snapshot says it
        if kept.whose != uid {
            if kept.whose != nil {
                current.personSeq += 1
                s.personSeq = current.personSeq
            }
            kept = EasyViewState(whose: uid)
            try? await state.save(kept)
        }
        guard let ps = EasyView.pumpStatus(body, uid: uid) else {
            guard gen == generation else { return ("ok", nil) }
            s.health = .noPump
            publish(s)
            return ("ok", nil)
        }
        let (u, memory) = EasyViewPumpMap.update(ps, memory: kept.memory)
        kept.memory = memory
        try? await state.save(kept)
        guard gen == generation else { return ("ok", nil) }
        s.health = .live
        if let u, let t = u.status?.t {
            s.pump = u
            s.pumpSeq += 1
            s.lastData = Date(timeIntervalSince1970: TimeInterval(t))
        }
        publish(s)
        return ("ok", nil)
    }

    private func signedOut() -> (String, TimeInterval?) {
        publishAccount()
        var s = current
        s.health = s.email.isEmpty ? .off : .signedOut
        publish(s)
        return ("refused", nil)
    }

    /// A round that ended without an answer to use: the health says why.
    private func failed(_ o: EasyView.Outcome, retry: TimeInterval?, account a: Account) -> (String, TimeInterval?) {
        switch o {
        case .refused:
            var a = a
            a.password = nil
            a.cookie = nil
            save(a)
            return signedOut()
        case .rateLimited:
            var s = current
            s.health = .rateLimited
            publish(s)
            return ("rateLimited", retry)
        case .network:
            var s = current
            s.health = online ? .unreachable : .offline
            publish(s)
            return ("network", nil)
        default:
            var s = current
            s.health = .unreachable
            publish(s)
            return ("server", nil)
        }
    }

    private func login(email: String, password: String, server: String) async -> (
        EasyView.Outcome, String?, TimeInterval?
    ) {
        do {
            let r = try await http.send(EasyViewApi.login(server: server, user: email, password: password))
            let (o, cookie) = EasyView.login(http: r.status, body: r.body, setCookies: r.cookies)
            return (o, cookie, r.retryAfter)
        } catch {
            Self.log.info("login: no answer (\(String(describing: type(of: error)), privacy: .public))")
            return (.network, nil, nil)
        }
    }

    private func status(server: String, cookie: String) async -> (
        EasyView.Outcome, [String: Any]?, TimeInterval?
    ) {
        do {
            let r = try await http.send(EasyViewApi.status(server: server, cookie: cookie))
            let o = EasyView.status(http: r.status, body: r.body)
            return (o, o == .ok ? EasyView.object(r.body) : nil, r.retryAfter)
        } catch {
            Self.log.info("status: no answer (\(String(describing: type(of: error)), privacy: .public))")
            return (.network, nil, nil)
        }
    }

    // MARK: - the account

    /// The Keychain item (schema `pump.easyViewSecret`): never logged, never in the defaults.
    struct Account: Codable, CustomStringConvertible {
        var email: String
        /// nil: EasyView refused it; sign in again.
        var password: String?
        var server: String
        var cookie: String?
        /// Whose pump (a uid) and their name.
        var uid: String?
        var name: String?

        var description: String { "Account(***)" }
    }

    private func account() throws -> Account? {
        guard let data = try secrets.read(account: MacSettings.easyViewSecretAccount) else { return nil }
        return try JSONDecoder().decode(Account.self, from: data)
    }

    private func save(_ a: Account) {
        guard let data = try? JSONEncoder().encode(a) else { return }
        try? secrets.write(data, account: MacSettings.easyViewSecretAccount)
    }

    /// The account's email, server, whose pump and whether it can sign in by itself, into the snapshot.
    private func publishAccount() {
        var s = current
        do {
            let a = try account()
            s.email = a?.email ?? ""
            s.server = a?.server ?? EasyView.defaultServer
            s.signInAgain = a != nil && a?.password == nil
            s.picked = a?.uid ?? ""
            s.name = a?.name ?? ""
        } catch {
            s.email = ""
            s.signInAgain = true
        }
        if s.email.isEmpty || !on {
            s.health = .off
        } else if s.signInAgain {
            s.health = .signedOut
        } else if s.health == .off || s.health == .signedOut {
            s.health = .connecting
        }
        if s != current { publish(s) }
    }

    private func publish(_ snapshot: EasyViewSnapshot) {
        var snapshot = snapshot
        // a change of person is never taken back (`.off` after a sign-out, a copy made before the change)
        snapshot.personSeq = max(snapshot.personSeq, current.personSeq)
        // another account or person: what the one before's pump said last is never handed on as theirs
        if snapshot.pumpSeq == current.pumpSeq, snapshot.picked != current.picked || snapshot.email != current.email {
            snapshot.pump = nil
            snapshot.lastData = nil
        }
        current = snapshot
        for c in subscribers.values { c.yield(snapshot) }
    }
}
