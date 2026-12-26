// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Network
import SukraraCore
import SukraraTesting
import Synchronization
import Testing

@testable import PhoneModel

/// What the hub hands over to LibreView, when, and that nobody ever waits for it.
@Suite struct LibreViewTests {
    /// The engine in the test's hand: it writes down what it is told, and says *done* only when it is let.
    final class HandEngine: LibreViewEngine {
        enum Told: Equatable {
            case reads(WornSensor)
            case beside(LibreApp, String)
            case logged
            case none(another: Bool)
            case said(SensorSaid, String)
            case resent(Int)
            case look
        }
        var told: [Told] = []
        var tell: (LibreViewFacts) -> Void = { _ in }
        var lacks: (Int) -> Void = { _ in }
        /// Those that wait for their *done*.
        var waiting: [@Sendable () -> Void] = []
        var answers = true
        /// What was there when the sensor's words came.
        var atWords: () -> Void = {}

        private func over(_ done: @escaping @Sendable () -> Void) {
            if answers { done() } else { waiting.append(done) }
        }
        func reads(_ sensor: WornSensor, in history: String) {
            told.append(.reads(sensor))
            self.history = history
        }
        func goesBeside(_ app: LibreApp, in history: String, done: @escaping @Sendable () -> Void) {
            told.append(.beside(app, history))
            self.history = history
            over(done)
        }
        func logged(done: @escaping @Sendable () -> Void) {
            told.append(.logged)
            over(done)
        }
        /// Whose log it may ask for, and the way to it.
        var history: String?
        var histories: (any UploadHistories)?
        func readsNone(another: Bool) { told.append(.none(another: another)) }
        func said(_ words: SensorSaid, by serial: String, done: @escaping @Sendable () -> Void) {
            atWords()
            told.append(.said(words, serial))
            over(done)
        }
        func resent(from minute: Int) { told.append(.resent(minute)) }
        func look(done: @escaping @Sendable () -> Void) {
            told.append(.look)
            over(done)
        }
        func signIn(email: String, password: String) async -> Answer { .success(()) }
        func signOut() async -> Answer { .success(()) }
        func set(on: Bool) async -> Answer { .success(()) }
        func takeOver() async -> Answer { .success(()) }
        func sendEarlier() async -> Answer { .success(()) }
        func sendAgain() async -> Answer { .success(()) }
        func set(sends: LibreViewFacts.Choice) async -> Answer { .success(()) }
        func set(minutes: Double) async -> Answer { .success(()) }
    }

    /// The hub with one engine for each start of the app.
    private final class Iphone {
        let world: LiveWorld
        private let made: Made
        var engine: HandEngine { made.engines.last! }
        final class Made { var engines: [HandEngine] = [] }

        init() {
            let made = Made()
            self.made = made
            world = LiveWorld(uploads: { _ in
                { histories, telling, lacks in
                    let engine = HandEngine()
                    (engine.tell, engine.lacks, engine.histories) = (telling, lacks, histories)
                    made.engines.append(engine)
                    return engine
                }
            })
        }

        func sensor(_ serial: String = "0A1B2C3D4", minutesOff: Double = 0) -> WornSensor {
            let start = Date(timeIntervalSince1970: 1_799_900_000 + 60 * minutesOff)
            return WornSensor(
                serial: serial, start: start, warmupEnd: start + 3600, end: start + 14 * 86_400,
                scanned: Date(timeIntervalSince1970: 1_799_990_000))
        }

        /// A minute of the sensor, as `Libre3Source` tells it.
        func minute(_ mgdl: Int) async -> SensorSaid {
            let said = SensorSaid(
                live: .init(minute: 1666, mgdl: mgdl, at: world.clock.now, rate: 0.5),
                fives: [.init(minute: 1650, mgdl: mgdl + 1, at: world.clock.now - 960)])
            await world.tell([
                .answered(world.clock.now), .readings([Reading(t: world.clock.now, mgdl: mgdl)]),
                .said(said, done: world.held.take()),
            ])
            return said
        }
    }

