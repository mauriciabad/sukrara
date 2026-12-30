// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// MiniMed CareLink and the pumps, from the sign-in to the last goodbye, against the made-up servers in tools/.
@Suite(.serialized, .timeLimit(.minutes(15))) struct PumpsDeskTests {
    // MARK: What the person does

    /// Medtronic's page as a person fills it in: its answer is the address the browser gives back.
    private func medtronic(_ name: String = "alex", _ password: String = "right")
        -> @MainActor @Sendable (URL) async ->
        URL?
    {
        { page in
            guard var form = URLComponents(url: page, resolvingAgainstBaseURL: false) else { return nil }
            var body = URLComponents()
            body.queryItems =
                (form.queryItems ?? []) + [
                    URLQueryItem(name: "username", value: name), URLQueryItem(name: "password", value: password),
                ]
            form.path = "/u/login"
            form.query = nil
            var request = URLRequest(url: form.url!)
            request.httpMethod = "POST"
            request.httpBody = Data((body.percentEncodedQuery ?? "").replacing("+", with: "%2B").utf8)
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            let answer = try? await URLSession.shared.data(for: request, delegate: Stays()).1 as? HTTPURLResponse
            return answer?.value(forHTTPHeaderField: "Location").flatMap(URL.init(string:))
        }
    }

    /// Follows no redirect. With a completion handler: Swift 6.4 crashes over the `async` one.
    private nonisolated final class Stays: NSObject, URLSessionTaskDelegate {
        func urlSession(
            _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
            newRequest request: URLRequest, completionHandler: @escaping @Sendable (URLRequest?) -> Void
        ) { completionHandler(nil) }
    }

    private func signIn(_ desk: SourceDesk, _ name: String = "alex", _ password: String = "right") async -> Result<
        SignedIn, SignInTrouble
    > { await desk.signIn(.careLink(country: "ES", browse: medtronic(name, password))) }

    private func isDone(_ answer: Answer) -> Bool { if case .success = answer { true } else { false } }

    private func begun(_ servers: MadeUpServers, sensor: (any SensorSource)? = nil) async -> (SourceDesk, Told) {
        let (desk, told) = (servers.desk(sensor: sensor), Told())
        desk.begin(told)
        #expect(await told.until { !$0.histories.isEmpty || $0.source.kind != nil })
        return (desk, told)
    }

    private func readsEasyView(_ servers: MadeUpServers, _ desk: SourceDesk, _ told: Told) async {
        #expect(
            await desk.pumps.signInToEasyView(email: "alex@example.org", password: "right", server: "eu") == .connected)
        #expect(isDone(await desk.pumps.choose(.medtrum)))
        #expect(await told.until { $0.pumpUse.account != nil })
    }

    // MARK: CareLink

    @Test func onesOwnPumpBringsBoth() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        let (desk, told) = await begun(servers)
        #expect(await signIn(desk) == .success(.ready))
        // signed in, and nothing is read before it is chosen
        #expect(told.accounts[.careLink]?.login == "alex")
        #expect(told.accounts[.careLink]?.careLink == Account.CareLink(isUS: false, isCarePartner: false))
        #expect(told.readings.isEmpty)
        #expect(isDone(await desk.choose(.yours, .careLink)))
        #expect(await told.until { $0.readings.count > 200 && $0.pump?.source != nil })
        #expect(told.source == SourceFacts(person: .yours, kind: .careLink))
        #expect(told.history == KeptHistory.id(.miniMed, "alex/alex"))
        #expect(told.why.state == .live)
        // the pump comes with it, and nobody has to say which
        #expect(told.pumpUse.pump == .miniMed)
        #expect(told.pumpUse.held == nil)
        #expect(await told.until { $0.pumpUse.isAnswered })
        #expect(told.pump?.status?.iob != nil)
        #expect(told.pumpUse.clock != nil)
        #expect(told.sensor?.renew == .pump)
        // what was given on the pump is in the log, and only the pump changes it
        let given = told.log.entries.filter { told.log.locks[$0.id] == .pump }
        #expect(!given.isEmpty)
        #expect(given.allSatisfy { $0.k == .rapid || $0.k == .carbs })
        await desk.end()

        // iOS ended the app: it goes on with the account, the pump from the disk first
        let (again, news) = (servers.desk(), Told())
        again.begin(news)
        #expect(await news.until { $0.pump?.source != nil && $0.readings.count > 200 })
        #expect(news.pumpUse.pump == .miniMed)
        await again.end()
    }

    /// A pump's past that came with a file fills what was before. Its alarms, of days ago or of a minute ago, ring nobody, and it is never
    /// the pump of now.
    @Test func anImportedPastIsNeverThePumpOfNow() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        let (desk, told) = await begun(servers)
        #expect(await signIn(desk) == .success(.ready))
        #expect(isDone(await desk.choose(.yours, .careLink)))
        #expect(await told.until { $0.readings.count > 200 && $0.pump?.source != nil && $0.pumpUse.isAnswered })
        let (before, use) = (told.pump, told.pumpUse.pump)
        let now = Int64(Date.now.timeIntervalSince1970)
        let info = PumpSourceInfo(
            id: "carelink", model: nil, algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: true, sendsIob: false, sendsMinus: false, sendsMax: false,
                liveBolus: false), rank: .imported, everyS: 300, delayS: 0)
        let old = now - 2 * 86_400
        let rows = PumpUpdate(
            alarms: [.init(kind: .deliveryStopped, t: now - 60), .init(kind: .insulinEmpty, t: old)])
        let pasts = try #require(desk.pumps as? any TakesPumpPasts)
        pasts.imported([(info: info, rows: rows)])
        #expect(await told.until { $0.pump?.alarms.contains { $0.t == old } == true })
        #expect(told.pump?.source == before?.source && told.pump?.status == before?.status)
        #expect(told.pumpAlarms.isEmpty && told.pumpUse.pump == use)
        pasts.imported([])
        #expect(await told.until { $0.pump?.alarms.contains { $0.t == old } == false })
        await desk.end()
    }

    @Test func closedOrRefusedPagesKeepNothing() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        let (desk, told) = await begun(servers)
        #expect(await desk.signIn(.careLink(country: "ES") { _ in nil }) == .failure(.cancelled))
        #expect(await signIn(desk, "alex", "wrong") == .failure(.cancelled))
        #expect(await desk.signIn(.careLink(country: "KP", browse: medtronic())) == .failure(.otherRegion))
        try await servers.set(.careLink, "down=1")
        #expect(await signIn(desk) == .failure(.unreachable))
        #expect(told.accounts[.careLink] == nil)
        #expect(try servers.secrets.read(account: MacSettings.careLinkSecretAccount) == nil)
        await desk.end()
    }

    /// A care partner follows several people: one is chosen, and another one is never shown as the first.
    @Test func aCarePartnerChoosesWhose() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        try await servers.set(.careLink, "role=carepartner")
        let (desk, told) = await begun(servers)
        guard case .success(.choose(let people)) = await signIn(desk, "helper") else {
            Issue.record("nobody to choose")
            return
        }
        #expect(people.count == 2)
        #expect(isDone(await desk.read(people[0], from: .careLink)))
        #expect(isDone(await desk.choose(.theirs, .careLink)))
        #expect(await told.until { $0.readings.count > 200 && $0.pump?.source != nil })
        #expect(told.name == people[0].name)
        #expect(told.accounts[.careLink]?.reads == people[0].id)
        let first = (told.history, told.readings.keys.max().flatMap { told.readings[$0] })
        #expect(isDone(await desk.read(people[1], from: .careLink)))
        #expect(isDone(await desk.choose(.theirs, .careLink)))
        #expect(await told.until { $0.history != first.0 && $0.readings.count > 200 && $0.pump?.source != nil })
        #expect(told.name == people[1].name)
        // the first one's are kept apart
        #expect(told.accounts.kept.map(\.id) == [first.0])
        #expect(told.accounts.kept.first?.kind == .careLink)
        await desk.end()
    }

    @Test func nobodySharesYet() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        try await servers.set(.careLink, "role=carepartner&patients=none")
        let (desk, told) = await begun(servers)
        #expect(await signIn(desk, "helper") == .failure(.nobodyShares))
        #expect(told.accounts[.careLink]?.careLink?.isCarePartner == true)
        try await servers.set(.careLink, "patients=one")
        #expect(await desk.signInAgain(.careLink) == .success(.ready))
        await desk.end()
    }

    /// CareLink keeps one sign-in per login: when another device takes it, that is said, and signing in again goes on.
    @Test func anotherDeviceTakesTheLogin() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        let (desk, told) = await begun(servers)
        #expect(await signIn(desk) == .success(.ready))
        #expect(isDone(await desk.choose(.yours, .careLink)))
        #expect(await told.until { $0.readings.count > 200 })
        try await servers.set(.careLink, "signedout=1")
        desk.retry(.careLink)
        #expect(await told.until { $0.why.state == .account(.signedOut) })
        #expect(told.accounts[.careLink]?.state == .trouble(.signedOut))
        #expect(await signIn(desk) == .success(.ready))
        #expect(isDone(await desk.choose(.yours, .careLink)))
        #expect(await told.until { $0.why.state == .live })
        await desk.end()
    }

    @Test func signingOutLeavesNothingOfTheAccount() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        let (desk, told) = await begun(servers)
        #expect(await signIn(desk) == .success(.ready))
        #expect(isDone(await desk.choose(.yours, .careLink)))
        #expect(await told.until { $0.pump?.source != nil && $0.readings.count > 200 })
        let history = told.history
        #expect(isDone(await desk.signOut(.careLink)))
        #expect(told.source.kind == nil)
        #expect(told.accounts[.careLink] == nil)
        #expect(try servers.secrets.read(account: MacSettings.careLinkSecretAccount) == nil)
        #expect(await told.until { $0.pump == PumpState.none || $0.pump == nil })
        #expect(told.accounts.kept.map(\.id) == [history])
        await desk.end()
    }

    /// A pump sends its own arrow: the card goes by it while its glucose shows, and no longer.
    @Test func thePumpsArrowComesAndGoesWithIt() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .careLink), "miniMed-a")
        #expect(world.logic.look.config.pumpArrows)
        await world.tell([.source(SourceFacts(person: .yours, kind: .libreLinkUp)), .history("libreLinkUp-a")])
        #expect(!world.logic.look.config.pumpArrows)
    }

    // MARK: Medtrum

    /// People act on active insulin: a separate account's pump shows only once somebody said whose it is.
    @Test func medtrumShowsOnceSomebodySaidWhose() async throws {
        let servers = MadeUpServers()
        try await servers.start(.easyView)
        let sensor = HandSensor()
        let (desk, told) = await begun(servers, sensor: sensor)
        #expect(isDone(await desk.choose(.yours, .sensor)))
        #expect(await told.until { $0.source.kind == .sensor })
        await readsEasyView(servers, desk, told)
        // no glucose is known yet: nobody can say whose pump it is
        #expect(told.pumpUse.pump == .medtrum)
        #expect(told.pumpUse.held == .cantTell)
        #expect(told.pump?.source == nil)
        sensor.isPaired = true
        #expect(await desk.scanSensor().isDone)
        #expect(await told.until { $0.pumpUse.account?.asks == true })
        #expect(told.pumpUse.held == .notSaid)
        #expect(told.pump?.source == nil)
        let asked = try #require(told.pumpUse.account)
        #expect(isDone(await desk.pumps.answer(asked, same: true)))
        #expect(await told.until { $0.pump?.status?.iob?.units == 0.5 })
        #expect(told.pumpUse.held == nil)
        #expect(told.pumpUse.at != nil)

        // said wrong, and said anew: it goes at once
        let now = try #require(told.pumpUse.account)
        #expect(isDone(await desk.pumps.answer(now, same: false)))
        #expect(told.pump?.source == nil)
        #expect(told.pumpUse.held == .someoneElses)
        #expect(isDone(await desk.pumps.answer(try #require(told.pumpUse.account), same: true)))
        #expect(await told.until { $0.pump?.source != nil })

        // another pump, or none: it isn't shown beside it
        #expect(isDone(await desk.pumps.choose(nil)))
        #expect(told.pump?.source == nil)
        #expect(told.pumpUse.pump == nil && told.pumpUse.isAnswered)
        #expect(told.pumpUse.easyView?.email == "alex@example.org")
        await desk.end()
    }

    /// What was said of a pump holds for the person who showed then.
    @Test func anotherPersonsGlucoseAsksAgain() async throws {
        let servers = MadeUpServers()
        try await servers.start(.easyView)
        try await servers.start(.libreLinkUp)
        try await servers.set(.libreLinkUp, "people=several")
        let (desk, told) = await begun(servers)
        guard
            case .success(.choose(let people)) = await desk.signIn(
                .libreLinkUp(email: "alex@example.org", password: "right"))
        else {
            Issue.record("nobody to choose")
            return
        }
        #expect(isDone(await desk.read(people[0], from: .libreLinkUp)))
        #expect(isDone(await desk.choose(.theirs, .libreLinkUp)))
        #expect(await told.until { $0.name == people[0].name })
        await readsEasyView(servers, desk, told)
        let asked = try #require(told.pumpUse.account)
        #expect(asked.shownName == people[0].name)
        #expect(isDone(await desk.pumps.answer(asked, same: true)))
        #expect(await told.until { $0.pump?.source != nil })
        #expect(isDone(await desk.read(people[1], from: .libreLinkUp)))
        #expect(isDone(await desk.choose(.theirs, .libreLinkUp)))
        #expect(await told.until { $0.name == people[1].name && $0.pumpUse.account?.shownName == people[1].name })
        #expect(told.pump?.source == nil)
        #expect(told.pumpUse.account?.asks == true)
        // an answer to the question of before is none to this one
        #expect(!isDone(await desk.pumps.answer(asked, same: true)))
        #expect(told.pump?.source == nil)
        await desk.end()
    }

    @Test func medtrumsAccount() async throws {
        let servers = MadeUpServers()
        try await servers.start(.easyView)
        try await servers.set(.easyView, "people=several")
        let (desk, told) = await begun(servers)
        #expect(
            await desk.pumps.signInToEasyView(email: "alex@example.org", password: "wrong", server: "eu")
                == .badCredentials)
        #expect(told.pumpUse.easyView == nil)
        #expect(
            await desk.pumps.signInToEasyView(email: "alex@example.org", password: "right", server: "fr") == .connected)
        #expect(await told.until { $0.pumpUse.easyView?.health == .choose })
        let people = try #require(told.pumpUse.easyView?.people)
        #expect(people.count == 2)
        #expect(told.pumpUse.account == nil)
        await desk.pumps.read(people[1])
        #expect(told.pumpUse.easyView?.reads == people[1].id)
        #expect(told.pumpUse.account?.follows == people[1].name)
        await desk.pumps.signOutOfEasyView()
        #expect(told.pumpUse.easyView == nil)
        #expect(try servers.secrets.read(account: MacSettings.easyViewSecretAccount) == nil)
        await desk.end()
    }

    // MARK: Words

    @Test func whyAPumpDoesntShowIsSaid() {
        for held in PumpHeld.allCases {
            var use = PumpFacts(pump: .medtrum, held: held)
            #expect(Words.why(use) != nil)
            use.easyView = EasyViewFacts(email: "a")
            #expect(Words.why(use) != nil)
            #expect(Words.state(use, now: .now) == "Not shown")
        }
        #expect(Words.why(PumpFacts(pump: .medtrum)) == nil)
    }

    @Test func theQuestionNamesWhoseGlucoseItIs() {
        let pump = AccountPump(id: "medtrum:1", follows: "Lucía", shown: "a", shownName: "Ana")
        #expect(Words.PumpQuestion(pump, .yours).title == "Is this your pump?")
        #expect(Words.PumpQuestion(pump, .theirs).title == "Is this Ana's pump?")
        var nameless = pump
        nameless.shownName = nil
        #expect(Words.PumpQuestion(nameless, .theirs).title == "Is this their pump?")
        #expect(Words.PumpQuestion(pump, .yours).text.hasPrefix("This EasyView account follows Lucía."))
    }
}

extension Result where Success == ScanOutcome {
    fileprivate var isDone: Bool { if case .success = self { true } else { false } }
}
