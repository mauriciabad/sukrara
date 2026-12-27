// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// The app's own path, from what the source tells (`LiveLogic`) to the follower's Mac, over a relay of its own; and what that relay
/// saw go by, which is all that ever leaves the iPhone.
@Suite(.serialized, .timeLimit(.minutes(15)))
struct WholeWayTests {
    /// This iPhone: the hub with Android's engine, its files kept over a restart.
    private final class Iphone {
        let world: LiveWorld
        let secrets = LockableStore()
        var facts: SharingFacts { world.seen.sharing }
        var sharing: any PhoneModel.Sharing { world.logic.sharing }
        private(set) var failed: [String] = []

        init(_ relay: LocalRelay, at now: Date = Date()) {
            let secrets = secrets
            let survived = Survived()
            self.survived = survived
            world = LiveWorld(at: now) { files in
                (
                    { log, telling in
                        KotlinSharing(
                            log: log, secrets: secrets, handled: files.sharingHandled, testRelays: [relay.url],
                            failed: { survived.add($0) }, telling: telling)
                    }, secrets
                )
            }
        }
        let survived: Survived

        /// Somebody is let in, all the way.
        func lets(_ follower: FollowerPhone, canAdd: Bool = false) async throws {
            let link = try await sharing.invite(label: "", canAdd: canAdd).get()
            await follower.runtime.start()
            try await follower.follow(link.url)
            try await until("a request") { self.facts.requests.count == 1 }
            #expect(await sharing.allow(facts.requests[0].id, canAdd: canAdd, code: nil).isDone)
            try await until("following") { follower.now?.link.isFollowing == true }
        }

        /// A minute passes and the sensor says `mgdl`.
        func minute(_ mgdl: Int) async {
            world.clock.advance(by: max(0, Date().timeIntervalSince(world.clock.now)))
            await world.reading(mgdl)
        }
    }

    nonisolated final class Survived: Sendable {
        private let all = Mutexed()
        func add(_ line: String) { all.add(line) }
        var lines: [String] { all.lines }
    }

    @Test func fromTheInviteToTheEnd() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let spy = try await Spy(relay)
        let phone = Iphone(relay)
        await phone.world.start()
        await phone.world.reading(120, minutesAgo: 2)
        await phone.world.reading(118, minutesAgo: 1)
        try await until("never shared") { phone.facts.state == .never }
        #expect(await phone.sharing.set(name: "Ana").isDone)
        let link = try await phone.sharing.invite(label: "Berta", canAdd: true).get()
        #expect(phone.facts.links == [link.invite.id: link.url])
        // and by those names a first start finds all of it (`SourceDesk`)
        #expect(phone.secrets.accounts == Set(LiveShare.accounts))

        let berta = FollowerPhone("Berta", relay)
        await berta.runtime.start()
        try await berta.follow(link.url)
        try await until("a request") { phone.facts.requests.count == 1 }
        guard case .requested(let code, _, _) = berta.now?.link else { throw NotInTime(what: "asked") }
        #expect(code == phone.facts.requests[0].code && phone.facts.requests[0].invite == link.invite.id)
        // a reading and a low while they wait: not even encrypted does anything of the glucose leave
        await phone.minute(60)
        _ = await phone.world.logic.log([phone.world.entry(.rapid, 3)])
        try await Task.sleep(for: .seconds(2))
        #expect(spy.glucose == 0)

        #expect(await phone.sharing.allow(phone.facts.requests[0].id, canAdd: true, code: nil).isDone)
        try await until("the last readings") { await berta.values(since: .now - 600) == [120, 118, 60] }
        try await until("the dose of before") { berta.now?.treatments.map(\.a) == [3] }
        try await until("the settings") { berta.now?.wearerSettings != nil }
        #expect(phone.facts.links.isEmpty)

