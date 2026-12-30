// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare
import Synchronization
import Testing

@testable import PhoneModel

/// The followers come along to another phone, and none that was removed comes back: over a relay, against the Mac's follower.
extension OverARelayTests {
    /// Shares as `name`, with some readings of `glucose`.
    private func begin(_ phone: Phone, as name: String, _ glucose: Glucose) async throws {
        _ = await phone.sharing.set(me: Me(name: name, picture: .v1(c: 2, s: "drop", a: 30, n: 5)))
        read(phone, glucose)
        try await until("\(name) can share") { phone.facts.state == .never }
    }

    private func read(_ phone: Phone, _ glucose: Glucose) {
        phone.sharing.history("mine", from: "sensor")
        phone.sharing.readings(glucose.first(20), from: "libre3", of: "mine", whole: true)
    }

    private func follow(_ phone: Phone, _ name: String, _ relay: LocalRelay) async throws -> FollowerPhone {
        let one = FollowerPhone(name, relay)
        await one.runtime.start()
        try await one.follow(try await phone.sharing.invite(label: name, canAdd: false).get().url)
        try await until("\(name) asks") { phone.facts.requests.contains { $0.name == name } }
        let request = try #require(phone.facts.requests.first { $0.name == name })
        #expect(await phone.sharing.allow(request.id, canAdd: false, code: nil).isDone)
        try await until("\(name) follows") { if case .following = one.now?.link { true } else { false } }
        return one
    }

    private func gets(_ one: FollowerPhone, _ value: Int, _ glucose: Glucose) async throws {
        try await until("\(value) is there") { await one.values(since: glucose.start).contains(value) }
    }

