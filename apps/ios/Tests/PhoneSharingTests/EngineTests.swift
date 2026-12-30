// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

// Android's owner engine, compiled for Apple and called through the app's Swift, shares over tools/relay with the Mac's
// follower: made-up people, keys made here, nothing leaves this Mac.

@Suite(.serialized, .timeLimit(.minutes(15)))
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
        #expect(
            request.name == "Berta" && request.label == "Berta" && request.canAdd && !request.needsCode
                && request.invite == link.invite.id)
        guard case .requested(let code, let wearer, _) = berta.now?.link else {
            Issue.record("not asked: \(berta.now?.link)")
            return
        }
        #expect(code == request.code && wearer == "Ana")
        #expect(await phone.sharing.allow(request.id, canAdd: true, code: nil).isDone)
        #expect(phone.facts.followers.map(\.name) == ["Berta"] && phone.facts.requests.isEmpty)
        try await until("following") { berta.now?.link == .following(wearer: "Ana", canWrite: true) }

        // the last day came with it, then a reading a minute
        try await until("the first 20") { await berta.values(since: glucose.start) == glucose.values(20) }
        for n in 21...24 {
            phone.sharing.readings(glucose.one(n), from: "libre3", of: "mine", whole: false)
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

        // somebody follows and leaves by themselves: the phone says so
        let third = FollowerPhone("Dana", relay)
        await third.runtime.start()
        try await third.follow(try await phone.sharing.invite(label: "", canAdd: false).get().url)
        try await until("Dana's request") { phone.facts.requests.count == 1 }
        #expect(await phone.sharing.allow(phone.facts.requests[0].id, canAdd: false, code: nil).isDone)
        try await until("Dana follows") { third.now?.link.isFollowing == true }
        await third.runtime.unfollow(keepHistory: false)
        try await until("Dana left") { phone.facts.left.map(\.name) == ["Dana"] && phone.facts.followers.count == 1 }
        await third.runtime.stop()

        // somebody else is denied
        let second = try await phone.sharing.invite(label: "", canAdd: false).get()
        let carles = FollowerPhone("Carles", relay)
        await carles.runtime.start()
        try await carles.follow(second.url)
        try await until("a second request") { phone.facts.requests.count == 1 }
        #expect(await phone.sharing.deny(phone.facts.requests[0].id).isDone)
        try await until("declined") { carles.now?.link == .declined }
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

        // an hour's chunk is a second newer each time it goes out: the five of these two seconds are ahead of the clock, and the
        // app that started anew doesn't know it (Android neither). In life the next one comes minutes later.
        try await Task.sleep(for: .seconds(6))
        // off: nothing leaves; on: what was missed comes
        _ = await phone.sharing.set(on: false)
        try await until("off") { phone.facts.reach == .off }
        #expect(await phone.sharing.invite(label: "", canAdd: false).failure == .offline)
        phone.sharing.readings(glucose.one(27), from: "libre3", of: "mine", whole: false)
        try await Task.sleep(for: .seconds(1))
        #expect(await berta.values(since: glucose.start) == glucose.values(26))
        _ = await phone.sharing.set(on: true)
        try await until(
            "on again", got: { "\(phone.facts.reach) \(await berta.values(since: glucose.start).suffix(3))" }
        ) { await berta.values(since: glucose.start) == glucose.values(27) }

        // removed: it is told, and what comes after is not for it
        #expect(await phone.sharing.remove(phone.facts.followers[0].id).isDone)
        #expect(phone.facts.followers.isEmpty)
        phone.sharing.readings(glucose.one(28), from: "libre3", of: "mine", whole: false)
        try await until("revoked") { berta.now?.link == .revoked }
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

        // one's own at first, with a follower
        phone.sharing.history("mine", from: "sensor")
        phone.sharing.readings(mine.first(4), from: "libre3", of: "mine", whole: true)
        let berta = FollowerPhone("Berta", relay)
        await berta.runtime.start()
        try await berta.follow(try await phone.sharing.invite(label: "", canAdd: false).get().url)
        try await until("a request") { phone.facts.requests.count == 1 }
        #expect(await phone.sharing.allow(phone.facts.requests[0].id, canAdd: false, code: nil).isDone)
        try await until("one's own") { berta.now?.treatments.map(\.a) == [2] }

        // then this phone follows somebody: nothing is shared, and nobody is lost
        phone.sharing.history(nil, from: "sukrara")
        try await until("not yours") { phone.facts.state == .notYours }
        #expect(await phone.sharing.invite(label: "", canAdd: false).failure == .notAllowed)
        phone.sharing.readings(before.first(5), from: "relay", of: "before", whole: true)

        // now one's own again, and the late words of the one before
        phone.sharing.history("mine", from: "sensor")
        let late = treatment("cccccccc-1111-4111-8111-111111111111", 8)
        phone.sharing.stored(SharedEntry(treatment: late), in: "before")
        phone.sharing.readings(before.one(6), from: "libre3", of: "before", whole: false)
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
        #expect(berta.now?.treatments.map(\.a) == [2])
        #expect(await berta.values(since: mine.start) == mine.values(5))

        // it ends for everyone
        #expect(await phone.sharing.stop().isDone)
        #expect(phone.facts.state == .sharing && phone.facts.followers.isEmpty)
        try await until("told") { carles.now?.link == .revoked }
        for f in [berta, carles] { await f.runtime.stop() }
        await phone.sharing.close()
    }

    /// *Upload Interval*: readings wait for the next upload, an alert doesn't, and iOS's time isn't held for what isn't due.
    @Test(arguments: [false, true]) func anIntervalSendsReadingsTogether(previousHour: Bool) async throws {
        // Connection setup can outlast the hour on a busy runner. Only restart a sample whose
        // bucket closed, never retry a failed assertion, timeout or relay connection.
        for _ in 0..<2 {
            if try await intervalSample(previousHour: previousHour) { return }
        }
        Issue.record("Two consecutive samples crossed an hour boundary")
    }

    private func intervalSample(previousHour: Bool) async throws -> Bool {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Phone(relay)
        let glucose = Glucose()
        // PublishReadings.flush batches only the current hour. At five past, the old fixture's
        // 21st reading was seven minutes old, so it belonged to a completed hour and went at once.
        let now = Int(Date().timeIntervalSince1970)
        let hour = now - now % 3600
        let latest = previousHour ? hour - 3 : max(hour, now - 2)
        func reading(_ n: Int) -> Reading {
            var r = glucose.one(n)[0]
            r.t = Date(timeIntervalSince1970: Double(latest + n - 20))
            return r
        }
        let since = reading(1).t
        phone.sharing.goesOn(every: 60)
        _ = await phone.sharing.set(name: "Ana")
        phone.sharing.history("mine", from: "sensor")
        phone.sharing.readings((1...20).map(reading), from: "libre3", of: "mine", whole: true)
        let berta = FollowerPhone("Berta", relay)
        await berta.runtime.start()
        try await until("never shared") { phone.facts.state == .never }
        try await berta.follow(try await phone.sharing.invite(label: "", canAdd: false).get().url)
        try await until("a request") { phone.facts.requests.count == 1 }
        _ = await phone.sharing.allow(phone.facts.requests[0].id, canAdd: false, code: nil)
        // whoever is let in has all of it at once
        try await until("the first 20") { await berta.values(since: since) == glucose.values(20) }
        try await until("nothing waits") { await phone.sharing.sent(within: 1) }

        phone.sharing.readings([reading(21)], from: "libre3", of: "mine", whole: false)
        let asked = ContinuousClock.now
        #expect(await phone.sharing.sent(within: 8))
        #expect(ContinuousClock.now - asked < .seconds(3))
        phone.sharing.alert(json: glucose.alert(), of: "mine")
        try await until("the alert") { berta.alerts.map(\.kind) == ["low"] }
        if previousHour {
            try await until("the completed hour is corrected immediately") {
                await berta.values(since: since) == glucose.values(21)
            }
        } else {
            let received = await berta.values(since: since)
            guard Int(Date().timeIntervalSince1970) / 3600 == hour / 3600 else {
                await berta.runtime.stop()
                await phone.sharing.close()
                return false
            }
            #expect(received == glucose.values(20))
        }

        // every reading again
        #expect(await phone.sharing.set(every: 0).isDone)
        // the engine hears it beside its readings: the next one is a minute away, never the same moment
        try await Task.sleep(for: .seconds(1))
        phone.sharing.readings([reading(22)], from: "libre3", of: "mine", whole: false)
        try await until("the newest") { await berta.values(since: since).last == glucose.values(22).last }
        await berta.runtime.stop()
        await phone.sharing.close()
        return true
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

extension OverARelayTests {
    /// Not a gate: how much a day of it holds. One follower, 24 hours of readings a minute apart, 40 entries, nine more.
    @Test func whatItHolds() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let empty = footprint()
        let phone = Phone(relay)
        _ = await phone.sharing.set(name: "Ana")
        phone.sharing.history("mine", from: "sensor")
        try await until("started") { phone.facts.state == .never }
        let started = footprint()
        for n in 1...40 {
            let id = "11111111-1111-4111-8111-" + String(format: "%012d", n)
            await phone.log.put(SharedEntry(treatment: treatment(id, Double(n % 9 + 1))), in: "mine")
        }
        let now = Date()
        func day(_ n: Int) -> Reading {
            Reading(t: now.addingTimeInterval(Double(n - 1440) * 60), mgdl: 100 + n % 80, sensorRate: 0.2)
        }
        phone.sharing.readings((1...1431).map(day), from: "libre3", of: "mine", whole: true)
        let berta = FollowerPhone("Berta", relay)
        await berta.runtime.start()
        try await berta.follow(try await phone.sharing.invite(label: "", canAdd: false).get().url)
        try await until("a request") { phone.facts.requests.count == 1 }
        _ = await phone.sharing.allow(phone.facts.requests[0].id, canAdd: false, code: nil)
        try await until("the day") { await berta.values(since: now.addingTimeInterval(-86_400)).count == 1431 }
        let shared = footprint()
        for n in 1432...1440 { phone.sharing.readings([day(n)], from: "libre3", of: "mine", whole: false) }
        try await until("nine more") { await berta.values(since: now.addingTimeInterval(-86_400)).count == 1440 }
        let all = [empty, started, shared, footprint()].map { String(format: "%.1f", $0) }
        print("NUMBER memory, MB, with the follower in the same process: empty, started, a day, nine more: \(all)")
        await berta.runtime.stop()
        await phone.sharing.close()
    }
}
