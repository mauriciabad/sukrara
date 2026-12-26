// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Testing

@testable import PhoneModel

/// What the uploads to Nightscout and Tidepool are told by the hub, and what they can read of it: one's own, also of the source before, and
/// nobody else's. What they make of it is `NightscoutSendingTest`'s and `TidepoolSendingTest`'s (Kotlin).
struct SendingTests {
    private let world = LiveWorld()
    private let nightscout = HandPlace()
    private let tidepool = HandPlace()

    private func start(
        _ source: SourceFacts = .init(person: .yours, kind: .sensor, pairing: .paired), _ history: String? = "me"
    ) async {
        listen()
        await world.start(source, history)
    }

    private func listen() {
        world.logic.parts.sending.engines = { [nightscout, tidepool] _ in
            .init(
                nightscout: { files, tell in nightscout.begins(files) { tell(.init(isOn: $0)) } },
                tidepool: { files, tell in tidepool.begins(files) { tell(.init(isOn: $0)) } })
        }
    }

    private func values(_ key: String) async -> [Int] {
        let now = world.clock.now
        return await nightscout.histories?.readings(in: key, from: now - 86_400, to: now + 60).map(\.mgdl) ?? []
    }

    private func entries(_ key: String) async -> [SentEntry] {
        await nightscout.histories?.entries(in: key, since: world.clock.now - 86_400) ?? []
    }

    @Test func onesOwnIsReadAsOnesOwn() async {
        await start()
        await world.reading(100)
        #expect(nightscout.open == OpenGlucose(id: "me", whose: .yours, kind: .sensor))
        #expect(tidepool.open == nightscout.open)
        #expect(await values("me") == [100])
        #expect(await values("ana").isEmpty)
    }

