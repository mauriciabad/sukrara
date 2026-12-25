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
@Suite(.serialized, .timeLimit(.minutes(3))) struct SourceDeskTests {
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

        // signed out: nobody's glucose, and what was kept is listed
        let old = told.history
        #expect(await said(desk.signOut(.libreLinkUp)) == .yes)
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
        #expect(asked == [history])
        #expect(told.accounts[.libreLinkUp]?.login == "alex@example.org")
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
        try await Task.sleep(for: .seconds(1))
        #expect(told.history == before)

        try await servers.set(.dexcomShare, "share=on")
        desk.retry(.dexcomShare)
        #expect(await told.until { $0.source.kind == .dexcomShare && !$0.readings.isEmpty })
        #expect(told.history != before && told.source.next == nil)
        #expect(told.accounts.kept.map(\.id) == [before])
        // the account before is still there for a way back
        #expect(told.accounts[.libreLinkUp] != nil)
        await desk.end()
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

    // MARK: Following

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
        #expect(await told.until { $0.link.state == .following && $0.readings.count > 300 })
        #expect(told.link.canWrite && told.name == "Ana" && told.link.me == "Mum")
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
        #expect(await desk.lookUp(invite: invite) == .failure(.following))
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