    // MARK: Nobody waits

    /// The engine takes the sensor's words and never comes back: lows ring, readings go on, and the app closes and opens.
    @Test func nothingWaitsForIt() async {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        p.engine.answers = false
        _ = await p.minute(120)
        p.world.clock.advance(by: 60)
        _ = await p.minute(50)
        #expect(p.world.notifier.lines == ["very_low"])
        #expect(p.world.seen.values == [120, 50])
        for mgdl in [48, 47, 46] {
            p.world.clock.advance(by: 60)
            _ = await p.minute(mgdl)
        }
        #expect(p.world.seen.values.suffix(3) == [48, 47, 46])
        await p.world.logic.wentAway()
        p.world.logic.cameToFront()
        await p.world.logic.settled()
        #expect(p.engine.waiting.count > 4)
        // and iOS gets every piece of its time back once they are over
        p.engine.waiting.forEach { $0() }
        #expect(p.world.held.open == 0)
    }

    /// By the time LibreView hears of a value, its reading was shown and has rung.
    @Test func itComesLast() async {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        _ = await p.minute(120)
        p.world.clock.advance(by: 60)
        var rang = false
        var shown: [Int] = []
        p.engine.atWords = {
            rang = !p.world.notifier.lines.isEmpty
            shown = p.world.seen.values
        }
        _ = await p.minute(50)
        #expect(rang)
        #expect(shown == [120, 50])
    }

    // MARK: Whose

