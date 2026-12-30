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
    /// Whose history the source reads and writes (`CareLinkState.whose`; "" = nobody's yet): THE answer to whose data this
    /// is. Never put together from `username`, `role` and `patient`: without the account the role isn't known, and a care
    /// partner is not the person they read (#323).
    public var whose: String
    /// Nobody is signed in (nobody ever was, or *Sign Out*): this source reads nothing. False while it isn't known yet, and
    /// for an account that can't be read or is lost.
    public var nobody = false
    public var role: CareLinkRole?
    /// CareLink signed Sukrara out (another sign-in with the login, a release): the username stays for *Sign In Again*.
    public var signInAgain: Bool
    /// The people a care partner account follows (the last links answer).
    public var patients: [CareLinkPatient]
    /// Whose readings and logs this Mac holds (a care partner's patient; "" = the account's own or none).
    public var patient: String
    /// Their name as CareLink says it ("" = the account's own glucose, or not known).
    public var name: String
    /// The first name alone, for what is said aloud: never a surname. nil = not known.
    public var firstName: String?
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
    /// Those of the log that were deleted. Only this says it, never that one isn't in `treatments` any more.
    public var deleted: [Treatment] = []
    /// The pump's manual boluses and meals (read-only, D4), oldest first.
    public var fromPump: [CareLinkTreatment]
    /// The same as a log others follow, those that went as deleted ones (`CareLinkState.pumpLog`).
    public var pumpLog: [Treatment] = []
    /// From when to when CareLink's answers spoke for them without a hole (`CareLinkState.spokenFor`); nil = not yet.
    public var treatmentsRead: ClosedRange<Date>?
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
    /// The pump's own clock as CareLink last placed it (nil = not known): seconds to add to its times, and until when that held.
    public var clock: CareLinkAnchor?
    /// The Keychain won't give the account now (locked, access denied): not a refused password. It is read again by itself
    /// and on Try Again.
    public var keychainUnreadable = false
    /// It won't because the person said no when macOS asked: only they (Try Again) or the next start ask again.
    public var keychainRefused = false
    /// An account was signed in, and it is no longer in the Keychain or is damaged: sign in again. Never after *Sign Out*.
    public var accountLost = false

    /// An answer since it was switched on had a reading or a sensor in it: from then on the sensor known is now's, not one
    /// kept from the last time this source was read (#353). An answer with neither says nothing about the sensor.
    public var heard = false

    public init(
        username: String = "", role: CareLinkRole? = nil, signInAgain: Bool = false, patients: [CareLinkPatient] = [],
        patient: String = "", name: String = "", running: Bool = false, outcome: SourceHealth.Outcome? = nil,
        online: Bool = true, readings: [Reading] = [], monitoring: Bool = false, treatments: [Treatment] = [],
        fromPump: [CareLinkTreatment] = [], lastAnswer: Date? = nil, sensor: CareLinkSensor? = nil,
        blank: Bool = false, lastUpload: Date? = nil, pump: PumpUpdate? = nil, pumpSeq: Int = 0, whose: String? = nil
    ) {
        self.username = username
        // (what tests and pictures mean: the source always says it)
        self.whose =
            whose
            ?? (username.isEmpty || role == .carepartner && patient.isEmpty
                ? "" : CareLinkState.whose(account: username, patient: role == .carepartner ? patient : nil))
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
public protocol CareLinkSourcing: HistoryKeeping {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<CareLinkSnapshot>
    /// Switches it on with `config`, or off (nil). The same config again changes nothing. Another person: their own
    /// history is opened, the one before's stays in its folder (`KeptHistory`).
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
/// the new access token is used (a reused one ends the session). Each person's readings (all kept) and logs live in their
/// own folder under `kept` (`Histories`). HTTPS to Medtronic's hosts only (from discovery), redirects never followed;
/// nothing is ever uploaded.
public actor CareLinkSource: CareLinkSourcing {
    private let http: any CareLinkHTTP
    /// The histories opened in this run, by `CareLinkState.whose`, and the one read now.
    private var histories = Histories<CareLinkState>()
    /// Where every person's folder is (`SukraraPaths.kept`).
    private let kept: URL
    /// Whom it reads and whom a care partner account follows, for the next start.
    private let accountFile: JSONFileStore<Reads>
    private var reads = Reads()
    private let secrets: any SecretStoring

    struct Reads: Codable, Sendable, Equatable {
        /// Whose history was read last (`CareLinkState.whose`, "" = nobody's).
        var whose = ""
        /// The people a care partner account followed at the last links answer.
        var patients: [CareLinkPatient] = []
        /// An account was signed in the last time and nobody signed out since (nil = no): without its tokens in the Keychain
        /// it is lost, never "nobody signed in" (#353).
        var signedIn: Bool?
    }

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
    /// The reading of what the last run left (`load`): one, that every call waits for.
    private var loading: Task<Void, Never>?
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
    /// The Keychain has an account that can't be decoded: one was signed in.
    private var damaged = false
    /// The one refresh under way: every caller waits for it (a second refresh would reuse the rotated token).
    private var refreshing: Task<Session, Never>?
    /// The token on the last question for a report.
    private var reported: String?

    private var holding: Bool { holdUntil.map { clock.now < $0 } ?? false }

    public init(
        http: any CareLinkHTTP, directory: URL, kept: URL, secrets: any SecretStoring,
        clock: any TimeSource = SystemClock(),
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.http = http
        self.accountFile = JSONFileStore(
            url: directory.appending(path: "reads.json", directoryHint: .notDirectory), clock: clock)
        self.secrets = secrets
        self.kept = kept
        self.clock = clock
        self.sleep = sleep
    }

    /// The source with its own file under `directory` (`reads.json`), every person's folder under `kept`.
    public static func files(
        directory: URL, kept: URL, secrets: any SecretStoring, http: any CareLinkHTTP = URLSessionCareLinkHTTP()
    ) -> CareLinkSource {
        CareLinkSource(http: http, directory: directory, kept: kept, secrets: secrets)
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
        let lost = config.map { a == nil && accountGone(picked: $0.patient) } ?? false
        guard let config, a != nil || unreadable || lost else {
            var s = current
            s.running = false
            s.outcome = nil
            s.monitoring = false
            s.keychainUnreadable = false
            s.keychainRefused = false
            s.accountLost = false
            if config != nil { s.nobody = true }
            publish(s)
            return
        }
        guard let a else {
            // whose account it was, from the last time; the person picked now may be another one of theirs
            let account = CareLinkState.account(of: reads.whose)
            let nobody = account.isEmpty || config.patient.isEmpty && !Self.patient(of: reads.whose).isEmpty
            let gen = generation
            guard
                await read(
                    nobody ? nil : CareLinkState.whose(account: account, patient: config.patient), config: config,
                    overtaken: { gen != generation })
            else { return }
            let day = await Self.readings(histories.current, since: clock.now.addingTimeInterval(-86_400))
            guard gen == generation else { return }
            var s = current
            if s.username.isEmpty { s.username = account }
            s.whose = histories.key
            s.patient = Self.patient(of: histories.key)
            Self.fill(&s, histories.current?.log ?? CareLinkState())
            s.running = true
            s.nobody = false
            s.outcome = lost ? .refused : nil
            s.signInAgain = lost
            s.monitoring = false
            s.heard = false
            s.online = online
            s.keychainUnreadable = unreadable
            s.keychainRefused = refused
            s.accountLost = lost
            s.readings = day
            publish(s)
            guard unreadable, !refused else { return }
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
        // `restart`: the network may have come back while the history opened, and started a loop of its own
        if await open(a, config) { restart() }
    }

    /// There is no account to read with, and there was one: it was signed in the last time, what the Keychain has is damaged,
    /// or somebody is `picked` (*Sign Out* clears the pick).
    private func accountGone(picked: String) -> Bool {
        !unreadable && (reads.signedIn == true || damaged || !picked.isEmpty)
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
            // another account: what the one before read is never shown or alerted on as this one's, and it is nobody's until
            // its person is opened
            leave()
            histories.readNobody()
            snap.whose = ""
            snap.monitoring = false
            snap.readings = []
        }
        snap.username = signedIn.username
        snap.nobody = false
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
        guard let patients = CareLink.patients(body) else { return Self.result(.changed) }
        linksChecked = clock.now
        var p = CareLink.pick(patients, saved: saved)
        if p.why == .gone { p = CareLink.pick(patients, saved: nil) }
        reads.patients = patients
        await saveReads()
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
        await load()
        let running = config != nil
        stop()
        pending = nil
        if let a = saved(), !a.signedOut { await revoke(a) }
        try? secrets.delete(account: MacSettings.careLinkSecretAccount)
        account = nil
        accountRead = true
        unreadable = false
        refused = false
        damaged = false
        linksChecked = nil
        reads.patients = []
        reads.signedIn = nil
        if !running {
            // signed out while another source is read (*Also saved on this Mac*): the person's history is listed there
            leave()
            histories.readNobody()
            reads.whose = ""
            var snap = current
            snap.whose = ""
            snap.patient = ""
            (snap.name, snap.firstName) = ("", nil)
            snap.treatments = []
            snap.deleted = []
            snap.fromPump = []
            snap.pumpLog = []
            snap.treatmentsRead = nil
            snap.sensor = nil
            snap.readings = []
            current = snap
        }
        // the person's own word: what the file had doesn't come back, if it couldn't be read until now
        await accountFile.remove()
        await saveReads()
        // the config stays: a new sign-in reads on at once
        var snap = current
        snap.username = ""
        snap.nobody = true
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

    public func readings(since: Date) async -> [Reading] { await Self.readings(histories.current, since: since) }

    private static func readings(_ history: OpenHistory<CareLinkState>?, since: Date) async -> [Reading] {
        (try? await history?.readings.load(since: since)) ?? []
    }

    public func deleted(_ id: String) async {
        let keys = histories.keys(of: id, .miniMed)
        guard !keys.isEmpty else { return }
        let read = config != nil && keys.contains(histories.key)
        if read { stop() }
        for key in keys {
            histories.setLog(CareLinkState(whose: key), of: key)
            await histories[key]?.empty()
        }
        // what a round still wrote after the app took the folder
        KeptHistory.delete(id, in: kept)
        if keys.contains(current.whose) {
            current.readings = []
            current.pump = nil
            Self.fill(&current, CareLinkState())
        }
        // the person read is read on, into a new one
        if read { await openSaved() }
    }

    public func write(_ treatment: Treatment) async -> Bool {
        // only into the log of whoever is read (another person's may still be opening)
        let whose = histories.key
        guard let config, saved().map({ self.whose($0, config) == whose }) ?? (unreadable || current.accountLost),
            let history = histories.current
        else { return false }
        var s = history.log
        if let have = s.entries[treatment.id], have.u >= treatment.u { return true }
        var t = treatment
        t.o = .here
        let before = s.entries[t.id]
        s.entries[t.id] = t
        // in memory first: another write meanwhile goes on from this one
        histories.setLog(s, of: whose)
        do { try await history.file.save(s) } catch {
            // an entry this Mac couldn't store isn't in the log: the windows say so instead of showing it
            if var now = histories[whose]?.log {
                now.entries[t.id] = before
                histories.setLog(now, of: whose)
            }
            return false
        }
        guard histories.key == whose else { return true }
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

    /// After a sign-in or Try Again: the loop again for the config the app holds (`set` opens another person's).
    private func resume() async {
        guard let config, let a = saved(), !a.signedOut else {
            // the Keychain still won't give it: go on asking for it (what called stopped that)
            if config != nil, unreadable { await openSaved() }
            return
        }
        stop()
        // another account or person: their own history is opened
        if await open(a, config) { restart() }
    }

    private func start(_ config: CareLinkConfig, after delay: TimeInterval = 0) {
        let gen = generation
        let first = max(delay, holdUntil.map { $0.timeIntervalSince(clock.now) } ?? 0)
        task = Task { [weak self] in await self?.run(config, gen: gen, after: first) }
    }

    private func load() async {
        if loading == nil { loading = Task { await self.readBack() } }
        await loading?.value
    }

    private func readBack() async {
        reads = await accountFile.load() ?? Reads()
        var snap = current
        snap.patients = reads.patients
        if !reads.whose.isEmpty {
            let history = await opened(reads.whose)
            histories.read(reads.whose, history)
            snap.patient = Self.patient(of: reads.whose)
            Self.fill(&snap, history.log)
        }
        if let a = saved() {
            snap.username = a.username
            snap.role = a.role
            snap.signInAgain = a.signedOut
        } else {
            snap.nobody = !unreadable && !accountGone(picked: "")
        }
        snap.whose = histories.key
        current = snap
    }

    /// The patient part of a `whose` ("" = the account's own).
    public static func patient(of whose: String) -> String {
        let parts = whose.split(separator: "/", maxSplits: 1).map(String.init)
        guard parts.count == 2, parts[0] != parts[1] else { return "" }
        return parts[1]
    }

    /// Whose glucose `a` reads with `config`: its own, or a care partner's pick (nil = nobody picked yet).
    private func whose(_ a: Account, _ config: CareLinkConfig) -> String? {
        guard a.role == .carepartner else { return CareLinkState.whose(account: a.username, patient: nil) }
        return config.patient.isEmpty ? nil : CareLinkState.whose(account: a.username, patient: config.patient)
    }

    /// The person's own history from now on (nobody's before a care partner picks one); false = another person or a
    /// sign-out came meanwhile.
    private func open(_ a: Account, _ config: CareLinkConfig) async -> Bool {
        let whose = whose(a, config)
        let another = histories.key != whose ?? ""
        func overtaken() -> Bool { self.config != config || saved().flatMap { self.whose($0, config) } != whose }
        guard await read(whose, config: config, overtaken: overtaken) else { return false }
        if reads.signedIn != true {
            reads.signedIn = true
            await saveReads()
        }
        let day = await Self.readings(histories.current, since: clock.now.addingTimeInterval(-86_400))
        guard !overtaken() else { return false }
        var snap = current
        snap.username = a.username
        snap.nobody = false
        snap.role = a.role
        snap.signInAgain = a.signedOut
        snap.keychainUnreadable = false
        snap.keychainRefused = false
        snap.accountLost = false
        snap.whose = whose ?? ""
        snap.patient = a.role == .carepartner ? config.patient : ""
        snap.patients = reads.patients
        Self.fill(&snap, histories.current?.log ?? CareLinkState())
        // the pump of the one before says nothing of this one's
        if another { snap.pump = nil }
        snap.running = true
        snap.outcome = holding ? .rateLimited : (a.signedOut ? .refused : nil)
        snap.monitoring = false
        snap.heard = false
        snap.online = online
        snap.blank = false
        snap.lastUpload = nil
        snap.readings = day
        publish(snap)
        return true
    }

    /// `whose` history is the one read from now on (nil = nobody's), named as the account's people are; false = `overtaken`
    /// by another person or a sign-out meanwhile.
    private func read(_ whose: String?, config: CareLinkConfig, overtaken: () -> Bool) async -> Bool {
        if let whose {
            let history = await opened(whose)
            guard !overtaken() else { return false }
            if histories.key != whose { leave() }
            histories.read(whose, history)
            KeptHistory.reading(KeptHistory.id(.miniMed, whose), in: kept)
            if var log = histories[whose]?.log, log.name.isEmpty,
                let person = reads.patients.first(where: { $0.username == config.patient })
            {
                (log.name, log.firstName) = (person.name, person.firstName)
                histories.setLog(log, of: whose)
            }
            if reads.whose != whose {
                reads.whose = whose
                await saveReads()
            }
        } else {
            leave()
            histories.readNobody()
        }
        return !overtaken()
    }

    private static func fill(_ snap: inout CareLinkSnapshot, _ log: CareLinkState) {
        (snap.name, snap.firstName) = (log.name, log.firstName)
        snap.sensor = log.sensor
        snap.treatments = log.live
        snap.deleted = log.deleted
        snap.clock = log.clocks?.anchors.last
        snap.fromPump = log.pumpEntries
        snap.pumpLog = log.pumpLog
        snap.treatmentsRead = read(log)
    }

    private static func read(_ log: CareLinkState) -> ClosedRange<Date>? {
        log.spokenFor.map {
            Date(
                timeIntervalSince1970: TimeInterval($0.lowerBound))...Date(
                    timeIntervalSince1970: TimeInterval($0.upperBound))
        }
    }

    /// `whose` history: open already in this run, else its folder's.
    private func opened(_ whose: String) async -> OpenHistory<CareLinkState> {
        if let history = histories[whose] { return history }
        return await .open(KeptHistory.id(.miniMed, whose), new: CareLinkState(whose: whose), in: kept, clock: clock)
    }

    /// Whom it reads, or the log of `whose`'s history, couldn't be read when it was opened: once it can be, it and the one of since
    /// are one.
    private func lookAgain(_ whose: String) async {
        if let was = await accountFile.back() {
            reads = .joined(was, reads)
            await accountFile.taken()
        }
        guard let file = histories[whose]?.file, let kept = await file.back() else { return }
        histories.join(kept, of: whose)
        await file.taken()
        guard histories.key == whose, let log = histories[whose]?.log else { return }
        var snap = current
        Self.fill(&snap, log)
        publish(snap)
    }

    /// Whoever was read stays in their folder, listed from now on.
    private func leave() {
        guard let log = histories.current?.log else { return }
        KeptHistory.left(
            KeptHistory.Info(
                id: KeptHistory.id(.miniMed, histories.key), name: log.name.isEmpty ? nil : log.name,
                keptAt: Int(clock.now.timeIntervalSince1970)),
            logged: log.holds, in: kept)
    }

    /// Best effort: whom it reads comes with `set` again, whom the account follows with the next answer.
    private func saveReads() async { try? await accountFile.save(reads) }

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
        await lookAgain(histories.key)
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
        // the answer goes into the history of the person it was asked for
        let whose = CareLinkState.whose(account: a.username, patient: patient)
        guard gen == generation, let history = histories[whose] else { return Cycle(outcome: .ok) }
        var s = history.log
        var pumpUpdate: PumpUpdate?
        let display = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])
            .flatMap { CareLink.display($0, previous: s.sensor, clocks: s.clocks ?? CareLinkClocks()) }
        if let d = display {
            var batch = d.readings.map(GlucoseRange.normalised)
            if let first = batch.first {
                // an answer placed another way than what is stored (the log lost, the pump's clock read anew) never
                // doubles it: one value in one 5-minute slot is one reading (THE rank rule)
                let held =
                    (try? await history.readings.load(since: first.t.addingTimeInterval(-ReadingRank.slot))) ?? []
                batch = ReadingRank.freshSlots(stored: held, incoming: batch)
            }
            if !batch.isEmpty { try? await history.readings.correct(batch) }
            // the log as it is now, with no wait before it is set: a treatment written meanwhile stays
            guard gen == generation, let now = histories[whose]?.log else { return Cycle(outcome: .ok) }
            s = now
            if let sensor = d.sensor { s.sensor = sensor }
            s.mirror(d, at: clock.now)
            s.spoke(for: d.covers, upload: d.lastUpload)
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
            if let patient, let n = reads.patients.first(where: { $0.username == patient }), !n.name.isEmpty {
                (s.name, s.firstName) = (n.name, n.firstName)
            }
            histories.setLog(s, of: whose)
            try? await history.file.save(s)
        }
        let day = await Self.readings(history, since: clock.now.addingTimeInterval(-86_400))
        guard gen == generation else { return Cycle(outcome: .ok) }
        var snap = current
        snap.readings = day
        snap.sensor = s.sensor
        snap.clock = s.clocks?.anchors.last
        snap.fromPump = s.pumpEntries
        snap.pumpLog = s.pumpLog
        snap.treatmentsRead = Self.read(s)
        (snap.name, snap.firstName) = (s.name, s.firstName)
        snap.outcome = .ok
        snap.online = true
        online = true
        snap.monitoring = true
        snap.heard = snap.heard || display.map { $0.sensor != nil || !$0.readings.isEmpty } ?? false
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
        damaged = data != nil && account == nil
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
        damaged = false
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
        // a report may have had it renewed while this question was on its way
        switch await session(gen: gen, force: saved().map { $0.access == a.access } ?? true) {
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

    // MARK: - its reports (docs/52)

    /// Whether CareLink can be asked for reports now.
    public enum ReportGate: Equatable, Sendable {
        /// `site`: the account's own CareLink.
        case open(site: String, isCarePartner: Bool)
        case signedOut
        /// It asked to wait, in seconds.
        case busy(TimeInterval)
        case changed
        case noAnswer
    }

    /// The session, lent for the reports of `whose` account while that one is the source: nobody else signs in or renews its
    /// token. `refused`: CareLink answered 401 to the last report's token, so that one is renewed, unless it was since.
    public func reportGate(of whose: String, refused: Bool = false) async -> ReportGate {
        guard let (gate, _) = await lent(whose, refused: refused) else { return .signedOut }
        return gate
    }

    private func lent(_ whose: String, refused: Bool) async -> (ReportGate, Account?)? {
        guard let config, let a = saved(), self.whose(a, config) == whose else { return nil }
        if let holdUntil, holding { return (.busy(holdUntil.timeIntervalSince(clock.now)), nil) }
        let s = await session(gen: generation, force: refused && a.access == reported)
        // another account may have signed in meanwhile
        guard let config = self.config, let now = saved(), self.whose(now, config) == whose else { return nil }
        switch s {
        case .ready(let a): return (.open(site: a.region.careLink, isCarePartner: a.role == .carepartner), a)
        case .signedOut: return (.signedOut, nil)
        case .rateLimited(let wait): return (.busy(wait ?? CareLinkPoll.rateLimitedMin), nil)
        case .retired: return (.changed, nil)
        case .failed: return (.noAnswer, nil)
        }
    }

    /// One question to the report API, with this session's token on it. What it answers says nothing of the session: a refused
    /// report never signs anybody out. While CareLink wants to be left alone it isn't asked.
    public func report(_ request: URLRequest, of whose: String) async throws -> (
        status: Int, body: Data, headers: [String: String]
    ) {
        guard let url = request.url, CareLink.hostOK(url.absoluteString), url.path.hasPrefix("/patient/") else {
            return (404, Data(), [:])
        }
        let (gate, account) = await lent(whose, refused: false) ?? (.signedOut, nil)
        switch gate {
        case .open: break
        case .signedOut, .changed: return (401, Data(), [:])
        case .busy(let wait): return (429, Data(), ["retry-after": String(Int(wait.rounded(.up)))])
        case .noAnswer: throw URLError(online ? .cannotConnectToHost : .notConnectedToInternet)
        }
        guard let account else { return (401, Data(), [:]) }
        reported = account.access
        var asked = request
        asked.setValue("Bearer \(account.access)", forHTTPHeaderField: "Authorization")
        return try await http.send(asked)
    }

    /// Whether `whose` own is the one that is read now; asks nobody.
    public func reads(_ whose: String) -> Bool {
        guard let config, let a = saved() else { return false }
        return self.whose(a, config) == whose
    }

    /// Where the pump's stamps of `whose` were put: a report has the same ones.
    public func reportClocks(of whose: String) -> CareLinkClocks? { histories[whose]?.log.clocks }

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
}