    /// Android goes on with one history; here each source has its own, and what waits in the one before isn't forgotten.
    @Test func whatWaitsOfTheSourceBeforeCanStillBeRead() async {
        await start()
        await world.reading(100)
        _ = await world.logic.log([world.entry(.carbs, 30)])
        await world.pass(minutes: 5)
        let until = world.clock.now
        await world.tell([.source(.init(person: .yours, kind: .libreLinkUp)), .history("llu")])
        await world.reading(140)
        let before = [EarlierGlucose(id: "me", kind: .sensor, until: until)]
        #expect(nightscout.open == OpenGlucose(id: "llu", whose: .yours, kind: .libreLinkUp, before: before))
        #expect(await values("me") == [100])
        #expect(await values("llu") == [140])
        #expect(await entries("me").map(\.entry.treatment.a) == [30])

        // iOS ended the app and starts it again
        await world.logic.parts.sending.settled()
        world.endAndMakeAgain()
        listen()
        await world.start(.init(person: .yours, kind: .libreLinkUp), "llu")
        #expect(nightscout.open?.before == before)
        #expect(await values("me") == [100])

        // back to it: twice there, once as it is read now
        await world.tell([.source(.init(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        #expect(nightscout.open?.before.map(\.id) == ["me", "llu"])
        await world.pass(minutes: 32 * 24 * 60)
        await world.reading(110)
        #expect(nightscout.open?.before == [], "longer than a month nothing waits")
    }

    @Test func nothingOfOnesOwnWhileSomebodyElsesIsRead() async {
        await start()
        await world.reading(100)
        await world.tell(.source(.init(person: .theirs, kind: .sukrara)))
        #expect(nightscout.open == nil, "whose it is isn't settled")
        #expect(await values("me").isEmpty)
        await world.tell(.history("ana"))
        // a followed Sukrara's readings wait until it has said how it stands with them
        await world.tell([.link(LinkFacts(state: .following)), .wearer(.empty)])
        await world.reading(200)
        #expect(nightscout.open == OpenGlucose(id: "ana", whose: .theirs, kind: .sukrara))
        #expect(await values("me").isEmpty)
        let theirs = await values("theirs/ana")
        #expect(theirs == [200])
        #expect(await values("ana").isEmpty, "never as one's own")
        // one's own again: what waited is there
        await world.tell([.source(.init(person: .yours, kind: .dexcomShare)), .history("dex")])
        #expect(nightscout.open?.before.map(\.id) == ["me"])
        #expect(await values("me") == [100])
        #expect(await values("ana").isEmpty)
        #expect(await values("theirs/ana").isEmpty)
    }

    @Test func whatIsSaidToBeSomebodyElsesIsForgotten() async {
        await start(.init(person: .yours, kind: .libreLinkUp), "llu")
        await world.reading(100)
        await world.tell([.source(.init(person: .theirs, kind: .libreLinkUp)), .history("llu")])
        await world.reading(110)
        #expect(nightscout.open == OpenGlucose(id: "llu", whose: .theirs, kind: .libreLinkUp))
        #expect(await values("llu").isEmpty)
        await world.tell([.source(.init(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        await world.reading(120)
        #expect(nightscout.open == OpenGlucose(id: "me", whose: .yours, kind: .sensor))
        #expect(await values("llu").isEmpty)
    }

    /// Nothing goes back to the site it came from: until the site's whole address is known, a Nightscout site gets nothing.
    @Test func aSitesOwnGlucoseNamesTheSite() async {
        let site = "https://example.org:8443/ns"
        let id = KeptHistory.id(.nightscout, site)
        await start(.init(person: .yours, kind: .nightscout), id)
        await world.reading(100)
        #expect(nightscout.open == nil)
        #expect(tidepool.open?.id == id)
        await world.tell(
            .accounts(
                .init(known: [.nightscout: Account(login: "other.example.org")])))
        #expect(nightscout.open == nil, "another site's address")
        await world.tell(.accounts(.init(known: [.nightscout: Account(login: NightscoutSite.parse(site).host)])))
        #expect(nightscout.open?.site == site)
        await world.tell([.source(.init(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        #expect(nightscout.open?.before.first?.site == site)
    }

    /// A sensor that ended and was forgotten: its last hours may still wait.
    @Test func whatAForgottenSensorLeftStillGoes() async {
        await start()
        await world.reading(100)
        await world.tell([.source(.init(person: .yours, kind: .sensor)), .history(nil)])
        #expect(nightscout.open == OpenGlucose(id: "me", whose: .yours, kind: .sensor))
        #expect(await values("me") == [100])
    }

    @Test func aPensEntryIsHeldWhileItsReadIsOpen() async {
        await start()
        let now = Int64(world.clock.now.timeIntervalSince1970)
        let shot = Treatment(
            k: .rapid, a: 8.5, t: now - 60, u: now * 1000, o: .phone, pen: "NovoPen 6", pd: [.init(t: now - 60, a: 8.5)]
        )
        _ = await world.logic.log([shot, world.entry(.carbs, 30)])
        #expect(await entries("me").first { $0.entry.treatment.id == shot.id }?.isHeld == true)
        #expect(await entries("me").first { $0.entry.treatment.id != shot.id }?.isHeld == false)
        await world.pass(minutes: 60)
        #expect(await entries("me").allSatisfy { !$0.isHeld })
    }

    /// One look at a time, one more for all that came meanwhile, and each has iOS's time only while it goes.
    @Test func oneLookAtATimeAndOnlyWhereItIsOn() async {
        await start()
        await world.reading(100)
        #expect(nightscout.looks == 0 && tidepool.looks == 0, "both are off")
        nightscout.turn(on: true)
        #expect(nightscout.looks == 1)
        let held = world.held.open
        await world.reading(101)
        await world.reading(102)
        #expect(nightscout.looks == 1)
        await nightscout.ended()
        #expect(nightscout.looks == 2)
        await nightscout.ended()
        #expect(nightscout.looks == 2 && tidepool.looks == 0)
        #expect(world.held.open == held - 1)
    }

    @Test func theDoorShowsHowItGoes() async {
        await start()
        nightscout.turn(on: true)
        #expect(world.logic.doors.sending.facts.nightscout?.isOn == true)
        #expect(world.logic.doors.sending.facts.tidepool?.isOn == false)
        #expect(world.logic.parts.sending.uploads.nightscout === nightscout)
    }
}

/// A site or an account in a test's hand.
final class HandPlace: NightscoutEngine, TidepoolEngine {
    private(set) var histories: (any UploadHistories)?
    private(set) var open: OpenGlucose?
    private(set) var sensor: WornSensor?
    private(set) var looks = 0
    private var done: [@Sendable () -> Void] = []
    private var tell: (Bool) -> Void = { _ in }

    func begins(_ histories: any UploadHistories, telling tell: @escaping (Bool) -> Void) -> HandPlace {
        (self.histories, self.tell, open) = (histories, tell, nil)
        return self
    }
    func turn(on: Bool) { tell(on) }
    func ended() async {
        guard !done.isEmpty else { return }
        done.removeFirst()()
        for _ in 0..<20 { await Task.yield() }
    }

    func reads(_ history: OpenGlucose?) { open = history }
    func wears(_ sensor: WornSensor?) { self.sensor = sensor }
    private func looked(_ done: @escaping @Sendable () -> Void) {
        looks += 1
        self.done.append(done)
    }
    func look(newest: Date?, battery: PhoneBattery?, done: @escaping @Sendable () -> Void) { looked(done) }
    func look(newest: Date?, done: @escaping @Sendable () -> Void) { looked(done) }

    func connect(site: String, secret: String) async -> Answer { .success(()) }
    func test() async -> Answer { .success(()) }
    func set(on: Bool) async -> Answer { .success(()) }
    func set(sends: NightscoutUploadFacts.Choice) async -> Answer { .success(()) }
    func set(usesV3: Bool) async -> Answer { .success(()) }
    func goOnBeside() async -> Answer { .success(()) }
    func remove() async -> Answer { .success(()) }
    func signIn(email: String, password: String) async -> Answer { .success(()) }
    func signOut() async -> Answer { .success(()) }
    func set(sends: TidepoolFacts.Choice) async -> Answer { .success(()) }
}