    /// Its words as they are, by the sensor they are of, which is told first: at every start, and when it corrects its start.
    @Test func theSensorIsKnownBeforeItsWords() async {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        let said = await p.minute(452)
        let told = p.engine.told.filter { $0 != .look && $0 != .none(another: false) }
        #expect(told == [.reads(p.sensor()), .said(said, "0A1B2C3D4")])
        #expect(p.world.seen.libreView?.readsSensor == true)
        await p.world.tell([.worn(p.sensor()), .worn(p.sensor(minutesOff: 1))])
        #expect(p.engine.told.last == .reads(p.sensor(minutesOff: 1)))
        #expect(
            p.engine.told.count == told.count + 2 + p.engine.told.filter { $0 == .look }.count, "not twice the same")
        p.world.endAndMakeAgain()
        await p.world.start()
        await p.world.tell(.worn(p.sensor(minutesOff: 1)))
        #expect(p.engine.told.contains(.reads(p.sensor(minutesOff: 1))))
    }

    /// Glucose of an account, or that another Sukrara of one's own reads: nothing goes, and what waited stays.
    @Test(arguments: [PhoneModel.SourceKind.libreLinkUp, .nightscout, .sukrara])
    func anotherSourceOfOnesOwn(kind: PhoneModel.SourceKind) async {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        await p.world.tell([.source(SourceFacts(person: .yours, kind: kind)), .history("an account")])
        #expect(p.engine.told.last == .none(another: false))
        #expect(p.world.seen.libreView?.readsSensor == false)
        _ = await p.minute(120)
        #expect(p.engine.told.last == .none(another: false), "no word of it")
        #expect(p.world.held.open == 0)
        #expect(!p.engine.told.contains(.none(another: true)))
    }

    /// Somebody else's from now on: what waited goes before anything of theirs is here, and their sensor's words never go up (#402).
    @Test func anotherPersonsGlucose() async {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        _ = await p.minute(120)
        await p.world.tell(.source(SourceFacts(person: .theirs, kind: .sukrara)))
        #expect(p.engine.told.last == .none(another: true))
        await p.world.tell(.history("theirs"))
        p.world.endAndMakeAgain()
        await p.world.start(nil, "theirs")
        #expect(p.engine.told.filter { $0 != .look }.allSatisfy { $0 == .none(another: true) })
        // a sensor that this iPhone reads for a child is the child's
        await p.world.tell([
            .source(SourceFacts(person: .theirs, kind: .sensor, pairing: .paired)), .history("me"), .worn(p.sensor()),
        ])
        _ = await p.minute(120)
        #expect(p.engine.told.filter { $0 != .look }.allSatisfy { $0 == .none(another: true) })
    }

    @Test func aForgottenSensor() async {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        await p.world.tell([.worn(nil), .history(nil)])
        #expect(p.engine.told.last == .none(another: false))
        #expect(p.world.seen.libreView?.readsSensor == false)
    }

    // MARK: Beside the Libre app

    private let theirApp = SourceFacts(person: .yours, kind: .libreLinkUp)

    /// Which app it is belongs to one person's glucose: said by LibreLinkUp, never before it answered, and never kept for the next
    /// person. A sign-in as the app that uploads would end that upload.
    @Test func theLibreAppBelongsToWhoseGlucoseItIs() async {
        let p = Iphone()
        await p.world.start(theirApp, "llu.a")
        #expect(p.engine.told.last { $0 != .look } == .none(another: false), "LibreLinkUp said nothing yet")
        let app = LibreApp(type: 40068, newest: p.world.clock.now, answered: p.world.clock.now)
        await p.world.tell([.libreApp(app), .libreApp(app)])
        #expect(p.engine.told.filter { $0 == .beside(app, "llu.a") }.count == 1)
        #expect(p.world.seen.libreView?.readsSensor == false)
        await p.world.tell(.history("llu.b"))
        #expect(p.engine.told.last == .none(another: false), "the app of the one before")
        let other = LibreApp(type: 40066, newest: nil, answered: p.world.clock.now)
        await p.world.tell(.libreApp(other))
        #expect(p.engine.told.last == .beside(other, "llu.b"))
        // somebody else's account: nothing goes beside anything
        await p.world.tell([
            .source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("llu.c"), .libreApp(app),
        ])
        #expect(p.engine.told.last == .none(another: true))
        // back at a sensor, and at LibreLinkUp again: it says it anew
        await p.world.tell([
            .source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me"), .worn(p.sensor()),
        ])
        #expect(p.engine.told.last == .reads(p.sensor()))
        await p.world.tell([.source(theirApp), .history("llu.a")])
        #expect(p.engine.told.last == .none(another: false))
        #expect(p.world.held.open(for: "libreview") == 0)
    }

    /// Something logged goes at once, on the disk by then; only the open history's own log is ever read.
    @Test func whatIsLoggedGoesAtOnce() async throws {
        let p = Iphone()
        await p.world.start()
        await p.world.tell(.worn(p.sensor()))
        try await p.world.logic.log([p.world.entry(.rapid, 4)]).get()
        #expect(!p.engine.told.contains(.logged), "it is off")
        var facts = LibreViewFacts()
        (facts.isOn, facts.state) = (true, .waiting)
        p.engine.tell(facts)
        let dose = p.world.entry(.rapid, 6)
        try await p.world.logic.log([dose]).get()
        #expect(p.engine.told.filter { $0 == .logged }.count == 1)
        _ = await p.minute(120)
        #expect(p.engine.told.filter { $0 == .logged }.count == 1, "a reading changes nothing in the log")
        let histories = try #require(p.engine.histories)
        #expect(p.engine.history == "me")
        let amounts = await histories.entries(in: "me", since: .distantPast).map(\.entry.treatment.a)
        #expect(amounts.sorted() == [4, 6], "of one moment, so in no order")
        #expect(await histories.entries(in: "somebody", since: .distantPast).isEmpty)
        await p.world.tell(.source(SourceFacts(person: .theirs, kind: .sukrara)))
        await p.world.tell(.history("theirs"))
        #expect(await histories.entries(in: "me", since: .distantPast).isEmpty)
        #expect(p.world.held.open(for: "libreview") == 0)
    }

    // MARK: What only the sensor has

    @Test func whatIsMissingIsAskedOfTheSensor() async {
        let p = Iphone()
        await p.world.start()
        p.engine.lacks(100)
        #expect(p.world.desk.resends.isEmpty, "no sensor of one's own yet")
        await p.world.tell(.worn(p.sensor()))
        p.engine.lacks(1200)
        #expect(p.world.desk.resends == [1200])
        // its answer comes in the order it was told: first the values
        let said = SensorSaid(live: nil, fives: [.init(minute: 1200, mgdl: 99, at: p.world.clock.now)])
        await p.world.tell([.said(said, done: {}), .resent(from: 1200)])
        #expect(p.engine.told.suffix(2) == [.said(said, "0A1B2C3D4"), .resent(1200)])
    }

    /// Sukrara is opened, or iOS gives it a moment: what waits may go, and iOS's time is held for it.
    @Test func openingItSends() async {
        let p = Iphone()
        await p.world.start(opens: false)
        #expect(!p.engine.told.contains(.look))
        p.engine.answers = false
        p.world.logic.cameToFront()
        #expect(p.engine.told.last == .look)
        #expect(p.world.held.open(for: "libreview") == 1)
        await p.world.logic.wake(atMost: 0)
        #expect(p.engine.told.filter { $0 == .look }.count == 2)
        p.engine.waiting.forEach { $0() }
        #expect(p.world.held.open == 0)
    }

    /// A build that can't send: iOS's time isn't kept, and nobody hears of LibreView.
    @Test func aBuildThatCant() async {
        let w = LiveWorld()
        await w.start()
        await w.tell(.said(SensorSaid(), done: w.held.take()))
        #expect(w.held.open == 0)
        #expect(w.seen.libreView == nil)
        #expect(await w.logic.libreView.set(on: true).isNo(.noLogic))
    }

    /// A sensor that waits for its turn, while an account goes on: its words wait too, iOS's time doesn't.
    @Test func aSensorThatWaits() async throws {
        let servers = MadeUpServers()
        try await servers.start(.libreLinkUp)
        let sensor = HandSensor()
        let (desk, told) = (servers.desk(sensor: sensor), Told())
        desk.begin(told)
        #expect(await told.until { !$0.histories.isEmpty })
        _ = await desk.signIn(.libreLinkUp(email: "alex@example.org", password: "right"))
        _ = await desk.choose(.yours, .libreLinkUp)
        #expect(await told.until { !$0.readings.isEmpty })
        sensor.isPaired = true
        _ = await desk.choose(.yours, .sensor)
        #expect(await told.until { _ in sensor.isStarted })
        let held = Held()
        sensor.tell?(.said(SensorSaid(), done: held.take()))
        #expect(held.taken == 1 && held.open == 0)
        // nobody asks it for anything while another source is read
        desk.resend(from: 5)
        #expect(sensor.resends.isEmpty)
        await desk.end()
    }
}

