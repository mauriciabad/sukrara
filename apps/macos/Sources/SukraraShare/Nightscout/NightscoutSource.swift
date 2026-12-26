// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import os

/// What the Settings pane and setup's Connect ask for: the site (its root), the token or API secret, and whether
/// treatments go both ways.
public struct NightscoutConfig: Sendable, Equatable {
    public var site: String
    public var secret: String
    public var treatments: Bool
    /// The Keychain won't give the token now: the site isn't asked without it (a refusal it would count against this Mac)
    /// until the app has read it (`KeptSecret`).
    public var unreadable: Bool
    /// It won't because the person refused it.
    public var refused: Bool

    public init(
        site: String, secret: String, treatments: Bool = true, unreadable: Bool = false, refused: Bool = false
    ) {
        self.site = site
        self.secret = secret
        self.treatments = treatments
        self.unreadable = unreadable
        self.refused = refused
    }
}

/// What the app sees of the Nightscout source (one value, replaced on every change).
public struct NightscoutSnapshot: Sendable, Equatable {
    /// The last call's outcome (nil = nothing asked yet, or switched off).
    public var outcome: SourceHealth.Outcome?
    /// This Mac had a network at the last call.
    public var online: Bool
    /// The site's host as people read it ("ns.example.org"), empty while off.
    public var host: String
    /// The last 24 hours of its readings, oldest first.
    public var readings: [Reading]
    /// The site answered at least once since it was switched on: from then on its readings are the card's. *No data* counts
    /// from before that, from the moment the source is set up (`AppModel.countNoData`).
    public var monitoring: Bool
    /// This Mac's treatment log (live entries, oldest first): its own and, read-only, the site's.
    public var treatments: [Treatment]
    /// Those of the log that were deleted, here or on the site. Only this says it, never that one isn't in `treatments` any more.
    public var deleted: [Treatment] = []
    /// The ids that came from the site (read-only here: *From Nightscout · change it there*).
    public var pulled: Set<String>
    /// Treatments go both ways (the person's switch).
    public var treatmentsOn: Bool
    /// The site refused a treatment write: the token can only read (Sukrara keeps reading and stops sending).
    public var readOnly: Bool
    /// From when to when the site's treatments were read in this run, without a hole; nil = not yet. What `treatments` has
    /// from before is what an earlier run read, whole or not.
    public var treatmentsRead: ClosedRange<Date>?
    /// Entries written here that haven't reached the site as they are now.
    public var unsent: Int
    /// When the site last answered.
    public var lastAnswer: Date?
    /// The sensor the site's newest Sensor Start / Sensor Change started (nil = its life is unknown).
    public var sensor: WearerSensor?
    /// The automatic history fill (#299): what Settings › Source says of the 90 days it looks after.
    public var fill: FillStatus = .none
    /// A history read-back is running: how far back it has got (the oldest reading read so far; before the first page,
    /// where it starts). Nil: none runs.
    public var bringingBackTo: Date?
    /// The site's pump (docs/54 I1, `NightscoutPump`): who it is, nil = none found. Its updates: `pumpUpdates()`.
    public var pump: PumpSourceInfo?
    /// The Keychain won't give the token now (locked, access denied): not a refused password. It is read again by itself
    /// and on Try Again.
    public var keychainUnreadable = false
    /// It won't because the person said no when macOS asked: only they (Try Again) or the next start ask again.
    public var keychainRefused = false
    /// How far this Mac's clock is behind, while that is why the newest reading is dropped (`SourceClock`); nil = it isn't.
    public var clockBehind: TimeInterval?
    /// An answer since it was switched on had a reading or a sensor in it: from then on the sensor known is now's, not one
    /// kept from the last time this source was read (#353). An answer with neither says nothing about the sensor.
    public var heard = false
    /// The log says the site answered in an earlier run, or holds an entry of this Mac's.
    public var held = false
    /// The site answered at least once, in this run or before, or this Mac has something logged for it: only then does its
    /// address changing raise the question whose it is.
    public var everRead: Bool { held || monitoring || !readings.isEmpty }

    public init(
        outcome: SourceHealth.Outcome? = nil, online: Bool = true, host: String = "", readings: [Reading] = [],
        monitoring: Bool = false, treatments: [Treatment] = [], pulled: Set<String> = [], treatmentsOn: Bool = true,
        readOnly: Bool = false, unsent: Int = 0, lastAnswer: Date? = nil, sensor: WearerSensor? = nil
    ) {
        self.outcome = outcome
        self.online = online
        self.host = host
        self.readings = readings
        self.monitoring = monitoring
        self.treatments = treatments
        self.pulled = pulled
        self.treatmentsOn = treatmentsOn
        self.readOnly = readOnly
        self.unsent = unsent
        self.lastAnswer = lastAnswer
        self.sensor = sensor
    }

    public static let off = NightscoutSnapshot()

    /// The state the person sees at `now` (contracts/sources/health.json).
    public func health(at now: Date) -> SourceHealth.State {
        SourceHealth.state(
            outcome: outcome, online: online, newestAge: readings.last.map { now.timeIntervalSince($0.t) },
            warmingUp: SourceHealth.warming(sensor, latest: readings.last?.t, now: now))
    }
}

/// The Nightscout source as the app sees it (`NightscoutSource`; tests use it over a fake `NightscoutHTTP`).
public protocol NightscoutSourcing: HistoryKeeping {
    /// Each call is one subscriber: the current snapshot first, then every change (only the newest is buffered).
    func snapshots() async -> AsyncStream<NightscoutSnapshot>
    /// Switches it on with `config`, or off (nil). The same config again changes nothing.
    func set(_ config: NightscoutConfig?) async
    /// Try Again (and the network came back): ask the site now instead of after the wait.
    func retry() async
    /// Whether this Mac has a network (the path monitor).
    func network(online: Bool) async
    /// This Mac's clock was changed: a source that found it behind looks again, and asks at once when it is right.
    func timeChanged() async
    /// Its stored readings since `since`, oldest first (all kept).
    func readings(since: Date) async -> [Reading]
    /// The same as they are kept, to look back in without holding years of them; nil = no site is read.
    var store: (any ReadingsStoring)? { get async }
    /// An entry this Mac adds, changes or deletes (a tombstone); false = not taken (read-only from the site, or off).
    func write(_ treatment: Treatment) async -> Bool
    /// Settings › Source's *Forget* while another source is read: the site's history stays, listed with its *Delete*.
    func forget() async
    /// The same person's site moved: the history of the site at `from` goes on as `to`'s (call it before `set`).
    func move(from: String, to: String) async
    /// *Bring Back Your History* (the person's ask): the next read reads back every reading the site has, or goes on
    /// where a stopped read-back got to; a stop of theirs is lifted (#299, #302).
    func bringBack() async
    /// *Stop* on a running read-back: it ends at once, without the page under way, and sticks.
    func stopBringingBack() async
    /// The site's pump updates (docs/54 I1): the newest at once, then each read's; ends when the source is switched off.
    func pumpUpdates() async -> AsyncStream<PumpUpdate>
}

