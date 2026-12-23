// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// Whom the MiniMed source reads through CareLink (schema `source.careLinkPatient`), set while it is the person's
/// source: "" = the account's own glucose (a wearer's login), else the patient a care partner account picked.
public struct CareLinkConfig: Sendable, Equatable {
    public var patient: String

    public init(patient: String) { self.patient = patient }
}

/// The first half of a sign-in: Medtronic's page to open, or why not.
public enum CareLinkBegin: Equatable, Sendable {
    case page(URL)
    case offline, unreachable
    /// CareLink doesn't serve the country picked.
    case unsupportedCountry
    /// CareLink refuses this client, or its answers changed: Medtronic changed it.
    case stopped
}

/// The answer of a sign-in (or of *Try Again* after no one shared).
public enum CareLinkConnectResult: Equatable, Sendable {
    /// Signed in: the account's username and role, the people a care partner follows, whom to read ("" = the
    /// account's own; nil = several: pick one).
    case connected(username: String, role: CareLinkRole, patients: [CareLinkPatient], picked: String?)
    /// The person closed the page or cancelled on it: nothing saved.
    case cancelled
    /// CareLink didn't accept the sign-in (the page refused, a code too old): nothing saved.
    case refused
    case offline, unreachable, rateLimited
    /// CareLink refuses this client: Medtronic changed it.
    case stopped
    /// A care partner account no one shares with yet (she accepts it in MiniMed Mobile).
    case noOne
}

/// What the app sees of the MiniMed source's CareLink channel (one value, replaced on every change).
public struct CareLinkSnapshot: Sendable, Equatable {
    /// The signed-in account's username ("" = none).
    public var username: String
    public var role: CareLinkRole?
    /// CareLink signed Sukrara out (another sign-in with the login, a release): the username stays for *Sign In Again*.
    public var signInAgain: Bool
    /// The people a care partner account follows (the last links answer).
    public var patients: [CareLinkPatient]
    /// Whose readings and logs this Mac holds (a care partner's patient; "" = the account's own or none).
    public var patient: String
    /// Their name as CareLink says it ("" = the account's own glucose, or not known).
    public var name: String
    /// It reads now (signed in and MiniMed the source).
    public var running: Bool
    /// The last call's outcome (nil = nothing asked yet, or off).
    public var outcome: SourceHealth.Outcome?
    /// This Mac had a network at the last call.
    public var online: Bool
    /// The last 24 hours of its readings, oldest first.
    public var readings: [Reading]
    /// CareLink answered at least once since it was switched on: from then on its readings are the card's. *No data* counts
    /// from before that, from the moment the source is set up (`AppModel.countNoData`).
    public var monitoring: Bool
    /// This Mac's own treatment log (live entries, oldest first).
    public var treatments: [Treatment]
    /// The pump's manual boluses and meals (read-only, D4), oldest first.
    public var fromPump: [CareLinkTreatment]
    public var lastAnswer: Date?
    /// The sensor CareLink says (its end and state; nil = unknown).
    public var sensor: CareLinkSensor?
    /// The last answer was the blank one: MiniMed Mobile hasn't uploaded since `lastUpload`.
    public var blank: Bool
    public var lastUpload: Date?
    /// The last answer's pump state and series for the pump hub (`CareLinkPumpMap`), and its number: a new one each
    /// answer that had one, so the app feeds each once.
    public var pump: PumpUpdate?
    public var pumpSeq: Int
    /// The Keychain won't give the account now (locked, access denied): not a refused password. It is read again by itself
    /// and on Try Again.
    public var keychainUnreadable = false
    /// It won't because the person said no when macOS asked: only they (Try Again) or the next start ask again.
    public var keychainRefused = false
    /// An account was signed in, and it is no longer in the Keychain or is damaged: sign in again. Never after *Sign Out*.
    public var accountLost = false

    public init(
        username: String = "", role: CareLinkRole? = nil, signInAgain: Bool = false, patients: [CareLinkPatient] = [],
        patient: String = "", name: String = "", running: Bool = false, outcome: SourceHealth.Outcome? = nil,
        online: Bool = true, readings: [Reading] = [], monitoring: Bool = false, treatments: [Treatment] = [],
        fromPump: [CareLinkTreatment] = [], lastAnswer: Date? = nil, sensor: CareLinkSensor? = nil,
        blank: Bool = false, lastUpload: Date? = nil, pump: PumpUpdate? = nil, pumpSeq: Int = 0
    ) {
        self.username = username
        self.role = role
        self.signInAgain = signInAgain
        self.patients = patients
        self.patient = patient
        self.name = name
        self.running = running
        self.outcome = outcome
        self.online = online
        self.readings = readings
        self.monitoring = monitoring
        self.treatments = treatments
        self.fromPump = fromPump
        self.lastAnswer = lastAnswer
        self.sensor = sensor
        self.blank = blank
        self.lastUpload = lastUpload
        self.pump = pump
        self.pumpSeq = pumpSeq
    }

