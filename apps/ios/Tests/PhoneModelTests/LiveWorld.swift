// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization

@testable import PhoneModel

/// The hub with a desk, a clock and a notifier a test holds in its hand; its files are real ones, in a folder of its own.
final class LiveWorld {
    let clock: FakeClock
    /// What the app takes for the time: `clock`, or that one put right by what is heard (`HeardClock`, #396), anew with each start.
    private(set) var time: any TimeSource
    private let hearsTime: Bool
    let notifier = Rings()
    let home = URL.temporaryDirectory.appending(path: "hub-" + UUID().uuidString, directoryHint: .isDirectory)
    private(set) var desk = HandDesk()
    private(set) var wake = HandWake()
    private(set) var logic: LiveLogic
    private(set) var seen = Seen()
    /// Who sends to the followers; made anew with each start of the app, as the real one.
    typealias Shares = (LiveFiles) -> (engine: LiveShare.Engine, secrets: any SecretStoring)?
    private let shares: Shares
    /// Who sends the sensor's words to LibreView; made anew as well.
    typealias Uploads = (LiveFiles) -> LiveLibreView.Engine?
    private let uploads: Uploads
    /// The wake of the followers' alerts.
    private(set) var followersWake = HandWake()
    /// How often the app asked iOS for time, and how many pieces it hasn't given back.
    let held = Held()
    /// The person's keychain in iCloud.
    let cloud = MadeUpCloud()

    /// What the widgets and the Live Activity get, for the tests that look there.
    private let outside: (any Outside)?

    init(
        at now: Date = Date(timeIntervalSince1970: 1_800_000_000), hearsTime: Bool = false,
        outside: (any Outside)? = nil,
        shares: @escaping Shares = { _ in nil }, uploads: @escaping Uploads = { _ in nil }
    ) {
        clock = FakeClock(now, steady: true)
        self.hearsTime = hearsTime
        time = hearsTime ? HeardClock(clock) : clock
        self.outside = outside
        self.shares = shares
        self.uploads = uploads
        logic = Self.make(desk, time, notifier, wake, home, outside, shares, uploads, followersWake, held, cloud)
    }

    isolated deinit { try? FileManager.default.removeItem(at: home) }

    private static func make(
        _ desk: HandDesk, _ clock: any TimeSource, _ notifier: Rings, _ wake: HandWake, _ home: URL,
        _ outside: (any Outside)?, _ shares: Shares, _ uploads: Uploads, _ followersWake: HandWake, _ held: Held,
        _ cloud: MadeUpCloud
    ) -> LiveLogic {
        let files = LiveFiles(paths: SukraraPaths(home: home))
        let logic = LiveLogic(
            desk: desk, files: files, notifier: notifier, outside: outside,
            clock: clock, wake: wake, zone: { TimeZone(identifier: "UTC")! }, shares: shares(files), cloud: cloud,
            uploads: uploads(files),
            hold: { held.take(for: $0) }, followersWake: { followersWake }, pumpRules: SimplePumpRules())
        logic.partsPatience = 60
        return logic
    }

    /// Starts the hub; `source` and `history` are what the desk says at once.
    func start(
        _ source: SourceFacts? = SourceFacts(person: .yours, kind: .sensor, pairing: .paired),
        _ history: String? = "me",
        opens: Bool = true
    )
        async
    {
        let seen = seen
        logic.start { seen.take($0) }
        await logic.settled()
        if opens { logic.cameToFront() }
        if let source { await tell(.source(source)) }
        await tell(.history(history))
    }

    /// iOS ended the app and starts it again; the desk hasn't said anything yet.
    func endAndMakeAgain() {
        desk = HandDesk()
        wake = HandWake()
        seen = Seen()
        followersWake = HandWake()
        time = hearsTime ? HeardClock(clock) : clock
        logic = Self.make(desk, time, notifier, wake, home, outside, shares, uploads, followersWake, held, cloud)
    }

    func tell(_ news: SourceNews) async { await tell([news]) }

    /// All that a source says in one go.
    func tell(_ news: [SourceNews]) async {
        news.forEach(desk.tell)
        await logic.settled()
    }

    /// Stamped as a sensor's: a time with any fraction of a second.
    func reading(_ mgdl: Int, minutesAgo: Double = 0) async {
        let t = clock.now.addingTimeInterval(-minutesAgo * 60)
        await tell([.answered(clock.now), .readings([Reading(t: t, mgdl: mgdl)])])
    }

    /// Time passes; what the rules asked to be woken for happens on the way.
    func pass(minutes: Double) async {
        let end = clock.now.addingTimeInterval(minutes * 60)
        while let at = wake.at, at <= end {
            clock.advance(by: max(0, at.timeIntervalSince(clock.now)))
            wake.ring()
            await logic.settled()
            if wake.at == at { break }
        }
        clock.advance(by: end.timeIntervalSince(clock.now))
    }

    /// Where the readings of `me` are.
    var readingsFolder: URL {
        SukraraPaths(home: home).appSupport.appending(
            path: "live/histories/" + LiveFiles.folderName("me"), directoryHint: .isDirectory)
    }