extension NightscoutSourcing {
    public var store: (any ReadingsStoring)? { get async { nil } }
}

/// Reads a Nightscout site (docs/44 step 1): the last 24 hours of glucose at first and after a gap, then what's new,
/// asking again when the next reading is due (`NightscoutPoll`); with *Treatments both ways* the site's treatments
/// arrive read-only and this Mac's own go up (`NightscoutTreatments.plan`). Each site's readings (all kept) and treatment
/// log live in their own folder under `kept` (`Histories`): another site opens its own. HTTPS only (loopback http for a
/// site on this Mac), redirects never followed, the token or secret only ever to the site's own address.
public actor NightscoutSource: NightscoutSourcing {
    private let http: any NightscoutHTTP
    /// The histories opened in this run, by the site's root, and the one read now. A round reads its site's log and sets it
    /// back with no wait in between, so a treatment written here while it talks to the site is never overwritten.
    private var histories = Histories<NightscoutState>()
    /// Where every site's folder is (`SukraraPaths.kept`).
    private let kept: URL
    private let clock: any TimeSource
    private let sleep: @Sendable (Double) async throws -> Void
    /// The wait between two pages of a read-back (`pagePause`).
    private let pause: @Sendable (Double) async throws -> Void
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "nightscout")
    /// How far back the first read (and a read after a gap) goes: the live window.
    static let backfill: TimeInterval = 86_400
    /// The days the automatic fill looks after (the glucose report's longest period; the phone's the same): it never
    /// asks further back by itself. The person's *Bring Back Your History* reads everything the site has (#302).
    public static let fillDays = 90
    /// One read-back page.
    static let page = 1000
    /// Between two pages of a read-back (s): a site is often someone's small server, and years of readings are hundreds
    /// of pages.
    public static let pagePause: TimeInterval = 1
    /// A read-back's full pages go into the store this many readings at a time (a few pages: never years in memory, and the
    /// store rewrites a file per batch, not per page).
    static let mergeEvery = 10_000
    /// The JWT is refreshed this long before it expires.
    static let jwtMargin: TimeInterval = 120

    private var config: NightscoutConfig?
    private var task: Task<Void, Never>?
    private var current = NightscoutSnapshot.off
    private var subscribers: [UUID: AsyncStream<NightscoutSnapshot>.Continuation] = [:]
    /// Bumped by every config change and Try Again: a run of an older generation publishes nothing.
    private var generation = 0
    /// How far ahead of this Mac's clock the service's was at the last answer (`NightscoutApi.ahead`), and when that put
    /// this Mac's clock behind.
    private var serviceAhead: TimeInterval?
    private var clockSeen: SourceClock.Seen?
    private var online = true
    private var jwt: (token: String, exp: TimeInterval)?
    /// The site refused a treatment write with this config: pulling goes on, pushing stops until the token changes.
    private var readOnly = false
    /// When the site's sensor events were last asked for (every `sensorEvery`; nil = not yet with this config).
    private var sensorChecked: Date?
    /// How often the newest Sensor Start / Sensor Change is asked for (the 24-hour window is read more often).
    static let sensorEvery: TimeInterval = 1800
    /// How many readings the next page of a read-back asks for (at most `page`): half as many after one that didn't come (cut
    /// short, failed), twice as many after one that did. So one always fits between two live reads in the end, however slow
    /// the site, and the read-back gets to its first reading.
    private var pageSize = NightscoutSource.page

    /// A history read-back under way (`begin`): a page at a time in the wait between two live reads (`goOn`), and glucose
    /// never waits for one (#404). A new round goes on with it; its place outlives the app in `FillMemory.wholeTo`.
    private final class ReadBack {
        /// The site's root, and its log's device: another one is a new log, the earlier one deleted.
        let site: String
        let device: String?
        /// Everything the site has, else only missing days.
        let whole: Bool
        let from: Date
        let until: Date
        /// Everything from here on was read (ms): the next page is what comes before.
        var upper: Int64
        /// Read and not stored yet.
        var pending: [Reading] = []
        /// How far back what is stored reaches: where a read-back of everything goes on.
        var storedTo: Date
        var pages = 0
        /// Its end is being saved.
        var over = false

        init(site: String, device: String?, whole: Bool, from: Date, until: Date) {
            self.site = site
            self.device = device
            self.whole = whole
            self.from = from
            self.until = until
            upper = Int64(until.timeIntervalSince1970 * 1000)
            storedTo = until
        }
    }

    private var readBack: ReadBack?

    /// What the pump read remembers between calls (in memory: the pump hub keeps the history).
    private struct PumpMemory {
        /// The newest `devicestatus` per device.
        var statuses: [String: [String: Any]] = [:]
        /// The newest `devicestatus` time read (epoch s), 0 = none yet.
        var statusSince: Int64 = 0
        var profile: [String: Any]?
        /// Each part's and long mode's newest treatment (the window doesn't reach a set changed days ago).
        var newest: [[String: Any]] = []
        /// When the profile and the newest events were last asked for.
        var checked: Date?
    }

    private var pumpMemory = PumpMemory()
    private var lastPump: PumpUpdate?
    private var pumpSubscribers: [UUID: AsyncStream<PumpUpdate>.Continuation] = [:]
    /// The pump's first `devicestatus` read (a day of a loop's 5-min uploads, a second device's too) and the next ones.
    static let statusFirst = 600
    static let statusNext = 60
    /// How often the profile and the parts' and long modes' newest treatments are asked for (and a pump looked for).
    static let pumpEvery: TimeInterval = 1800
    /// The treatments whose newest may lie before the window, with how many to ask for: the parts (a set changed days
    /// ago), and the modes that last (AAPS's running mode, overrides, Trio's open-ended ones, a profile switch).
    static let pumpEvents: [(String, Int)] = [
        ("Site Change", 1), ("Insulin Change", 1), ("Pump Battery Change", 1), ("OpenAPS Offline", 10),
        ("Temporary Override", 3), ("Exercise", 3), ("Profile Switch", 3),
    ]

    public init(
        http: any NightscoutHTTP, kept: URL, clock: any TimeSource = SystemClock(),
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
        pause: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.http = http
        self.kept = kept
        self.clock = clock
        self.sleep = sleep
        self.pause = pause
    }

    /// The source with every site's folder under `kept`.
    public static func files(
        kept: URL, http: any NightscoutHTTP = URLSessionNightscoutHTTP(), clock: any TimeSource
    ) -> NightscoutSource {
        NightscoutSource(http: http, kept: kept, clock: clock)
    }

    public func snapshots() -> AsyncStream<NightscoutSnapshot> {
        let (stream, continuation) = AsyncStream.makeStream(
            of: NightscoutSnapshot.self, bufferingPolicy: .bufferingNewest(1))
        let id = UUID()
        subscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        continuation.yield(current)
        return stream
    }

    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }

    public func pumpUpdates() -> AsyncStream<PumpUpdate> {
        let (stream, continuation) = AsyncStream.makeStream(of: PumpUpdate.self)
        let id = UUID()
        pumpSubscribers[id] = continuation
        continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribePump(id) } }
        if let lastPump { continuation.yield(lastPump) }
        return stream
    }

    private func unsubscribePump(_ id: UUID) { pumpSubscribers[id] = nil }

    public func set(_ config: NightscoutConfig?) async {
        guard config != self.config else { return }
        if config?.secret != self.config?.secret || config?.site != self.config?.site {
            jwt = nil
            readOnly = false
            sensorChecked = nil
            // another site's pump says nothing of this one's
            pumpMemory = PumpMemory()
            lastPump = nil
        }
        if config == nil {
            for c in pumpSubscribers.values { c.finish() }
            pumpSubscribers = [:]
            lastPump = nil
        }
        if config.map(Self.root) != readBack?.site { readBack = nil }
        self.config = config
        task?.cancel()
        task = nil
        generation += 1
        guard let config else {
            publish(.off)
            return
        }
        // `retry`: the network may have come back while the history opened, and started a loop of its own
        if await open(config) { await retry() }
    }

    public func retry() async {
        guard let config else { return }
        task?.cancel()
        generation += 1
        start(config)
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
        if back { await retry() }
    }

    public func timeChanged() async {
        guard current.clockBehind != nil else { return }
        guard let clockSeen else {
            var s = current
            s.clockBehind = clock.behind
            return publish(s)
        }
        var s = current
        s.clockBehind = clockSeen.left(now: clock.now, monotonic: clock.monotonic)
        guard s.clockBehind != current.clockBehind else { return }
        publish(s)
        // right again: the readings dropped meanwhile come now
        if s.clockBehind == nil { await retry() }
    }

    public func readings(since: Date) async -> [Reading] {
        await Self.readings(histories.current, since: since)
    }

    public var store: (any ReadingsStoring)? { histories.current?.readings }

    private static func readings(_ history: OpenHistory<NightscoutState>?, since: Date) async -> [Reading] {
        (try? await history?.readings.load(since: since)) ?? []
    }

    public func deleted(_ id: String) async {
        let keys = histories.keys(of: id, .nightscout)
        guard !keys.isEmpty else { return }
        let read = config != nil && keys.contains(histories.key)
        if read {
            task?.cancel()
            task = nil
            generation += 1
            readBack = nil
        }
        for key in keys {
            histories.setLog(NightscoutState(site: key), of: key)
            await histories[key]?.empty()
        }
        // what a round still wrote after the app took the folder
        KeptHistory.delete(id, in: kept)
        // the site read is read on, into a new one
        guard read, let config, await open(config) else { return }
        await retry()
    }

    public func write(_ treatment: Treatment) async -> Bool {
        // only into the log of the site read (another's may still be opening)
        guard let config, let history = histories[Self.root(config)] else { return false }
        let root = Self.root(config)
        var s = history.log
        if s.ledger.pulled.contains(treatment.id) { return false }
        if let have = s.entries[treatment.id], have.u >= treatment.u { return true }
        var t = treatment
        t.o = .here
        let before = s.entries[t.id]
        s.write(t)
        // in memory first: another write meanwhile goes on from this one
        histories.setLog(s, of: root)
        do { try await history.file.save(s) } catch {
            // an entry this Mac couldn't store isn't in the log: the windows say so instead of showing it
            if var now = histories[root]?.log {
                now.entries[t.id] = before
                histories.setLog(now, of: root)
            }
            return false
        }
        guard reads(root) else { return true }
        await publishLog(s)
        if config.treatments && !readOnly { await retry() }  // up now, not at the next reading
        return true
    }

    // MARK: - the loop

    private func start(_ config: NightscoutConfig) {
        let gen = generation
        task = Task { [weak self] in await self?.run(config, gen: gen) }
    }

    /// The site's own history from now on, and the snapshot's first values; false = another config came meanwhile.
    private func open(_ config: NightscoutConfig) async -> Bool {
        let root = Self.root(config)
        let history = await opened(root)
        guard self.config == config else { return false }
        if histories.key != root { leave() }
        histories.read(root, history)
        KeptHistory.reading(KeptHistory.id(.nightscout, root), in: kept)
        let day = await day(root)
        guard self.config == config, let log = histories[root]?.log else { return false }
        var snap = NightscoutSnapshot(
            online: online, host: NightscoutSite.parse(config.site).host, treatmentsOn: config.treatments)
        snap.readings = day
        snap.keychainUnreadable = config.unreadable
        snap.keychainRefused = config.refused
        fill(&snap, log)
        publish(snap)
        return true
    }

    private static func root(_ config: NightscoutConfig) -> String { NightscoutSite.parse(config.site).root }

    /// `root`'s history: open already in this run, else its folder's. A log of another address moved here (`move`) and the
    /// app ended before it said so.
    private func opened(_ root: String) async -> OpenHistory<NightscoutState> {
        if let history = histories[root] { return history }
        var history = await OpenHistory.open(
            KeptHistory.id(.nightscout, root), new: NightscoutState(site: root), in: kept, clock: clock)
        if history.log.site != root { history.log.move(to: root) }
        return history
    }

    /// `config`'s site's log as it is now; before it is open, an empty one (`save` then drops it).
    private func log(for config: NightscoutConfig) -> NightscoutState {
        let root = Self.root(config)
        return histories[root]?.log ?? NightscoutState(site: root)
    }

    /// `root` is the site read now (not one a round under way still reads).
    private func reads(_ root: String) -> Bool { config.map(Self.root) == root }

    /// `s` as its own site's log: in memory at once (every read after this sees it), then in `state.json`.
    private func save(_ s: NightscoutState) async {
        guard let history = histories[s.site] else { return }
        histories.setLog(s, of: s.site)
        try? await history.file.save(s)
    }

    /// The site read stays in its folder, listed from now on.
    private func leave() {
        guard let log = histories.current?.log else { return }
        KeptHistory.left(
            KeptHistory.Info(
                id: KeptHistory.id(.nightscout, histories.key), name: NightscoutSite.parse(histories.key).host,
                keptAt: Int(clock.now.timeIntervalSince1970)),
            logged: log.holds, in: kept)
    }

    /// Settings › Source's *Forget* (Nightscout not the source): the site's history stays, listed with its *Delete*; the
    /// address and token go with the app's settings.
    public func forget() async {
        guard config == nil else { return }
        leave()
        histories.readNobody()
    }

    /// The same person's site moved to another address: its folder takes the new one's name and its log says so. Everything it
    /// has is read back once, and its first read settles each entry there and here (`NightscoutState.arrive`). What this Mac
    /// already had of the new address joins it (`NightscoutState.move`).
    ///
    /// A disk that refuses the move (full) leaves both as they are: the new address starts its own history, and the earlier
    /// one is listed with *Also saved on this Mac*.
    public func move(from: String, to: String) async {
        let old = NightscoutSite.parse(from).root
        let new = NightscoutSite.parse(to).root
        guard old != new else { return }
        // nothing more of the old address: a round under way is dropped as another site's
        task?.cancel()
        task = nil
        generation += 1
        config = nil
        readBack = nil
        let (oldID, newID) = (KeptHistory.id(.nightscout, old), KeptHistory.id(.nightscout, new))
        if FileManager.default.fileExists(atPath: KeptHistory.folder(oldID, in: kept).path) {
            let was = await opened(old)
            let had = await opened(new)
            do {
                let there = try await had.readings.load(since: .distantPast)
                if !there.isEmpty { try await was.readings.merge(there) }
                var log = was.log
                log.move(to: new, joining: had.log.holds ? had.log : nil)
                try await was.file.save(log)
                // from here on the earlier history has both, whether the folder takes its new name or not
                var both = log
                both.move(to: old)
                histories.setLog(both, of: old)
                try KeptHistory.rename(oldID, to: newID, in: kept)
                histories.close { $0 == old || $0 == new }
            } catch {
                Self.log.error("nightscout: a site's history couldn't move to its new address")
                leave()
            }
        }
        histories.readNobody()
    }

    private func run(_ config: NightscoutConfig, gen: Int) async {
        let site = NightscoutSite.parse(config.site)
        guard let root = site.url else {
            publish(outcome: .notFound, gen: gen)
            return
        }
        // the token first: the app hands the source a new config once the Keychain gives it
        guard !config.unreadable else { return }
        var failures = 0
        while !Task.isCancelled && gen == generation {
            var retryAfter: TimeInterval?
            var refused = false
            do {
                try await pull(root, config: config, gen: gen)
                failures = 0
                await begin(config, gen: gen)
            } catch let f as Failure {
                guard !Task.isCancelled, gen == generation else { return }
                failures += 1
                retryAfter = f.retryAfter
                refused = f.outcome == .refused
                if f.offline { online = false }
                Self.log.info("nightscout: \(f.outcome.rawValue, privacy: .public)")
                publish(outcome: f.outcome, gen: gen)
                // it asks for fewer calls: the history waits as after a page it refused so
                if f.outcome == .rateLimited, let b = readBack { await end(b, .failed) }
            } catch {
                return
            }
            let readings = current.readings
            let wait = NightscoutPoll.wait(
                now: clock.now.timeIntervalSince1970, newest: readings.last?.t.timeIntervalSince1970,
                previous: readings.dropLast().last?.t.timeIntervalSince1970, failures: failures,
                retryAfter: retryAfter, refused: refused)
            let answered = failures == 0
            do {
                // the history comes back in the wait for the next reading, never while the site fails; what ends the wait
                // (the reading is due, a new round) cancels the page under way: leaving this scope does
                async let _ = answered ? goOn(root, config: config, gen: gen) : ()
                try await sleep(wait)
            } catch { return }
        }
    }

    /// One call's failure, classified (contracts/sources/health.json).
    struct Failure: Error {
        var outcome: SourceHealth.Outcome
        var retryAfter: TimeInterval?
        var offline = false
    }

    /// Readings since the newest stored one (24 hours at first and after a gap), then the treatments both ways.
    private func pull(_ root: URL, config: NightscoutConfig, gen: Int) async throws {
        let now = clock.now
        let newest = current.readings.last?.t
        let since = max(newest ?? .distantPast, now.addingTimeInterval(-Self.backfill))
        let minutes = Int(now.timeIntervalSince(since) / 60) + 10
        let body = try await call(
            NightscoutApi.entries(root, sinceMs: Int64(since.timeIntervalSince1970 * 1000), count: min(2000, minutes)),
            config: config)
        let s = log(for: config)
        guard let json = try? JSONSerialization.jsonObject(with: body),
            let entries = NightscoutEntries.parse(json, device: s.device)
        else { throw Failure(outcome: .server) }
        clock.heard(answer: entries.map { Date(timeIntervalSince1970: $0.t) })
        let latest = max(now, clock.now).timeIntervalSince1970 + 60
        let readings = entries.compactMap { e -> Reading? in
            // a clock ahead of this Mac's: dropped (no reading from the future); LO / HI as the flags
            guard e.mgdl >= 1, e.mgdl <= 1000, e.t <= latest else { return nil }
            return GlucoseRange.normalised(e.reading)
        }
        // another site meanwhile: these may be another person's
        guard reads(s.site), let history = histories[s.site] else { return }
        if !readings.isEmpty { try? await history.readings.merge(readings) }
        let day = await day(s.site)
        guard gen == generation else { return }
        var snap = current
        snap.readings = day
        snap.outcome = .ok
        snap.online = true
        online = true
        snap.monitoring = true
        snap.heard = snap.heard || !entries.isEmpty
        snap.lastAnswer = now
        snap.clockBehind = clockBehind(newest: entries.map(\.t).max().map { Date(timeIntervalSince1970: $0) })
        publish(snap)
        var window = config.treatments ? await syncTreatments(root, config: config, gen: gen) : nil
        await readSensor(root, window: window, config: config, gen: gen)
        if window == nil && pumpDue(now) {
            let body = try? await call(
                NightscoutApi.treatments(root, since: now.timeIntervalSince1970 - Self.backfill), config: config)
            window = body.flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [[String: Any]] }
        }
        await readPump(root, window: window, config: config, gen: gen)
    }

    /// Whether this Mac's clock is behind, from the newest date in an answer and the service's own time.
    private func clockBehind(newest: Date?) -> TimeInterval? {
        // put right by what this source says: its readings are taken in all the same (`HeardClock`)
        if let behind = clock.behind {
            clockSeen = nil
            return behind
        }
        let now = clock.now
        let behind = SourceClock.behind(ahead: serviceAhead, newest: newest, now: now)
        clockSeen = behind.map { SourceClock.Seen(behind: $0, now: now, monotonic: clock.monotonic) }
        return behind
    }

    /// Whether the pump read runs this call: a pump known on this site, or the check every `pumpEvery`.
    private func pumpDue(_ now: Date) -> Bool {
        current.pump != nil || pumpMemory.checked.map { now.timeIntervalSince($0) >= Self.pumpEvery } ?? true
    }

    /// The site's pump (docs/54 I1): its `devicestatus` since the last one read (the last day at first, at most
    /// `statusFirst`), every `pumpEvery` its profile and each part's and long mode's newest treatment, and the
    /// treatments' `window`, mapped by `NightscoutPump` into one update for the pump hub. Nothing is asked while no
    /// pump was found except the check every `pumpEvery`; a failure keeps what the hub has.
    private func readPump(_ root: URL, window: [[String: Any]]?, config: NightscoutConfig, gen: Int) async {
        let now = clock.now
        guard pumpDue(now) else { return }
        let t = Int64(now.timeIntervalSince1970)
        let first = pumpMemory.statusSince == 0
        let since = first ? t - Int64(Self.backfill) : max(pumpMemory.statusSince, t - Int64(Self.backfill))
        guard
            let body = try? await call(
                NightscoutApi.devicestatus(
                    root, since: TimeInterval(since), count: first ? Self.statusFirst : Self.statusNext),
                config: config),
            let fresh = (try? JSONSerialization.jsonObject(with: body)) as? [[String: Any]], gen == generation
        else { return }
        if pumpMemory.checked.map({ now.timeIntervalSince($0) >= Self.pumpEvery }) ?? true {
            pumpMemory.checked = now
            if let p = try? await call(NightscoutApi.profile(root), config: config),
                let doc = (try? JSONSerialization.jsonObject(with: p)) as? [String: Any]
            {
                pumpMemory.profile = doc
            }
            var newest: [[String: Any]] = []
            for (event, n) in Self.pumpEvents {
                guard let e = try? await call(NightscoutApi.newest(root, eventType: event, count: n), config: config),
                    let list = (try? JSONSerialization.jsonObject(with: e)) as? [[String: Any]]
                else { continue }
                newest += list
            }
            pumpMemory.newest = newest
            guard gen == generation else { return }
        }
        // every document of this read (the active-insulin series), the newest per device kept for the next
        let known = Array(pumpMemory.statuses.values)
        for d in fresh {
            guard let dt = NightscoutPump.time(d) else { continue }
            let dev = d["device"] as? String ?? "?"
            if (pumpMemory.statuses[dev].flatMap(NightscoutPump.time) ?? .min) <= dt { pumpMemory.statuses[dev] = d }
            pumpMemory.statusSince = max(pumpMemory.statusSince, dt)
        }
        // the window read in full (not capped): the update covers what it holds, so what the site deleted goes
        let windowFrom = window.flatMap { $0.count < NightscoutApi.treatmentsCount ? t - Int64(Self.backfill) : nil }
        let read = NightscoutPump.read(
            statuses: known + fresh, treatments: (window ?? []) + pumpMemory.newest, profile: pumpMemory.profile,
            now: t,
            windowFrom: windowFrom)
        var info = read?.info
        info?.id = NightscoutPump.sourceId(root: NightscoutSite.parse(config.site).root)
        // the update first: a hub that attaches on the snapshot gets it at once
        if let update = read?.update {
            lastPump = update
            for c in pumpSubscribers.values { c.yield(update) }
        }
        if current.pump != info {
            if let read { Self.log.info("nightscout: pump from \(read.uploader.rawValue, privacy: .public)") }
            var snap = current
            snap.pump = info
            publish(snap)
        }
    }

    /// The sensor's life from the site's Sensor Start / Sensor Change (contracts/sources/nightscout/sensor-life.json),
    /// whether or not treatments go both ways: the newest of each asked for at the first call and every 30 min (the
    /// answer then holds, a deleted one included); in between, a newer one in the 24-hour window read for the
    /// treatments. Kept in `state.json`. A failure keeps the last one known.
    private func readSensor(_ root: URL, window: [[String: Any]]?, config: NightscoutConfig, gen: Int) async {
        let now = clock.now
        var life = log(for: config).sensor
        if sensorChecked.map({ now.timeIntervalSince($0) >= Self.sensorEvery }) ?? true {
            var docs = window ?? []
            for event in ["Sensor Start", "Sensor Change"] {
                guard let body = try? await call(NightscoutApi.newest(root, eventType: event), config: config),
                    let list = (try? JSONSerialization.jsonObject(with: body)) as? [[String: Any]]
                else { return }
                docs += list
            }
            guard gen == generation else { return }
            sensorChecked = now
            life = NightscoutSensorLife.life(site: docs, now: now.timeIntervalSince1970)
        } else if let newer = NightscoutSensorLife.life(site: window ?? [], now: now.timeIntervalSince1970),
            newer.start > life?.start ?? .min || (newer.start == life?.start && newer.id != life?.id)
        {
            life = newer
        }
        // the log as it is now: what was written while the site answered stays
        var s = log(for: config)
        if life != s.sensor {
            s.sensor = life
            await save(s)
        }
        var snap = current
        snap.sensor = life?.sensor
        snap.heard = snap.heard || life != nil
        guard reads(s.site), snap != current else { return }
        publish(snap)
    }

    /// The site's treatments of the last 24 hours against this Mac's log (`NightscoutTreatments.plan`). A failure
    /// here never stops the glucose: the next round tries again. What the read can't show isn't a deletion: an entry of this
    /// Mac's it lacks is asked for by its identifier (its time may be another day's now), and nothing is concluded about
    /// another app's from before the oldest document of an answer that is cut off.
    /// Returns the documents read (nil when the read failed), for the sensor's life.
    @discardableResult
    private func syncTreatments(_ root: URL, config: NightscoutConfig, gen: Int) async -> [[String: Any]]? {
        let now = clock.now.timeIntervalSince1970
        let window = Int64(now - Self.backfill)...Int64(now + 600)
        // from a second earlier: what is as old as the window is in the answer, whatever the fraction of a second
        let since = TimeInterval(window.lowerBound - 1)
        guard let body = try? await call(NightscoutApi.treatments(root, since: since), config: config),
            let docs = (try? JSONSerialization.jsonObject(with: body)) as? [[String: Any]], gen == generation
        else { return nil }
        var site = docs
        for id in log(for: config).unseen(in: docs, window: window) {
            guard let found = try? await copies(root, identifier: id, config: config) else { return nil }
            site += found
        }
        guard gen == generation else { return nil }
        let ms = Int64(now * 1000)
        // the log as it is now, with no wait from here to its save: an entry written here while this round asked the site is
        // never overwritten by an older copy
        var s = log(for: config)
        s.arrive(site, window: window, at: ms)
        var plan = s.plan(site, window: window)
        let oldest =
            docs.count >= NightscoutApi.treatmentsCount ? docs.compactMap(NightscoutPump.time).min() : nil
        if let oldest {
            plan.delete.removeAll { s.ledger.pulled.contains($0) && (s.entries[$0]?.t ?? .min) <= oldest }
        }
        s.apply(plan, at: ms)
        s.saw(site, window: window)
        await save(s)
        guard reads(s.site) else { return nil }
        await publishLog(s, readFrom: TimeInterval(oldest ?? window.lowerBound), to: now)
        guard !readOnly, !(plan.push.isEmpty && plan.remove.isEmpty) else { return docs }
        // what went up, recorded into the log as it is then: an entry written here meanwhile (Add Treatment while this
        // round talks to the site) must not be overwritten by this round's older copy
        var sent: [String: Int64?] = [:]
        for id in plan.push {
            guard let t = s.entries[id], gen == generation else { break }
            switch await upsert(root, t, device: s.device, config: config) {
            case .ok: sent[id] = .some(t.u)
            case .refused: readOnly = true
            case .failed: break
            }
            if readOnly { break }
        }
        if !readOnly {
            for id in plan.remove where gen == generation {
                switch await remove(root, identifier: id, config: config) {
                case .ok: sent[id] = .some(nil)
                case .refused: readOnly = true
                case .failed: break
                }
                if readOnly { break }
            }
        }
        var latest = log(for: config)
        for (id, u) in sent { latest.ledger.pushed[id] = u }
        await save(latest)
        guard reads(latest.site) else { return nil }
        await publishLog(latest)
        return docs
    }

    /// Upsert by identifier (as Android's upload): the site's copies that moved or changed kind are deleted, then the
    /// document goes up, unless the site already has it as it is (sent through another address of the site, or before this
    /// Mac could save that it was): a treatment never goes up twice. The outcome: ok, refused (the token can only read), or
    /// another failure.
    private func upsert(_ root: URL, _ t: Treatment, device: String, config: NightscoutConfig) async -> WriteResult {
        let doc = NightscoutTreatments.document(t, device: device)
        do {
            var there = false
            for old in try await copies(root, identifier: t.id, config: config) {
                let moved = old["created_at"] as? String != doc["created_at"] as? String
                let retyped = old["eventType"] as? String != doc["eventType"] as? String
                if moved || retyped, let id = old["_id"] as? String {
                    _ = try await call(NightscoutApi.delete(root, documentId: id), config: config)
                } else if !moved, !retyped, NightscoutTreatments.says(old, t) {
                    there = true
                }
            }
            if there { return .ok }
            let data = try JSONSerialization.data(withJSONObject: [doc])
            _ = try await call(NightscoutApi.post(root, treatment: data), config: config)
            return .ok
        } catch let f as Failure {
            return f.outcome == .refused ? .refused : .failed
        } catch {
            return .failed
        }
    }

    private func remove(_ root: URL, identifier: String, config: NightscoutConfig) async -> WriteResult {
        do {
            for old in try await copies(root, identifier: identifier, config: config) {
                if let id = old["_id"] as? String {
                    _ = try await call(NightscoutApi.delete(root, documentId: id), config: config)
                }
            }
            return .ok
        } catch let f as Failure {
            return f.outcome == .refused ? .refused : .failed
        } catch {
            return .failed
        }
    }

    private enum WriteResult { case ok, refused, failed }

    private func copies(_ root: URL, identifier: String, config: NightscoutConfig) async throws -> [[String: Any]] {
        let body = try await call(NightscoutApi.treatments(root, identifier: identifier), config: config)
        // an answer that isn't a list says nothing: never that there are none
        guard let list = (try? JSONSerialization.jsonObject(with: body)) as? [[String: Any]] else {
            throw Failure(outcome: .server)
        }
        return list.filter { $0["_id"] != nil }
    }

    // MARK: - calls

    /// One signed call; with a token a 401 gets a fresh JWT and one more try. Throws the classified failure.
    private func call(_ request: URLRequest, config: NightscoutConfig) async throws -> Data {
        var answer = try await send(request, headers: try await auth(config, fresh: false))
        if answer.status == 401, case .token = NightscoutAuth.of(config.secret) {
            answer = try await send(request, headers: try await auth(config, fresh: true))
        }
        if let outcome = NightscoutApi.outcome(status: answer.status) {
            throw Failure(outcome: outcome, retryAfter: NightscoutApi.retryAfter(answer.headers, now: clock.now))
        }
        return answer.body
    }

    private func send(_ request: URLRequest, headers: [String: String]) async throws -> (
        status: Int, body: Data, headers: [String: String]
    ) {
        var r = request
        for (k, v) in headers { r.setValue(v, forHTTPHeaderField: k) }
        do {
            let answer = try await http.send(r)
            serviceAhead = NightscoutApi.ahead(answer.headers, now: clock.now)
            if let serviceAhead { clock.served(clock.now.addingTimeInterval(serviceAhead)) }
            return answer
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if Task.isCancelled { throw CancellationError() }
            throw Failure(outcome: .network, offline: NightscoutApi.isOffline(error))
        }
    }

    /// The headers that sign a call: the hashed API secret, or `Bearer` with a JWT for the token (asked when there is
    /// none, it is about to expire, or `fresh`).
    private func auth(_ config: NightscoutConfig, fresh: Bool) async throws -> [String: String] {
        switch NightscoutAuth.of(config.secret) {
        case .secret(let secret): return secret.isEmpty ? [:] : NightscoutApi.secretHeaders(secret)
        case .token(let token):
            let now = clock.now.timeIntervalSince1970
            if !fresh, let jwt, now < jwt.exp - Self.jwtMargin { return ["Authorization": "Bearer \(jwt.token)"] }
            guard let root = NightscoutSite.parse(config.site).url else { throw Failure(outcome: .notFound) }
            let answer = try await send(NightscoutApi.jwt(root, token: token), headers: [:])
            if let outcome = NightscoutApi.outcome(status: answer.status) {
                throw Failure(outcome: outcome, retryAfter: NightscoutApi.retryAfter(answer.headers, now: clock.now))
            }
            guard let obj = (try? JSONSerialization.jsonObject(with: answer.body)) as? [String: Any],
                let token = obj["token"] as? String
            else { throw Failure(outcome: .server) }
            let exp = (obj["exp"] as? NSNumber)?.doubleValue ?? now + 3600
            jwt = (token, exp)
            return ["Authorization": "Bearer \(token)"]
        }
    }

    // MARK: - publishing

    private func publish(_ snapshot: NightscoutSnapshot) {
        current = snapshot
        for c in subscribers.values { c.yield(snapshot) }
    }

    private func publish(outcome: SourceHealth.Outcome, gen: Int) {
        guard gen == generation else { return }
        var s = current
        s.outcome = outcome
        s.online = online
        publish(s)
    }

    /// `readFrom`, `to`: what of the site's treatments was just read.
    private func publishLog(_ log: NightscoutState, readFrom: TimeInterval? = nil, to: TimeInterval = 0) async {
        var s = current
        fill(&s, log)
        if let readFrom {
            let from = min(Date(timeIntervalSince1970: readFrom), Date(timeIntervalSince1970: to))
            let before = s.treatmentsRead.flatMap { $0.contains(from) ? $0.lowerBound : nil }
            s.treatmentsRead = min(before ?? from, from)...Date(timeIntervalSince1970: to)
        }
        guard s != current else { return }
        publish(s)
    }

    private func fill(_ snap: inout NightscoutSnapshot, _ log: NightscoutState) {
        snap.fill = FillStatus.of(
            online: snap.monitoring, running: snap.bringingBackTo != nil,
            memory: HistoryFill.memory(log.fill, for: log.site))
        snap.sensor = log.sensor?.sensor
        snap.held = log.fill != nil || log.moved == true || !log.entries.isEmpty
        snap.treatments = log.live
        snap.deleted = log.deleted
        snap.pulled = log.ledger.pulled
        snap.readOnly = readOnly
        snap.unsent = log.unsent
    }

    public func bringBack() async {
        // missing days only: everything is read now, those too
        if readBack?.whole == false { readBack = nil }
        if let config, histories[Self.root(config)] != nil {
            var s = log(for: config)
            s.fill = HistoryFill.ask(HistoryFill.memory(s.fill, for: s.site), now: clock.now)
            await save(s)
        }
        await retry()
    }

    public func stopBringingBack() async {
        if let b = readBack { await end(b, .stopped) }
    }

    /// After a live read that worked, the history read-back (#299, `HistoryFill.plan`) when none is under way and one is
    /// due: everything the site has, once (at the site's first read, or the person's *Bring Back Your History*, #302), going
    /// on where it got to after the app ended, a failure or a stop (`FillMemory.wholeTo`, kept as each batch is stored); then
    /// the missing days of the last `fillDays` (due, older than the live window, never a settled day; never older ones by
    /// itself). `goOn` reads it.
    private func begin(_ config: NightscoutConfig, gen: Int) async {
        let now = clock.now
        let zone = TimeZone.current
        let s = log(for: config)
        guard gen == generation, let history = histories[s.site] else { return }
        if let b = readBack {
            // a new round, the snapshot's too when the token changed
            if current.bringingBackTo == nil, !b.over {
                publish(bringingBackTo: Date(timeIntervalSince1970: Double(b.upper) / 1000))
            }
            return
        }
        let memory = HistoryFill.memory(s.fill, for: s.site)
        let status = FillStatus.of(online: current.monitoring, running: false, memory: memory)
        if current.fill != status {
            var snap = current
            snap.fill = status
            publish(snap)
        }
        let liveFrom = now.addingTimeInterval(-Self.backfill)
        let from: Date
        let until: Date
        var m = memory
        m.triedAt = now.timeIntervalSince1970
        // the Mac never asks whose glucose: the site is always the one it reads for itself
        switch HistoryFill.plan(memory, own: true, now: now) {
        case .none: return
        case .whole(let to):
            from = Date(timeIntervalSince1970: 0)
            until = min(to, liveFrom)
            m = HistoryFill.reached(m, until)
        case .missing:
            let held = HistoryFill.slots(
                await Self.readings(history, since: now.addingTimeInterval(-Double(Self.fillDays + 1) * 86_400)))
            let days = HistoryFill.missing(
                now: now, zone: zone, slots: held, settled: memory.settled, days: Self.fillDays, asked: memory.asked)
            guard gen == generation, let first = days.first, let last = days.last else { return }
            from = HistoryFill.start(first, zone)
            until = min(HistoryFill.start(HistoryFill.shift(last, by: 1, zone), zone), liveFrom)
            let lookBack = Self.lookBack(now, zone)
            for d in days { m.asked[d] = now.timeIntervalSince1970 }
            m.asked = m.asked.filter { $0.key >= lookBack }
        }
        let whole = from.timeIntervalSince1970 <= 0
        let b = ReadBack(site: s.site, device: s.device, whole: whole, from: from, until: until)
        readBack = b
        // the log as it is now, with no wait before the save (a treatment written meanwhile stays)
        var start = log(for: config)
        start.fill = m
        await save(start)
        guard gen == generation, readBack === b else { return }
        let span =
            whole
            ? "everything before \(HistoryFill.day(of: until, zone))" : "\(Int(until.timeIntervalSince(from) / 3600)) h"
        Self.log.info("nightscout: bringing back \(span, privacy: .public)")
        publish(bringingBackTo: until)
    }

    /// The first day the fill looks after: nothing before it is asked by itself or settled.
    private static func lookBack(_ now: Date, _ zone: TimeZone) -> String {
        HistoryFill.shift(HistoryFill.day(of: now, zone), by: -(fillDays - 1), zone)
    }

    private func publish(bringingBackTo t: Date) {
        var snap = current
        snap.bringingBackTo = t
        snap.fill = .running
        publish(snap)
    }

    /// The read-back's pages, newest first, `pagePause` between two, for as long as the wait between two live reads lasts:
    /// its end cancels this.
    private func goOn(_ root: URL, config: NightscoutConfig, gen: Int) async {
        while let b = readBack, !b.over {
            if b.pages > 0 { try? await pause(Self.pagePause) }
            guard goesOn(b, gen: gen) else { return }
            await page(b, root, config: config, gen: gen)
        }
    }

    /// Whether `b`'s next page is still wanted: not once the live read is due or a new round began (it goes on in the next
    /// wait), it was stopped, or another site or a new log is read.
    private func goesOn(_ b: ReadBack, gen: Int) -> Bool {
        gen == generation && !Task.isCancelled && readBack === b && !b.over
    }

    /// `b`'s next page.
    private func page(_ b: ReadBack, _ root: URL, config: NightscoutConfig, gen: Int) async {
        let sinceMs = Int64(b.from.timeIntervalSince1970 * 1000)
        guard b.upper > sinceMs else { return await end(b, .done) }
        let count = pageSize
        pageSize = max(1, count / 2)
        let body = try? await call(
            NightscoutApi.entries(root, sinceMs: sinceMs, count: count, untilMs: b.upper), config: config)
        // no longer wanted: not a failure, and its place stays before it
        guard goesOn(b, gen: gen) else { return }
        guard let body, let json = try? JSONSerialization.jsonObject(with: body), let raw = json as? [Any]
        else { return await end(b, .failed) }
        // nil: not one of them has a number. That is the site failing, unless the page leads further back
        let entries = NightscoutEntries.parse(json, device: b.device)
        let dates = raw.compactMap { (($0 as? [String: Any])?["date"] as? NSNumber)?.int64Value }
        guard entries != nil || raw.count >= count && !dates.isEmpty else { return await end(b, .failed) }
        pageSize = min(Self.page, count * 2)
        b.pages += 1
        let latest = clock.now.timeIntervalSince1970 + 60
        let readings = (entries ?? []).compactMap { e -> Reading? in
            guard e.mgdl >= 1, e.mgdl <= 1000, e.t <= latest else { return nil }
            return GlucoseRange.normalised(e.reading)
        }
        b.pending += readings
        // a full page with no glucose left (this Mac's own uploads, a sensor's error codes) still leads further back
        guard let next = readings.map({ Int64($0.t.timeIntervalSince1970 * 1000) }).min() ?? dates.min(),
            raw.count >= count, next < b.upper
        else { return await end(b, .done) }
        b.upper = next
        publish(bringingBackTo: Date(timeIntervalSince1970: Double(next) / 1000))
        // a small page is a slow site's: at once, or the app would end before there is enough to store, time after time
        if b.pending.count >= Self.mergeEvery || count < Self.page {
            guard await store(b) else { return await end(b, .failed) }
            if b.whole, readBack === b { await keep(reached: b.storedTo, config: config) }
        }
    }

    /// What `b` has read goes into its site's store; false = the disk refused it: its place stays before it, and it is asked
    /// for again.
    private func store(_ b: ReadBack) async -> Bool {
        let reached = Date(timeIntervalSince1970: Double(b.upper) / 1000)
        let batch = b.pending
        if !batch.isEmpty {
            guard let store = histories[b.site]?.readings, (try? await store.merge(batch)) != nil else { return false }
            // a new round may have read a page meanwhile
            b.pending.removeFirst(batch.count)
        }
        b.storedTo = min(b.storedTo, reached)
        return true
    }

    private enum End { case done, stopped, failed }

    /// `b` ended: at its last page, by the person's *Stop* (what came stays, the page under way is dropped, and it sticks), or
    /// with a page that failed or that the disk refused, which counts for the back-off and leaves the live reads alone. Only
    /// the days of the last `fillDays` settle (never a list of years).
    private func end(_ b: ReadBack, _ ended: End) async {
        guard readBack === b, !b.over, let config, let history = histories[b.site] else { return }
        b.over = true
        let zone = TimeZone.current
        let now = clock.now
        let stored = await store(b)
        let how: End = stored || ended == .stopped ? ended : .failed
        // what is held of the days the fill looks after, before the log is read: no wait between reading and saving it
        let settleFrom = max(b.from, HistoryFill.start(Self.lookBack(now, zone), zone))
        let held =
            how == .done
            ? HistoryFill.slots(await Self.readings(history, since: settleFrom.addingTimeInterval(-3_600))) : [:]
        // another site meanwhile, or a new log, the earlier one deleted: it has none of what this read-back stored
        guard readBack === b else { return }
        guard log(for: config).device == b.device else {
            readBack = nil
            return
        }
        // the log as it is now (a treatment written meanwhile stays)
        var after = log(for: config)
        var m = HistoryFill.memory(after.fill, for: after.site)
        if b.whole && how != .done { m = HistoryFill.reached(m, b.storedTo) }
        switch how {
        case .stopped: m.off = true
        case .failed:
            m.failures += 1
            m.triedAt = now.timeIntervalSince1970
            Self.log.info("nightscout: bringing back failed")
        case .done:
            // only the days the fill looks after settle (a read-back of years settles its last `fillDays`)
            var asked: [String] = []
            if settleFrom < b.until {
                var d = HistoryFill.day(of: settleFrom, zone)
                let lastDay = HistoryFill.day(of: b.until.addingTimeInterval(-1), zone)
                while d <= lastDay {
                    asked.append(d)
                    d = HistoryFill.shift(d, by: 1, zone)
                }
            }
            m = HistoryFill.settle(m, asked: asked, now: now, zone: zone, slots: held, days: Self.fillDays)
            m.failures = 0
            if b.whole { m = HistoryFill.wholeDone(m) }
        }
        after.fill = m
        await save(after)
        guard readBack === b else { return }
        readBack = nil
        // the last day isn't touched: a page never reaches into it, and a live read may be on its way
        var done = current
        done.bringingBackTo = nil
        fill(&done, log(for: config))
        publish(done)
    }

    /// A read-back of everything got back to `t` with all it read stored: it goes on from there after the app ends.
    private func keep(reached t: Date, config: NightscoutConfig) async {
        var s = log(for: config)
        s.fill = HistoryFill.reached(HistoryFill.memory(s.fill, for: s.site), t)
        await save(s)
    }

    /// The last 24 hours of `root`'s readings.
    private func day(_ root: String) async -> [Reading] {
        await Self.readings(histories[root], since: clock.now.addingTimeInterval(-86_400))
    }
}
