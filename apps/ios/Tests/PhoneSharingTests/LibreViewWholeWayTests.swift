// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// tools/librelinkup-probe/fake.py on a free port of this Mac: LibreView's app API with one account, on which the Libre app is the
/// device that uploads.
final class LocalLibreView {
    let url: URL
    private let process = Process()

    /// A 5-minute value as LibreView has it.
    struct Row: Decodable, Equatable {
        var mgdl: Double
        var at: String
        var sent: Int
    }
    struct State: Decodable {
        struct Kept: Decodable {
            var uploads: [String: Int]
            var entries: [String: Int]
            var insulin: [String: Int]
            var signins: [String]
            var glucose: [String: Row]
        }
        var libreview: Kept
    }

    init() async throws {
        let port = Int.random(in: 20000...60000)
        url = URL(string: "http://127.0.0.1:\(port)")!
        let repo = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../..").standardized
        process.executableURL = URL(filePath: "/usr/bin/python3")
        process.arguments = [
            "-c",
            "import runpy,socket,sys; socket.getfqdn=lambda n='': n; sys.argv=sys.argv[1:]; runpy.run_path(sys.argv[0], run_name='__main__')",
            repo.appending(path: "tools/librelinkup-probe/fake.py").path, "--port", "\(port)",
        ]
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        try process.run()
        try await until("the made-up LibreView") { (try? await self.state("")) != nil }
    }

    @discardableResult func state(_ change: String = "") async throws -> State {
        let data = try await URLSession.shared.data(from: URL(string: "\(url)/_fake?\(change)")!).0
        return try JSONDecoder().decode(State.self, from: data)
    }

    deinit { process.terminate() }
}

/// From what the sensor says to what the doctor sees: the hub, Android's uploader, iOS's network, and a LibreView of this Mac.
@Suite(.serialized, .timeLimit(.minutes(15)))
struct LibreViewWholeWayTests {
    private static let password = "correct-horse-7"

    private final class Iphone {
        let world: LiveWorld
        let secrets = LockableStore()
        let log = Mutexed()
        let sensor: WornSensor
        var facts: LibreViewFacts { world.seen.libreView ?? LibreViewFacts() }
        var upload: any LibreViewUpload { world.logic.libreView }

        init(_ site: LocalLibreView, at time: Date = .now) {
            let now = Date(timeIntervalSince1970: time.timeIntervalSince1970.rounded(.down))
            sensor = WornSensor(
                serial: "0PHV0Y5AN", start: now - 3001 * 60, warmupEnd: now - 2941 * 60, end: now + 12 * 86_400,
                scanned: now - 7200)
            let (secrets, log) = (secrets, log)
            world = LiveWorld(
                at: now,
                uploads: { files in
                    { histories, telling, lacks in
                        KotlinLibreView(
                            place: .only(site.url), version: "0", folder: files.libreView, secrets: secrets,
                            histories: histories,
                            log: { log.add($0) }, telling: telling, lacks: lacks)
                    }
                })
        }

        func start() async {
            await world.start()
            await world.tell(.worn(sensor))
        }

        func five(_ minute: Int) -> SensorSaid.Value {
            .init(minute: minute, mgdl: 80 + minute % 97, at: sensor.start + Double(60 * (minute + 1)))
        }

        /// The sensor's minute 3000, which is now, with all the 5-minute values it keeps from that minute on.
        func says(from: Int) async {
            let live = SensorSaid.Value(minute: 3000, mgdl: 123, at: world.clock.now, rate: 0.4)
            let fives = stride(from: from, through: 2980, by: 5).map(five)
            await world.tell(.said(SensorSaid(live: live, fives: fives), done: world.held.take()))
        }

        func on() async throws {
            #expect(await upload.signIn(email: "alex@example.org", password: LibreViewWholeWayTests.password).isDone)
            #expect(await upload.set(on: true).isDone)
            #expect(await upload.takeOver().isDone)
            afterEnablingUpload()
        }

        // The real Kotlin uploader records the switch-on second with SystemClock. The hub's test clock
        // stands still during sign-in. Advance it before stamping any new reading or confirmed entry.
        func afterEnablingUpload() {
            world.clock.advance(by: max(0, Date().timeIntervalSince(world.clock.now)))
        }

        /// All that is on the disk of it.
        var files: String {
            let all = FileManager.default.enumerator(at: world.home, includingPropertiesForKeys: nil)
            return (all?.compactMap { ($0 as? URL).flatMap { try? String(contentsOf: $0, encoding: .utf8) } } ?? [])
                .joined()
        }
    }