    /// Where what came from files is.
    var imports: URL {
        SukraraPaths(home: home).appSupport.appending(path: "live/imports", directoryHint: .isDirectory)
    }

    /// As a full disk does.
    func refuseWrites(in folder: URL, _ refuses: Bool) throws {
        let fm = FileManager.default
        let all =
            [folder] + (fm.enumerator(at: folder, includingPropertiesForKeys: nil)?.compactMap { $0 as? URL } ?? [])
        for url in refuses ? all.reversed() : all {
            let isFolder = url.hasDirectoryPath
            try fm.setAttributes(
                [.posixPermissions: refuses ? (isFolder ? 0o500 : 0o400) : (isFolder ? 0o700 : 0o600)],
                ofItemAtPath: url.path)
        }
    }

    func entry(_ kind: Treatment.Kind, _ amount: Double, minutesAgo: Double = 0) -> Treatment {
        let now = clock.now.timeIntervalSince1970
        return Treatment(
            k: kind, a: amount, t: Int64(now - minutesAgo * 60), u: Int64(now * 1000), o: .phone)
    }
}

nonisolated final class Held: Sendable {
    private let counts = Mutex([String: (taken: Int, open: Int)]())
    var taken: Int { counts.withLock { $0.values.map(\.taken).reduce(0, +) } }
    var open: Int { counts.withLock { $0.values.map(\.open).reduce(0, +) } }
    /// What was taken for one thing (`hold`'s word for it), whatever else goes on.
    func taken(for what: String) -> Int { counts.withLock { $0[what]?.taken ?? 0 } }
    func open(for what: String) -> Int { counts.withLock { $0[what]?.open ?? 0 } }

    func take(for what: String = "") -> @Sendable () -> Void {
        counts.withLock {
            $0[what, default: (0, 0)].taken += 1
            $0[what, default: (0, 0)].open += 1
        }
        return { [self] in counts.withLock { $0[what, default: (0, 0)].open -= 1 } }
    }
}

/// What the screens were told last.
final class Seen {
    var sharing = SharingFacts()
    var glucose = GlucoseFacts()
    var why = WhyFacts()
    var values: [Int] = []
    var olderTold = 0
    var sensorEnd: TimeInterval?
    var log = LogFacts()
    var alerts = AlertFacts()
    var source = SourceFacts()
    var link = LinkFacts()
    var libreView: LibreViewFacts?
    var isReady = false

    func take(_ fact: Fact) {
        switch fact {
        case .glucose(let it): glucose = it
        case .why(let it): why = it
        case .readings(let it): values = it.map(\.sgv)
        case .sensor(let it): sensorEnd = it?.end
        case .olderReadings: olderTold += 1
        case .pump, .pumpUse, .look, .sensorEnd, .accounts, .theirLog: break
        case .sharing(let it): sharing = it
        case .treatments(let it): log = it
        case .alerts(let it): alerts = it
        case .link(let it): link = it
        case .source(let it): source = it
        case .libreView(let it): libreView = it
        case .ready: isReady = true
        }
    }
}

final class ShownOutside: Outside {
    private(set) var last: OutsideFacts?
    var told: (OutsideFacts) -> Void = { _ in }
    func show(_ facts: OutsideFacts) {
        last = facts
        told(facts)
    }
}

final class HandDesk: Desk {
    var tell: (SourceNews) -> Void = { _ in }
    var newest: (String) async -> Date? = { _ in nil }
    var looked = 0
    /// What it says of entries (nil = the hub's own log).
    var takes: Answer?
    /// What it was asked to keep, each time.
    private(set) var logged: [[Treatment]] = []
    func start(newest: @escaping (String) async -> Date?, telling tell: @escaping (SourceNews) -> Void) {
        self.tell = tell
        self.newest = newest
    }
    func look() { looked += 1 }
    /// What it keeps by itself, by history.
    var keeps: [String: any ReadingsStoring] = [:]
    func stored(of history: String) async -> (any ReadingsStoring)? { keeps[history] }
    /// What happens while iOS lets the app look, and how long that may take (s).
    var during: () async -> Void = {}
    private(set) var given: Double = 0
    func refresh(within seconds: Double) async {
        given = seconds
        await during()
    }
    func rest() async {}
    let accounts: any Accounts = NoAccounts()
    func choose(_ person: Whose, _ kind: PhoneModel.SourceKind) async -> Answer {
        tell(.source(SourceFacts(person: person, kind: kind)))
        return .success(())
    }
    func lookUp(invite: String) async -> Result<InviteFacts, Refusal> { .failure(.offline) }
    func open(invite: String) async -> Answer { .failure(.offline) }
    func forgetInvite() async {}
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer { .failure(.offline) }
    func stopFollowing() async -> Answer { .success(()) }
    func scanSensor() async -> Result<ScanOutcome, Refusal> { .failure(.offline) }
    func signInToLibreView(email: String, password: String) async -> Answer { .failure(.offline) }
    var forgets: () -> Void = {}
    func forgetSensor() async -> Answer {
        forgets()
        return .success(())
    }
    var resends: [Int] = []
    func resend(from minute: Int) { resends.append(minute) }
    func log(_ entries: [Treatment]) async -> Answer? {
        logged.append(entries)
        return takes
    }
}