    public static let off = CareLinkSnapshot()

    /// A care partner account whose pick no longer shares with it while others still do (pick again).
    public var pickedGone: Bool {
        !patient.isEmpty && !patients.isEmpty && !patients.contains { $0.username == patient }
    }

    /// A care partner account that follows several people and none is picked yet.
    public var choose: Bool { role == .carepartner && patient.isEmpty && patients.count > 1 }

    /// Since when nothing new came: the last upload while the answer is blank, else the newest reading.
    public var quietSince: Date? { blank ? (lastUpload ?? readings.last?.t) : readings.last?.t }

    /// The state the person sees at `now` (contracts/sources/health.json): signed out by CareLink says so first; a
    /// sensor CareLink says is warming up, warming up.
    public func health(at now: Date) -> SourceHealth.State {
        if signInAgain { return .signedOut }
        return SourceHealth.state(
            outcome: outcome, online: online, newestAge: readings.last.map { now.timeIntervalSince($0.t) },
            warmingUp: !blank && sensor?.state == .warming)
    }
}

/// The MiniMed source's CareLink channel as the app sees it (`CareLinkSource`; tests use it over a fake HTTP).
public protocol CareLinkSourcing: Sendable {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<CareLinkSnapshot>
    /// Switches it on with `config`, or off (nil). The same config again changes nothing.
    func set(_ config: CareLinkConfig?) async
    /// Discovery and the sign-in page for `country` (an ISO code): the page to open in the browser.
    func begin(country: String) async -> CareLinkBegin
    /// The browser came back with `callback` (nil = closed): the code swapped for tokens, saved only when CareLink
    /// accepts them; whose glucose (a care partner's patients).
    func finish(callback: URL?) async -> CareLinkConnectResult
    /// *Try Again* after no one shared: whom the care partner account follows now, `saved` kept while shared.
    func recheck(saved: String?) async -> CareLinkConnectResult
    /// Signs out: the session ended at CareLink (revoked), the Keychain item deleted (readings and logs stay).
    func signOut() async
    /// Try Again (`byPerson`), or the network or the Mac came back: ask now instead of after the wait. A Keychain the
    /// person refused is asked again only by them.
    func retry(byPerson: Bool) async
    func network(online: Bool) async
    /// Its stored readings since `since`, oldest first (all kept).
    func readings(since: Date) async -> [Reading]
    /// An entry this Mac adds, changes or deletes (a tombstone); false = not taken (off).
    func write(_ treatment: Treatment) async -> Bool
}

extension CareLinkSourcing {
    /// Try Again.
    public func retry() async { await retry(byPerson: true) }
}

