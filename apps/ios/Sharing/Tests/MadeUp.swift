// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Network
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import PhoneSharing

/// tools/relay on a free port of this Mac.
final class LocalRelay {
    let url: String
    private let process = Process()

    init() async throws {
        let port = Int.random(in: 20000...60000)
        url = "ws://127.0.0.1:\(port)"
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
final class Phone {
    let log = MadeUpLog()
    let secrets = LockableStore()
    private(set) var sharing: KotlinSharing!
    private(set) var facts = SharingFacts()
    private let relay: LocalRelay
    private let handled = FileManager.default.temporaryDirectory.appending(
        path: "sukrara-sharing-\(UUID().uuidString).json")

    init(_ relay: LocalRelay) {
        self.relay = relay
        open()
    }

    func open() {
        facts = SharingFacts()
        sharing = KotlinSharing(log: log, secrets: secrets, handled: handled, testRelays: [relay.url]) { [weak self] in
            self?.facts = $0
        }
    }

    isolated deinit { try? FileManager.default.removeItem(at: handled) }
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

    func write(_ data: Data, account: String) throws { try store.write(data, account: account) }
    func delete(account: String) throws { try store.delete(account: account) }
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

/// Another person's Sukrara that follows: the Mac's follower as it is.
final class FollowerPhone {
    let runtime: FollowerRuntime
    private(set) var now: FollowerSnapshot?
    private(set) var alerts: [AlertPayload] = []
    private let directory = FileManager.default.temporaryDirectory.appending(
        path: "sukrara-follower-\(UUID().uuidString)")
    private var tasks: [Task<Void, Never>] = []

    init(_ name: String, _ relay: LocalRelay) {
        let url = relay.url
        let clock = SystemClock()
        runtime = FollowerRuntime(
            secrets: InMemorySecretStore(), stores: .files(SukraraPaths(home: directory), clock: clock),
            crypto: NostrSDKCrypto(), clock: clock, me: Profile(name: name, avatar: nil),
            makeRelays: { _, key in RelayPool(relays: [url], authKey: key, crypto: NostrSDKCrypto()) })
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

    isolated deinit {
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

/// Waits up to 20 s for it.
func until(_ what: String, _ holds: () async -> Bool) async throws {
    let end = ContinuousClock.now + .seconds(20)
    while ContinuousClock.now < end {
        if await holds() { return }
        try await Task.sleep(for: .milliseconds(50))
    }
    Issue.record("not in time: \(what)")
    throw NotInTime(what: what)
}

extension Result {
    var isDone: Bool { if case .success = self { true } else { false } }
    var failure: Failure? { if case .failure(let e) = self { e } else { nil } }
}
