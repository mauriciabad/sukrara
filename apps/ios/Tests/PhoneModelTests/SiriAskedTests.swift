// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// What Siri, Shortcuts and Spotlight are answered, over the real hub. The sentences themselves are the Mac's tests'
/// (`AssistantAnswerTests`); here: that they are made of what this iPhone shows.
@MainActor struct SiriAskedTests {
    private struct Asked {
        let world = LiveWorld()
        let model: AppModel
        private let asked: AskedGlucose

        init() {
            let world = world
            model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
            asked = AskedGlucose(logic: world.logic, model: model)
        }

        func start(_ source: SourceFacts = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)) async {
            await world.logic.settled()
            await world.tell(.source(source))
            await world.tell(.history("me"))
        }
        func hidden() -> AskedGlucose { AskedGlucose(logic: world.logic, model: model, isHidden: { true }) }
        func ask(_ question: AssistantQuestion) async -> AssistantReply { await asked.answer(question) }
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
    @Test func withThisClockBehindNothingIsTold() async {
        let it = Asked()
        await it.start(SourceFacts(person: .theirs, kind: .nightscout))
        await it.world.reading(112)
        await it.world.tell(.why(WhyFacts(state: .account(.clockBehind(minutes: 30)))))
        for question in [AssistantQuestion.now, .period(.today), .treatments(hours: 24, kind: nil)] {
            let reply = await it.ask(question)
            #expect(
                reply.error && reply.text.contains("clock is behind") && !reply.text.contains("112"), "\(reply.text)")
        }
    }

    /// The site's glucose comes and its treatments don't (that part of the read failed, or not yet): nobody knows what was logged.
    @Test func aSitesTreatmentsAreKnownOnlyOnceRead() async {
        let it = Asked()
        await it.start(SourceFacts(person: .theirs, kind: .nightscout))
        await it.world.reading(112)
        #expect(await it.ask(.treatments(hours: 24, kind: nil)).error)
        let now = it.world.clock.now
        await it.world.tell(
            .accounts(
                AccountFacts(known: [
                    .nightscout: Account(
                        login: "ns.example.org", bothWays: true, treatmentsRead: now.addingTimeInterval(-90_000)...now)
                ])))
        let read = await it.ask(.treatments(hours: 24, kind: nil))
        #expect(!read.error && read.text.hasSuffix("last 24 hours: none, or they weren't logged."), "\(read.text)")
        #expect(!read.text.contains("example.org"))
    }

    /// LibreLinkUp brings no treatments: with none logged on this iPhone nobody knows; one's own log is all there is.
    @Test func whatIsLoggedElsewhereIsntNone() async {
        let it = Asked()
        await it.start(SourceFacts(person: .theirs, kind: .libreLinkUp))
        await it.world.reading(112)
        let theirs = await it.ask(.treatments(hours: 24, kind: nil))
        #expect(theirs.error && theirs.text.contains("can't know what was logged"), "\(theirs.text)")
        await it.start()
        it.world.clock.advance(by: 3 * 3600)
        let own = await it.ask(.treatments(hours: 1, kind: nil))
        #expect(!own.error && own.text == "Treatments logged, last hour: none, or they weren't logged.", "\(own.text)")
    }

    /// Locked, and its Lock Screen shows no glucose: it isn't told there either.
    @Test func aLockedIPhoneTellsOnlyWhatItsLockScreenShows() async {
        let it = Asked()
        await it.start()
        await it.world.reading(112)
        let reply = await it.hidden().answer(.now)
        #expect(reply.error)
        #expect(reply.text == "Unlock the iPhone first: its Lock Screen shows no glucose.")
        #expect(await it.hidden().aloud() == reply.text)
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
        #expect(await it.ask(.now).text.hasPrefix("Glucose from Nightscout: 112"))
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
