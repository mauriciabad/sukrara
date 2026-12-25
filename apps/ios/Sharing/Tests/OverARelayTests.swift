// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneSharing

// Android's owner engine, compiled for Apple and called through the app's Swift, shares over tools/relay with the Mac's
// follower: made-up people, keys made here, nothing leaves this Mac.

@Suite(.serialized, .timeLimit(.minutes(3)))
struct OverARelayTests {
    @Test func aWholeLifeOfSharing() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Phone(relay)
        let glucose = Glucose()

        // nothing yet: no identity, and none is made without a name
        phone.sharing.history("mine", from: "sensor")
        phone.sharing.readings(glucose.first(20), from: "libre3", of: "mine", whole: true)
        try await until("never shared") { phone.facts.state == .never }
        #expect(await phone.sharing.invite(label: "Berta", canAdd: true).failure == .notAllowed)
        _ = await phone.sharing.set(name: "Ana")

        // invite, ask, compare the code, allow
        let link = try await phone.sharing.invite(label: "Berta", canAdd: true).get()
        #expect(phone.facts.state == .sharing && phone.facts.invites == [link.invite])
        try await until("connected") { phone.facts.reach == .connected }
        let berta = FollowerPhone("Berta", relay)
        await berta.runtime.start()
        try await berta.follow(link.url)
        try await until("a request") { phone.facts.requests.count == 1 }
        let request = phone.facts.requests[0]
        #expect(request.name == "Berta" && request.label == "Berta" && request.canAdd && !request.needsCode)
        guard case .requested(let code, let wearer, _) = await berta.runtime.currentLink else {
            Issue.record("not asked: \(await berta.runtime.currentLink)")
            return
        }
        #expect(code == request.code && wearer == "Ana")
        #expect(await phone.sharing.allow(request.id, canAdd: true, code: nil).isDone)
        #expect(phone.facts.followers.map(\.name) == ["Berta"] && phone.facts.requests.isEmpty)
        try await until("following") { await berta.runtime.currentLink == .following(wearer: "Ana", canWrite: true) }

        // the last day came with it, then a reading a minute
        try await until("the first 20") { await berta.values(since: glucose.start) == glucose.values(20) }
        for n in 21...24 {
            phone.sharing.readings(glucose.one(n), from: "libre3", of: "mine")
            try await until("reading \(n)") { await berta.values(since: glucose.start) == glucose.values(n) }
        }

        // a dose, an alert
        let dose = treatment("11111111-1111-4111-8111-111111111111", 4)
        await phone.log.put(SharedEntry(treatment: dose), in: "mine")
        phone.sharing.stored(SharedEntry(treatment: dose), in: "mine")
        try await until("the dose") { berta.now?.treatments.map(\.id) == [dose.id] }
        phone.sharing.alert(json: glucose.alert(), of: "mine")
        try await until("the alert") { berta.alerts.map(\.kind) == ["low"] }

        // Berta adds carbs: Swift's log keeps them, with who wrote them
        let carbs = treatment("22222222-2222-4222-8222-222222222222", 20, .carbs, by: .follower)
        #expect(await berta.runtime.send(carbs) != .notAllowed)
        try await until("the carbs") { await phone.log.entries(in: "mine").contains { $0.treatment.id == carbs.id } }
        let kept = await phone.log.entries(in: "mine").first { $0.treatment.id == carbs.id }
        #expect(kept?.author != nil && kept?.creator == kept?.author && kept?.treatment.a == 20)

        // somebody else is denied
        let second = try await phone.sharing.invite(label: "", canAdd: false).get()
        let carles = FollowerPhone("Carles", relay)
        await carles.runtime.start()
        try await carles.follow(second.url)
        try await until("a second request") { phone.facts.requests.count == 1 }
        #expect(await phone.sharing.deny(phone.facts.requests[0].id).isDone)
        try await until("declined") { await carles.runtime.currentLink == .declined }
        #expect(await carles.values(since: glucose.start).isEmpty)
        await carles.runtime.stop()

        // iOS ends the app; a new one goes on with the same followers, and sends what came meanwhile
        await phone.sharing.close()
        phone.open()
        #expect(phone.facts.state == .starting)
        phone.sharing.history("mine", from: "sensor")
        phone.sharing.readings(glucose.first(26), from: "libre3", of: "mine", whole: true)
        try await until("the same followers") { phone.facts.followers.map(\.name) == ["Berta"] }
        try await until("what came meanwhile") { await berta.values(since: glucose.start) == glucose.values(26) }

        // off: nothing leaves; on: what was missed comes
        _ = await phone.sharing.set(on: false)
        try await until("off") { phone.facts.reach == .off }
        #expect(await phone.sharing.invite(label: "", canAdd: false).failure == .offline)
        phone.sharing.readings(glucose.one(27), from: "libre3", of: "mine")
        try await Task.sleep(for: .seconds(1))
        #expect(await berta.values(since: glucose.start) == glucose.values(26))
        _ = await phone.sharing.set(on: true)
        try await until("on again") { await berta.values(since: glucose.start) == glucose.values(27) }