final class HandWake: WakeScheduling {
    private(set) var at: Date?
    private var fire: () -> Void = {}
    func schedule(at date: Date?, _ fire: @escaping @MainActor () -> Void) {
        at = date
        self.fire = fire
    }
    func ring() { fire() }
}

/// Writes down what would ring.
final class Rings: AlertNotifying {
    /// One line a call: the kind when it rang, `(kind)` when it is only shown, `-group` when it goes.
    private(set) var lines: [String] = []
    /// What iOS would ring by itself, by the newest plan.
    private(set) var ahead: [RingAhead] = []
    var aheadKinds: Set<String> {
        Set(ahead.map { if case .alert(let firing, _) = $0.what { firing.kind.rawValue } else { "sensor ended" } })
    }
    func plan(_ rings: [RingAhead]) {
        ahead = rings
        planned?()
    }
    var planned: (() -> Void)?
    var rang: [String] { lines.filter { !$0.hasPrefix("(") && !$0.hasPrefix("-") } }
    var heard: ((AlertFiring, _ sound: Bool) -> Void)?
    var gone: ((AlertGroup) -> Void)?
    var noted: ((String) -> Void)?

    func clearLines() { lines = [] }
    func post(_ firing: AlertFiring, sound: Bool, category: String, escalated: Bool) {
        lines.append(sound ? firing.kind.rawValue : "(\(firing.kind.rawValue))")
        heard?(firing, sound)
    }
    func clear(_ group: AlertGroup) {
        lines.append("-\(group.rawValue)")
        gone?(group)
    }
    func postMuted(_ side: AlertSide, until: Date, category: String) {}
    func removeMuted(_ side: AlertSide) {}
    func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool) {
        lines.append(sound ? kind.rawValue : "(\(kind.rawValue))")
    }
    func clearPump(_ kind: PumpAlertKind) { lines.append("-\(kind.rawValue)") }
    func postTest(_ kind: AlertKind) {}
    func log(_ line: String) { noted?(line) }
    func monitoringStopped(_ reason: String?) {}
}

/// A person's keychain in iCloud, of all their devices.
nonisolated final class MadeUpCloud: IdentityKeeping {
    struct Item: Equatable, Sendable {
        var key: String
        var name: String?
    }
    struct Refused: Error {}

    private let state = Mutex<(items: [String: Item], refuses: Bool)>(([:], false))
    var items: [String: Item] {
        get { state.withLock { $0.items } }
        set { state.withLock { $0.items = newValue } }
    }
    /// iOS doesn't let it write.
    var refuses: Bool {
        get { state.withLock { $0.refuses } }
        set { state.withLock { $0.refuses = newValue } }
    }

    func all() throws -> [KeptIdentity] {
        items.sorted { $0.key < $1.key }.map { KeptIdentity(id: $0.key, name: $0.value.name) }
    }
    func key(of id: KeptIdentity.ID) throws -> String? { items[id]?.key }
    func keep(_ key: String, as id: KeptIdentity.ID, name: String?) throws {
        if refuses { throw Refused() }
        items[id] = Item(key: key, name: name)
    }
    func forget(_ id: KeptIdentity.ID) throws {
        if refuses { throw Refused() }
        items[id] = nil
    }
}

/// Reminders on the due day and each day after it, in UTC: enough to see what Sukrara makes of them. Android's own rules, compiled
/// for Apple, have their tests beside the Kotlin (`KotlinPumpCareTests`, `SetDailyReminderTest`).
final class SimplePumpRules: PumpCareRules {
    func slots(
        start: Int64, lifeDays: Int, _ reminders: SetReminders, dayStartMin: Int, zone: TimeZone,
        now: Int64,
        reminded: Int64
    ) -> [Int64] {
        guard reminders.on else { return [] }
        let due = PumpDays.due(start: start, lifeDays: lifeDays, dayStartMin: dayStartMin, zone: zone)
        let listed = reminders.reminders.map { (due - Int64($0.days)) * 86_400 + Int64($0.minute) * 60 }
        let today = now / 86_400
        let daily =
            reminders.daily ? [today, today + 1].filter { $0 > due }.map { $0 * 86_400 + 20 * 3600 } : []
        return Set(listed + daily).filter {
            $0 > start && (reminded == 0 || $0 / 86_400 != reminded / 86_400)
        }.sorted()
    }

    func snoozed(at now: Int64, night: Night, zone: TimeZone) -> Int64 { now + 3600 }

    func clock(
        _ pump: PumpClock?, _ asked: ClockAsked, phoneOffsetS: Int64, now: Int64, on: Bool,
        apartS: Int64
    )
        -> ClockAsked
    {
        guard on, let pump, abs(phoneOffsetS - pump.offsetS) >= apartS else { return ClockAsked() }
        let key = "\(pump.offsetS)/\(phoneOffsetS)"
        return ClockAsked(
            asked: asked.seen == key ? "" : key, seen: asked.seen == key ? key : "",
            apartS: phoneOffsetS - pump.offsetS)
    }
}