extension Result<Void, Refusal> {
    fileprivate func isNo(_ why: Refusal) -> Bool { if case .failure(why) = self { true } else { false } }
}

/// Where it may go, and how it goes there.
@Suite struct UploadWebTests {
    /// One flag of the build closes the real one, whatever else holds; the made-up one stays for tests.
    @Test func aBuildWithoutLibreViewAsksNobody() {
        let here = "http://127.0.0.1:8766"
        func place(_ isDebug: Bool, _ url: String?) -> LibreViewPlace {
            .of(isMadeUp: false, isDebug: isDebug, isSimulator: false, isOpen: false, url: url)
        }
        #expect(place(false, nil) == .none && place(false, here) == .none)
        #expect(place(true, here) == .only(URL(string: here)!))
    }

    /// The one place that may name the real LibreView: a release build on a real iPhone, with real glucose.
    @Test(arguments: [false, true], [false, true])
    func onlyAPersonsOwnGlucoseReachesTheRealOne(isDebug: Bool, isSimulator: Bool) {
        for isMadeUp in [false, true] {
            for url in [
                nil, "http://127.0.0.1:8766", "https://api.libreview.io", "http://192.168.1.4:8766",
                "http://a@127.0.0.1",
            ] {
                let place = LibreViewPlace.of(isMadeUp: isMadeUp, isDebug: isDebug, isSimulator: isSimulator, url: url)
                if !isMadeUp, !isDebug, !isSimulator {
                    #expect(place == .real)
                } else if url == "http://127.0.0.1:8766" {
                    #expect(place == .only(URL(string: url!)!))
                } else {
                    #expect(place == .none, "\(url ?? "nothing")")
                }
            }
        }
    }