        // removed: it is told, and what comes after is not for it
        #expect(await phone.sharing.remove(phone.facts.followers[0].id).isDone)
        #expect(phone.facts.followers.isEmpty)
        phone.sharing.readings(glucose.one(28), from: "libre3", of: "mine")
        try await until("revoked") { await berta.runtime.currentLink == .revoked }
        try await Task.sleep(for: .seconds(1))
        #expect(await !berta.values(since: glucose.start).contains(glucose.values(28).last!))
        await berta.runtime.stop()
        await phone.sharing.close()
    }

    /// #402: the glucose here was somebody else's before, then it is one's own: not a dose, reading or alert of theirs goes out,
    /// whatever comes late.
    @Test func anotherPersonsDosesNeverGoOut() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Phone(relay)
        let before = Glucose(from: 200)
        let mine = Glucose(from: 90)
        await phone.log.put(SharedEntry(treatment: treatment("aaaaaaaa-1111-4111-8111-111111111111", 9)), in: "before")
        await phone.log.put(SharedEntry(treatment: treatment("bbbbbbbb-1111-4111-8111-111111111111", 2)), in: "mine")
        _ = await phone.sharing.set(name: "Ana")

        // first shared as this phone's own, with a follower
        phone.sharing.history("before", from: "sensor")
        phone.sharing.readings(before.first(5), from: "libre3", of: "before", whole: true)
        let berta = FollowerPhone("Berta", relay)
        await berta.runtime.start()
        try await berta.follow(try await phone.sharing.invite(label: "", canAdd: false).get().url)
        try await until("a request") { phone.facts.requests.count == 1 }
        #expect(await phone.sharing.allow(phone.facts.requests[0].id, canAdd: false, code: nil).isDone)
        try await until("the one before") { berta.now?.treatments.map(\.a) == [9] }

        // someone else's glucose: nothing is shared, and nobody is lost
        phone.sharing.history(nil, from: "sukrara")
        try await until("not yours") { phone.facts.state == .notYours }
        #expect(await phone.sharing.invite(label: "", canAdd: false).failure == .notAllowed)

        // now one's own, and the late words of the one before
        phone.sharing.history("mine", from: "sensor")
        let late = treatment("cccccccc-1111-4111-8111-111111111111", 8)
        phone.sharing.stored(SharedEntry(treatment: late), in: "before")
        phone.sharing.readings(before.one(6), from: "libre3", of: "before")
        phone.sharing.alert(json: before.alert(), of: "before")
        phone.sharing.readings(mine.first(5), from: "libre3", of: "mine", whole: true)
        try await until("sharing again") { phone.facts.state == .sharing && phone.facts.followers.count == 1 }

        // a new follower gets all there is to get: one's own alone
        let carles = FollowerPhone("Carles", relay)
        await carles.runtime.start()
        try await carles.follow(try await phone.sharing.invite(label: "", canAdd: false).get().url)
        try await until("a request") { phone.facts.requests.count == 1 }
        #expect(await phone.sharing.allow(phone.facts.requests[0].id, canAdd: false, code: nil).isDone)
        try await until("one's own") { await carles.values(since: mine.start) == mine.values(5) }
        try await until("one's own dose") { carles.now?.treatments.map(\.a) == [2] }
        try await Task.sleep(for: .seconds(2))
        #expect(carles.now?.treatments.map(\.a) == [2] && carles.alerts.isEmpty && berta.alerts.isEmpty)
        #expect(berta.now?.treatments.contains { $0.a == 8 } == false)
        #expect(await !berta.values(since: before.start).contains(before.values(6).last!))

        // it ends for everyone
        #expect(await phone.sharing.stop().isDone)
        #expect(phone.facts.state == .sharing && phone.facts.followers.isEmpty)
        try await until("told") { await carles.runtime.currentLink == .revoked }
        for f in [berta, carles] { await f.runtime.stop() }
        await phone.sharing.close()
    }

    /// The keychain can't be read before the first unlock: never taken for *nobody was ever invited*.
    @Test func aLockedKeychainIsNotAnEmptyOne() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Phone(relay)
        phone.secrets.isLocked = true
        phone.sharing.history("mine", from: "sensor")
        _ = await phone.sharing.set(name: "Ana")
        try await until("unreadable") { phone.facts.state == .unreadable(passes: true) }
        #expect(await phone.sharing.invite(label: "", canAdd: false).failure == .notAllowed)
        phone.secrets.isLocked = false
        phone.sharing.look()
        try await until("read") { phone.facts.state == .never }
        await phone.sharing.close()
    }
}
