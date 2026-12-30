// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// What the hub hands over to whoever sends it to the followers: one's own alone, in the right order, whatever happens between.
struct HandOverTests {
    /// The hub with an engine that writes down; `engine` is the one of the app's last start.
    private final class Sharer {
        private(set) var world: LiveWorld!
        private(set) var engine: HandSharing!
        let secrets = InMemorySecretStore()

        init() {
            world = LiveWorld(shares: { [unowned self] _ in
                (
                    { log, telling in
                        let made = HandSharing(log, telling)
                        self.engine = made
                        return made
                    }, secrets
                )
            })
        }

        /// Somebody follows.
        func isFollowed() {
            engine.facts = SharingFacts(
                state: .sharing, reach: .connected,
                followers: [Follower(id: "a", name: "Berta", since: .now, canAdd: false)])
        }
    }

    private let mine = SourceFacts(person: .yours, kind: .libreLinkUp)
    private let theirs = SourceFacts(person: .theirs, kind: .libreLinkUp)

    @Test func onesOwnGoesOutWithEverythingOfIt() async {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(100, minutesAgo: 1)
        await it.world.tell(.why(WhyFacts(state: .sensorQuiet)))
        _ = await it.world.logic.log([it.world.entry(.rapid, 4)])
        #expect(it.engine.lines.first == "goes on on -")
        #expect(
            it.engine.lines.filter { !$0.hasPrefix("look") }.dropFirst() == [
                "history nobody ", "history nobody ", "history me sensor", "all me []", "source me live",
                "sensor me none",
                "new me [100]", "source me noReadings", "entry me 4.0",
            ])
    }

    /// #402: the glucose of the person who is followed next, or was before, never goes out.
    @Test func nothingOfSomebodyElseIsHandedOver() async {
        let it = Sharer()
        await it.world.start(mine, "my account")
        await it.world.reading(100)
        it.engine.clearLines()
        // the same service, another person: the choice comes first, then whose it is
        await it.world.tell(.source(theirs))
        await it.world.tell(.history("their account"))
        await it.world.reading(202)
        await it.world.tell(.sensor(nil))
        await it.world.tell(.why(WhyFacts(state: .offline)))
        await it.world.tell(.treatments(LogFacts(entries: [it.world.entry(.rapid, 9)])))
        _ = await it.world.logic.log([it.world.entry(.carbs, 30)])
        #expect(Set(it.engine.lines) == ["history nobody "])
        #expect(await it.engine.log.changed(in: "their account", since: .distantPast).isEmpty)
        #expect(await it.engine.log.changed(in: "my account", since: .distantPast).isEmpty)
        let entry = SharedEntry(treatment: it.world.entry(.carbs, 10), creator: "x", author: "x")
        #expect(await !it.engine.log.store(entry, in: "their account"))

        // one's own again: the choice alone hands over nothing, and then nothing of theirs
        it.engine.clearLines()
        await it.world.tell(.source(mine))
        await it.world.reading(203)
        #expect(it.engine.lines.isEmpty)
        await it.world.tell(.history("my account"))
        #expect(
            it.engine.lines.contains("history my account libreLinkUp")
                && it.engine.lines.contains("all my account [100]"))
        #expect(!it.engine.lines.contains { $0.contains("20") })
    }

    /// iOS ends the app between the choice and whose glucose it is: what is open then is still the other person's.
    @Test func endedBetweenTheChoiceAndTheHistory() async {
        let it = Sharer()
        await it.world.start(theirs, "their account")
        await it.world.reading(201)
        await it.world.tell(.source(mine))
        it.world.endAndMakeAgain()
        await it.world.start(nil, "my account")
        #expect(!it.engine.lines.contains { $0.contains("their account") || $0.contains("201") })
        #expect(it.engine.lines.contains("history my account libreLinkUp"))
    }

    /// The same account, and only whose it is was said anew.
    @Test func whoseItIsIsSaidAnew() async {
        let it = Sharer()
        await it.world.start(theirs, "account")
        await it.world.reading(150)
        #expect(!it.engine.lines.contains { $0.contains("account") })
        await it.world.tell([.source(mine), .history("account")])
        #expect(it.engine.lines.contains("all account [150]"))
        it.engine.clearLines()
        await it.world.tell(.source(theirs))
        await it.world.reading(151)
        #expect(Set(it.engine.lines) == ["history nobody "])
        await it.world.tell(.history("account"))
        await it.world.reading(152)
        #expect(Set(it.engine.lines) == ["history nobody "])
    }

    /// Another Sukrara's, also when it is called one's own: it goes out from there.
    @Test func whatAnotherSukraraReadsIsNotSentAgain() async {
        let it = Sharer()
        await it.world.start(SourceFacts(person: .yours, kind: .sukrara), "a key")
        await it.world.reading(120)
        #expect(!it.engine.lines.contains { $0.contains("a key") })
    }

    // MARK: an account's log

    /// Who has the glucose from an account keeps the log there too.
    @Test func whatIsDeletedHereIsDeletedForTheFollowers() async {
        let it = Sharer()
        await it.world.start(mine, "my account")
        it.world.desk.takes = .success(())
        let (dose, other) = (it.world.entry(.rapid, 10), it.world.entry(.carbs, 30))
        _ = await it.world.logic.log([dose])
        await it.world.tell(.treatments(LogFacts(entries: [dose, other])))
        #expect(it.engine.lines.contains("entry my account 10.0"))
        it.engine.clearLines()
        var gone = dose
        (gone.del, gone.u) = (true, dose.u + 5000)
        _ = await it.world.logic.log([gone])
        await it.world.tell(.treatments(LogFacts(entries: [other, gone])))
        #expect(it.engine.lines.filter { !$0.hasPrefix("look") } == ["gone my account 10.0"])
        #expect(
            await it.engine.log.changed(in: "my account", since: .distantPast).contains {
                $0.treatment == gone
            })
        // the app is started anew: whoever is allowed then hears of it too, and nothing is told twice
        it.world.endAndMakeAgain()
        await it.world.start(nil, "my account")
        await it.world.tell(.treatments(LogFacts(entries: [other, gone])))
        #expect(await it.engine.log.find(dose.id, in: "my account")?.treatment == gone)
        #expect(!it.engine.lines.contains { $0.hasPrefix("gone") || $0.hasPrefix("entry") })
        // brought back with *Undo*
        it.world.desk.takes = .success(())
        var back = dose
        back.u = gone.u + 5000
        _ = await it.world.logic.log([back])
        await it.world.tell(.treatments(LogFacts(entries: [back, other])))
        #expect(it.engine.lines.last { !$0.hasPrefix("look") } == "entry my account 10.0")
        #expect(it.world.seen.log.entries.first { $0.id == dose.id } == back)
    }

    /// On a Nightscout site somebody else can delete it, also what a follower wrote, and also the last one that is left.
    @Test func whatIsDeletedOnTheSiteIsDeletedForTheFollowers() async {
        let it = Sharer()
        await it.world.start(SourceFacts(person: .yours, kind: .nightscout), "my site")
        it.world.desk.takes = .success(())
        let mine = it.world.entry(.rapid, 3)
        var theirs = it.world.entry(.carbs, 20)
        theirs.o = .follower
        #expect(
            await it.engine.log.store(
                SharedEntry(treatment: theirs, creator: "x", author: "x"), in: "my site"))
        await it.world.tell(.treatments(LogFacts(entries: [mine, theirs])))
        it.engine.clearLines()
        let gone = [mine, theirs].map {
            var one = $0
            (one.del, one.u) = (true, $0.u + 60_000)
            return one
        }
        await it.world.tell(.treatments(LogFacts(entries: gone)))
        #expect(it.engine.lines == ["gone my site 3.0", "gone my site 20.0"])
        #expect(it.world.seen.log.entries.filter { !$0.del }.isEmpty)
        #expect(await it.engine.log.changed(in: "my site", since: .distantPast).map(\.author) == [nil, nil])
    }

    /// A follower deleted it: they all have it from there, and the site's own word for it isn't sent after it.
    @Test func whatAFollowerDeletedIsntToldTwice() async {
        let it = Sharer()
        await it.world.start(SourceFacts(person: .yours, kind: .nightscout), "my site")
        it.world.desk.takes = .success(())
        let mine = it.world.entry(.rapid, 3)
        await it.world.tell(.treatments(LogFacts(entries: [mine])))
        it.engine.clearLines()
        var gone = mine
        (gone.del, gone.u, gone.o) = (true, mine.u + 5000, .follower)
        #expect(
            await it.engine.log.store(SharedEntry(treatment: gone, creator: nil, author: "x"), in: "my site"))
        gone.o = .phone
        await it.world.tell(.treatments(LogFacts(entries: [gone])))
        #expect(!it.engine.lines.contains { $0.hasPrefix("gone") })
    }

    /// A source that lost its file, whose site gave an error, or whose history was deleted here, has less in its log or nothing.
    /// It doesn't say that anything was deleted, and then nobody's doses are taken back.
    @Test func whatIsOnlyMissingIsntDeleted() async {
        let it = Sharer()
        await it.world.start(mine, "my account")
        let (dose, other) = (it.world.entry(.rapid, 3), it.world.entry(.carbs, 20))
        await it.world.tell(.treatments(LogFacts(entries: [dose, other])))
        it.engine.clearLines()
        await it.world.tell(.treatments(LogFacts(entries: [other])))
        await it.world.tell(.treatments(LogFacts()))
        #expect(!it.engine.lines.contains { $0.hasPrefix("gone") })
        let told = await it.engine.log.changed(in: "my account", since: .distantPast)
        #expect(!told.contains { $0.treatment.del })
    }

    /// The account's log calls everything its own; the followers must not see the wearer's name on what one of them wrote.
    @Test func whatAFollowerWroteStaysTheirs() async throws {
        let it = Sharer()
        await it.world.start(mine, "my account")
        it.world.desk.takes = .success(())
        var theirs = it.world.entry(.carbs, 20)
        theirs.o = .follower
        #expect(
            await it.engine.log.store(
                SharedEntry(treatment: theirs, creator: "x", author: "x"), in: "my account"))
        var kept = theirs
        kept.o = .phone
        await it.world.tell(.treatments(LogFacts(entries: [kept])))
        #expect(!it.engine.lines.contains { $0.hasPrefix("entry") })
        let sent = try #require(
            await it.engine.log.changed(in: "my account", since: .distantPast).first)
        #expect(sent == SharedEntry(treatment: theirs, creator: "x", author: "x"))
        // changed on the site, by nobody of these: the followers hear of it
        kept.a = 22
        kept.u += 500
        await it.world.tell(.treatments(LogFacts(entries: [kept])))
        #expect(it.engine.lines.last { !$0.hasPrefix("look") } == "entry my account 22.0")
        // changed here: from now on it is the wearer's word
        var changed = kept
        (changed.a, changed.u) = (25, kept.u + 1000)
        _ = await it.world.logic.log([changed])
        await it.world.tell(.treatments(LogFacts(entries: [changed])))
        #expect(await it.engine.log.find(theirs.id, in: "my account")?.treatment.o == .phone)
        #expect(it.engine.lines.last { !$0.hasPrefix("look") } == "entry my account 25.0")
    }

    // MARK: who followed

    private func following(_ names: String...) -> SharingFacts {
        SharingFacts(
            state: .sharing, reach: .connected,
            followers: names.map { Follower(id: "key of " + $0, name: $0, since: .now, canAdd: false) })
    }

    /// Someone stops by themselves: said until it was seen, also after a start, and then never again.
    @Test func whoLeftIsSaidUntilItIsSeen() async {
        let it = Sharer()
        await it.world.start()
        let left = LeftFollower(id: "b", name: "Berta", at: it.world.clock.now)
        it.engine.facts = SharingFacts(state: .sharing, left: [left])
        #expect(it.world.seen.sharing.left == [left])
        it.world.endAndMakeAgain()
        await it.world.start()
        it.engine.facts = SharingFacts(state: .sharing, left: [left])
        #expect(it.world.seen.sharing.left == [left])
        await it.world.logic.sharing.sawWhoLeft()
        #expect(it.world.seen.sharing.left.isEmpty)
        it.world.endAndMakeAgain()
        await it.world.start()
        let other = LeftFollower(id: "c", name: "Carla", at: it.world.clock.now)
        it.engine.facts = SharingFacts(state: .sharing, left: [left, other])
        #expect(it.world.seen.sharing.left == [other])
        // an invite is made meanwhile: the ones seen before stay seen
        _ = await it.world.logic.sharing.invite(label: "", canAdd: false)
        await it.world.logic.sharing.sawWhoLeft()
        it.engine.facts = SharingFacts(state: .sharing, reach: .connected, left: [left, other])
        #expect(it.world.seen.sharing.left.isEmpty)
    }

    /// The backup brings everything to a new iPhone but the keys: nobody there gets anything, and home says so until they do.
    @Test func aNewIPhoneSaysWhoGetsNothing() async {
        let it = Sharer()
        await it.world.start()
        it.engine.facts = following("Berta", "Pau")
        await it.world.logic.settled()
        it.world.endAndMakeAgain()
        await it.world.start()
        // not known yet, and locked: nobody is lost
        it.engine.facts = SharingFacts(state: .unreadable(passes: true))
        #expect(it.world.seen.sharing.lost.isEmpty)
        it.engine.facts = SharingFacts(state: .never)
        #expect(it.world.seen.sharing.lost == ["Berta", "Pau"])
        await it.world.logic.settled()
        it.world.endAndMakeAgain()
        await it.world.start()
        it.engine.facts = SharingFacts(state: .never)
        #expect(it.world.seen.sharing.lost == ["Berta", "Pau"])
        // the first invite makes a new identity; one follows again
        it.engine.facts = SharingFacts(state: .sharing)
        #expect(it.world.seen.sharing.lost == ["Berta", "Pau"])
        it.engine.facts = following("Berta")
        #expect(it.world.seen.sharing.lost == ["Pau"])
        await it.world.logic.sharing.forgetLost()
        #expect(it.world.seen.sharing.lost.isEmpty)
        it.world.endAndMakeAgain()
        await it.world.start()
        it.engine.facts = following("Berta")
        #expect(it.world.seen.sharing.lost.isEmpty)
    }

    /// Ended for everyone, by the person: nobody is lost with the next iPhone.
    @Test func whoWasRemovedIsNotLost() async {
        let it = Sharer()
        await it.world.start()
        it.engine.facts = following("Berta")
        it.engine.facts = SharingFacts(state: .sharing)
        await it.world.logic.settled()
        it.world.endAndMakeAgain()
        await it.world.start()
        it.engine.facts = SharingFacts(state: .never)
        #expect(it.world.seen.sharing.lost.isEmpty)
    }

    /// With Sukrara in front the iPhone is unlocked: what still can't be read then isn't a matter of a moment.
    @Test func lockedWhileUnlockedIsSaid() async throws {
        let world = LiveWorld()
        var engine: HandSharing!
        var told: [SharingFacts] = []
        let share = LiveShare(
            engine: { log, telling in
                engine = HandSharing(log, telling)
                return engine
            }, log: NoLog(), secrets: InMemorySecretStore(), chosen: KeptSharing(), hold: { _ in {} },
            keep: { _ in true }, note: { _ in }, pause: .milliseconds(5), telling: { told.append($0) })
        engine.facts = SharingFacts(state: .unreadable(passes: true))
        try await Task.sleep(for: .milliseconds(60))
        #expect(told.last?.isStuck == false)  // in a pocket: the lock, as ever
        share.isInFront = true
        for _ in 1...200 where told.last?.isStuck != true {
            try await Task.sleep(for: .milliseconds(5))
        }
        #expect(told.last?.isStuck == true && told.last?.page == .stuck)
        #expect(engine.lines.filter { $0 == "look" }.count >= 2)
        engine.facts = following("Berta")
        #expect(told.last?.isStuck == false && told.last?.page == .people)
        share.isInFront = false
        _ = world
    }

    private final class NoLog: SharedLog {
        func changed(in history: String, since: Date) async -> [SharedEntry] { [] }
        func find(_ id: String, in history: String) async -> SharedEntry? { nil }
        func store(_ entry: SharedEntry, in history: String) async -> Bool { false }
    }

    @Test func aPauseHoldsFromTheFirstWordOfTheNextStart() async {
        let it = Sharer()
        await it.world.start()
        #expect(await it.world.logic.sharing.set(on: false).isSuccess)
        #expect(await it.world.logic.sharing.set(name: "Ana").isSuccess)
        it.world.endAndMakeAgain()
        #expect(it.engine.lines == ["goes on off Ana"])
    }

    @Test func aWaitingInviteKeepsItsLink() async throws {
        let it = Sharer()
        await it.world.start()
        let made = try await it.world.logic.sharing.invite(label: "Berta", canAdd: false).get()
        #expect(it.world.seen.sharing.links == [made.invite.id: made.url])
        it.world.endAndMakeAgain()
        await it.world.start()
        it.engine.facts = SharingFacts(state: .sharing, invites: [made.invite])
        #expect(it.world.seen.sharing.links == [made.invite.id: made.url])
        // used: whoever finds it in the keychain has nothing
        it.engine.facts = SharingFacts(state: .sharing)
        #expect(it.world.seen.sharing.links.isEmpty)
        it.world.endAndMakeAgain()
        await it.world.start()
        it.engine.facts = SharingFacts(state: .sharing, invites: [made.invite])
        #expect(it.world.seen.sharing.links.isEmpty)
    }

    // MARK: asleep

    /// The alarm first, then the relays; the time that iOS gave goes back once a relay has it.
    @Test func theAlarmComesFirstAndTheTimeGoesBack() async {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(100)
        #expect(it.world.held.taken(for: "sharing") == 0)  // nobody follows: nothing to wait for
        it.isFollowed()
        var order: [String] = []
        it.world.notifier.heard = { firing, _ in
            order.append("rings, handed over: \(it.engine.lines.contains("new me [60]"))")
        }
        await it.world.reading(60)
        #expect(order == ["rings, handed over: false"])
        #expect(it.engine.lines.contains("new me [60]") && it.engine.alerts.map(\.kind) == ["low"])
        await it.world.logic.wake(atMost: 0)
        #expect(it.world.held.taken(for: "sharing") > 0 && it.world.held.open == 0)
    }

    /// No internet for hours: the battery isn't spent on waiting, and the relays are tried again.
    @Test func withoutInternetTheWaitGetsShort() async {
        let it = Sharer()
        await it.world.start()
        it.isFollowed()
        it.engine.isSent = false
        for value in 100...105 {
            await it.world.reading(value)
            await it.world.logic.wake(atMost: 0)
        }
        #expect(it.world.held.open == 0)
        #expect(it.engine.asked == 9)  // twice for each of the first three, then once
    }

    // MARK: the followers' alerts

    /// SPEC §2: this phone's Mute is its own; whoever follows hears what the rules decide.
    @Test func aMuteHereQuietsNobodyElse() async {
        let it = Sharer()
        await it.world.start()
        _ = await it.world.logic.mute(.low, minutes: 60)
        await it.world.reading(62)
        #expect(it.world.notifier.rang.isEmpty)
        #expect(it.engine.alerts.map(\.kind) == ["low"] && it.engine.alerts.first?.fires == true)
        #expect(it.engine.alerts.first?.sgv == 62)
        it.world.clock.advance(by: 300)
        await it.world.reading(110)
        #expect(it.engine.alerts.count == 2 && it.engine.alerts.last?.fires == false)
        #expect(it.engine.alerts.last?.id == it.engine.alerts.first?.id)
    }

    /// SPEC §4: nobody answers a very low here, then somebody does; an app ended meanwhile goes on counting.
    @Test func nobodyAnswersAVeryLow() async {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(48)
        #expect(it.engine.alerts.map(\.kind) == ["very_low"] && it.engine.alerts.first?.esc == nil)
        // iOS ended it and starts it for the next reading: nobody has opened it
        it.world.endAndMakeAgain()
        await it.world.start(opens: false)
        for _ in 1...6 {
            it.world.clock.advance(by: 60)
            await it.world.reading(48)
            it.world.logic.alerts.tick()
        }
        let told = it.engine.alerts.filter { $0.esc != nil }
        #expect(told.count == 1 && told.first?.esc ?? 0 >= 5)
        _ = await it.world.logic.log([it.world.entry(.carbs, 15)])
        #expect(it.engine.alerts.last?.answered == true)
    }

    /// SPEC §1 "After a start of the app" (#406): a very low that was over while Sukrara was gone goes from the followers' phones too, with
    /// the wait for an answer. One that goes on is a new alert there, and *no response* follows after a whole wait of its own.
    @Test(arguments: [true, false]) func whatIsOverAfterAStartGoesForTheFollowersToo(goesOn: Bool) async {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(48)
        let first = it.engine.alerts.first?.id
        it.world.endAndMakeAgain()
        // its glucose is too old by then, and it isn't no data yet
        it.world.clock.advance(by: 17 * 60)
        await it.world.start(opens: false)
        #expect(it.engine.alerts.map(\.id) == [first] && it.engine.alerts.first?.fires == false)
        // once, whatever starts it again
        it.world.endAndMakeAgain()
        await it.world.start(opens: false)
        #expect(it.engine.alerts.isEmpty)
        for _ in 1...4 {
            await it.world.reading(goesOn ? 48 : 110)
            it.world.logic.alerts.tick()
            it.world.clock.advance(by: 60)
        }
        #expect(it.engine.alerts.map(\.kind) == (goesOn ? ["very_low"] : []))
        #expect(it.engine.alerts.first?.id != first && !it.engine.alerts.contains { $0.esc != nil })
        for _ in 1...3 {
            await it.world.reading(goesOn ? 48 : 110)
            it.world.logic.alerts.tick()
            it.world.clock.advance(by: 60)
        }
        #expect(it.engine.alerts.filter { $0.esc != nil }.count == (goesOn ? 1 : 0))
    }

    /// What is kept of their alerts, damaged: each number in it out of all sense once. The app goes on, and a very low rings there.
    @Test func anAbsurdNumberInWhatIsKeptOfTheirs() async throws {
        let it = Sharer()
        await it.world.start()
        for _ in 1...7 {
            await it.world.reading(48)
            it.world.logic.alerts.tick()
            it.world.clock.advance(by: 60)
        }
        #expect(it.engine.alerts.contains { $0.esc != nil })
        let file = LiveFiles(paths: SukraraPaths(home: it.world.home)).followersAlerts
        let good = try Data(contentsOf: file)
        #expect(StoreFiles.makesSense(good))
        let odd = OddNumbers.variants(try JSONSerialization.jsonObject(with: good), texts: false)
        #expect(odd.count > 100)
        for v in odd {
            OddNumbers.running("the followers' alerts: \(v.what)")
            it.world.endAndMakeAgain()
            let data = try JSONSerialization.data(withJSONObject: v.message)
            try data.write(to: file)
            await it.world.start(opens: false)
            await it.world.reading(48)
            it.world.logic.alerts.tick()
            if !StoreFiles.makesSense(data) { #expect(it.engine.alerts.map(\.kind) == ["very_low"], "\(v.what)") }
        }
    }

    /// Sukrara was gone for hours, twice, with nothing new between: the source is asked first, for the followers as here.
    @Test func noDataWaitsForTheSourceAfterEveryStart() async {
        let it = Sharer()
        await it.world.start(mine)
        await it.world.reading(110)
        for _ in 1...2 {
            it.world.endAndMakeAgain()
            it.world.clock.advance(by: 3 * 3600)
            await it.world.start(nil, opens: false)
            it.world.logic.alerts.tick()
            it.world.followersWake.ring()
            #expect(it.engine.alerts.isEmpty && it.world.notifier.rang.isEmpty)
        }
        // open, it hears the source, and nothing comes
        it.world.logic.cameToFront()
        for _ in 1...4 {
            it.world.clock.advance(by: 60)
            it.world.logic.alerts.tick()
        }
        #expect(it.engine.alerts.map(\.kind) == ["no_data"])
        #expect(it.world.notifier.rang.count == 1)
    }

    /// SPEC §4 and #372: a call that ends, an alarm that is stopped or an unlock brings Sukrara to the front, and that is nobody.
    @Test func onlyAPersonAnswersAVeryLow() async {
        let it = Sharer()
        await it.world.start()
        it.world.logic.touched()
        await it.world.reading(48)
        func pass(_ minutes: Int) async {
            for _ in 1...minutes {
                it.world.clock.advance(by: 60)
                await it.world.reading(48)
                it.world.logic.alerts.tick()
            }
        }
        await pass(2)
        it.world.logic.cameToFront()
        // still the time in front in which somebody touched it before the low
        await pass(4)
        #expect(it.engine.alerts.filter { $0.esc != nil }.count == 1)
        #expect(it.engine.alerts.last?.answered == false)
        let rang = it.world.notifier.rang
        it.world.logic.touched()
        #expect(it.engine.alerts.last?.answered == true)
        #expect(it.world.notifier.rang == rang)
    }

    @Test func aTouchAnswersOnceForEachTimeInFront() async {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(48)
        it.world.logic.touched()
        for _ in 1...7 {
            it.world.clock.advance(by: 60)
            await it.world.reading(48)
            it.world.logic.alerts.tick()
        }
        #expect(!it.engine.alerts.contains { $0.esc != nil })
    }

    /// The Live Activity's and the widgets' link says that somebody tapped them, and so does every other one.
    @Test(arguments: [SukraraIDs.Link.panel, "https://sukrara.mauri.app/join#0123456789abcdefghijklmnopqrstuv"])
    func aTappedLinkAnswersAVeryLow(link: String) async throws {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(48)
        let model = AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone())
        model.tellsOpened = { it.world.logic.opened() }
        model.open(try #require(URL(string: link)))
        for _ in 1...7 {
            it.world.clock.advance(by: 60)
            await it.world.reading(48)
            it.world.logic.alerts.tick()
        }
        #expect(!it.engine.alerts.contains { $0.esc != nil })
    }

    /// iOS had ended Sukrara, and a tap on the notification or its *Mute* starts it: that comes before the history is open.
    @Test(arguments: [true, false]) func anAnswerThatStartsTheApp(isOpened: Bool) async {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(48)
        it.world.endAndMakeAgain()
        if isOpened {
            it.world.logic.opened()
        } else {
            it.world.logic.alerts.perform(.mute(.low, minutes: 30))
        }
        await it.world.start(opens: false)
        for _ in 1...7 {
            it.world.clock.advance(by: 60)
            await it.world.reading(48)
            it.world.logic.alerts.tick()
        }
        #expect(!it.engine.alerts.contains { $0.esc != nil })
    }

    /// What follows of the settings is what the schema mirrors, and the followers' devices read it back as it is.
    @Test func theSettingsAreReadBackAsTheyAre() async throws {
        let it = Sharer()
        await it.world.start()
        var look = LookFacts()
        look.config.bands.low = 75
        look.config.bands.high = 190
        look.config.hours = 6
        look.config.metricsShown = 1
        look.config.side = false
        look.config.lastOn = false
        look.config.gridHours = 0
        look.config.ringMarks = false
        #expect(await it.world.logic.set(look: look).isSuccess)
        var alerts = AlertSettings()
        alerts[.low].threshold = 80
        #expect(await it.world.logic.set(alerts: alerts).isSuccess)
        let sent = try #require(it.engine.settings)
        let theirs = try #require(
            WearerSettings(json: #"{"graph":\#(sent.graph),"alerts":\#(sent.alerts)}"#, wearer: nil))
        #expect(GraphConfig.theirs(theirs) == look.config)
        #expect(theirs.number("alerts.threshold.low") == 80)
    }
}

extension Result where Success == Void {
    fileprivate var isSuccess: Bool { if case .success = self { true } else { false } }
}