    @Test func whatEachPlaceAllows() throws {
        let (real, here) = (URL(string: "https://api.libreview.io/lsl")!, URL(string: "http://127.0.0.1:8766/lv")!)
        #expect(LibreViewPlace.real.allows(real) && !LibreViewPlace.real.allows(here))
        #expect(LibreViewPlace.only(here).allows(here) && !LibreViewPlace.only(here).allows(real))
        #expect(!LibreViewPlace.none.allows(real) && !LibreViewPlace.none.allows(here))
        #expect(!LibreViewPlace.real.allows(URL(string: "http://api.libreview.io")!))
    }

    /// The made-up one says itself where to go next: a real address in its answer is never asked.
    @Test func aMadeUpOneNeverLeadsToTheRealOne() async throws {
        let server = try await OneAnswer("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok")
        let web = UploadWeb(.only(server.url), version: "1.2.3")
        for url in [
            "https://api.libreview.io/lsl/api/measurements", "http://api.libreview.io", "file:///etc/hosts", "",
            "not one",
        ] {
            #expect(await web.ask("POST", url, headers: [:], body: "{}").why == .other)
        }
        #expect(server.heard.isEmpty)
        #expect(
            await UploadWeb(.none, version: "1").ask("GET", server.url.absoluteString, headers: [:], body: nil).why
                == .other)
        #expect(server.heard.isEmpty)
    }

    @Test func whatGoesOut() async throws {
        let server = try await OneAnswer(
            "HTTP/1.1 200 OK\r\nSet-Cookie: id=7; Path=/\r\nContent-Length: 4\r\nConnection: close\r\n\r\nsí!")
        let web = UploadWeb(.only(server.url), version: "1.2.3")
        for _ in 0..<2 {
            let said = try await web.ask(
                "PUT", server.url.appending(path: "lv/api").absoluteString, headers: ["x-newyu-token": "abc"],
                body: "{\"a\":1}"
            ).get()
            #expect(said.code == 200 && said.body == "sí!")
        }
        let last = try #require(server.heard.last)
        #expect(server.heard.count == 2)
        #expect(last.hasPrefix("PUT /lv/api HTTP/1.1"))
        #expect(last.contains("User-Agent: Sukrara/1.2.3\r\n"))
        #expect(last.lowercased().contains("content-type: application/json"))
        #expect(last.contains("x-newyu-token: abc"))
        #expect(last.hasSuffix("{\"a\":1}"))
        #expect(!last.lowercased().contains("cookie"), "the first answer's isn't kept")
    }

    /// A redirect would carry the token to wherever it says: it is an answer like any other.
    @Test func noRedirectIsFollowed() async throws {
        let other = try await OneAnswer("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        let server = try await OneAnswer(
            "HTTP/1.1 307 Temporary Redirect\r\nLocation: \(other.url)\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        let said = try await UploadWeb(.only(server.url), version: "1").ask(
            "POST", server.url.absoluteString, headers: ["x-newyu-token": "abc"], body: "{}"
        ).get()
        #expect(said.code == 307)
        #expect(other.heard.isEmpty)
    }

    /// Silence ends soon: iOS lets a woken app run for some seconds only.
    @Test(.timeLimit(.minutes(15))) func silenceEnds() async throws {
        let server = try await OneAnswer("")
        let began = ContinuousClock.now
        let why = await UploadWeb(.only(server.url), version: "1", seconds: 1).ask(
            "GET", server.url.absoluteString, headers: [:], body: nil
        ).why
        #expect(why == .timedOut)
        #expect(ContinuousClock.now - began < .seconds(15))
        #expect(
            await UploadWeb(.only(server.url), version: "1").ask("GET", "http://127.0.0.1:9", headers: [:], body: nil)
                .why
                == .cantConnect)
    }

    /// Android's clients write the brackets as they are and the rest encoded: neither may be encoded twice.
    @Test func anAddressIsEncodedOnce() throws {
        let asked =
            "https://ns.example.org:8443/me/api/v1/treatments.json?find[identifier]=a-1&find[created_at][$gte]=1970-01-01T00%3A00%3A00.000Z&count=10"
        let url = try #require(UploadWeb.url(asked))
        let items = try #require(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems)
        #expect(items.map(\.name) == ["find[identifier]", "find[created_at][$gte]", "count"])
        #expect(items.map(\.value) == ["a-1", "1970-01-01T00:00:00.000Z", "10"])
        #expect(url.absoluteString.hasPrefix("https://ns.example.org:8443/me/api/v1/treatments.json?"))
        for whole in ["https://api.tidepool.org/v1/users/u%201/data", "https://a.example/b?c=d%2Fe+f&g=%C3%A9"] {
            #expect(UploadWeb.url(whole)?.absoluteString == whole)
        }
    }

    @Test(arguments: [
        (URLError.Code.notConnectedToInternet, UploadWeb.Failure.noInternet), (.networkConnectionLost, .noInternet),
        (.cannotFindHost, .notFound), (.cannotConnectToHost, .cantConnect), (.timedOut, .timedOut),
        (.serverCertificateHasBadDate, .untrusted), (.serverCertificateUntrusted, .untrusted),
        (.secureConnectionFailed, .secure), (.badServerResponse, .other),
    ])
    func whatIOSSays(code: URLError.Code, means: UploadWeb.Failure) {
        #expect(UploadWeb.failure(URLError(code)) == means)
    }
}