    /// The app was started again and reads nothing of one's own: the key is still found, and one that can't be read is never taken for
    /// none.
    @Test func theKeyIsFoundWhileNothingIsShared() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let (phone, none) = (Phone(relay), Phone(relay))
        try await begin(phone, as: "Ana", Glucose())
        _ = try await phone.sharing.invite(label: "Berta", canAdd: false).get()
        func key(_ phone: Phone) async -> (isKnown: Bool, kept: [String]) {
            let kept = Mutex<[String]>([])
            let isKnown = await phone.sharing.key { name, key in kept.withLock { $0 = [name, key] } }
            return (isKnown, kept.withLock { $0 })
        }
        let shared = await key(phone)
        #expect(shared.isKnown && shared.kept.last?.hasPrefix("nsec1") == true)
        phone.open()
        phone.sharing.history(nil, from: "")
        let again = await key(phone)
        #expect(again.isKnown && again.kept == shared.kept)
        phone.secrets.isLocked = true
        phone.open()
        let locked = await key(phone)
        #expect(!locked.isKnown && locked.kept.isEmpty)
        // nobody ever followed
        let never = await key(none)
        #expect(never.isKnown && never.kept.isEmpty)
    }

    @Test func aRecoveryCodeBringsTheFollowersToANewPhone() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let (old, was) = (Phone(relay), Glucose())
        try await begin(old, as: "Ana", was)
        let berta = try await follow(old, "Berta", relay)
        #expect(berta.now?.wearer?.avatar == .v1(c: 2, s: "drop", a: 30, n: 5))

        let code = try #require(await old.sharing.recoveryCode(password: "a long password"))
        #expect(RecoveryPassword.isNeeded(for: code))
        #expect(old.facts.backup.codeKept == nil)
        await old.sharing.codeIsKept()
        #expect(old.facts.backup.codeKept != nil && old.facts.backup.list != nil)

        let (new, now) = (Phone(relay), Glucose(from: 200))
        read(new, now)
        try await until("the new one") { new.facts.state == .never }
        func bring(_ code: String, _ password: String?) async -> Result<Int, NotBrought> {
            await new.sharing.bring(code: code, password: password, replaces: false)
        }
        #expect(await bring("nothing of the kind", nil).failure == .notACode)
        #expect(await bring(code, nil).failure == .needsPassword)
        #expect(await bring(code, "another password").failure == .wrongPassword)
        #expect(new.facts.state == .never)
        #expect(try await bring(" \(code)\n", "a long password").get() == 1)
        #expect(new.facts.followers.map(\.name) == ["Berta"])
        #expect(new.facts.name == "Ana" && new.facts.picture == .v1(c: 2, s: "drop", a: 30, n: 5))

        // Berta did nothing, and gets the new phone's
        new.sharing.readings(now.one(21), from: "libre3", of: "mine", whole: false)
        try await gets(berta, 221, now)
        // the old one knows
        try await until("another phone shares") {
            if case .elsewhere = old.facts.state { true } else { false }
        }
        await berta.runtime.stop()
        await old.sharing.close()
        await new.sharing.close()
    }

    /// The key as the person's keychain in iCloud has it, on a phone that shares already: its own followers hear that it ends.
    @Test func anotherIdentityTakesThePlaceOfThisOne() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let (old, new, glucose) = (Phone(relay), Phone(relay), Glucose())
        try await begin(old, as: "Ana", glucose)
        let berta = try await follow(old, "Berta", relay)
        let kept = Mutex<[String]>([])
        _ = await old.sharing.key { name, key in kept.withLock { $0 = [name, key] } }
        let (name, key) = (kept.withLock { $0.first ?? "" }, kept.withLock { $0.last ?? "" })
        #expect(name.hasPrefix("Sukrara · npub1") && key.hasPrefix("nsec1"))

        let other = Glucose(from: 200)
        try await begin(new, as: "Ana", other)
        let carla = try await follow(new, "Carla", relay)
        #expect(await new.sharing.bring(code: key, password: nil, replaces: false).failure == .notAllowed)
        #expect(try await new.sharing.bring(code: key, password: nil, replaces: true).get() == 1)
        #expect(new.facts.followers.map(\.name) == ["Berta"] && new.facts.telling == nil)
        try await until("Carla hears it") { carla.now?.link == .revoked }
        #expect(await new.sharing.bring(code: key, password: nil, replaces: true).failure == .same)
        new.sharing.readings(other.one(21), from: "libre3", of: "mine", whole: false)
        try await gets(berta, 221, other)
        #expect(await !carla.values(since: glucose.start).contains(221))

        #expect(await new.sharing.startAnew().isDone)
        #expect(new.facts.state == .sharing && new.facts.followers.isEmpty && new.facts.name == "Ana")
        try await until("Berta hears it") { berta.now?.link == .revoked }
        await berta.runtime.stop()
        await carla.runtime.stop()
        await old.sharing.close()
        await new.sharing.close()
    }

    /// #410: the same iPhone, erased and put back from a backup that was made before somebody was removed.
    @Test func whoWasRemovedStaysOutAfterAnOlderBackup() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let (phone, glucose) = (Phone(relay), Glucose())
        try await begin(phone, as: "Ana", glucose)
        let berta = try await follow(phone, "Berta", relay)
        let backup = try phone.secrets.copy()
        let carla = try await follow(phone, "Carla", relay)
        let removed = try #require(phone.facts.followers.first { $0.name == "Berta" })
        #expect(await phone.sharing.remove(removed.id).isDone)
        #expect(phone.facts.past.map(\.name) == ["Berta"] && phone.facts.past.first?.hasLeft == false)
        try await until("Berta hears it") { berta.now?.link == .revoked }
        try await until("all is there") { await phone.sharing.sent(within: 1) }
        await phone.sharing.close()

        let later = Glucose(from: 200)
        let back = Phone(relay, backup, isPutBack: true)
        read(back, later)
        try await until("the newest list") { back.facts.state == .sharing }
        #expect(back.facts.followers.map(\.name) == ["Carla"])
        back.sharing.readings(later.one(21), from: "libre3", of: "mine", whole: false)
        try await gets(carla, 221, later)
        #expect(await !berta.values(since: glucose.start).contains(221))
        await berta.runtime.stop()
        await carla.runtime.stop()
        await back.sharing.close()
    }

    /// Without the relays nobody knows who was removed: nothing goes out, and the person can say that the old list is right.
    @Test func nothingGoesOutBeforeTheNewestListIsFound() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let (phone, glucose) = (Phone(relay), Glucose())
        try await begin(phone, as: "Ana", glucose)
        let berta = try await follow(phone, "Berta", relay)
        let backup = try phone.secrets.copy()
        await phone.sharing.close()
        // a relay that has forgotten everything
        try await relay.hang(for: .seconds(1))
        let spy = try await Spy(relay)

        let back = Phone(relay, backup, isPutBack: true)
        read(back, Glucose(from: 200))
        try await until("it is said") { back.facts.state == .older }
        #expect(await back.sharing.invite(label: "", canAdd: false).failure == .notAllowed)
        try await Task.sleep(for: .seconds(2))
        #expect(spy.events.isEmpty && back.facts.state == .older)
        spy.identity = try await back.identity()
        #expect(await back.sharing.goOnWithOlderList().isDone)
        #expect(back.facts.state == .sharing && back.facts.followers.map(\.name) == ["Berta"])
        try await until("it goes out") { spy.glucose > 0 }
        await berta.runtime.stop()
        await back.sharing.close()
    }

    /// Nobody ever followed: there is no list to look for.
    @Test func aBackupWithoutFollowersAsksNothing() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Phone(relay, isPutBack: true)
        read(phone, Glucose())
        try await until("never shared") { phone.facts.state == .never }
        await phone.sharing.close()
    }
}
