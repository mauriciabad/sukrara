// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare
import Testing

@testable import PhoneModel

/// What Siri, Shortcuts and Spotlight are answered, over the real hub. The sentences themselves are the Mac's tests'
/// (`AssistantAnswerTests`); here: that they are made of what this iPhone shows.
@MainActor struct SiriAskedTests {
    private struct Asked {
        let world: LiveWorld
        let model: AppModel
        /// What is still to come isn't waited for, but where the test says so.
        var patience: TimeInterval = 0

        init(_ world: LiveWorld = LiveWorld()) {
            self.world = world
            model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
        }

        func start(_ source: SourceFacts = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)) async {
            await world.logic.settled()
            await world.tell(.source(source))
            await world.tell(.history("me"))
            // whom it follows says at once how their alerts are; before that no reading of theirs counts
            if source.isLinked { await world.tell([.link(LinkFacts(state: .following)), .wearer(.empty)]) }
        }
        /// Their Sukrara's log has come to its end, or a connection began and it hasn't yet.
        func theirLog(isRead: Bool) async {
            var snapshot = FollowerSnapshot.empty
            snapshot.treatmentsRead = isRead
            await world.tell(.wearer(snapshot))
        }
        func theirsIsHere() async { if model.source.isLinked { await theirLog(isRead: true) } }
        func asked(_ sees: AskedGlucose.InSight, _ language: Language = .en) -> AskedGlucose {
            AskedGlucose(logic: world.logic, model: model, sees: { sees }, patience: patience, words: language.words)
        }
        func ask(_ question: AssistantQuestion, _ language: Language = .en) async -> AssistantReply {
            await asked(.all, language).answer(question)
        }
        /// The site and the pump's account have just read their treatments of more than a day.
        func accountsAreRead(bothWays: Bool = true) async {
            let read = world.clock.now.addingTimeInterval(-90_000)...world.clock.now
            await world.tell(
                .accounts(
                    AccountFacts(known: [
                        .nightscout: Account(
                            login: "ns.example.org", bothWays: bothWays, treatmentsRead: bothWays ? read : nil),
                        .careLink: Account(login: "ana@example.org", treatmentsRead: read),
                    ])))
        }
    }

    enum Language: CaseIterable, Sendable {
        case en, es
        var words: CardWords { self == .en ? .en : .es }
        func callAsFunction(_ en: String, _ es: String) -> String { self == .en ? en : es }
    }

    @Test func theGlucoseNowHasItsAge() async {
        let it = Asked()
        await it.start()
        await it.world.reading(112)
        it.world.clock.advance(by: 130)
        let reply = await it.ask(.now)
        #expect(!reply.error)
        #expect(reply.text.hasPrefix("Glucose: 112 milligrams per decilitre"), "\(reply.text)")
        #expect(reply.text.contains("2 min ago"))
        #expect(reply.text.contains("Measured at"))
    }

    /// An old value is no answer: Siri says why there is none.
    @Test func withoutAValueThereIsNoGlucoseInTheAnswer() async {
        let it = Asked()
        await it.start()
        await it.world.reading(112)
        it.world.clock.advance(by: 60 * 60)
        let reply = await it.ask(.now)
        #expect(reply.error)
        #expect(!reply.text.contains("112"), "\(reply.text)")
    }

    /// The new readings are dropped, so the last one looks newer than it is (`SourceClock`): the card says so above it, Siri says no
    /// value at all.
    @Test(arguments: Language.allCases) func withThisClockBehindNothingIsTold(_ language: Language) async {
        let it = Asked()
        await it.start(.theirs(.nightscout))
        await it.world.reading(112)
        await it.world.tell(.why(WhyFacts(state: .account(.clockBehind(minutes: 30)))))
        for question in [AssistantQuestion.now, .period(.today), .day] {
            let reply = await it.ask(question, language)
            #expect(reply.error && !reply.text.contains("112"), "\(reply.text)")
            #expect(
                reply.text.contains(language("clock is behind", "reloj de este dispositivo va atrasado")),
                "\(reply.text)")
        }
    }

    /// Nothing was logged here. Each source: what this iPhone can say of the rest, with its glucose new and with it three hours old.
    @Test(arguments: Language.allCases) func noneIsOnlySaidWhereItIsKnown(_ language: Language) async {
        let none = language("none, or they weren't logged.", "ninguno, o no se registraron.")
        let unknown = language("can't know what was logged", "no puede saber qué se registró")
        let missing = language("may be missing", "puede faltar lo registrado")
        let since = language("No reading has come from Ana since", "No ha llegado ninguna lectura de Ana desde el")
        let upTo = language(", up to ", ", hasta el ")
        for source in SourceFacts.every {
            let it = Asked()
            await it.start(source)
            await it.world.tell(.name(source.person == .theirs ? "Ana" : nil))
            await it.world.reading(112)
            await it.accountsAreRead()
            if source.isLinked { await it.theirLog(isRead: true) }
            let new = await it.ask(.day, language)
            it.world.clock.advance(by: 3 * 3600)
            let old = await it.ask(.day, language), hour = await it.ask(.treatments(hours: 1, kind: nil), language)
            let what = "\(source.kind!) \(source.person!): \(new.text) | \(old.text) | \(hour.text)"
            switch source.kind! {
            case .sensor:
                #expect(
                    [new, old, hour].allSatisfy { !$0.error && $0.text.hasSuffix(none) && !$0.text.contains(missing) },
                    "\(what)")
            case .libreLinkUp, .dexcomShare, .lanJuggluco:
                #expect([new, old, hour].allSatisfy { $0.error && $0.text.contains(unknown) }, "\(what)")
            case .careLink, .nightscout, .sukrara:
                #expect(!new.error && new.text.hasSuffix(none) && !new.text.contains(missing), "\(what)")
                #expect(!old.error && old.text.contains(upTo) && old.text.hasSuffix(none), "\(what)")
                #expect(hour.error && hour.text.contains(unknown) && !hour.text.contains(none), "\(what)")
                if source.person == .theirs { #expect(old.text.hasPrefix(since), "\(what)") }
            }
        }
    }

    /// Following a Sukrara, iOS woke this iPhone just now: the glucose is here and the treatments may still be on their way. What is known
    /// is told, never as if it were all; with nothing known it isn't *none*. Once the log was read to its end it is.
    @Test(arguments: Language.allCases) func whatIsStillOnItsWayIsNotNone(_ language: Language) async {
        let missing = language("the newest may be missing", "puede faltar lo más reciente")
        let none = language("none, or", "ninguno, o")
        for source in SourceFacts.every where source.isLinked {
            let it = Asked()
            await it.start(source)
            await it.world.reading(112)
            let empty = await it.ask(.day, language)
            #expect(empty.error && empty.text.contains(missing) && !empty.text.contains(none), "\(empty.text)")
            #expect(it.model.isLogOnItsWay)
            await it.world.tell(.treatments(LogFacts(entries: [it.world.entry(.rapid, 4, minutesAgo: 300)])))
            let older = await it.ask(.day, language), hour = await it.ask(.treatments(hours: 1, kind: nil), language)
            #expect(!older.error && older.text.hasPrefix(language("What was logged", "Puede que")), "\(older.text)")
            #expect(older.text.contains(missing), "\(older.text)")
            #expect(older.text.contains(language("In total of these", "En total de estos")), "\(older.text)")
            #expect(hour.error && hour.text.contains(missing), "\(hour.text)")
            await it.theirLog(isRead: true)
            let all = await it.ask(.day, language), quiet = await it.ask(.treatments(hours: 1, kind: nil), language)
            #expect(!all.error && !all.text.contains(missing), "\(all.text)")
            #expect(all.text.contains(language("In total:", "En total:")), "\(all.text)")
            #expect(!quiet.error && quiet.text.contains(none), "\(quiet.text)")
            // the connection was lost, or iOS let it sleep
            await it.theirLog(isRead: false)
            #expect(await it.ask(.treatments(hours: 1, kind: nil), language).error)
        }
    }

    /// The newest dose comes a moment after the glucose: the answer waits for it.
    @Test func theAnswerWaitsForTheirLog() async {
        var it = Asked()
        it.patience = 4
        await it.start(.theirs(.sukrara))
        await it.world.reading(112)
        let world = it.world, dose = it.world.entry(.rapid, 6, minutesAgo: 20)
        let coming = Task {
            try? await Task.sleep(for: .milliseconds(300))
            var snapshot = FollowerSnapshot.empty
            snapshot.treatmentsRead = true
            await world.tell([.treatments(LogFacts(entries: [dose])), .wearer(snapshot)])
        }
        let reply = await it.ask(.day)
        await coming.value
        #expect(!reply.error && reply.text.contains("In total: rapid insulin 6 units"), "\(reply.text)")
    }

    /// The site's glucose comes and its treatments don't (that part of the read failed, or not yet): nobody knows what was logged.
    /// With *Treatments both ways* off they never come.
    @Test(arguments: Language.allCases) func treatmentsNotReadAreNotKnown(_ language: Language) async {
        let unknown = language("can't know what was logged", "no puede saber qué se registró")
        for kind in [PhoneModel.SourceKind.nightscout, .careLink] {
            let it = Asked()
            await it.start(.theirs(kind))
            await it.world.reading(112)
            let unread = await it.ask(.day, language)
            #expect(unread.error && unread.text.contains(unknown), "\(unread.text)")
        }
        let it = Asked()
        await it.start(.theirs(.nightscout))
        await it.world.reading(112)
        await it.accountsAreRead(bothWays: false)
        let off = await it.ask(.day, language)
        #expect(off.error && off.text.contains(unknown), "\(off.text)")
    }

    /// A pump beside this iPhone's sensor: its boluses aren't in the log, so an empty one isn't *none*.
    @Test(arguments: Language.allCases) func aPumpsBolusesArentNone(_ language: Language) async {
        let it = Asked()
        await it.start()
        await it.world.reading(112)
        var pump = PumpFacts()
        pump.at = it.world.clock.now
        await it.world.tell(.pumpUse(pump))
        let empty = await it.ask(.day, language)
        #expect(empty.error && empty.text.contains(language("other devices", "otros dispositivos")), "\(empty.text)")
        _ = await it.world.logic.log([it.world.entry(.rapid, 4, minutesAgo: 60)])
        let one = await it.ask(.day, language)
        #expect(
            !one.error
                && one.text.contains(language("What the pump gives by itself", "Lo que la bomba pone por sí sola")),
            "\(one.text)")
        #expect(one.text.contains(language("In total of these", "En total de estos")), "\(one.text)")
    }

    /// Nobody is told a site's address or an email, whatever is asked.
    @Test(arguments: Language.allCases) func noAddressIsTold(_ language: Language) async {
        for source in SourceFacts.every where source.person == .theirs {
            let it = Asked()
            await it.start(source)
            await it.world.tell(.name("ana@example.org"))
            await it.accountsAreRead()
            await it.world.tell(.why(WhyFacts(state: .account(.unreachable))))
            func ask() async {
                for question in [AssistantQuestion.now, .period(.today), .day] {
                    let said = await it.ask(question, language).text
                    #expect(!said.contains("example"), "\(said)")
                    #expect(
                        said.contains(language("the person you follow", "la persona a la que sigues")),
                        "not said that it is another's: \(said)")
                }
            }
            await it.world.reading(112)
            await ask()
            it.world.clock.advance(by: 3 * 3600)
            await ask()
        }
    }

    /// Between five and twenty minutes the value is still said, as an old one and with its age; after that not at all.
    @Test(arguments: Language.allCases) func anOldValueHasItsAge(_ language: Language) async {
        for source in SourceFacts.every {
            let it = Asked()
            await it.start(source)
            await it.world.reading(112)
            it.world.clock.advance(by: 19 * 60)
            let old = await it.ask(.now, language)
            #expect(!old.error && old.text.contains("112"), "\(old.text)")
            #expect(old.text.contains(language("19 min ago", "hace 19 min")), "\(old.text)")
            it.world.clock.advance(by: 2 * 60)
            let gone = await it.ask(.now, language)
            #expect(gone.error && !gone.text.contains("112"), "\(gone.text)")
        }
    }

    /// Locked with a Lock Screen widget, which has no name: the glucose is said, that it is another person's too, and not whose.
    @Test(arguments: Language.allCases) func aLockedIPhoneNamesNobodyItsLockScreenDoesnt(_ language: Language) async {
        let it = Asked()
        await it.start(.theirs(.libreLinkUp))
        await it.world.tell(.name("Ana"))
        await it.world.reading(112)
        let locked = await it.asked(.nameless, language).answer(.now).text
        #expect(
            locked.hasPrefix(
                language("Glucose of the person you follow: 112", "Glucosa de la persona a la que sigues: 112")),
            "\(locked)")
        let aloud = await it.asked(.nameless, language).aloud()
        #expect(aloud.hasPrefix(language("The person you follow: 112", "La persona a la que sigues: 112")), "\(aloud)")
        #expect(!locked.contains("Ana") && !aloud.contains("Ana"))
        #expect(await it.ask(.now, language).text.contains("Ana"))
        #expect(await it.asked(.all, language).aloud().hasPrefix("Ana: "))
    }

    /// Locked, and its Lock Screen shows no glucose: it isn't told there either.
    @Test func aLockedIPhoneTellsOnlyWhatItsLockScreenShows() async {
        let it = Asked()
        await it.start()
        await it.world.reading(112)
        let reply = await it.asked(.nothing).answer(.now)
        #expect(reply.error)
        #expect(reply.text == "Unlock the iPhone first: its Lock Screen shows no glucose.")
        #expect(await it.asked(.nothing).aloud() == reply.text)
    }

    /// *Read Glucose Aloud*: with no name (Nightscout and Dexcom Share never have one), or with an address in its place, another
    /// person's value isn't left bare as if it were yours.
    @Test(arguments: Language.allCases) func aloudAnothersIsNeverAsIfItWereYours(_ language: Language) async {
        for source in SourceFacts.every {
            let it = Asked()
            await it.start(source)
            await it.world.reading(112)
            for name in [nil, "ana@example.org"] {
                await it.world.tell(.name(name))
                let said = await it.asked(.all, language).aloud()
                let begins =
                    source.person == .theirs ? language("The person you follow: ", "La persona a la que sigues: ") : ""
                #expect(said.hasPrefix(begins + "112"), "\(source.kind!) \(source.person!): \(said)")
            }
        }
    }

    /// LibreLinkUp's and CareLink's names are first and last name: aloud, in a shop, no surname. A first name of two words stays whole.
    @Test(arguments: Language.allCases) func noSurnameIsSaid(_ language: Language) async {
        for kind in [PhoneModel.SourceKind.libreLinkUp, .careLink] {
            for (name, first) in [("María José García López", "María José"), ("Ana García", nil)] {
                let it = Asked()
                await it.start(.theirs(kind))
                await it.world.tell(.name(name, first: first))
                await it.world.reading(112)
                await it.accountsAreRead()
                #expect(it.model.glucose.name == name, "the screens have it whole")
                var said = [await it.asked(.all, language).aloud()]
                for question in [AssistantQuestion.now, .period(.today), .day] {
                    said.append(await it.ask(question, language).text)
                }
                it.world.clock.advance(by: 3 * 3600)
                said.append(await it.ask(.day, language).text)
                for text in said {
                    #expect(text.contains(first ?? "Ana") && !text.contains("García"), "\(text)")
                }
                let log = LogOwner(followed: it.model.followedAloud).line
                #expect(log?.contains("García") == false && log?.contains(first ?? "Ana") == true, "\(log ?? "-")")
            }
        }
    }

    /// The followed Sukrara's name is what its person calls themselves: whole.
    @Test func aSukrarasNameStaysWhole() async {
        let it = Asked()
        await it.start(.theirs(.sukrara))
        await it.world.tell(.name("Escola del Mar"))
        await it.world.reading(112)
        #expect(await it.ask(.now).text.hasPrefix("Escola del Mar's glucose: 112"))
    }

    /// Each source has a log of its own: what was logged while another one was read is in that one's, in this same app. A day later it
    /// no longer matters.
    @Test(arguments: Language.allCases) func afterAChangeOfSourceNoneIsOnlySaidSinceThen(_ language: Language) async {
        let none = language("none, or they weren't logged.", "ninguno, o no se registraron.")
        let missing = language("What was logged before", "Puede faltar lo registrado antes del")
        for source in SourceFacts.every where ![.libreLinkUp, .dexcomShare, .lanJuggluco].contains(source.kind!) {
            let it = Asked()
            await it.start(SourceFacts(person: .yours, kind: .libreLinkUp))
            await it.world.reading(112)
            _ = await it.world.logic.log([it.world.entry(.rapid, 6, minutesAgo: 1)])
            it.world.clock.advance(by: 30 * 60)
            var changed = source
            changed.since = it.world.clock.now
            await it.world.tell([.source(changed), .history("the new one's")])
            if changed.isLinked {
                await it.world.tell([.link(LinkFacts(state: .following)), .wearer(.empty)])
            }
            it.world.clock.advance(by: 60 * 60)
            await it.world.reading(110)
            await it.accountsAreRead()
            await it.theirsIsHere()
            let soon = await it.ask(.day, language)
            #expect(!soon.error && soon.text.hasPrefix(missing) && soon.text.hasSuffix(none), "\(soon.text)")
            it.world.clock.advance(by: 24 * 3600)
            await it.world.reading(110)
            await it.accountsAreRead()
            await it.theirsIsHere()
            let later = await it.ask(.day, language)
            #expect(!later.error && !later.text.contains(missing) && later.text.hasSuffix(none), "\(later.text)")
        }
    }

    /// A follower who may add writes in one's own log over the relays: until those gave all of it, an empty log isn't *none* and the
    /// doses there aren't all. Those who only look change nothing.
    @Test(arguments: Language.allCases) func whatAFollowerLoggedMayStillBeOnItsWay(_ language: Language) async {
        let none = language("none, or they weren't logged.", "ninguno, o no se registraron.")
        let missing = language("may not all have arrived yet", "aún no haya llegado todo lo registrado")
        let hand = HandEngines()
        let it = Asked(LiveWorld(shares: hand.shares))
        await it.start()
        await it.world.reading(112)
        hand.isFollowed()
        hand.engine.isAdded = false
        let onlyLooks = await it.ask(.day, language)
        #expect(
            !onlyLooks.error && onlyLooks.text.hasSuffix(none) && !onlyLooks.text.contains(missing), "\(onlyLooks.text)"
        )

        hand.engine.facts.followers[0].canAdd = true
        let empty = await it.ask(.day, language)
        #expect(empty.error && empty.text.contains(missing) && !empty.text.contains(none), "\(empty.text)")
        _ = await it.world.logic.log([it.world.entry(.rapid, 2, minutesAgo: 60)])
        let one = await it.ask(.day, language)
        #expect(!one.error && one.text.contains(missing), "\(one.text)")
        #expect(one.text.contains(language("In total of these", "En total de estos")), "\(one.text)")

        // the relays give it now: it is in this very answer
        hand.engine.isAdded = true
        hand.engine.adds = [
            (SharedEntry(treatment: it.world.entry(.rapid, 5, minutesAgo: 20), creator: "a", author: "a"), "me")
        ]
        let all = await it.ask(.day, language)
        #expect(!all.error && !all.text.contains(missing), "\(all.text)")
        #expect(
            all.text.contains(language("In total: rapid insulin 7 units", "En total: insulina rápida 7 unidades")),
            "\(all.text)")
    }

    /// Who follows isn't known yet, or can't be read: nor what they logged.
    @Test func withoutTheFollowersNothingIsNone() async {
        for state in [SharingFacts.State.starting, .unreadable(passes: true), .older] {
            let hand = HandEngines()
            let it = Asked(LiveWorld(shares: hand.shares))
            await it.start()
            await it.world.reading(112)
            hand.engine.facts = SharingFacts(state: state)
            let reply = await it.ask(.day)
            #expect(reply.error && reply.text.contains("may not all have arrived yet"), "\(state): \(reply.text)")
        }
    }

    /// CareLink's answers bring new glucose and say nothing of the pump, as with a clock of the pump that is doubted.
    @Test(arguments: Language.allCases) func thePumpsTreatmentsEndWhereCareLinkSpokeForThem(_ language: Language) async
    {
        let it = Asked()
        await it.start(.theirs(.careLink))
        await it.world.reading(112)
        let now = it.world.clock.now
        let read = now.addingTimeInterval(-90_000)...now.addingTimeInterval(-7200)
        await it.world.tell(
            .accounts(AccountFacts(known: [.careLink: Account(login: "ana@example.org", treatmentsRead: read)])))
        let reply = await it.ask(.day, language)
        #expect(
            !reply.error && reply.text.hasPrefix(language("What was logged since", "Puede faltar lo registrado desde")),
            "\(reply.text)")
        #expect(reply.text.contains(language(", up to ", ", hasta el ")), "\(reply.text)")
    }

    /// What was given in the last minutes may still be on its way: each answer about what comes from elsewhere says up to when it knows.
    @Test(arguments: Language.allCases) func theLastMinutesAreNeverPassedOver(_ language: Language) async {
        let asOf = language(", as of ", ", hasta las ")
        for source in SourceFacts.every {
            let it = Asked()
            await it.start(source)
            await it.world.reading(112, minutesAgo: 4)
            await it.accountsAreRead()
            await it.theirsIsHere()
            _ = await it.world.logic.log([it.world.entry(.rapid, 2, minutesAgo: 60)])
            let said = await it.ask(.day, language).text
            let comes = [PhoneModel.SourceKind.careLink, .nightscout, .sukrara].contains(source.kind!)
            #expect(said.contains(asOf) == comes, "\(source.kind!): \(said)")
        }
    }

    @Test func nobodyChosenYetSaysWhatIsMissing() async {
        let it = Asked()
        await it.world.logic.settled()
        await it.world.tell(.source(SourceFacts()))
        for question in [AssistantQuestion.now, .period(.today), .treatments(hours: 24, kind: nil)] {
            let reply = await it.ask(question)
            #expect(reply.error)
            #expect(reply.text.contains("Scan a sensor or choose another source first"), "\(reply.text)")
        }
    }

    @Test func anotherPersonsGlucoseIsNamed() async {
        let it = Asked()
        await it.start(SourceFacts(person: .theirs, kind: .nightscout))
        await it.world.reading(112)
        #expect(await it.ask(.now).text.hasPrefix("Glucose of the person you follow: 112"))
        await it.world.tell(.name("Ana"))
        #expect(await it.ask(.now).text.hasPrefix("Ana's glucose: 112"))
        #expect(await it.ask(.period(.days7)).text.hasPrefix("Ana's glucose"))
        #expect(await it.ask(.treatments(hours: 24, kind: nil)).text.hasPrefix("Ana's logged treatments"))
    }

    /// The Glucose Report's readings, also those that are no longer in what the card holds.
    @Test func aPeriodIsCountedFromWhatIsStored() async throws {
        let it = Asked()
        await it.start()
        for hour in stride(from: 6.0 * 24, through: 0, by: -1) {
            await it.world.reading(hour > 72 ? 250 : 100, minutesAgo: hour * 60)
        }
        let reply = await it.ask(.period(.days7))
        #expect(!reply.error)
        #expect(reply.text.contains("highest 250"), "\(reply.text)")
        #expect(reply.text.contains("lowest 100") || reply.text.contains("Lowest 100"), "\(reply.text)")
    }

    @Test func theLogIsToldWithItsTotals() async {
        let it = Asked()
        await it.start()
        await it.world.reading(112)
        _ = await it.world.logic.log([it.world.entry(.rapid, 4, minutesAgo: 60), it.world.entry(.carbs, 45)])
        let all = await it.ask(.treatments(hours: 24, kind: nil))
        #expect(!all.error)
        #expect(all.text.contains("In total"), "\(all.text)")
        let rapid = await it.ask(.treatments(hours: 24, kind: .rapid))
        #expect(rapid.text.contains("4") && !rapid.text.contains("45"), "\(rapid.text)")
    }
}

nonisolated extension AssistantQuestion {
    fileprivate static let day = AssistantQuestion.treatments(hours: 24, kind: nil)
}

nonisolated extension SourceFacts {
    fileprivate static func theirs(_ kind: PhoneModel.SourceKind) -> SourceFacts {
        SourceFacts(person: .theirs, kind: kind)
    }
    /// Every way glucose comes, one's own and another person's.
    fileprivate static let every =
        [SourceFacts(person: .yours, kind: .sensor, pairing: .paired)]
        + [PhoneModel.SourceKind.libreLinkUp, .dexcomShare, .careLink, .nightscout, .lanJuggluco, .sukrara].flatMap {
            [SourceFacts(person: .yours, kind: $0), theirs($0)]
        }
}
