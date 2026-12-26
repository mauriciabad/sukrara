// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// A made-up server of tools/ on a free port of this Mac, never the internet; `/_fake` says what was sent to it.
private final class LocalPlace {
    let url: URL
    private let process = Process()

    init(_ script: String) async throws {
        let port = Int.random(in: 20000...60000)
        url = URL(string: "http://127.0.0.1:\(port)")!
        let repo = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../..").standardized
        process.executableURL = URL(filePath: "/usr/bin/python3")
        process.arguments = [
            "-c",
            "import runpy,socket,sys; socket.getfqdn=lambda n='': n; sys.argv=sys.argv[1:]; runpy.run_path(sys.argv[0], run_name='__main__')",
            repo.appending(path: "tools/" + script).path, "--port", "\(port)",
        ]
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        try process.run()
        try await until("the made-up server") { (try? await self.data()) != nil }
    }

    private func data(_ change: String = "") async throws -> Data {
        try await URLSession.shared.data(from: URL(string: "\(url)/_fake?\(change)")!).0
    }
    func change(_ what: String) async throws { _ = try await data(what) }
    func state<State: Decodable>(_ type: State.Type) async throws -> State {
        try JSONDecoder().decode(type, from: try await data())
    }

    deinit { process.terminate() }
}

private struct NightscoutState: Decodable {
    struct Entry: Decodable { var identifier: String? }
    var requests: Int
    /// `date` (ms) → how often it came.
    var sent: [String: Int]
    var battery: [Int]
    var log: [Entry]
}

private struct TidepoolState: Decodable {
    struct Datum: Decodable { var record: String, type: String }
    var requests: Int
    var signins: Int
    var records: [String]
    var notes: [String]
    var times: [String: Int]
    var data: [Datum]
}

/// From a reading of the hub to what a Nightscout site and a Tidepool account have in the end: Android's uploaders, iOS's network, and two
/// made-up places of this Mac. What Android's uploaders do with it is tested in Kotlin; here it is the way between.
@Suite(.serialized, .timeLimit(.minutes(15)))
struct UploadsWholeWayTests {
    private static let token = "sukrara-0123456789abcdef"

    private final class Iphone {
        let world: LiveWorld
        let secrets = LockableStore()
        let log = Mutexed()
        private let places: (nightscout: LocalPlace, tidepool: LocalPlace)
        var facts: UploadsFacts { world.logic.doors.sending.facts }
        var site: NightscoutUploadFacts { facts.nightscout ?? .init() }
        var account: TidepoolFacts { facts.tidepool ?? .init() }
        var nightscout: any NightscoutUpload { world.logic.parts.sending.uploads.nightscout }
        var tidepool: any TidepoolUpload { world.logic.parts.sending.uploads.tidepool }

        init(_ nightscout: LocalPlace, _ tidepool: LocalPlace) {
            places = (nightscout, tidepool)
            // the places' clocks and Android's are the real one
            world = LiveWorld(at: Date(timeIntervalSince1970: Date().timeIntervalSince1970.rounded(.down)))
            listen()
        }

        private func listen() {
            let (secrets, log, places) = (secrets, log, places)
            world.logic.parts.sending.engines = { hub in
                let folder = hub.files.libreView
                return .init(
                    nightscout: {
                        KotlinNightscout(
                            place: .only(places.nightscout.url), version: "0", folder: folder, secrets: secrets,
                            histories: $0, log: { log.add($0) }, telling: $1)
                    },
                    tidepool: {
                        KotlinTidepool(
                            place: .only(places.tidepool.url), version: "0", folder: folder, secrets: secrets,
                            histories: $0, log: { log.add($0) }, telling: $1)
                    }, battery: { PhoneBattery(percent: 64, isCharging: false) })
            }
        }

        func again(_ source: SourceFacts, _ history: String) async {
            await world.logic.parts.sending.settled()
            world.endAndMakeAgain()
            listen()
            await world.start(source, history)
        }

        func reads(minutesAgo: ClosedRange<Int>) async {
            for ago in minutesAgo.reversed() { await world.reading(100 + ago % 40, minutesAgo: Double(ago)) }
        }

        /// All that is on the disk of it.
        var files: String {
            let all = FileManager.default.enumerator(at: world.home, includingPropertiesForKeys: nil)
            return (all?.compactMap { ($0 as? URL).flatMap { try? String(contentsOf: $0, encoding: .utf8) } } ?? [])
                .joined()
        }
    }

