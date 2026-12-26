// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import PhoneModel

/// tools/relay on a free port of this Mac.
final class LocalRelay {
    let url: String
    private let port = Int.random(in: 20000...60000)
    private var process = Process()

    init() async throws {
        url = "ws://127.0.0.1:\(port)"
        try await begin()
    }

    /// Every socket ends, and what it kept is gone.
    func hang(for time: Duration) async throws {
        process.terminate()
        process.waitUntilExit()
        try await Task.sleep(for: time)
        process = Process()
        try await begin()
    }

    private func begin() async throws {
        let repo = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../..").standardized
        process.executableURL = URL(filePath: "/usr/bin/python3")
        process.arguments = [repo.appending(path: "tools/relay/relay.py").path, "--port", "\(port)", "--quiet"]
        process.standardOutput = FileHandle.nullDevice
        try process.run()
        let at = url
        try await until("the relay") {
            let socket = RelayWebSocketFactory().connect(to: URL(string: at)!)
            defer { socket.cancel() }
            return (try? await socket.send(#"["CLOSE","x"]"#)) != nil
        }
    }

    func stop() { process.terminate() }
}

/// The iPhone of the person with the sensor. `open` = the app starts (again), on what it kept.
/// All that goes over the relay, as anybody on it sees it.
final class Spy {
    private(set) var events: [(kind: Int, by: String)] = []
    private var task: Task<Void, Never>?

    init(_ relay: LocalRelay) async throws {
        let socket = RelayWebSocketFactory().connect(to: URL(string: relay.url)!)
        try await socket.send(#"["REQ","spy",{"kinds":[21078,21079,30078]}]"#)
        task = Task { [weak self] in
            while let text = try? await socket.receive() {
                guard let m = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [Any], m.count == 3,
                    let e = m[2] as? [String: Any], let kind = e["kind"] as? Int, let by = e["pubkey"] as? String
                else { continue }
                self?.events.append((kind, by))
            }
        }
    }

    deinit { task?.cancel() }

    /// Who signs the list of followers and the backup. From the first *Allow* on the first one that goes out is one of these two; a
    /// phone that shared before sends neither for days, so there the test says it (`Phone.identity`).
    var identity: String?

    /// Readings, alerts and whatever else this iPhone signs of the glucose: all but the list of followers and the backup.
    var glucose: Int {
        let identity = identity ?? events.first { $0.kind == 30078 }?.by
        return events.filter { $0.by != identity }.count
    }
}

nonisolated final class Mutexed: Sendable {
    private let all = Mutex<[String]>([])
    var lines: [String] { all.withLock { $0 } }
    func add(_ line: String) { all.withLock { $0.append(line) } }
}

final class Phone {
    let log = MadeUpLog()
    let secrets: LockableStore
    private(set) var sharing: KotlinSharing!
    private(set) var facts = SharingFacts()
    private let relay: LocalRelay
    private let handled = FileManager.default.temporaryDirectory.appending(
        path: "sukrara-sharing-\(UUID().uuidString).json")

    /// `isPutBack`: all of it came back with a backup.
    init(_ relay: LocalRelay, _ secrets: LockableStore = LockableStore(), isPutBack: Bool = false) {
        (self.relay, self.secrets) = (relay, secrets)
        open(isPutBack: isPutBack)
    }

    func open(isPutBack: Bool = false) {
        facts = SharingFacts()
        sharing = KotlinSharing(
            log: log, secrets: secrets, handled: handled, testRelays: [relay.url], failed: { print("SURVIVED", $0) }
        ) { [weak self] in
            self?.facts = $0
        }
        if isPutBack { sharing.wasPutBack() }
    }

    /// Who signs the list of its followers, also while nothing goes out.
    func identity() async throws -> String {
        let kept = Mutex<String?>(nil)
        _ = await sharing.key { _, key in kept.withLock { $0 = key } }
        let crypto = NostrSDKCrypto()
        return try crypto.publicKey(of: crypto.nsecDecode(try #require(kept.withLock { $0 })))
    }

    deinit { try? FileManager.default.removeItem(at: handled) }
}

/// The keychain as it is before the first unlock.
nonisolated final class LockableStore: SecretStoring {
    private let store = InMemorySecretStore()
    private let locked = Mutex(false)
    var isLocked: Bool {
        get { locked.withLock { $0 } }
        set { locked.withLock { $0 = newValue } }
    }

    func read(account: String) throws -> Data? {
        if isLocked { throw KeychainError.status(-25308) }
        return try store.read(account: account)
    }

    /// Every one that was ever written.
    var accounts: Set<String> { written.withLock { $0 } }
    private let written = Mutex<Set<String>>([])

    func write(_ data: Data, account: String) throws {
        if isLocked { throw KeychainError.status(-25308) }
        written.withLock { _ = $0.insert(account) }
        try store.write(data, account: account)
    }
    func delete(account: String) throws { try store.delete(account: account) }

    /// As a backup of the iPhone holds it.
    func copy() throws -> LockableStore {
        let copy = LockableStore()
        for one in accounts { if let data = try store.read(account: one) { try copy.write(data, account: one) } }
        return copy
    }
}

/// The hub's log: a history per person.
actor MadeUpLog: SharedLog {
    private var all: [String: [String: SharedEntry]] = [:]

    func put(_ e: SharedEntry, in history: String) { all[history, default: [:]][e.treatment.id] = e }
    func entries(in history: String) -> [SharedEntry] { Array(all[history, default: [:]].values) }

    func changed(in history: String, since: Date) -> [SharedEntry] {
        entries(in: history).filter { Double($0.treatment.u) / 1000 >= since.timeIntervalSince1970 }
    }

    func find(_ id: String, in history: String) -> SharedEntry? { all[history]?[id] }

    func store(_ entry: SharedEntry, in history: String) -> Bool {
        if let old = all[history]?[entry.treatment.id], old.treatment.u >= entry.treatment.u { return false }
        put(entry, in: history)
        return true
    }
}

/// Every relay is the one on this Mac.
nonisolated struct OneRelay: WebSocketFactory {
    let url: URL
    func connect(to _: URL) -> any WebSocket { RelayWebSocketFactory().connect(to: url) }
}

/// Another person's Sukrara that follows: the Mac's follower as it is.
final class FollowerPhone {
    let runtime: FollowerRuntime
    private(set) var now: FollowerSnapshot?
    private(set) var alerts: [AlertPayload] = []
    private let directory = FileManager.default.temporaryDirectory.appending(
        path: "sukrara-follower-\(UUID().uuidString)")
    private var tasks: [Task<Void, Never>] = []

    init(_ name: String, _ relay: LocalRelay) {
        let url = URL(string: relay.url)!
        let clock = SystemClock()
        runtime = FollowerRuntime(
            secrets: InMemorySecretStore(), stores: .files(SukraraPaths(home: directory), clock: clock),
            crypto: NostrSDKCrypto(), clock: clock, me: Profile(name: name, avatar: nil),
            makeRelays: { relays, key in
                RelayPool(
                    relays: Array(relays.prefix(1)), authKey: key, crypto: NostrSDKCrypto(), factory: OneRelay(url: url)
                )
            })
        let runtime = runtime
        tasks = [
            Task { [weak self] in for await s in await runtime.snapshots() { self?.now = s } },
            Task { [weak self] in for await a in await runtime.alerts() { self?.alerts.append(a) } },
        ]
    }

    func follow(_ link: URL) async throws {
        let invite = try await runtime.lookUp(link: link.absoluteString)
        try await runtime.join(invite: invite)
    }

    func values(since: Date) async -> [Int] { await runtime.readings(since: since).sorted { $0.t < $1.t }.map(\.mgdl) }

    deinit {
        tasks.forEach { $0.cancel() }
        try? FileManager.default.removeItem(at: directory)
    }
}

/// Made-up readings, a minute apart, the 28th one now: each value says which one it is.
struct Glucose {
    var from = 100
    let start = Date(timeIntervalSince1970: (Date().timeIntervalSince1970).rounded(.down) - 28 * 60)

    init(from: Int = 100) { self.from = from }

    func one(_ n: Int) -> [Reading] {
        [Reading(t: start.addingTimeInterval(Double(n) * 60), mgdl: from + n, sensorRate: 0.5)]
    }

    func first(_ n: Int) -> [Reading] { (1...n).flatMap(one) }
    func values(_ n: Int) -> [Int] { (1...n).map { from + $0 } }

    func alert() -> String {
        let now = Int(Date().timeIntervalSince1970)
        return
            #"{"v":\#(Wire.version),"type":"alert","id":"a\#(from)","k":"low","state":"fire","at":\#(now),"t":\#(now),"sgv":65,"r":-1,"th":70,"n":1,"tr":0}"#
    }
}

func treatment(_ id: String, _ amount: Double, _ kind: Treatment.Kind = .rapid, by origin: Treatment.Origin = .phone)
    -> Treatment
{
    let now = Date().timeIntervalSince1970
    return Treatment(id: id, k: kind, a: amount, t: Int64(now) - 60, n: "", u: Int64(now * 1000), del: false, o: origin)
}

struct NotInTime: Error { let what: String }

/// Waits up to five minutes for it: all tests share the main thread, so in the whole set each waits for all the others too.
func until(_ what: String, got: () async -> String = { "" }, _ holds: () async throws -> Bool) async throws {
    let end = ContinuousClock.now + .seconds(300)
    while ContinuousClock.now < end {
        if try await holds() { return }
        try await Task.sleep(for: .milliseconds(50))
    }
    let had = await got()
    Issue.record("not in time: \(what) \(had)")
    throw NotInTime(what: what)
}

extension Result {
    var isDone: Bool { if case .success = self { true } else { false } }
    var failure: Failure? { if case .failure(let e) = self { e } else { nil } }
}

/// What this process holds, as iOS counts it, in MB.
func footprint() -> Double {
    var info = task_vm_info_data_t()
    var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
    _ = withUnsafeMutablePointer(to: &info) {
        $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
            task_info(task_self_trap(), task_flavor_t(TASK_VM_INFO), $0, &count)
        }
    }
    return Double(info.phys_footprint) / 1_048_576
}