        // a low that is over, and another one that rings on both, though it is muted here
        await phone.minute(110)
        try await until("110") { await berta.values(since: .now - 600).last == 110 }
        _ = await phone.world.logic.mute(.low, minutes: 60)
        phone.world.notifier.clearLines()
        phone.world.clock.advance(by: 1800)
        await phone.world.reading(64)
        try await until("the low") { berta.alerts.contains { $0.fires && $0.sgv == 64 } }
        #expect(phone.world.notifier.rang.isEmpty)
        try await until("a relay took it") { phone.facts.taken != nil }

        // both write in the log
        let dose = phone.world.entry(.rapid, 4)
        #expect(await phone.world.logic.log([dose]).isDone)
        try await until("her dose") { berta.now?.treatments.contains { $0.id == dose.id } == true }
        let carbs = treatment("22222222-2222-4222-8222-222222222222", 20, .carbs, by: .follower)
        #expect(await berta.runtime.send(carbs) != .notAllowed)
        try await until("their carbs") { phone.world.seen.log.entries.contains { $0.id == carbs.id && $0.a == 20 } }
        #expect(await phone.world.logic.followersLog(within: 10), "the relay gave all that she logged")

        // a pause: not a word leaves; an end chosen meanwhile is told once it is over
        _ = await phone.sharing.set(on: false)
        try await until("off") { phone.facts.reach == .off }
        #expect(await phone.world.logic.followersLog(within: 1) == false, "what she logs now doesn't come")
        let before = spy.glucose
        await phone.world.reading(70)
        try await Task.sleep(for: .seconds(1.5))
        #expect(spy.glucose == before)
        #expect(await phone.sharing.remove(phone.facts.followers[0].id).isDone)
        #expect(phone.facts.followers.isEmpty)
        _ = await phone.sharing.set(on: true)
        try await until("told") { berta.now?.link == .revoked }
        // nobody is left: nothing goes out
        try await Task.sleep(for: .seconds(1))
        let last = spy.glucose
        phone.world.clock.advance(by: 60)
        await phone.world.reading(71)
        try await Task.sleep(for: .seconds(1.5))
        #expect(spy.glucose == last)
        #expect(phone.survived.lines == [])
        await berta.runtime.stop()
    }

    /// The pump the wearer sees, on the follower's device: its state, the doses of the hours, the set with its days.
    @Test func thePumpToo() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Iphone(relay)
        await phone.world.start()
        await phone.world.reading(120, minutesAgo: 1)
        _ = await phone.sharing.set(name: "Ana")
        let berta = FollowerPhone("Berta", relay)
        let heard = HeardPump()
        let listening = Task { for await one in await berta.runtime.pump() { await heard.add(one) } }
        defer { listening.cancel() }
        try await phone.lets(berta)
        let t = Int64(Date().timeIntervalSince1970) - 30
        var pump = PumpState()
        // as the account's: a follower takes no pump whose id doesn't say that the wearer answered for it
        var info = CareLinkPumpMap.info
        info.id = PumpPerson.id(info.id, "ana@example.org/ana")
        pump.source = info
        pump.status = PumpStatus(
            t: t, model: "minimed_780g", algorithm: .pump, automation: PumpAutomation(state: .automatic, t: t),
            iob: PumpIob(units: 2.4, counts: .bolus, t: t), insulin: PumpInsulin(units: 112, t: t),
            battery: PumpBattery(pct: 80, t: t))
        pump.doses = [AutoDose(t: t - 1500, units: 0.05, bolus: false), AutoDose(t: t - 300, units: 0.3, bolus: true)]
        pump.parts = [
            PumpPart(
                kind: .site, look: .set, type: "minimed-extended", lifeDays: 7, start: t - 2 * 86_400, by: .pump)
        ]
        await phone.world.tell(.pump(pump))
        try await until("the pump", got: { "\(phone.survived.lines) \(String(describing: await heard.state))" }) {
            await heard.state?.status?.iob?.units == 2.4
        }
        let said = try #require(await heard.state)
        #expect(said.status?.model == "minimed_780g" && said.status?.automation?.state == .automatic)
        #expect(said.status?.insulin?.units == 112 && said.status?.battery?.pct == 80)
        #expect(said.doses.map(\.units) == [0.05, 0.3])
        #expect(said.parts.map(\.type) == ["minimed-extended"] && said.parts.map(\.lifeDays) == [7])
        await phone.world.tell(.pump(.none))
        try await until("no pump") { await heard.isGone }
        #expect(phone.survived.lines.isEmpty)
        await berta.runtime.stop()
    }

    /// What a follower's hub is told of the pump.
    private actor HeardPump {
        private(set) var state: PumpUpdate?
        private(set) var isGone = false
        func add(_ one: FollowerPump) {
            switch one {
            case .source(_, let update): (state, isGone) = (update, false)
            case .update(let update): if update.status != nil { state = update }
            case .detach, .forget: isGone = true
            }
        }
    }

    /// #402, by the desk's own words: the glucose of the person followed in between, and a restart in the middle.
    @Test func anotherPersonInBetween() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Iphone(relay, at: Date() - 300)
        await phone.world.start()
        await phone.world.reading(100, minutesAgo: 1)
        _ = await phone.world.logic.log([phone.world.entry(.rapid, 2)])
        _ = await phone.sharing.set(name: "Ana")
        let berta = FollowerPhone("Berta", relay)
        try await phone.lets(berta)
        try await until("one's own") { await berta.values(since: .now - 600) == [100] }

        let theirs = SourceFacts(person: .theirs, kind: .libreLinkUp)
        await phone.world.tell([.source(theirs), .history("mother")])
        try await until("not yours") { phone.facts.state == .notYours }
        await phone.world.reading(55)
        _ = await phone.world.logic.log([phone.world.entry(.carbs, 15)])
        phone.world.endAndMakeAgain()
        await phone.world.start(theirs, "mother")
        phone.world.clock.advance(by: 60)
        await phone.world.reading(56)
        await phone.world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        phone.world.clock.advance(by: 5)
        await phone.world.reading(57)
        await phone.world.tell(.history("me"))
        try await until("sharing again") { phone.facts.state == .sharing && phone.facts.followers.count == 1 }
        phone.world.clock.advance(by: 5)
        await phone.world.reading(101)
        try await until("one's own again") { await berta.values(since: .now - 600).last == 101 }
        #expect(await berta.values(since: .now - 600) == [100, 101])
        #expect(berta.now?.treatments.map(\.a) == [2] && !berta.alerts.contains { ($0.sgv ?? 100) < 100 })
        #expect(phone.survived.lines == [])
        await berta.runtime.stop()
    }

    /// What was kept can't be read any more: the person begins anew, and nobody is let in by itself.
    @Test func damagedAndBegunAnew() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Iphone(relay)
        try phone.secrets.write(Data("damaged".utf8), account: "identity.owner")
        await phone.world.start()
        _ = await phone.sharing.set(name: "Ana")
        try await until("unreadable") { phone.facts.state == .unreadable(passes: false) }
        #expect(await phone.sharing.invite(label: "", canAdd: false).failure == .notAllowed)
        #expect(await phone.sharing.stop().isDone)
        #expect(phone.facts.state == .never)
        let berta = FollowerPhone("Berta", relay)
        try await phone.lets(berta)
        await berta.runtime.stop()
        // one that is only locked is never given up
        phone.secrets.isLocked = true
        phone.world.endAndMakeAgain()
        await phone.world.start()
        try await until("locked") { phone.facts.state == .unreadable(passes: true) }
        #expect(await phone.sharing.stop().failure == .notAllowed)
        phone.secrets.isLocked = false
        await phone.world.logic.wake(atMost: 0)
        try await until("the same followers") { phone.facts.followers.map(\.name) == ["Berta"] }
    }

    /// Every state of a source has a word that the followers' devices know: none is lost on the way.
    @Test func everyStateOfTheSourceGoesOut() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Iphone(relay)
        let sensors: [WhyFacts.State] = [
            .live, .connecting(FirstLink()), .sensorQuiet, .sensorSilent, .sensorElsewhere, .sensorTaken, .bluetoothOff,
            .bluetoothRefused, .warmUp, .sensorEnded,
        ]
        let accounts: [WhyFacts.State] = [
            .live, .connecting(FirstLink()), .warmUp, .sensorEnded, .offline, .maintenance,
            .account(.silent(never: false)),
            .account(.signedOut), .account(.busy), .account(.terms), .account(.notShared), .account(.personGone),
            .account(.stopped), .account(.unreachable), .account(.locked), .account(.clockBehind(minutes: 9)),
        ]
        await phone.world.start()
        for state in sensors { await phone.world.tell(.why(WhyFacts(state: state))) }
        await phone.world.tell([.source(SourceFacts(person: .yours, kind: .libreLinkUp)), .history("account")])
        for state in accounts { await phone.world.tell(.why(WhyFacts(state: state))) }
        _ = await phone.sharing.set(on: true)
        _ = await phone.sharing.deny("nobody")
        #expect(phone.survived.lines == [])
    }

    /// What followers are told of the night is word for word what an Android phone tells them (contracts/alerts/first-night.json `sent`,
    /// there `WearerSettingsSourceTest`), and a Mac or an iPhone that follows has that night in force.
    @Test func theNightAsAnAndroidPhoneTellsIt() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Iphone(relay)
        await phone.world.start()
        _ = await phone.sharing.set(name: "Ana")
        let berta = FollowerPhone("Berta", relay)
        try await phone.lets(berta)
        try await until("the settings") { berta.now?.wearerSettings != nil }
        var last = AlertSettings()
        let (steps, faults) = try await FirstNight.sent(
            tell: { step, own in
                let before = berta.now?.wearerSettings?.u
                if own != last {
                    last = own
                    #expect(await phone.world.logic.set(alerts: own).isDone)
                    try await until(step) { berta.now?.wearerSettings?.u != before }
                }
                return try #require(berta.now?.wearerSettings).json
            },
            inUse: { $0.inUse(from: .wearer, wearer: WearerSettings(json: $1, wearer: "Ana")) })
        #expect(steps >= 8)
        #expect(faults == [])
        await berta.runtime.stop()
    }

    /// Not a gate: from a reading that wakes the app to the relay's *ok*, with the socket that is there and with one iOS closed.
    @Test func howLongAReadingTakes() async throws {
        let relay = try await LocalRelay()
        defer { relay.stop() }
        let phone = Iphone(relay)
        await phone.world.start()
        await phone.world.reading(100, minutesAgo: 1)
        _ = await phone.sharing.set(name: "Ana")
        let berta = FollowerPhone("Berta", relay)
        try await phone.lets(berta)
        await phone.world.logic.wake(atMost: 0)
        func one(_ mgdl: Int) async -> Double {
            phone.world.clock.advance(by: 1)
            let begun = ContinuousClock.now
            await phone.world.reading(mgdl)
            while phone.world.held.open > 0 { try? await Task.sleep(for: .milliseconds(2)) }
            let took = ContinuousClock.now - begun
            return Double(took.components.seconds) + Double(took.components.attoseconds) / 1e18
        }
        var open: [Double] = []
        for value in 101...110 { open.append(await one(value)) }
        try await relay.hang(for: .seconds(0))
        // it is said in whole seconds: the next one's is another
        let before = try #require(phone.facts.taken)
        try await until("the next second") { Date.now >= before.addingTimeInterval(1) }
        let closed = await one(111)
        // iOS's time is given back at the relay's ok itself; the page hears of it right after that
        try await until("the reading was taken") { phone.facts.taken ?? .distantPast > before }
        print(
            "NUMBER seconds from a reading to the relay's ok: open \(open.sorted()[5]), most \(open.max()!), relay restarted \(closed)"
        )
        #expect(open.max()! < 1.5 && closed < 9)
        // a gap that is filled goes with the next chunk: iOS's time isn't held for it
        let begun = ContinuousClock.now
        await phone.world.reading(99, minutesAgo: 5)
        while phone.world.held.open > 0 { try? await Task.sleep(for: .milliseconds(2)) }
        #expect(ContinuousClock.now - begun < .seconds(1.4))
        await berta.runtime.stop()
    }
}