    /// Off, nothing leaves the iPhone, not even a question; and only the person's word takes the Libre app's place.
    @Test func nothingLeavesUntilAPersonSaysSo() async throws {
        let site = try await LocalLibreView()
        let p = Iphone(site)
        await p.start()
        await p.says(from: 2800)
        p.world.logic.cameToFront()
        try await until("iOS's time back") { p.world.held.open == 0 }
        #expect(try await site.state().libreview.signins.isEmpty)
        #expect(p.facts.state == .off && p.facts.readsSensor)

        #expect(await p.upload.signIn(email: "alex@example.org", password: "wrong").failure == .refused)
        #expect(p.facts.email == nil)
        #expect(await p.upload.signIn(email: "alex@example.org", password: Self.password).isDone)
        #expect(await p.upload.set(on: true).isDone)
        await p.says(from: 2800)
        try await until("the other device is seen") { p.facts.state == .otherDevice }
        #expect(p.facts.isOn && p.facts.email == "alex@example.org")
        let state = try await site.state().libreview
        #expect(state.uploads["libre3"] == 0 && state.glucose.isEmpty)
        #expect(state.signins.allSatisfy { !$0.hasSuffix("take-over=True") })
    }

    /// Each value as the sensor said it, once, also over a restart; what another phone had before the scan never.
    @Test func eachValueOnce() async throws {
        let site = try await LocalLibreView()
        let p = Iphone(site)
        await p.start()
        try await p.on()
        // all of the last day, as at a first connection
        await p.says(from: 1540)
        try await until("the first upload") { p.facts.state == .sent }
        #expect(try await site.state().libreview.glucose.isEmpty, "from the switch-on: these are older")
        #expect(p.facts.earlier == p.sensor.scanned)

        #expect(await p.upload.sendEarlier().isDone)
        // the scan was in the minute 2880; the sensor tells a value 16 minutes after it was measured
        let mine = Array(stride(from: 2865, through: 2980, by: 5))
        try await until("the values since the scan") { try! await site.state().libreview.glucose.count >= mine.count }
        p.world.endAndMakeAgain()
        await p.start()
        await p.says(from: 1540)
        try await until("iOS's time back") { p.world.held.open == 0 }
        try await until("its state") { p.facts.state == .sent }
        let rows = try await site.state().libreview.glucose
        #expect(rows.count == mine.count)
        #expect(rows.values.allSatisfy { $0.sent == 1 })
        #expect(rows.values.map(\.mgdl).sorted() == mine.map { Double(p.five($0).mgdl) }.sorted())
        try await until("nothing waits any more") { p.facts.earlier == nil && p.facts.email == "alex@example.org" }
        // the log says what was done, and nothing of the person's
        #expect(
            !p.log.lines.isEmpty && !p.log.lines.joined().contains("alex")
                && !p.log.lines.joined().contains("0PHV0Y5AN"))
    }

    /// The iPhone reads the Libre 3 itself. Only doses confirmed while sending go up, even if the
    /// person logs a dose taken earlier. Stopping uploads leaves the local log available.
    @Test func dosesWithOwnSensor() async throws {
        let site = try await LocalLibreView()
        let p = Iphone(site, at: .now.addingTimeInterval(-3))
        await p.start()
        try await p.world.logic.log([p.world.entry(.rapid, 2)]).get()
        try await p.on()
        await p.says(from: 2800)
        try await until("first upload") { p.facts.state == .sent }
        #expect(try await site.state().libreview.insulin["libre3"] == 0)
        try await p.world.logic.log([p.world.entry(.rapid, 4, minutesAgo: 15)]).get()
        try await until("dose uploaded") { try await site.state().libreview.insulin["libre3"] == 1 }
        #expect(await p.upload.set(on: false).isDone)
        try await p.world.logic.log([p.world.entry(.long, 6)]).get()
        p.world.logic.cameToFront()
        try await until("upload work finished") { p.world.held.open == 0 }
        #expect(try await site.state().libreview.insulin["libre3"] == 1)
    }

    /// Beside the Libre app: what is logged goes as the app that it isn't, also what is taken back; its own session is never touched, and
    /// nobody signs in while it isn't known which one it is.
    @Test func besideTheLibreApp() async throws {
        let site = try await LocalLibreView()
        // Always cross a second during setup, even on a fast machine.
        let p = Iphone(site, at: .now.addingTimeInterval(-3))
        await p.world.start(SourceFacts(person: .yours, kind: .libreLinkUp), "llu.a")
        func answers(_ type: Int?) async {
            let now = p.world.clock.now
            await p.world.tell(.libreApp(LibreApp(type: type, newest: now, answered: now)))
        }
        await answers(nil)
        #expect(await p.upload.signIn(email: "alex@example.org", password: Self.password).failure == .noAnswer)
        #expect(try await site.state().libreview.signins.isEmpty)

        await answers(40068)
        try await until("the app is known") { p.facts.beside == "FreeStyle LibreLink" }
        #expect(await p.upload.signIn(email: "alex@example.org", password: Self.password).isDone)
        #expect(await p.upload.set(on: true).isDone)
        p.afterEnablingUpload()
        var dose = p.world.entry(.rapid, 4)
        try await p.world.logic.log([dose]).get()
        try await until("the dose is there") { try! await site.state().libreview.insulin["librelink"] == 1 }
        p.world.clock.advance(by: 60)
        await answers(40068)
        (dose.del, dose.u) = (true, dose.u + 1)
        try await p.world.logic.log([dose]).get()
        try await until("it is taken back") { try! await site.state().libreview.insulin["librelink"] == 2 }
        try await until("iOS's time back") { p.world.held.open == 0 }
        let state = try await site.state().libreview
        #expect(state.uploads["libre3"] == 0 && state.entries["libre3"] == 0 && state.glucose.isEmpty)
        #expect(state.signins.count == 1 && state.signins[0].contains(" librelink "), "\(state.signins)")
    }

    /// The password and the token are in the Keychain and nowhere else, and gone when the person signs out.
    @Test func whereThePasswordIs() async throws {
        let site = try await LocalLibreView()
        let p = Iphone(site)
        await p.start()
        try await p.on()
        await p.says(from: 1540)
        try await until("the first upload") { p.facts.state == .sent }
        #expect(p.secrets.accounts.isSubset(of: LiveLibreView.accounts))
        let kept = p.secrets.accounts.compactMap { try? p.secrets.read(account: $0) }.map {
            String(decoding: $0, as: UTF8.self)
        }
        #expect(kept.contains { $0.contains(Self.password) })
        #expect(p.files.contains("0PHV0Y5AN"), "this is where its state is")
        for secret in [Self.password, "lv."] {
            #expect(!p.files.contains(secret))
            #expect(!p.log.lines.joined().contains(secret))
        }
        #expect(await p.upload.signOut().isDone)
        try await until("signed out") { p.facts.email == nil }
        for account in LiveLibreView.accounts { #expect(try p.secrets.read(account: account) == nil) }
        let before = try await site.state().libreview.uploads["libre3"]
        await p.says(from: 1540)
        try await until("iOS's time back") { p.world.held.open == 0 }
        #expect(try await site.state().libreview.uploads["libre3"] == before)
    }

    /// What a person can set is where the schema of the settings says (contracts/settings/settings.json), and is there again after a start.
    @Test func whereTheSettingsAre() async throws {
        let site = try await LocalLibreView()
        let p = Iphone(site)
        await p.start()
        #expect(await p.upload.signIn(email: "alex@example.org", password: Self.password).isDone)
        #expect(await p.upload.set(on: true).isDone)
        #expect(await p.upload.set(minutes: 15).isDone)
        let schema = try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("settings/settings.json")))
        let rows = try #require((schema as? [String: Any])?["settings"] as? [[String: Any]])
        let keys = rows.compactMap { $0["iphone"] as? [String: Any] }.filter { $0["store"] as? String == "sending" }
            .compactMap { $0["key"] as? String }.map { "apps." + $0 }
        let file = LiveFiles(paths: SukraraPaths(home: p.world.home)).libreView.appending(path: "sending.json")
        let kept = try JSONDecoder().decode([String: String].self, from: Data(contentsOf: file))
        #expect(Set(kept.keys) == Set(keys) && keys.count == 2)
        p.world.endAndMakeAgain()
        await p.start()
        try await until("its settings") { p.facts.isOn && p.facts.minutes == 15 }
    }

    /// No internet, maintenance, and a LibreView that says no: said in the state, and gone by itself.
    @Test func whatGoesWrong() async throws {
        let site = try await LocalLibreView()
        let p = Iphone(site)
        await p.start()
        try await p.on()
        try await site.state("maintenance=1")
        await p.says(from: 2900)
        try await until("the maintenance is said") { p.facts.state == .failing && p.facts.trouble == .maintenance }
        #expect(p.world.held.open == 0)
        // the switch takes it up again at once
        try await site.state("maintenance=0")
        #expect(await p.upload.set(on: false).isDone)
        #expect(p.facts.state == .off)
    }
}