    private static let own = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)

    /// A followed Sukrara: its readings are kept once it has said how it stands with them.
    private static let theirs: [SourceNews] = [
        .source(.init(person: .theirs, kind: .sukrara)), .history("ana"),
        .link(LinkFacts(state: .following)), .wearer(.empty),
    ]

    private func iphone() async throws -> (Iphone, LocalPlace, LocalPlace) {
        let nightscout = try await LocalPlace("nightscout-fake/fake.py")
        try await nightscout.change("glucose=off&pump=off")
        let tidepool = try await LocalPlace("tidepool-fake/fake.py")
        return (Iphone(nightscout, tidepool), nightscout, tidepool)
    }

    @Test func aSiteGetsEveryReadingOnceAlsoOfTheSourceBefore() async throws {
        let (p, site, _) = try await iphone()
        await p.world.start(Self.own)
        await p.reads(minutesAgo: 20...39)
        p.world.logic.cameToFront()
        try await until("iOS's time back") { p.world.held.open == 0 }
        #expect(try await site.state(NightscoutState.self).requests == 0, "off, not even a question")

        let address = site.url.absoluteString
        #expect(await p.nightscout.connect(site: address, secret: "nobody-0123456789abcdef").failure == .refused)
        #expect(await p.nightscout.connect(site: "http://127.0.0.1:1", secret: Self.token).failure != nil)
        #expect(p.site == NightscoutUploadFacts(), "nothing was kept of it")
        #expect(await p.nightscout.connect(site: address, secret: Self.token).isDone)
        #expect(p.site.isOn && p.site.hasToken && p.site.site == address)
        try await until("the readings", got: { "\(p.log.lines)" }) {
            (try? await site.state(NightscoutState.self))?.sent.count == 20
        }
        try await until("how it goes") { p.site.state == .sent && p.site.count > 0 }
        #expect(await p.nightscout.test().isDone)
        try await until("the battery") { (try? await site.state(NightscoutState.self))?.battery == [64] }

        let carbs = p.world.entry(.carbs, 30, minutesAgo: 10)
        #expect(await p.world.logic.log([carbs]).isDone)
        try await until("the carbs", got: { "\(p.log.lines) \(p.site)" }) {
            (try? await site.state(NightscoutState.self))?.log.contains { $0.identifier == carbs.id } == true
        }

        // what waits while another source is chosen, and iOS starts the app anew
        #expect(await p.nightscout.set(on: false).isDone)
        await p.reads(minutesAgo: 10...19)
        await p.world.tell([.source(.init(person: .yours, kind: .libreLinkUp)), .history("llu")])
        await p.reads(minutesAgo: 0...4)
        await p.again(.init(person: .yours, kind: .libreLinkUp), "llu")
        #expect(await p.nightscout.set(on: true).isDone)
        try await until("what waited", got: { "\(p.log.lines) \(p.site)" }) {
            (try? await site.state(NightscoutState.self))?.sent.count == 35
        }
        await p.again(.init(person: .yours, kind: .libreLinkUp), "llu")
        try await until("a look after the start") { p.site.state == .sent && p.world.held.open == 0 }
        #expect(try await site.state(NightscoutState.self).sent.values.allSatisfy { $0 == 1 })
        #expect(!p.files.contains("0123456789abcdef"), "the token is in the Keychain alone")

        // somebody else's from now on
        let had = try await site.state(NightscoutState.self).requests
        await p.world.tell(Self.theirs)
        await p.reads(minutesAgo: 0...2)
        try await until("iOS's time back") { p.world.held.open == 0 }
        #expect(try await site.state(NightscoutState.self).requests == had)
        #expect(await p.nightscout.remove().isDone)
        #expect(p.site == NightscoutUploadFacts())
        #expect(try p.secrets.read(account: "nightscout") == nil)
    }

    @Test func tidepoolGetsTheFollowedPersonOnlyByChoice() async throws {
        let (p, _, tidepool) = try await iphone()
        await p.world.start(Self.own)
        await p.reads(minutesAgo: 1...30)
        #expect(await p.tidepool.signIn(email: "alex@example.org", password: "wrong").failure == .refused)
        #expect(await p.tidepool.signIn(email: "alex@example.org", password: "correct-horse-7").isDone)
        #expect(p.account.isSignedIn && p.account.email == "alex@example.org" && !p.account.isOn)
        #expect(try await tidepool.state(TidepoolState.self).data.isEmpty, "signed in, and nothing sent yet")
        #expect(await p.tidepool.set(on: true).isDone)
        func glucose(_ who: String) async throws -> Int {
            try await tidepool.state(TidepoolState.self).data
                .filter { $0.type == "cbg" && $0.record.hasPrefix("Sukrara-" + who) }.count
        }
        try await until("the readings", got: { "\(p.log.lines)" }) { (try? await glucose("wearer")) ?? 0 >= 6 }
        let own = try await glucose("wearer")

        await p.world.tell(Self.theirs)
        await p.reads(minutesAgo: 0...20)
        try await until("iOS's time back") { p.world.held.open == 0 }
        #expect(p.account.waitsForChoice(p.world.logic.state.source))
        #expect(try await glucose("following") == 0)
        var sends = p.account.sends
        sends.followed = true
        #expect(await p.tidepool.set(sends: sends).isDone)
        try await until("theirs", got: { "\(p.log.lines)" }) { (try? await glucose("following")) ?? 0 >= 4 }
        #expect(try await glucose("wearer") == own)
        #expect(try await tidepool.state(TidepoolState.self).times.values.allSatisfy { $0 == 1 })
        #expect(!p.files.contains("correct-horse-7") && !p.files.contains("example.org"))

        try await tidepool.change("mode=ended")
        await p.world.reading(120, minutesAgo: 26)
        try await until("the session's end") { p.account.state == .signInAgain }
        #expect(!p.account.isSignedIn && p.account.email == "alex@example.org")
        #expect(await p.tidepool.signOut().isDone)
        #expect(p.account.state == .signIn)
    }
}
