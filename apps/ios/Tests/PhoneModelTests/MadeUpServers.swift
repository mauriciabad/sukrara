// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Synchronization

@testable import PhoneModel

/// The made-up servers in tools/, started by the test on ports of their own and ended with it: LibreLinkUp, Dexcom Share,
/// a relay and someone who shares through it. Never a real account, never the internet.
final class MadeUpServers {
    private var processes: [Process] = []
    private(set) var ports: [String: Int] = [:]
    let home = URL.temporaryDirectory.appending(path: "desk-" + UUID().uuidString, directoryHint: .isDirectory)
    let secrets = InMemorySecretStore()

    private static let tools = URL(filePath: #filePath).deletingLastPathComponent()
        .appending(path: "../../../../tools").standardizedFileURL

    /// Runs a script without asking the network for this computer's name, as Python's HTTP server does when it starts: GitHub's
    /// Macs answer that after 36 seconds, for every server of every test.
    private static let unnamed = """
        import os, runpy, socket, sys
        socket.getfqdn = lambda name="": name
        sys.argv = sys.argv[1:]
        sys.path[0] = os.path.dirname(sys.argv[0])
        runpy.run_path(sys.argv[0], run_name="__main__")
        """

    isolated deinit {
        processes.forEach { $0.terminate() }
        try? FileManager.default.removeItem(at: home)
    }

    enum Server: String {
        case libreLinkUp = "librelinkup-probe/fake.py"
        case dexcomShare = "dexcom-share-fake/fake.py"
        case nightscout = "nightscout-fake/fake.py"
        case careLink = "carelink-probe/fake.py"
        case easyView = "easyview-fake/fake.py"
        case juggluco = "juggluco-fake/fake.py"
        case relay = "relay/relay.py"
        case wearer = "relay/wearer.py"
    }

    private static nonisolated let ports = Mutex(Int.random(in: 20_000...50_000))

    func start(_ server: Server, _ arguments: [String] = []) async throws {
        // one of them has several, side by side: never on another's of the same run
        let port = Self.ports.withLock {
            $0 += 10
            return $0
        }
        let process = Process()
        process.executableURL = URL(filePath: "/usr/bin/env")
        process.arguments =
            ["python3", "-c", Self.unnamed, Self.tools.appending(path: server.rawValue).path, "--port", "\(port)"]
            + arguments
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        try process.run()
        processes.append(process)
        ports[server.rawValue] = port
        // it listens in a moment
        for _ in 0..<200 {
            if (try? await URLSession.shared.data(from: URL(string: "http://127.0.0.1:\(port)/_fake")!)) != nil {
                return
            }
            if server == .relay, process.isRunning { try await Task.sleep(for: .milliseconds(700)); return }
            try await Task.sleep(for: .milliseconds(50))
        }
        throw URLError(.cannotConnectToHost)
    }

    /// The invite of someone else who shares through the relay; `set(.wearer, …)` goes on to the first one.
    func another(_ name: String) async throws -> String {
        let first = ports[Server.wearer.rawValue]
        defer { ports[Server.wearer.rawValue] = first }
        try await start(.wearer, ["--relay", "\(port(.relay))", "--name", name])
        guard let invite = try await set(.wearer, "")["invite"] as? String else { throw URLError(.badServerResponse) }
        return invite
    }

    func port(_ server: Server) -> Int { ports[server.rawValue] ?? 1 }

    /// Changes what it answers from now on; `phone`: which of Juggluco's phones.
    @discardableResult func set(_ server: Server, _ query: String, of phone: Int = 0) async throws -> [String: Any] {
        let url = URL(string: "http://127.0.0.1:\(port(server) + phone)/_fake?\(query)")!
        let data = try await URLSession.shared.data(from: url).0
        return try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
    }

    /// `reads`: seconds that the Keychain takes for each item, as at a start while the iPhone is busy.
    func desk(
        sensor: (any SensorSource)? = nil, clock: any TimeSource = SystemClock(), reads: TimeInterval = 0,
        hold: @escaping (String) -> @Sendable () -> Void = { _ in {} }
    ) -> SourceDesk {
        SourceDesk(
            places: .fake(
                host: "127.0.0.1", home: home, secrets: SlowSecrets(kept: secrets, reads: reads),
                libreLinkUp: port(.libreLinkUp),
                dexcomShare: port(.dexcomShare), careLink: port(.careLink), easyView: port(.easyView),
                relay: port(.relay), juggluco: port(.juggluco))!, sensor: sensor, clock: clock, hold: hold)
    }
}

nonisolated private struct SlowSecrets: SecretStoring {
    let kept: InMemorySecretStore
    let reads: TimeInterval
    func read(account: String) throws -> Data? {
        if reads > 0 { Thread.sleep(forTimeInterval: reads) }
        return try kept.read(account: account)
    }
    func write(_ data: Data, account: String) throws { try kept.write(data, account: account) }
    func delete(account: String) throws { try kept.delete(account: account) }
}

/// What the desk told, as the hub would keep it: everything goes with another history.
final class Told {
    var source = SourceFacts()
    var accounts = AccountFacts()
    var link = LinkFacts()
    /// Every state of following in the order told.
    var links: [LinkFacts.State] = []
    var history: String?
    /// Every history in the order told, and whether anything came between two that belongs to neither.
    var histories: [String?] = []
    var readings: [Date: Int] = [:]
    var name: String?
    var firstName: String?
    var log = LogFacts()
    var why = WhyFacts()
    var sensor: SensorInfo?
    var pump: PumpState?
    var pumpUse = PumpFacts()
    var pumpAlarms: [PumpAlarmsNow] = []
    var alerts: [AlertPayload] = []
    var wearer: FollowerSnapshot?
    var forgotten: [String] = []
    var olderStored = 0
    /// Whose readings were open at each scan.
    var scans: [String?] = []

    func take(_ news: SourceNews) {
        switch news {
        case .history(let id):
            guard histories.isEmpty || id != history else { return }
            histories.append(id)
            history = id
            (readings, name, log, why, sensor, pump, wearer) = ([:], nil, LogFacts(), WhyFacts(), nil, nil, nil)
        case .readings(let new): for reading in new { readings[reading.t] = reading.mgdl }
        case .source(let it): source = it
        case .accounts(let it): accounts = it
        case .link(let it):
            if links.last != it.state { links.append(it.state) }
            link = it
        case .name(let it, let first): (name, firstName) = (it, first)
        case .treatments(let it): log = it
        case .why(let it): why = it
        case .sensor(let it): sensor = it
        case .pump(let it): pump = it
        case .pumpUse(let it): pumpUse = it
        case .pumpAlarms(let it): pumpAlarms.append(it)
        case .wearer(let it): wearer = it
        case .wearerAlert(let it): alerts.append(it)
        case .stored(let done): done()
        case .forgotten(let id): forgotten.append(id)
        case .scanned: scans.append(history)
        case .olderStored: olderStored += 1
        case .answered, .worn, .resent, .libreApp: break
        case .said(_, let done): done()
        }
    }

    var newest: Date? { readings.keys.max() }

    /// Waits until `what` holds, 15 s at most.
    func until(_ what: (Told) -> Bool) async -> Bool {
        for _ in 0..<300 {
            if what(self) { return true }
            try? await Task.sleep(for: .milliseconds(50))
        }
        return what(self)
    }
}

extension SourceDesk {
    func begin(_ told: Told, newest: @escaping (String) async -> Date? = { _ in nil }) {
        start(newest: newest) { told.take($0) }
    }
}