/// Reads CareLink for the MiniMed source on the Mac (docs/51 "Mac (CareLink only)", contracts/sources/carelink;
/// Android `CareLinkChannel`): the readings of the last 24 hours with the pump's times anchored, the pump's arrow on the
/// newest, manual boluses and meals as read-only treatments (D4: never automatic doses), the sensor's time left. The
/// sign-in is Medtronic's page in the system browser (`begin` / `finish`, Auth0 with PKCE and the CareLink Connect
/// app's public client): Sukrara never sees the password. The tokens live only in the Keychain
/// (`source.careLinkSecret`); every refresh goes through one task, and a rotated refresh token is written there before
/// the new access token is used (a reused one ends the session). Readings go into its own store (all kept), the logs into
/// `state.json`; one person's at a time, the others kept aside (`KeptHistory`). HTTPS to Medtronic's hosts only (from
/// discovery), redirects never followed; nothing is ever uploaded.
public actor CareLinkSource: CareLinkSourcing {
    private let http: any CareLinkHTTP
    private let live: any ReadingsStoring
    private let state: JSONFileStore<CareLinkState>
    private var cached: CareLinkState?
    private let secrets: any SecretStoring
    private let kept: URL?
    private let clock: any TimeSource
    private let sleep: @Sendable (Double) async throws -> Void
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "carelink")
    /// How often a care partner's links are read again.
    static let linksEvery: TimeInterval = 1800

    private var config: CareLinkConfig?
    private var task: Task<Void, Never>?
    private var current = CareLinkSnapshot.off
    private var subscribers: [UUID: AsyncStream<CareLinkSnapshot>.Continuation] = [:]
    /// Bumped by every config change, sign-in, sign-out and Try Again: a run of an older generation publishes nothing.
    private var generation = 0
    private var online = true
    private var loaded = false
    private var linksChecked: Date?
    /// CareLink asked to wait (429): nothing calls it before then.
    private var holdUntil: Date?
    /// The sign-in under way: its PKCE verifier and state, the region and endpoints.
    private var pending: Pending?
    /// The account as last read or written (the Keychain is the truth).
    private var account: Account?
    private var accountRead = false
    /// The Keychain wouldn't give the account the last time: read again (`readAgain`), never "signed out".
    private var unreadable = false
    /// It wouldn't because the person said no: only they ask again.
    private var refused = false
    /// The one refresh under way: every caller waits for it (a second refresh would reuse the rotated token).
    private var refreshing: Task<Session, Never>?

    private var holding: Bool { holdUntil.map { clock.now < $0 } ?? false }

    public init(
        http: any CareLinkHTTP, live: any ReadingsStoring, state: JSONFileStore<CareLinkState>,
        secrets: any SecretStoring, kept: URL? = nil, clock: any TimeSource = SystemClock(),
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.http = http
        self.live = live
        self.state = state
        self.secrets = secrets
        self.kept = kept
        self.clock = clock
        self.sleep = sleep
    }

    /// The source over the files under `directory` (`readings.csv`, `state.json`), other people under `kept`.
    public static func files(
        directory: URL, kept: URL, secrets: any SecretStoring, http: any CareLinkHTTP = URLSessionCareLinkHTTP()
    ) -> CareLinkSource {
        CareLinkSource(
            http: http, live: ReadingsFileStore(directory: directory),
            state: JSONFileStore(url: directory.appending(path: KeptHistory.stateFile, directoryHint: .notDirectory)),
            secrets: secrets, kept: kept)
    }

    public func snapshots() async -> AsyncStream<CareLinkSnapshot> {
        await load()
        let (stream, continuation) = AsyncStream.makeStream(
            of: CareLinkSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        subscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        continuation.yield(current)
        return stream
    }

    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }

    public func set(_ config: CareLinkConfig?) async {
        await load()
        guard config != self.config else { return }
        self.config = config
        stop()
        await openSaved()
    }

    /// The saved account's person opened and read. The Keychain won't give the account now: the source stays on, says so
    /// and reads it again after 5 s, doubling to 5 min, and whenever something asks (Try Again, the network back); after a
    /// refusal only when the person asks. An account that was signed in and is gone or damaged is said too (`accountLost`):
    /// the source is still the one that should bring glucose (#353).
    private func openSaved(attempt: Int = 0) async {
        let a = config == nil ? nil : saved()
        let lost = config != nil && a == nil && !unreadable ? await log().signedIn == true : false
        guard let config, a != nil || unreadable || lost else {
            var s = current
            s.running = false
            s.outcome = nil
            s.monitoring = false
            s.keychainUnreadable = false
            s.keychainRefused = false
            s.accountLost = false
            publish(s)
            return
        }
        guard let a else {
            // whose account it was, from the log kept beside the readings
            let whose = await log().whose
            let day = await day()
            var s = current
            if s.username.isEmpty { s.username = CareLinkState.account(of: whose) }
            s.running = true
            s.outcome = lost ? .refused : nil
            s.signInAgain = lost
            s.monitoring = false
            s.online = online
            s.keychainUnreadable = unreadable
            s.keychainRefused = refused
            s.accountLost = lost
            s.readings = day
            publish(s)
            guard unreadable, !refused else { return }
            let gen = generation
            task = Task { [weak self] in
                do {
                    try await self?.sleep(FollowerRuntime.keychainBackoff.delay(attempt: attempt, jitter: 1))
                } catch { return }
                guard !Task.isCancelled else { return }
                await self?.openAgain(gen: gen, attempt: attempt + 1)
            }
            return
        }
        linksChecked = nil
        await open(a, patient: config.patient)
        start(config)
    }

    private func openAgain(gen: Int, attempt: Int) async {
        guard gen == generation else { return }
        readAgain()
        await openSaved(attempt: attempt)
    }

    // MARK: - the sign-in

    public func begin(country: String) async -> CareLinkBegin {
        pending = nil
        let country = country.uppercased()
        let (answer, code) = await getJSON(CareLink.discoverURL(us: CareLink.isUS(country)))
        guard let answer else { return Self.begin(code) }
        let region: CareLinkRegion
        switch CareLink.discover(answer, country: country) {
        case .ok(let r): region = r
        case .unsupportedCountry: return .unsupportedCountry
        case .changed, .badHost: return .stopped
        }
        guard let ssoURL = URL(string: region.sso) else { return .stopped }
        let (config, ssoCode) = await getJSON(ssoURL)
        guard let config else { return Self.begin(ssoCode) }
        guard case .ok(let signIn) = CareLink.sso(config) else { return .stopped }
        let p = Pending(
            country: country, region: region, signIn: signIn, verifier: CareLink.random(48),
            state: CareLink.random(16))
        guard let url = CareLink.authorizeURL(signIn, verifier: p.verifier, state: p.state) else { return .stopped }
        pending = p
        return .page(http.page(url))
    }

    /// What a failed public GET means for `begin`: no answer (nil code) or another code.
    static func begin(_ code: Int?) -> CareLinkBegin {
        switch code {
        case nil: .unreachable
        case -1: .offline
        case 404, 410: .stopped
        default: .unreachable
        }
    }

    public func finish(callback: URL?) async -> CareLinkConnectResult {
        guard let p = pending else { return .cancelled }
        guard let callback else {
            pending = nil
            return .cancelled
        }
        switch CareLink.redirect(callback.absoluteString, redirectURI: p.signIn.redirect, state: p.state) {
        case .ok(let code):
            pending = nil
            return await swap(code, p)
        case .refused(let error, _):
            pending = nil
            return error == "access_denied" ? .cancelled : .refused
        case .notOurs: return .cancelled
        case .stateMismatch, .noCode:
            pending = nil
            return .refused
        }
    }

    /// The code swapped for tokens, whose account they are, and (a care partner) whom it follows; saved only then.
    private func swap(_ code: String, _ p: Pending) async -> CareLinkConnectResult {
        guard let tokenURL = URL(string: p.signIn.token) else { return .stopped }
        let a: (status: Int, body: Data, headers: [String: String])
        do {
            a = try await http.send(
                CareLinkApi.form(tokenURL, CareLink.tokenForm(p.signIn, code: code, verifier: p.verifier)))
        } catch {
            return NightscoutApi.isOffline(error) ? .offline : .unreachable
        }
        let tokens: CareLinkTokens
        switch CareLink.token(code: a.status, body: a.body, now: Int(clock.now.timeIntervalSince1970)) {
        case .ok(let t): tokens = t
        case .signedOut: return .refused
        case .rateLimited: return .rateLimited
        case .server: return .unreachable
        case .changed: return .stopped
        }
        guard let meURL = URL(string: p.region.careLink + "/users/me") else { return .stopped }
        let me: (status: Int, body: Data, headers: [String: String])
        do {
            me = try await http.send(CareLinkApi.get(meURL, access: tokens.access))
        } catch {
            return NightscoutApi.isOffline(error) ? .offline : .unreachable
        }
        let who = CareLink.me(code: me.status, body: me.body)
        guard who.0 == .ok, let role = who.role else { return Self.result(who.0) }
        // the session it replaces ends at CareLink too
        if let old = saved(), !old.signedOut { await revoke(old) }
        var signedIn = Account(
            country: p.country, region: p.region, signIn: p.signIn, username: who.username, role: role,
            access: tokens.access, refresh: tokens.refresh, expiresAt: tokens.expiresAt, signedOut: false)
        write(&signedIn)
        holdUntil = nil
        linksChecked = nil
        var snap = current
        if snap.username != signedIn.username {
            // another account: what the one before read is never shown or alerted on as this one's
            snap.monitoring = false
            snap.readings = []
        }
        snap.username = signedIn.username
        snap.role = role
        snap.signInAgain = false
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        snap.accountLost = false
        publish(snap)
        let result: CareLinkConnectResult
        if role == .carepartner {
            result = await links(signedIn, saved: config?.patient)
        } else {
            result = .connected(username: signedIn.username, role: role, patients: [], picked: "")
        }
        await resume()
        return result
    }

    public func recheck(saved: String?) async -> CareLinkConnectResult {
        if holding { return .rateLimited }
        readAgain(byPerson: true)
        stop()
        let result: CareLinkConnectResult
        switch await session(gen: generation) {
        case .ready(let a):
            result =
                a.role == .carepartner
                ? await links(a, saved: saved)
                : .connected(username: a.username, role: a.role, patients: [], picked: "")
        case let other: result = Self.result(other)
        }
        await resume()
        return result
    }

    /// A care partner's links read again: whom to read (the saved one while linked, the only one, several = choose).
    private func links(_ a: Account, saved: String?) async -> CareLinkConnectResult {
        guard let url = URL(string: a.region.careLink + "/links/patients") else { return .stopped }
        let (r, body) = await call(a, gen: generation) { CareLinkApi.get(url, access: $0) }
        guard r == .ok else { return Self.result(r) }
        let patients = CareLink.patients(body)
        linksChecked = clock.now
        var p = CareLink.pick(patients, saved: saved)
        if p.why == .gone { p = CareLink.pick(patients, saved: nil) }
        var s = await log()
        s.patients = patients
        await save(s)
        var snap = current
        snap.patients = patients
        publish(snap)
        return patients.isEmpty
            ? .noOne : .connected(username: a.username, role: a.role, patients: patients, picked: p.pick)
    }

    static func result(_ c: CareLinkCall) -> CareLinkConnectResult {
        switch c {
        case .ok, .changed, .retired: .stopped
        case .refresh, .signedOut: .refused
        case .rateLimited: .rateLimited
        case .server: .unreachable
        case .network: .offline
        }
    }

    static func result(_ s: Session) -> CareLinkConnectResult {
        switch s {
        case .ready: .unreachable
        case .signedOut: .refused
        case .rateLimited: .rateLimited
        case .retired: .stopped
        case .failed(let offline): offline ? .offline : .unreachable
        }
    }

    public func signOut() async {
        let running = config != nil
        stop()
        pending = nil
        if let a = saved(), !a.signedOut { await revoke(a) }
        try? secrets.delete(account: MacSettings.careLinkSecretAccount)
        account = nil
        accountRead = true
        unreadable = false
        refused = false
        linksChecked = nil
        var s = await log()
        s.patients = []
        s.signedIn = nil
        if !running, !s.whose.isEmpty {
            // signed out while another source is read (*Also saved on this Mac*): the person read is kept apart
            await shelve(s)
            s = CareLinkState()
            var snap = current
            snap.patient = ""
            snap.name = ""
            snap.treatments = []
            snap.fromPump = []
            snap.sensor = nil
            snap.readings = []
            current = snap
        }
        await save(s)
        // the config stays: a new sign-in reads on at once
        var snap = current
        snap.username = ""
        snap.role = nil
        snap.signInAgain = false
        snap.patients = []
        snap.running = false
        snap.outcome = nil
        snap.monitoring = false
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        snap.accountLost = false
        publish(snap)
    }

    /// Ends the session at CareLink (the refresh token's family), best effort: a failure changes nothing here.
    private func revoke(_ a: Account) async {
        guard let s = a.signIn.revoke, let url = URL(string: s) else { return }
        _ = try? await http.send(CareLinkApi.form(url, ["client_id": a.signIn.clientId, "token": a.refresh]))
    }

    /// Now instead of after the wait: the Keychain when it was the Keychain that failed, else CareLink.
    public func retry(byPerson: Bool) async {
        guard !holding else { return }
        guard unreadable else { return restart() }
        guard byPerson || !refused else { return }
        readAgain(byPerson: byPerson)
        stop()
        await openSaved()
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

    public func readings(since: Date) async -> [Reading] { (try? await live.load(since: since)) ?? [] }

    public func write(_ treatment: Treatment) async -> Bool {
        guard config != nil, saved() != nil || unreadable || current.accountLost else { return false }
        var s = await log()
        if let have = s.entries[treatment.id], have.u >= treatment.u { return true }
        var t = treatment
        t.o = .mac
        let before = s.entries[t.id]
        s.entries[t.id] = t
        // in memory first: another write meanwhile goes on from this one
        cached = s
        do { try await state.save(s) } catch {
            // an entry this Mac couldn't store isn't in the log: the windows say so instead of showing it
            cached?.entries[t.id] = before
            return false
        }
        var snap = current
        snap.treatments = s.live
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

    /// After a sign-in or Try Again: the loop again for the config the app holds (`set` opens another person's).
    private func resume() async {
        guard let config, let a = saved(), !a.signedOut else { return }
        stop()
        // another account or person: theirs opened (the other one kept aside)
        await open(a, patient: config.patient)
        start(config)
    }

    private func start(_ config: CareLinkConfig, after delay: TimeInterval = 0) {
        let gen = generation
        let first = max(delay, holdUntil.map { $0.timeIntervalSince(clock.now) } ?? 0)
        task = Task { [weak self] in await self?.run(config, gen: gen, after: first) }
    }

    private func load() async {
        guard !loaded else { return }
        loaded = true
        let s = await log()
        var snap = current
        snap.patient = Self.patient(of: s.whose)
        snap.name = s.name
        snap.patients = s.patients
        snap.treatments = s.live
        snap.fromPump = s.pumpEntries
        snap.sensor = s.sensor
        if let a = saved() {
            snap.username = a.username
            snap.role = a.role
            snap.signInAgain = a.signedOut
        }
        current = snap
    }

    /// The patient part of a `whose` ("" = the account's own).
    static func patient(of whose: String) -> String {
        let parts = whose.split(separator: "/", maxSplits: 1).map(String.init)
        guard parts.count == 2, parts[0] != parts[1] else { return "" }
        return parts[1]
    }

    /// The readings and logs of the account's `patient` ("" = its own): another person's kept aside first.
    private func open(_ a: Account, patient: String) async {
        var s = await log()
        let carePartner = a.role == .carepartner
        if !(carePartner && patient.isEmpty) {
            let whose = CareLinkState.whose(account: a.username, patient: carePartner ? patient : nil)
            if s.whose != whose {
                await shelve(s)
                s = await unshelve(whose, patients: s.patients, name: carePartner ? patient : "")
                s.signedIn = true
                await save(s)
            } else if s.signedIn != true {
                s.signedIn = true
                await save(s)
            }
        }
        var snap = current
        snap.username = a.username
        snap.role = a.role
        snap.signInAgain = a.signedOut
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        snap.accountLost = false
        snap.patient = carePartner ? patient : ""
        snap.name = s.name
        snap.patients = s.patients
        snap.sensor = s.sensor
        snap.treatments = s.live
        snap.fromPump = s.pumpEntries
        snap.running = true
        snap.outcome = holding ? .rateLimited : (a.signedOut ? .refused : nil)
        snap.monitoring = false
        snap.online = online
        snap.blank = false
        snap.lastUpload = nil
        snap.readings = await day()
        publish(snap)
    }

    private func log() async -> CareLinkState {
        if let cached { return cached }
        let s = await state.load() ?? CareLinkState()
        if let cached { return cached }
        cached = s
        return s
    }

    private func save(_ s: CareLinkState) async {
        cached = s
        try? await state.save(s)
    }

    private func shelve(_ s: CareLinkState) async {
        guard !s.whose.isEmpty else { return }
        guard let kept else {
            try? await live.removeAll()
            return
        }
        let person = CareLinkState(
            whose: s.whose, name: s.name, sensor: s.sensor, fromPump: s.fromPump, entries: s.entries)
        let log = s.entries.isEmpty && s.fromPump.isEmpty ? nil : try? JSONEncoder().encode(person)
        await KeptHistory.shelve(
            KeptHistory.Info(
                id: KeptHistory.id(.miniMed, s.whose), name: s.name.isEmpty ? nil : s.name,
                keptAt: Int(clock.now.timeIntervalSince1970)),
            readings: [("", live)], log: log, in: kept)
    }

    private func unshelve(_ whose: String, patients: [CareLinkPatient], name: String) async -> CareLinkState {
        let known = patients.first { $0.username == name }?.name
        var fresh = CareLinkState(whose: whose, name: known ?? "", patients: patients)
        guard let kept,
            let data = await KeptHistory.unshelve(KeptHistory.id(.miniMed, whose), readings: [("", live)], in: kept)
        else { return fresh }
        if let back = try? JSONDecoder().decode(CareLinkState.self, from: data) {
            fresh.name = known ?? back.name
            fresh.sensor = back.sensor
            fresh.fromPump = back.fromPump
            fresh.entries = back.entries
        }
        return fresh
    }

    private func run(_ config: CareLinkConfig, gen: Int, after first: TimeInterval) async {
        if first > 0 {
            do { try await sleep(first) } catch { return }
        }
        var failures = 0
        var margin = CareLinkPoll.margin
        while !Task.isCancelled && gen == generation {
            let before = current.readings.last?.t
            let c = await cycle(config, gen: gen)
            guard !Task.isCancelled, gen == generation else { return }
            failures = c.outcome == .ok ? 0 : failures + 1
            if c.outcome != .ok {
                Self.log.info("carelink: \(c.outcome.rawValue, privacy: .public)")
                var s = current
                s.outcome = c.outcome
                s.online = online
                if c.outcome == .refused { s.signInAgain = saved()?.signedOut ?? true }
                publish(s)
            }
            let newest = current.readings.last?.t
            let next = CareLinkPoll.after(
                c.outcome, now: clock.now, newest: newest, fresh: newest.map { $0 > before ?? .distantPast } ?? false,
                margin: margin, failures: failures, retryAfter: c.retryAfter)
            margin = next.margin
            holdUntil = c.outcome == .rateLimited ? next.next : nil
            // nil: only the person acts (signed out: Sign In Again)
            guard let at = next.next else { return }
            do { try await sleep(max(0, at.timeIntervalSince(clock.now))) } catch { return }
        }
    }

    struct Cycle {
        var outcome: SourceHealth.Outcome
        var retryAfter: TimeInterval?
    }

    static func outcome(_ c: CareLinkCall) -> SourceHealth.Outcome {
        switch c {
        case .ok: .ok
        case .refresh, .signedOut: .refused
        case .retired, .changed: .retired
        case .rateLimited: .rateLimited
        case .server: .server
        case .network: .network
        }
    }

    static func failed(_ s: Session) -> Cycle {
        switch s {
        case .ready: Cycle(outcome: .server)
        case .signedOut: Cycle(outcome: .refused)
        case .rateLimited(let w): Cycle(outcome: .rateLimited, retryAfter: w)
        case .retired: Cycle(outcome: .retired)
        case .failed: Cycle(outcome: .network)
        }
    }

    /// One round: a working token, a care partner's links now and then, then display/message.
    private func cycle(_ config: CareLinkConfig, gen: Int) async -> Cycle {
        let first = await session(gen: gen)
        guard case .ready(let a) = first else { return Self.failed(first) }
        var patient: String?
        if a.role == .carepartner {
            let stale = linksChecked.map { clock.now.timeIntervalSince($0) >= Self.linksEvery } ?? true
            if stale || config.patient.isEmpty {
                switch await links(a, saved: config.patient) {
                case .connected(_, _, _, let picked):
                    guard let picked, picked == config.patient else { return Cycle(outcome: .notShared) }
                case .noOne: return Cycle(outcome: .notShared)
                case .rateLimited: return Cycle(outcome: .rateLimited)
                case .offline: return Cycle(outcome: .network)
                case .unreachable: return Cycle(outcome: .server)
                case .refused: return Cycle(outcome: .refused)
                case .stopped, .cancelled: return Cycle(outcome: .retired)
                }
            }
            patient = config.patient
        }
        guard let url = URL(string: a.region.cumulus + "/display/message") else { return Cycle(outcome: .retired) }
        let body = CareLink.displayBody(role: a.role, username: a.username, patient: patient)
        let (r, data) = await call(a, gen: gen) { CareLinkApi.post(url, json: body, access: $0) }
        guard r == .ok else { return Cycle(outcome: Self.outcome(r)) }
        guard gen == generation else { return Cycle(outcome: .ok) }
        var s = await log()
        var pumpUpdate: PumpUpdate?
        let display = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])
            .flatMap { CareLink.display($0, previous: s.sensor, clocks: s.clocks ?? CareLinkClocks()) }
        if let d = display {
            var batch = d.readings.map(GlucoseRange.normalised)
            if let first = batch.first {
                // an answer placed another way than what is stored (the log lost, the pump's clock read anew) never
                // doubles it: one value in one 5-minute slot is one reading (THE rank rule)
                let held = (try? await live.load(since: first.t.addingTimeInterval(-ReadingRank.slot))) ?? []
                batch = ReadingRank.freshSlots(stored: held, incoming: batch)
            }
            if !batch.isEmpty { try? await live.correct(batch) }
            guard gen == generation else { return Cycle(outcome: .ok) }
            if let sensor = d.sensor { s.sensor = sensor }
            // the pump's entries mirror the answer where it speaks: a stamp CareLink rewrote never leaves a copy
            s.fromPump = CareLink.reconcile(s.fromPump, d, keepFrom: .min).kept
            // the pump's data for the hub; her boluses' details point at the treatments the log keeps
            let (u, memory) = CareLinkPumpMap.update(d, memory: s.pumpMemory ?? CareLinkPumpMemory())
            s.pumpMemory = memory
            if var u {
                let kept = s.fromPump.values.filter { $0.kind == .rapid }
                u.boluses = u.boluses.map { b in
                    guard let tid = b.treatment, s.fromPump[tid] == nil else { return b }
                    guard let k = kept.first(where: { abs(Int64($0.t) - b.t) <= Int64(CareLink.sameEntry) }) else {
                        return b
                    }
                    var c = b
                    c.treatment = k.id
                    return c
                }
                pumpUpdate = u
            }
            s.clocks = d.clocks
            if let patient, let n = s.patients.first(where: { $0.username == patient })?.name, !n.isEmpty {
                s.name = n
            }
            await save(s)
        }
        var snap = current
        snap.readings = await day()
        snap.sensor = s.sensor
        snap.fromPump = s.pumpEntries
        snap.name = s.name
        snap.outcome = .ok
        snap.online = true
        online = true
        snap.monitoring = true
        snap.lastAnswer = clock.now
        snap.blank = display?.blank ?? false
        snap.lastUpload = display.map { Date(timeIntervalSince1970: TimeInterval($0.lastUpload)) }
        if let pumpUpdate {
            snap.pump = pumpUpdate
            snap.pumpSeq += 1
        }
        publish(snap)
        return Cycle(outcome: .ok)
    }

    // MARK: - the account

    /// The Keychain item (schema `source.careLinkSecret`; Android's same JSON): never logged, never exported.
    struct Account: Codable, Sendable, CustomStringConvertible {
        var country: String
        var region: CareLinkRegion
        var signIn: CareLinkSignIn
        var username: String
        var role: CareLinkRole
        var access: String
        var refresh: String
        var expiresAt: Int
        /// CareLink refused the refresh token: sign in again.
        var signedOut: Bool

        var description: String { "Account(***)" }
    }

    struct Pending {
        var country: String
        var region: CareLinkRegion
        var signIn: CareLinkSignIn
        var verifier: String
        var state: String
    }

    enum Session: Sendable {
        case ready(Account)
        case signedOut
        case rateLimited(TimeInterval?)
        case retired
        case failed(offline: Bool)
    }

    /// Nil: none saved, one that can't be decoded, or (`unreadable`) the Keychain won't give it now.
    /// Read once: macOS may ask the person each time, so one it wouldn't give is read again only after `readAgain`.
    private func saved() -> Account? {
        if accountRead || unreadable { return account }
        let data: Data?
        do { data = try secrets.read(account: MacSettings.careLinkSecretAccount) } catch {
            unreadable = true
            refused = KeychainError.isRefusal(error)
            return nil
        }
        accountRead = true
        account = data.flatMap { try? JSONDecoder().decode(Account.self, from: $0) }
        return account
    }

    /// The next `saved` reads an account the Keychain wouldn't give; one the person refused only when they ask.
    private func readAgain(byPerson: Bool = false) {
        guard unreadable, byPerson || !refused else { return }
        unreadable = false
        refused = false
    }

    /// Written to the Keychain, then kept in memory (the Keychain first: a rotated token must survive a crash).
    private func write(_ a: inout Account) {
        if let data = try? JSONEncoder().encode(a) {
            try? secrets.write(data, account: MacSettings.careLinkSecretAccount)
        }
        account = a
        accountRead = true
        unreadable = false
        refused = false
    }

    /// An access token that works now: the saved one, or one refresh (`force`: the saved one was refused early).
    private func session(gen: Int, force: Bool = false) async -> Session {
        guard let a = saved() else { return .signedOut }
        if a.signedOut { return .signedOut }
        if !force, !a.access.isEmpty, !CareLinkPoll.renew(expiresAt: a.expiresAt, now: clock.now) { return .ready(a) }
        if let refreshing { return await refreshing.value }
        let t = Task { await self.refresh(a) }
        refreshing = t
        let s = await t.value
        refreshing = nil
        return s
    }

    /// One refresh: a lost answer asked again once at once (within Auth0's reuse interval, if any); the rotated
    /// refresh token written before the access token is used; a refusal signs out.
    private func refresh(_ old: Account) async -> Session {
        guard let url = URL(string: old.signIn.token) else { return .retired }
        let request = CareLinkApi.form(url, CareLink.refreshForm(clientId: old.signIn.clientId, refresh: old.refresh))
        var answer: (status: Int, body: Data, headers: [String: String])?
        for attempt in 0..<2 {
            do {
                answer = try await http.send(request)
                break
            } catch {
                if NightscoutApi.isOffline(error) {
                    online = false
                    return .failed(offline: true)
                }
                if attempt == 1 { return .failed(offline: false) }
            }
        }
        guard let answer else { return .failed(offline: false) }
        let now = Int(clock.now.timeIntervalSince1970)
        switch CareLink.token(
            code: answer.status, body: answer.body, now: now, oldRefresh: old.refresh,
            retryAfter: NightscoutApi.retryAfter(answer.headers, now: clock.now))
        {
        case .ok(let t):
            var a = old
            a.access = t.access
            a.refresh = t.refresh
            a.expiresAt = t.expiresAt
            write(&a)
            return .ready(a)
        case .signedOut:
            var a = old
            a.access = ""
            a.signedOut = true
            write(&a)
            return .signedOut
        case .rateLimited(let w): return .rateLimited(w)
        case .server: return .failed(offline: false)
        case .changed: return .retired
        }
    }

    /// One authenticated call: a 401 refreshes once and asks again; a 401 after it signs out. The body when `ok`.
    private func call(_ a: Account, gen: Int, _ make: (String) -> URLRequest) async -> (CareLinkCall, Data) {
        var r = await send(make(a.access))
        guard r.0 == .refresh else { return r }
        switch await session(gen: gen, force: true) {
        case .ready(let fresh):
            r = await send(make(fresh.access), refreshed: true)
            if r.0 == .signedOut, var s = saved() {
                s.signedOut = true
                s.access = ""
                write(&s)
            }
            return r
        case .signedOut: return (.signedOut, Data())
        case .rateLimited: return (.rateLimited, Data())
        case .retired: return (.retired, Data())
        case .failed: return (.network, Data())
        }
    }

    private func send(_ request: URLRequest, refreshed: Bool = false) async -> (CareLinkCall, Data) {
        do {
            let a = try await http.send(request)
            let c = CareLink.call(code: a.status, body: a.body, refreshed: refreshed)
            if c == .rateLimited {
                holdUntil = clock.now.addingTimeInterval(
                    max(CareLinkPoll.rateLimitedMin, NightscoutApi.retryAfter(a.headers, now: clock.now) ?? 0))
            }
            return (c, a.body)
        } catch {
            if NightscoutApi.isOffline(error) { online = false }
            return (.network, Data())
        }
    }

    /// A public GET's JSON object; nil with the status (nil = no answer, -1 = this Mac offline).
    private func getJSON(_ url: URL) async -> ([String: Any]?, Int?) {
        guard CareLink.hostOK(url.absoluteString) else { return (nil, 404) }
        do {
            let a = try await http.send(CareLinkApi.get(url))
            guard a.status == 200 else { return (nil, a.status) }
            return ((try? JSONSerialization.jsonObject(with: a.body)) as? [String: Any], a.status)
        } catch {
            return (nil, NightscoutApi.isOffline(error) ? -1 : nil)
        }
    }

    // MARK: - publishing

    private func publish(_ snapshot: CareLinkSnapshot) {
        current = snapshot
        for c in subscribers.values { c.yield(snapshot) }
    }

    private func day() async -> [Reading] { await readings(since: clock.now.addingTimeInterval(-86_400)) }
}
