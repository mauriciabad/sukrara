// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// The sources whole, from the sign-in to the last goodbye, against the made-up servers in tools/.
@Suite(.serialized, .timeLimit(.minutes(15))) struct SourceDeskTests {
    private func treatment(_ grams: Double) -> Treatment {
        let now = Int64(Date.now.timeIntervalSince1970)
        return Treatment(k: .carbs, a: grams, t: now - 60, u: now * 1000, o: .phone)
    }

    private enum Said: Equatable { case yes, no(Refusal), notItsLog }

    /// `Answer` can't be compared.
    private func said(_ answer: Answer?) -> Said {
        switch answer {
        case .success: .yes
        case .failure(let why): .no(why)
        case nil: .notItsLog
        }
    }

    private func signIn(_ desk: SourceDesk, _ password: String = "right") async -> Result<SignedIn, SignInTrouble> {
        await desk.signIn(.libreLinkUp(email: "alex@example.org", password: password))
    }

    // MARK: A first start

    /// The Keychain outlives a deleted app: whoever has it next shares with none of the followers of before, and sends nothing to the
    /// LibreView account of before.
    @Test func aDeletedAppsFollowersAreForgotten() async throws {
        let servers = MadeUpServers()
        let all = LiveShare.accounts + LiveLibreView.accounts + [MacSettings.dexcomShareSecretAccount]
        for account in all { try servers.secrets.write(Data("kept".utf8), account: account) }
        let (desk, told) = (servers.desk(sensor: HandSensor()), Told())
        desk.begin(told)
        #expect(await told.until { !$0.histories.isEmpty })
        for account in all { #expect(try servers.secrets.read(account: account) == nil) }
        // chosen since then: the next start is no first one
        #expect(await said(desk.choose(.yours, .sensor)) == .yes)
        await desk.end()
        for account in all { try servers.secrets.write(Data("kept".utf8), account: account) }
        let (again, news) = (servers.desk(sensor: HandSensor()), Told())
        again.begin(news)
        #expect(await news.until { !$0.histories.isEmpty })
        for account in all { #expect(try servers.secrets.read(account: account) != nil) }
        await again.end()
    }

    /// The source that is read now: nobody but the desk may hold it.
    private func inUse(_ desk: SourceDesk) -> AnyObject? {
        func part(_ of: Any, _ name: String) -> Any? {
            guard let value = Mirror(reflecting: of).children.first(where: { $0.label == name })?.value else {
                return nil
            }
            let mirror = Mirror(reflecting: value)
            return mirror.displayStyle == .optional ? mirror.children.first?.value : value
        }
        return part(desk, "current").flatMap { part($0, "source") }.map { $0 as AnyObject }
    }

    // MARK: LibreLinkUp

    @Test func libreLinkUpFromAWrongPasswordToSignedOut() async throws {
        let servers = MadeUpServers()
        try await servers.start(.libreLinkUp)
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        #expect(await told.until { $0.history == nil && !$0.histories.isEmpty })
        #expect(told.source == SourceFacts())
        #expect(await said(desk.choose(.yours, .libreLinkUp)) == .no(.notAllowed))

        #expect(await signIn(desk, "wrong") == .failure(.refused(again: false)))
        #expect(told.accounts[.libreLinkUp] == nil)
        #expect(told.source.kind == nil)

        #expect(await signIn(desk) == .success(.ready))
        #expect(await said(desk.choose(.yours, .libreLinkUp)) == .yes)
        #expect(await told.until { !$0.readings.isEmpty })
        #expect(told.source == SourceFacts(person: .yours, kind: .libreLinkUp))
        #expect(told.readings.count > 100)
        #expect(Date.now.timeIntervalSince(told.newest!) < 180)
        #expect(told.sensor?.renew == .libreApp)
        #expect(told.why.state == .live)
        #expect(told.accounts[.libreLinkUp]?.login == "alex@example.org")

        // the log is this person's, and comes back whole
        let entry = treatment(20)
        #expect(await said(desk.log([entry])) == .yes)
        #expect(await told.until { $0.log.entries.map(\.id) == [entry.id] })
        #expect(told.log.entries.first?.o == .here)
        // and says what was deleted: followers have it too
        var gone = entry
        (gone.del, gone.u) = (true, entry.u + 1000)
        #expect(await said(desk.log([gone])) == .yes)
        #expect(await told.until { $0.log.entries.map(\.id) == [entry.id] && $0.log.entries.allSatisfy(\.del) })

        // signed out: nobody's glucose, nothing goes on reading, and what was kept is listed
        let old = told.history
        weak let read = inUse(desk)
        #expect(read != nil)
        #expect(await said(desk.signOut(.libreLinkUp)) == .yes)
        #expect(await told.until { _ in read == nil })
        #expect(told.source == SourceFacts())
        #expect(told.history == nil && told.histories == [nil, old, nil])
        #expect(told.accounts[.libreLinkUp] == nil)
        #expect(told.accounts.kept.map(\.id) == [old])
        #expect(try servers.secrets.read(account: MacSettings.libreLinkUpSecretAccount) == nil)

        await desk.delete(told.accounts.kept[0])
        #expect(told.accounts.kept.isEmpty)
        await desk.end()
    }

    @Test func anotherPersonOfTheAccountGetsNothingOfTheOneBefore() async throws {
        let servers = MadeUpServers()
        try await servers.start(.libreLinkUp)
        try await servers.set(.libreLinkUp, "people=several")
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        guard case .success(.choose(let people)) = await signIn(desk) else {
            Issue.record("two people share: whose is asked")
            return
        }
        #expect(people.compactMap(\.name).map { $0.split(separator: " ").first } == ["Ana", "Leo"])
        #expect(await said(desk.read(people[0], from: .libreLinkUp)) == .yes)
        #expect(await said(desk.choose(.theirs, .libreLinkUp)) == .yes)
        #expect(await told.until { !$0.readings.isEmpty && $0.name?.hasPrefix("Ana") == true })
        let entry = treatment(33)
        #expect(await said(desk.log([entry])) == .yes)
        #expect(await told.until { $0.log.entries.count == 1 })
        let ana = told.history

        #expect(await said(desk.read(people[1], from: .libreLinkUp)) == .yes)
        #expect(await said(desk.choose(.theirs, .libreLinkUp)) == .yes)
        #expect(await told.until { $0.name?.hasPrefix("Leo") == true && !$0.readings.isEmpty })
        #expect(told.firstName == "Leo", "\(told.name ?? "-") \(told.firstName ?? "-")")
        #expect(told.history != ana)
        #expect(told.log.entries.isEmpty)

        // and back: hers is as she left it
        #expect(await said(desk.read(people[0], from: .libreLinkUp)) == .yes)
        #expect(await said(desk.choose(.theirs, .libreLinkUp)) == .yes)
        #expect(await told.until { $0.history == ana && $0.log.entries.map(\.id) == [entry.id] })
        await desk.end()
    }

    @Test func aRestartGoesOnWithoutSigningInAndBringsOnlyTheGap() async throws {
        let servers = MadeUpServers()
        try await servers.start(.libreLinkUp)
        var told = Told()
        var desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await signIn(desk)
        _ = await desk.choose(.yours, .libreLinkUp)
        _ = await told.until { !$0.readings.isEmpty }
        let history = told.history
        await desk.end()

        told = Told()
        desk = servers.desk()
        var asked: [String] = []
        desk.begin(told) {
            asked.append($0)
            return nil
        }
        #expect(await told.until { !$0.readings.isEmpty })
        #expect(told.source.kind == .libreLinkUp && told.histories == [history])
        // beside it only what is left of this iPhone's own sensors, for the list of what is kept
        #expect(asked.filter { $0 != "sensor-own" } == [history])
        #expect(told.accounts[.libreLinkUp]?.login == "alex@example.org")
        await desk.end()
    }

    /// iOS gives a sleeping app some seconds now and then: each source brings what is new within them.
    @Test(arguments: [PhoneModel.SourceKind.libreLinkUp, .dexcomShare, .nightscout])
    func oneWakeInTheBackgroundBringsWhatIsNew(_ kind: PhoneModel.SourceKind) async throws {
        let servers = MadeUpServers()
        let server: MadeUpServers.Server =
            switch kind {
            case .dexcomShare: .dexcomShare
            case .nightscout: .nightscout
            default: .libreLinkUp
            }
        try await servers.start(server)
        try await servers.set(server, "lag=1500")
        let told = Told()
        let clock = LaterClock()
        let desk = servers.desk(clock: clock)
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        let login: SourceLogin =
            switch kind {
            case .dexcomShare: .dexcomShare(region: .ous, name: "alex", password: "right")
            case .nightscout: .nightscout(address: "http://127.0.0.1:\(servers.port(.nightscout))", token: "")
            default: .libreLinkUp(email: "alex@example.org", password: "right")
            }
        _ = await desk.signIn(login)
        _ = await desk.choose(.yours, kind)
        _ = await told.until { !$0.readings.isEmpty }
        #expect(Date.now.timeIntervalSince(told.newest!) > 1400)

        await desk.rest()
        try await servers.set(server, "lag=20")
        clock.by = 1200
        let began = ContinuousClock.now
        await desk.refresh(within: 20)
        #expect(ContinuousClock.now - began < .seconds(15))
        #expect(Date.now.timeIntervalSince(told.newest!) < 400)
        await desk.end()
    }

    @Test func newTermsAndNobodySharingAreSaidAndTriedAgainWithoutThePassword() async throws {
        let servers = MadeUpServers()
        try await servers.start(.libreLinkUp)
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        try await servers.set(.libreLinkUp, "login=terms")
        #expect(await signIn(desk) == .failure(.terms))
        try await servers.set(.libreLinkUp, "login=ok&people=none")
        #expect(await signIn(desk) == .failure(.nobodyShares))
        try await servers.set(.libreLinkUp, "people=yours")
        #expect(await desk.signInAgain(.libreLinkUp) == .success(.ready))
        #expect(await said(desk.choose(.yours, .libreLinkUp)) == .yes)
        #expect(await told.until { !$0.readings.isEmpty })

        // no answer now: home stays quiet while the last reading is new, the account says it at once
        try await servers.set(.libreLinkUp, "calls=down")
        desk.retry(.libreLinkUp)
        #expect(await told.until { $0.accounts[.libreLinkUp]?.state == .trouble(.unreachable) })
        #expect(told.why.state == .live)
        // and back again by itself once it answers
        try await servers.set(.libreLinkUp, "calls=ok")
        desk.retry(.libreLinkUp)
        #expect(await told.until { $0.accounts[.libreLinkUp]?.state == .works })
        // what only the person can end is said on home too
        try await servers.set(.libreLinkUp, "calls=terms")
        desk.retry(.libreLinkUp)
        #expect(await told.until { $0.why.state == .account(.terms) })
        await desk.end()
    }

    // MARK: Dexcom Share

    @Test func dexcomShareFromAWrongPasswordToSignedOut() async throws {
        let servers = MadeUpServers()
        try await servers.start(.dexcomShare)
        try await servers.set(.dexcomShare, "lockafter=3")
        var told = Told()
        var desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        func signIn(_ region: DexcomShare.Region = .ous, _ password: String = "right") async -> Result<
            SignedIn, SignInTrouble
        > {
            await desk.signIn(.dexcomShare(region: region, name: "alex", password: password))
        }

        // Dexcom says the same for a wrong password and another country; the next wrong one may lock the account
        guard case .failure(.refused) = await signIn(.ous, "wrong"), case .failure(.refused) = await signIn(.us) else {
            Issue.record("a wrong password or country signs nobody in")
            return
        }
        _ = await signIn(.ous, "wrong")
        guard case .failure(.locked(let until)) = await signIn() else {
            Issue.record("the account is locked, the right password too")
            return
        }
        #expect(until > .now)
        #expect(told.accounts[.dexcomShare] == nil && told.source.kind == nil)

        try await servers.set(.dexcomShare, "login=ok")
        // the wait for the lock is Dexcom's, kept by the shared source as well
        await desk.end()
        try? FileManager.default.removeItem(at: servers.home)
        (told, desk) = (Told(), servers.desk())
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        #expect(await signIn() == .success(.ready))
        #expect(await said(desk.choose(.yours, .dexcomShare)) == .yes)
        #expect(await told.until { $0.readings.count > 200 && $0.why.state == .live })
        #expect(Date.now.timeIntervalSince(told.newest!) < 400)
        #expect(told.source == SourceFacts(person: .yours, kind: .dexcomShare))

        // opened again: nobody signs in
        let history = told.history
        await desk.end()
        (told, desk) = (Told(), servers.desk())
        desk.begin(told)
        #expect(await told.until { !$0.readings.isEmpty && $0.accounts[.dexcomShare]?.state == .works })
        #expect(told.histories == [history] && told.accounts[.dexcomShare]?.login == "alex")

        #expect(await said(desk.signOut(.dexcomShare)) == .yes)
        #expect(told.source == SourceFacts() && told.history == nil && told.accounts[.dexcomShare] == nil)
        #expect(told.accounts.kept.map(\.id) == [history])
        #expect(try servers.secrets.read(account: MacSettings.dexcomShareSecretAccount) == nil)
        await desk.end()
    }

    @Test func dexcomShareSilentAndBack() async throws {
        let servers = MadeUpServers()
        try await servers.start(.dexcomShare)
        // the Dexcom app stopped sending 40 minutes ago
        try await servers.set(.dexcomShare, "lag=2400")
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await desk.signIn(.dexcomShare(region: .ous, name: "alex", password: "right"))
        _ = await desk.choose(.yours, .dexcomShare)
        #expect(await told.until { $0.why.state == .account(.silent(never: false)) })
        #expect(told.accounts[.dexcomShare]?.state == .trouble(.silent(never: false)))

        try await servers.set(.dexcomShare, "lag=30")
        desk.retry(.dexcomShare)
        #expect(await told.until { $0.why.state == .live && $0.accounts[.dexcomShare]?.state == .works })
        // the 40 minutes too
        #expect(told.readings.keys.filter { Date.now.timeIntervalSince($0) < 2400 }.count >= 7)
        await desk.end()
    }

    // MARK: Nightscout

    @Test func nightscoutFromAWrongAddressToAnotherSite() async throws {
        let servers = MadeUpServers()
        try await servers.start(.nightscout)
        let site = "http://127.0.0.1:\(servers.port(.nightscout))"
        var told = Told()
        var desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        func signIn(_ address: String, _ token: String = "") async -> Result<SignedIn, SignInTrouble> {
            await desk.signIn(.nightscout(address: address, token: token))
        }
        #expect(await signIn("") == .failure(.notAnAddress))
        #expect(await signIn("http://ns.example.org", "sukrara-0123456789abcdef") == .failure(.notSecure))
        #expect(await signIn(site, "nobody-0123456789abcdef") == .failure(.refused(again: false)))
        #expect(await signIn(site, "not the secret") == .failure(.refused(again: false)))
        try await servers.set(.nightscout, "open=0")
        #expect(await signIn(site) == .failure(.refused(again: false)))
        try await servers.set(.nightscout, "open=1&read=notfound")
        #expect(await signIn(site) == .failure(.notNightscout))
        try await servers.set(.nightscout, "read=ok")
        #expect(told.accounts[.nightscout] == nil && told.source.kind == nil)

        // the glucose, the log, the pump and the sensor
        #expect(await signIn(site, "sukrara-0123456789abcdef") == .success(.ready))
        #expect(await said(desk.choose(.yours, .nightscout)) == .yes)
        #expect(
            await told.until { $0.readings.count > 200 && $0.pump?.status?.iob != nil && $0.log.entries.count == 2 })
        #expect(told.why.state == .live && told.sensor?.renew == .itsApp)
        #expect(Set(told.log.entries.map(\.k)) == [.rapid, .carbs])
        // what the site has is changed there
        #expect(Set(told.log.locks.values) == [.nightscout])

        // a treatment from here goes up, and away again
        var entry = treatment(20)
        #expect(await said(desk.log([entry])) == .yes)
        #expect(await told.until { $0.log.entries.contains { $0.id == entry.id } && $0.log.locks[entry.id] == nil })
        func sent() async throws -> [Double] {
            for _ in 0..<100 {
                let log = try await servers.set(.nightscout, "")["log"] as? [[String: Any]] ?? []
                let grams = log.compactMap { $0["carbs"] as? Double }.sorted()
                if grams.count == (entry.del ? 1 : 2) { return grams }
                try await Task.sleep(for: .milliseconds(100))
            }
            return []
        }
        #expect(try await sent() == [20, 45])
        entry.del = true
        entry.u += 1000
        #expect(await said(desk.log([entry])) == .yes)
        #expect(try await sent() == [45])
        #expect(await told.until { $0.log.entries.filter(\.del).map(\.id) == [entry.id] })

        // not both ways: it stays here, and goes up once they are again
        #expect(told.accounts[.nightscout]?.bothWays == true)
        // Siri says *none* only of the time in which the site's were read
        #expect(await told.until { $0.accounts[.nightscout]?.treatmentsRead != nil })
        #expect(await said(desk.set(nightscoutTreatments: false)) == .yes)
        #expect(await told.until { $0.accounts[.nightscout]?.bothWays == false })
        entry = treatment(30)
        #expect(await said(desk.log([entry])) == .yes)
        #expect(await told.until { $0.log.entries.contains { $0.id == entry.id } })
        try await Task.sleep(for: .seconds(1))
        let there = try #require(try await servers.set(.nightscout, "")["log"] as? [[String: Any]])
        #expect(!there.contains { $0["carbs"] as? Double == 30 })
        #expect(await said(desk.set(nightscoutTreatments: true)) == .yes)
        #expect(try await sent() == [30, 45])
        entry.del = true
        entry.u += 1000
        #expect(await said(desk.log([entry])) == .yes)
        #expect(try await sent() == [45])

        // opened again
        let mine = told.history
        await desk.end()
        (told, desk) = (Told(), servers.desk())
        desk.begin(told)
        #expect(
            await told.until {
                !$0.readings.isEmpty && $0.pump?.status?.iob != nil && $0.log.entries.filter { !$0.del }.count == 2
            })
        #expect(told.histories == [mine])

        // the token is taken away: said, with what helps
        try await servers.set(.nightscout, "read=refused")
        desk.retry(.nightscout)
        #expect(await told.until { $0.accounts[.nightscout]?.state == .trouble(.signedOut) })
        #expect(told.why.state == .account(.signedOut))
        try await servers.set(.nightscout, "read=ok")

        // another person's site: nothing of the one before
        #expect(await signIn("\(site)/other", "reader-0123456789abcdef") == .success(.ready))
        #expect(await said(desk.choose(.theirs, .nightscout)) == .yes)
        #expect(await told.until { $0.history != mine && !$0.readings.isEmpty && $0.log.entries.count == 2 })
        #expect(told.log.entries.first { $0.k == .carbs }?.a == 30)
        // (listed once the one before has let go of its files)
        #expect(await told.until { $0.accounts.kept.map(\.id) == [mine] })

        #expect(await said(desk.signOut(.nightscout)) == .yes)
        #expect(told.source == SourceFacts() && told.history == nil && told.pump?.source == nil)
        #expect(try servers.secrets.read(account: MacSettings.nightscoutSecretAccount) == nil)
        await desk.end()
    }

    // MARK: The change from one source to the next

    @Test func theOneInUseGoesOnUntilTheNewOneGivesGlucose() async throws {
        let servers = MadeUpServers()
        try await servers.start(.libreLinkUp)
        try await servers.start(.dexcomShare)
        try await servers.set(.dexcomShare, "share=off")
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await signIn(desk)
        _ = await desk.choose(.yours, .libreLinkUp)
        _ = await told.until { !$0.readings.isEmpty }
        let before = told.history

        let login = SourceLogin.dexcomShare(region: .ous, name: "alex", password: "right")
        #expect(await desk.signIn(login) == .success(.noGlucose))
        #expect(await said(desk.choose(.yours, .dexcomShare)) == .yes)
        #expect(told.source == SourceFacts(person: .yours, kind: .libreLinkUp, next: .dexcomShare, nextPerson: .yours))
        #expect(told.source.since == nil, "nothing was logged before the first source")
        try await Task.sleep(for: .seconds(1))
        #expect(told.history == before)

        try await servers.set(.dexcomShare, "share=on")
        desk.retry(.dexcomShare)
        #expect(await told.until { $0.source.kind == .dexcomShare && !$0.readings.isEmpty })
        #expect(told.history != before && told.source.next == nil)
        // what was logged before is in the other one's log, and that is still known after a start
        let since = try #require(told.source.since)
        #expect(abs(since.timeIntervalSinceNow) < 60)
        #expect(await said(desk.choose(.theirs, .dexcomShare)) == .yes)
        #expect(told.source.person == .theirs && told.source.since == since, "the same glucose")
        // (listed once the one before has let go of its files)
        #expect(await told.until { $0.accounts.kept.map(\.id) == [before] })
        // the account before is still there for a way back
        #expect(told.accounts[.libreLinkUp] != nil)
        await desk.end()
        let again = Told()
        let next = servers.desk()
        next.begin(again)
        #expect(await again.until { $0.source.kind == .dexcomShare })
        #expect(again.source.since == since)
        await next.end()
    }

    @Test func whenTheNewOneTakesOver() {
        let now = Date.now
        func ago(_ minutes: Double) -> Date { now.addingTimeInterval(-minutes * 60) }
        #expect(!SourceDesk.takesOver(old: ago(1), new: nil, now: now))
        #expect(!SourceDesk.takesOver(old: ago(1), new: ago(60), now: now))
        #expect(SourceDesk.takesOver(old: ago(1), new: ago(5), now: now))
        // nothing is lost: the one in use is silent itself
        #expect(SourceDesk.takesOver(old: ago(30), new: nil, now: now))
        #expect(SourceDesk.takesOver(old: nil, new: nil, now: now))
    }

    /// The site's older days come after its newest reading: the hub hears of them too, in this run or the next.
    @Test func nightscoutsOlderDaysAreTold() async throws {
        let servers = MadeUpServers()
        try await servers.start(.nightscout)
        var told = Told()
        var desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await desk.signIn(
            .nightscout(address: "http://127.0.0.1:\(servers.port(.nightscout))", token: "sukrara-0123456789abcdef"))
        _ = await desk.choose(.yours, .nightscout)
        func reaches(_ days: Double) -> Bool {
            told.readings.keys.min().map { Date.now.timeIntervalSince($0) > days * 86_400 } ?? false
        }
        #expect(await told.until { !$0.readings.isEmpty })
        // it has 14 days
        #expect(await told.until { _ in reaches(13) })
        #expect(told.histories.compactMap(\.self).count == 1)
        // and once all of them are there, home may look at what the site keeps itself
        #expect(await told.until { $0.olderStored > 0 })
        let kept = await desk.stored(of: try #require(told.history))
        #expect(try await kept?.oldest().map { Date.now.timeIntervalSince($0) > 13 * 86_400 } == true)
        #expect(await desk.stored(of: "somebody") == nil)
        let newest = told.newest
        await desk.end()

        // iOS had ended the app before the hub had them
        told = Told()
        desk = servers.desk()
        desk.begin(told, newest: { _ in newest })
        #expect(await told.until { _ in reaches(13) })
        await desk.end()
    }

    // MARK: Following

    /// A link that starts the app comes before anything is read.
    @Test func anOpenedLinkIsFoundAlsoWhenItStartsTheApp() async throws {
        let (servers, invite) = try await shared(["--ask"])
        try await servers.start(.libreLinkUp)
        var told = Told()
        var desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await signIn(desk)
        _ = await desk.choose(.yours, .libreLinkUp)
        _ = await told.until { !$0.readings.isEmpty }
        await desk.end()

        told = Told()
        desk = servers.desk()
        desk.begin(told)
        #expect(await said(desk.open(invite: invite)) == .yes)
        #expect(told.link.opened?.by == "Ana" && told.link.state == .none)
        #expect(told.source.kind == .libreLinkUp && told.source.next == nil)
        // not wanted: nothing is left of it
        await desk.forgetInvite()
        #expect(told.link.opened == nil)
        #expect(await said(desk.open(invite: "https://sukrara.mauri.app/join#x")) == .no(.notAnInvite))

        // left while it is looked up: a task of this actor has begun after one yield, an `async let` maybe not
        let left = Task { await desk.open(invite: invite) }
        await Task.yield()
        await desk.forgetInvite()
        // the relay beside it may have answered already
        #expect([.no(.cancelled), .yes].contains(said(await left.value)))
        #expect(told.link.opened == nil)

        #expect(await said(desk.open(invite: invite)) == .yes)
        #expect(await said(desk.join(try #require(told.link.opened), whose: .theirs, as: "Mum")) == .yes)
        #expect(told.link.opened == nil)
        #expect(await told.until { if case .requested = $0.link.state { true } else { false } })
        #expect(told.source.kind == .libreLinkUp && told.source.next == .sukrara)
        // tapped again: hers is read, and the page says that she was asked already
        #expect(await said(desk.open(invite: invite)) == .yes)
        #expect(
            InviteQuestion.of(try #require(told.link.opened), told.link, told.source) == .asked)
        await desk.end()
    }

    /// Nothing ends before *Follow*. Then the one followed is left, and told so, before the next one is asked.
    @Test func anotherPersonsInviteTakesThePlaceOfTheOneFollowed() async throws {
        let (servers, invite) = try await shared()
        let leo = try await servers.another("Leo")
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await desk.join(try desk.lookUp(invite: invite).get(), whose: .theirs, as: "Mum")
        #expect(await told.until { $0.link.state == .following && !$0.readings.isEmpty })
        let (ana, before, states) = (told.history, told.link.of, told.links)

        // hers again
        #expect(await said(desk.open(invite: invite)) == .yes)
        #expect(InviteQuestion.of(try #require(told.link.opened), told.link, told.source) == .following)
        await desk.forgetInvite()

        #expect(await said(desk.open(invite: leo)) == .yes)
        let his = try #require(told.link.opened)
        #expect(
            InviteQuestion.of(his, told.link, told.source)
                == .instead(of: Followed(whose: .theirs, name: "Ana"), isAsked: false))
        #expect(told.link.state == .following && told.history == ana && told.links == states)
        await desk.forgetInvite()
        #expect(told.link.state == .following && told.link.of == before && told.history == ana)

        told.links = [.following]
        #expect(await said(desk.join(his, whose: .theirs, as: "Mum")) == .yes)
        #expect(await told.until { $0.link.of == his.of && $0.link.state == .following && !$0.readings.isEmpty })
        #expect(told.name == "Leo" && told.source.person == .theirs && told.source.kind == .sukrara)
        #expect(told.history != ana && told.histories.dropFirst() == [ana, nil, told.history])
        // left in between: the hub would alert that Ana stopped sharing
        #expect(Array(told.links.prefix(2)) == [.following, .none])
        #expect(told.accounts.kept.map(\.name) == ["Ana"])
        await desk.end()
    }

    /// A sensor that was chosen and never scanned gives nothing meanwhile: the person asked is the source at once.
    @Test func anInviteTakesThePlaceOfASensorNeverScanned() async throws {
        let (servers, invite) = try await shared(["--ask"])
        let told = Told()
        let desk = servers.desk(sensor: HandSensor())
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        #expect(await said(desk.choose(.yours, .sensor)) == .yes)
        #expect(await said(desk.join(try desk.lookUp(invite: invite).get(), whose: .theirs, as: "")) == .yes)
        #expect(told.source.person == .theirs && told.source.kind == .sukrara && told.source.next == nil)
        await desk.end()
    }

    @Test func anInviteThatCantBeUsedSaysWhy() async throws {
        let (servers, _) = try await shared()
        let desk = servers.desk()
        let told = Told()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        for (kind, why) in [("old", Refusal.expired), ("4", .updateHere), ("2", .updateThere)] {
            let link = try #require(try await servers.set(.wearer, "invite=\(kind)")["invite"] as? String)
            #expect(await said(desk.open(invite: link)) == .no(why), "\(kind)")
        }
        #expect(told.link.opened == nil && told.source == SourceFacts())
        await desk.end()
    }

    private func shared(_ arguments: [String] = []) async throws -> (servers: MadeUpServers, invite: String) {
        let servers = MadeUpServers()
        try await servers.start(.relay)
        try await servers.start(.wearer, ["--relay", "\(servers.port(.relay))"] + arguments)
        let invite = try #require(try await servers.set(.wearer, "")["invite"] as? String)
        return (servers, invite)
    }

    @Test func followingFromTheInviteToTheirNoMore() async throws {
        let (servers, invite) = try await shared(["--ask", "--writes"])
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        #expect(await desk.lookUp(invite: "not an invite") == .failure(.notAnInvite))
        // a message with the link in it, as people paste it
        guard case .success(let found) = await desk.lookUp(invite: "Follow me here: \(invite)") else {
            Issue.record("the invite is there")
            return
        }
        #expect(found.by == "Ana")
        #expect(told.link.state == .none && told.source.kind == nil)

        #expect(await said(desk.join(found, whose: .theirs, as: "Mum")) == .yes)
        #expect(await told.until { if case .requested(.some) = $0.link.state { true } else { false } })
        #expect(told.source == SourceFacts(person: .theirs, kind: .sukrara))
        // not allowed yet: it is nobody's glucose
        #expect(told.history == nil && told.readings.isEmpty)

        try await servers.set(.wearer, "answer=allow")
        // the readings, their name and what they allow come one after another
        #expect(
            await told.until {
                $0.link.state == .following && $0.readings.count > 300 && $0.link.canWrite && $0.name == "Ana"
            })
        #expect(told.link.me == "Mum")
        #expect(await told.until { $0.log.entries.count == 1 })
        // theirs can't be changed here, one's own can
        #expect(told.log.locks.values.map(\.self) == [.others])
        let entry = treatment(12)
        #expect(await said(desk.log([entry])) == .yes)
        #expect(await told.until { $0.log.entries.count == 2 && $0.log.locks[entry.id] == nil })

        try await servers.set(.wearer, "alert=low")
        #expect(await told.until { $0.alerts.contains { $0.kind == "low" } })

        try await servers.set(.wearer, "answer=revoke")
        #expect(await told.until { $0.link.state == .revoked })
        #expect(await said(desk.stopFollowing()) == .yes)
        #expect(told.source == SourceFacts() && told.history == nil && told.link.state == .none)
        await desk.end()
    }

    @Test func aRequestCanBeTakenBackAndOneRefusedIsForgotten() async throws {
        let (servers, invite) = try await shared(["--ask"])
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        let found = try await desk.lookUp(invite: invite).get()
        #expect(await said(desk.join(found, whose: .theirs, as: "")) == .yes)
        #expect(told.source == SourceFacts(person: .theirs, kind: .sukrara))
        #expect(await said(desk.stopFollowing()) == .yes)
        #expect(told.source == SourceFacts() && told.link.state == .none)

        #expect(await said(desk.join(try desk.lookUp(invite: invite).get(), whose: .theirs, as: "")) == .yes)
        #expect(await told.until { if case .requested = $0.link.state { true } else { false } })
        // it reaches them in a moment
        var asked = 0
        for _ in 0..<100 where asked == 0 {
            asked = (try await servers.set(.wearer, "")["followers"] as? [String: Any])?.count ?? 0
            try await Task.sleep(for: .milliseconds(50))
        }
        try await servers.set(.wearer, "answer=deny")
        #expect(await told.until { $0.link.state == .declined })
        #expect(await said(desk.stopFollowing()) == .yes)
        #expect(told.link.state == .none)
        await desk.end()
    }

    @Test func followingGoesOnAfterARestartAndASleep() async throws {
        let (servers, invite) = try await shared()
        var told = Told()
        var desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await desk.join(try desk.lookUp(invite: invite).get(), whose: .theirs, as: "Mum")
        #expect(await told.until { $0.link.state == .following && !$0.readings.isEmpty })
        let history = told.history
        await desk.end()

        told = Told()
        desk = servers.desk()
        desk.begin(told)
        #expect(await told.until { $0.link.state == .following && !$0.readings.isEmpty })
        #expect(told.histories == [history] && told.source.kind == .sukrara)

        // asleep, its relays let go of; what came meanwhile is there after the wake
        await desk.rest()
        try await servers.set(.wearer, "value=61")
        #expect(!told.readings.values.contains(61))
        await desk.refresh(within: 10)
        #expect(await told.until { _ in told.link.path == .internet })
        try await servers.set(.wearer, "value=62")
        #expect(await told.until { $0.readings.values.contains(62) })
        await desk.end()
    }

    /// Their phone had no internet for two hours and this iPhone slept: a short wake in the background brings all of it.
    @Test func whatWasMissedAsleepIsFilledInByOneWake() async throws {
        let (servers, invite) = try await shared(["--ask"])
        try await servers.set(.wearer, "stopped=120")
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await desk.join(try desk.lookUp(invite: invite).get(), whose: .theirs, as: "Mum")
        for _ in 0..<100 {
            if !((try await servers.set(.wearer, "")["followers"] as? [String: Any]) ?? [:]).isEmpty { break }
            try await Task.sleep(for: .milliseconds(50))
        }
        try await servers.set(.wearer, "answer=allow")
        #expect(await told.until { $0.readings.count > 100 })
        #expect(Date.now.timeIntervalSince(told.newest!) > 7000)

        await desk.rest()
        // of two versions of an hour made in one second a relay keeps either (NIP-01): the made-up phone sends the next one later
        try await Task.sleep(for: .milliseconds(1100))
        try await servers.set(.wearer, "stopped=0")
        try await Task.sleep(for: .seconds(1))
        #expect(Date.now.timeIntervalSince(told.newest!) > 7000)
        await desk.refresh(within: 20)
        // all of it is there when iOS stops the app again
        let missed = told.readings.keys.filter { Date.now.timeIntervalSince($0) < 7200 }.sorted()
        #expect(missed.count >= 118)
        #expect(zip(missed, missed.dropFirst()).allSatisfy { $1.timeIntervalSince($0) <= 120 })
        #expect(told.why.state == .live)
        await desk.end()
    }

    /// The glucose of LibreLinkUp goes on while they haven't answered; following ends when another source takes over.
    @Test func aRequestWaitsBesideTheSourceInUse() async throws {
        let (servers, invite) = try await shared(["--ask"])
        try await servers.start(.libreLinkUp)
        let told = Told()
        let desk = servers.desk()
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        _ = await signIn(desk)
        _ = await desk.choose(.yours, .libreLinkUp)
        _ = await told.until { !$0.readings.isEmpty }
        let mine = told.history
        _ = await desk.join(try desk.lookUp(invite: invite).get(), whose: .theirs, as: "Mum")
        #expect(await told.until { if case .requested = $0.link.state { true } else { false } })
        #expect(told.source.kind == .libreLinkUp && told.source.next == .sukrara && told.history == mine)

        for _ in 0..<100 {
            if !((try await servers.set(.wearer, "")["followers"] as? [String: Any]) ?? [:]).isEmpty { break }
            try await Task.sleep(for: .milliseconds(50))
        }
        try await servers.set(.wearer, "answer=allow")
        #expect(await told.until { $0.source.kind == .sukrara && !$0.readings.isEmpty })
        #expect(told.source.person == .theirs && told.name == "Ana" && told.history != mine)

        // and the other way: LibreLinkUp answers at once, so she is told that this iPhone left
        #expect(await said(desk.choose(.yours, .libreLinkUp)) == .yes)
        #expect(await told.until { $0.source.kind == .libreLinkUp && $0.link.state == .none && !$0.readings.isEmpty })
        #expect(told.history == mine && told.name != "Ana")
        await desk.end()
    }
}

/// This Mac's clock, some time later.
nonisolated private final class LaterClock: TimeSource, @unchecked Sendable {
    var by: TimeInterval = 0
    var now: Date { .now + by }
}