extension Result<UploadWeb.Said, UploadWeb.Failure> {
    fileprivate var why: UploadWeb.Failure? { if case .failure(let why) = self { why } else { nil } }
}

/// A server on this Mac that says the same to everybody and writes down what it hears; with nothing to say it stays silent.
private nonisolated final class OneAnswer: Sendable {
    let url: URL
    private let listener: NWListener
    private let all: All
    private final class All: Sendable { let texts = Mutex<[String]>([]) }
    var heard: [String] { all.texts.withLock { $0 } }

    init(_ answer: String) async throws {
        let how = NWParameters.tcp
        how.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        let (listener, all) = (try NWListener(using: how), All())
        (self.listener, self.all) = (listener, all)
        listener.newConnectionHandler = { connection in
            connection.start(queue: .global())
            Self.read(connection, "", answer, all)
        }
        let (states, state) = AsyncStream.makeStream(of: NWListener.State.self)
        listener.stateUpdateHandler = { state.yield($0) }
        listener.start(queue: .global())
        for await now in states { if case .ready = now { break } }
        url = URL(string: "http://127.0.0.1:\(listener.port!.rawValue)")!
    }

    deinit { listener.cancel() }

    private static func read(_ connection: NWConnection, _ had: String, _ answer: String, _ all: All) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { data, _, isOver, _ in
            let text = had + String(decoding: data ?? Data(), as: UTF8.self)
            let parts = text.components(separatedBy: "\r\n\r\n")
            let length =
                text.lowercased().components(separatedBy: "content-length: ").dropFirst().first
                .flatMap { Int($0.prefix { $0.isNumber }) } ?? 0
            guard parts.count > 1, parts[1].utf8.count >= length else {
                if !isOver { read(connection, text, answer, all) }
                return
            }
            all.texts.withLock { $0.append(text) }
            guard !answer.isEmpty else { return }
            connection.send(content: Data(answer.utf8), completion: .contentProcessed { _ in connection.cancel() })
        }
    }
}
