// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// Juggluco on this network, from the first look to the last goodbye, against the made-up phones of tools/juggluco-fake.
@Suite(.serialized, .timeLimit(.minutes(15))) struct RunningJugglucoTests {
    private func connect(_ desk: SourceDesk, _ address: String = "", _ secret: String = "") async -> Result<
        SignedIn, SignInTrouble
    > { await desk.signIn(.juggluco(address: address, secret: secret)) }

    private func began() async throws -> (servers: MadeUpServers, desk: SourceDesk, told: Told) {
        let servers = MadeUpServers()
        try await servers.start(.juggluco)
        let (desk, told) = (servers.desk(), Told())
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        return (servers, desk, told)
    }

    private func isYes(_ answer: Answer) -> Bool { if case .success = answer { true } else { false } }

    @Test func foundByItselfReadAndReadAgainAfterARestart() async throws {
        let (servers, desk, told) = try await began()
        // nobody connected it yet
        #expect(!isYes(await desk.choose(.yours, .lanJuggluco)))
        #expect(await connect(desk) == .success(.ready))
        #expect(told.source.kind == nil && told.readings.isEmpty)
        #expect(isYes(await desk.choose(.yours, .lanJuggluco)))
        #expect(await told.until { $0.readings.count > 100 && $0.accounts[.lanJuggluco]?.juggluco?.host != nil })
        #expect(told.source == SourceFacts(person: .yours, kind: .lanJuggluco))
        #expect(told.history == KeptHistory.id(.lanJuggluco, LanPeople.first))
        #expect(told.accounts[.lanJuggluco]?.juggluco?.host == "192.168.1.23")
        #expect(told.accounts[.lanJuggluco]?.state == .works)
        #expect(told.why.state == .live)
        #expect(await told.until { $0.sensor?.renew == .juggluco })

        // Juggluco keeps no log: it is this iPhone's, and comes back whole
        let now = Int64(Date.now.timeIntervalSince1970)
        let carbs = Treatment(k: .carbs, a: 20, t: now - 60, u: now * 1000, o: .phone)
        guard case .success? = await desk.log([carbs]) else { Issue.record("not logged"); return }
        #expect(await told.until { $0.log.entries.map(\.id) == [carbs.id] })
        await desk.end()

        let (again, news) = (servers.desk(), Told())
        again.begin(news)
        #expect(await news.until { !$0.readings.isEmpty && $0.log.entries.map(\.id) == [carbs.id] })
        #expect(news.histories == [told.history])

        // left: nothing is known of it any more, and its readings are listed
        #expect(isYes(await again.signOut(.lanJuggluco)))
        #expect(news.accounts[.lanJuggluco] == nil && news.source.kind == nil)
        #expect(news.accounts.kept.map(\.kind) == [.lanJuggluco])
        await again.end()
    }

    /// Juggluco has no log, so this iPhone's is all there is: whatever goes from it is told as deleted, for the followers and the uploads,
    /// and for a pen's dose, which is in the hub's own log until then.
    @Test func whatIsDeletedIsToldAsDeleted() async throws {
        let (_, desk, told) = try await began()
        #expect(await connect(desk) == .success(.ready))
        #expect(isYes(await desk.choose(.yours, .lanJuggluco)))
        #expect(await told.until { !$0.readings.isEmpty })
        let now = Int64(Date.now.timeIntervalSince1970)
        var typed = Treatment(id: "typed", k: .rapid, a: 8, t: now - 60, u: now * 1000, o: .here)
        var pens = Treatment(id: "pen", k: .rapid, a: 6, t: now - 90, u: now * 1000, o: .here, pen: "P")
        guard case .success? = await desk.log([typed]) else { Issue.record("not logged"); return }
        #expect(await told.until { $0.log.entries == [typed] })
        (typed.del, typed.u, pens.del, pens.u) = (true, typed.u + 1, true, pens.u + 1)
        guard case .success? = await desk.log([typed]), case .success? = await desk.log([pens]) else {
            Issue.record("not deleted")
            return
        }
        #expect(await told.until { $0.log.entries == [pens, typed] })
        await desk.end()
    }

    @Test func itsSecretIsAskedForAndKept() async throws {
        let (servers, desk, told) = try await began()
        try await servers.set(.juggluco, "secret=pancake")
        #expect(await connect(desk) == .failure(.juggluco(.secret)))
        #expect(await connect(desk, "", "waffle") == .failure(.juggluco(.secret)))
        // one that isn't right never takes the place of anything
        #expect(try servers.secrets.read(account: MacSettings.jugglucoSecretAccount) == nil)
        #expect(told.accounts[.lanJuggluco] == nil)
        #expect(await connect(desk, " 192.168.1.23 ", "pancake") == .success(.ready))
        #expect(try servers.secrets.read(account: MacSettings.jugglucoSecretAccount) == Data("pancake".utf8))
        #expect(isYes(await desk.choose(.theirs, .lanJuggluco)))
        #expect(await told.until { !$0.readings.isEmpty })
        #expect(told.accounts[.lanJuggluco]?.login == "192.168.1.23")
        // typed no more: the one that is kept
        #expect(await connect(desk) == .success(.ready))

        try await servers.set(.juggluco, "secret=crepe")
        desk.retry(.lanJuggluco)
        #expect(await told.until { $0.accounts[.lanJuggluco]?.state == .trouble(.juggluco(.secret)) })
        // only the person can end that: home says it though the last reading is new
        #expect(await told.until { $0.why.state == .account(.juggluco(.secret)) })
        await desk.end()
    }

    /// The person leaves home, and comes back.
    @Test func goneItIsSaidOnlyOnceReadingsAreMissing() async throws {
        let (servers, desk, told) = try await began()
        _ = await connect(desk)
        _ = await desk.choose(.yours, .lanJuggluco)
        #expect(await told.until { !$0.readings.isEmpty && $0.accounts[.lanJuggluco]?.state == .works })
        try await servers.set(.juggluco, "silent=1")
        #expect(await told.until { $0.accounts[.lanJuggluco]?.state == .trouble(.juggluco(.notHere)) })
        #expect(told.why.state == .live)
        #expect(
            Account.State.trouble(.juggluco(.notHere)).why(since: told.newest, at: .now.addingTimeInterval(20 * 60))
                .state
                == .account(.juggluco(.notHere)))
        #expect(await connect(desk, "192.168.1.23") == .failure(.juggluco(.notHere)))
        try await servers.set(.juggluco, "silent=0")
        desk.retry(.lanJuggluco)
        #expect(await told.until { $0.accounts[.lanJuggluco]?.state == .works })
        await desk.end()
    }

    /// Two people's Juggluco: the readings of one never go on with the other's.
    @Test func anotherPersonsIsReadOnlyOnceItIsSaidWhoseItIs() async throws {
        let (servers, desk, told) = try await began()
        _ = await connect(desk, "192.168.1.23")
        _ = await desk.choose(.theirs, .lanJuggluco)
        #expect(await told.until { !$0.readings.isEmpty })
        let ana = told.history
        try await servers.set(.juggluco, "swap=1")
        desk.retry(.lanJuggluco)
        let asked = AccountTrouble.juggluco(.another("192.168.1.23"))
        #expect(await told.until { $0.accounts[.lanJuggluco]?.state == .trouble(asked) })
        #expect(await told.until { $0.why.state == .account(asked) })
        #expect(told.history == ana && told.histories == [nil, ana])
        await desk.tellJuggluco(.answer(.someoneElse, host: "192.168.1.23"))
        #expect(await told.until { $0.history != ana && !$0.readings.isEmpty })
        #expect(await told.until { $0.accounts.kept.map(\.id) == [ana] })
        await desk.end()
    }

    @Test func onlyAHomeNetworkAndOnlyWhenIOSLetsIt() async throws {
        let servers = MadeUpServers()
        var places = try #require(
            SourcePlaces.fake(host: "127.0.0.1", home: servers.home, secrets: servers.secrets, juggluco: 1))
        let lan = FakeLanHTTP(answer: { _, _ in nil }, unanswered: JugglucoError.localNetworkDenied)
        places.lan = lan
        let (desk, told) = (SourceDesk(places: places, sensor: nil), Told())
        desk.begin(told)
        _ = await told.until { !$0.histories.isEmpty }
        for typed in ["8.8.8.8", "juggluco.local", "http://192.168.1.23", "192.168.1.23:99999"] {
            #expect(await connect(desk, typed) == .failure(.juggluco(.notHomeAddress)))
        }
        #expect(lan.requests.isEmpty)
        #expect(await connect(desk) == .failure(.juggluco(.networkRefused)))
        #expect(await connect(desk, "192.168.1.23") == .failure(.juggluco(.networkRefused)))
        await desk.end()
    }

    /// iOS put the app to sleep with the stream open: on waking nothing says that it still answers.
    @Test func afterASleepItsLastAnswerStaysTheOld() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let last = Reading(t: now.addingTimeInterval(-60), mgdl: 100)
        var snapshot = LanSnapshot(state: .connected("192.168.1.23"), readings: [last], monitoring: true)
        snapshot.person = LanPeople.first
        snapshot.lastAnswer = now.addingTimeInterval(-30)
        #expect(snapshot.health(at: now) == .works)
        #expect(snapshot.heard(at: now)?.answered == snapshot.lastAnswer)
        let later = now.addingTimeInterval(3 * 3600)
        #expect(snapshot.health(at: later) == .connecting)
        #expect(snapshot.heard(at: later)?.answered == snapshot.lastAnswer)
        // it answers and its sensor is silent
        snapshot.lastAnswer = later
        #expect(snapshot.health(at: later) == .trouble(.silent(never: false)))
        #expect(LanSnapshot.off.heard(at: now) == nil)
    }
}
