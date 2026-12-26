// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// *Where should your alerts ring?* without Sukrara (SPEC §2 "Alert sources"): it makes lows silent, so it holds only while the
/// pump it is about is heard, about one's own glucose; in doubt Sukrara rings.
struct PumpRingsTests {
    private static let night = Date(timeIntervalSince1970: 1_800_003_600)

    /// Somebody whose pump alone rings for a low, asleep: the answer is on the disk.
    private func world(
        _ rings: Set<AlertRinger> = [.pump], about pump: PumpSystem = .miniMed,
        from source: PhoneModel.SourceKind = .careLink
    ) async -> LiveWorld {
        let world = LiveWorld(at: Self.night)
        await world.start(SourceFacts(person: .yours, kind: source))
        var rules = world.logic.alerts.settings
        (rules.rings, rules.ringsPump) = (rings, pump.rawValue)
        rules[.low].repeatMin = 5
        _ = await world.logic.set(alerts: rules)
        world.logic.alerts.plansAhead = true
        await world.reading(110)
        return world
    }

    private func pump(at t: Date) -> PumpState {
        var pump = PumpState()
        pump.source = CareLinkPumpMap.info
        pump.status = PumpStatus(t: Int64(t.timeIntervalSince1970), model: "minimed_780g", algorithm: .pump)
        return pump
    }

    /// Ten minutes of `mgdl`, a reading a minute: longer than a low near its level waits. `pump`: it speaks each time too.
    private func fall(_ world: LiveWorld, to mgdl: Int, pump isHeard: Bool) async {
        world.notifier.clearLines()
        for _ in 0..<10 {
            await world.pass(minutes: 1)
            if isHeard { await world.tell(.pump(pump(at: world.clock.now))) }
            await world.reading(mgdl)
        }
    }

    @Test func whileThePumpIsHeardALowOnlyShows() async {
        let world = await world()
        await world.tell(.pump(pump(at: world.clock.now)))
        await fall(world, to: 62, pump: true)
        #expect(world.notifier.lines.contains("(low)") && !world.notifier.rang.contains("low"))
        // a very low rings whatever was answered
        await fall(world, to: 45, pump: true)
        #expect(world.notifier.rang.contains("very_low"))
    }

    @Test func aPumpNobodyHeardYetSilencesNothing() async {
        let world = await world()
        await fall(world, to: 62, pump: false)
        #expect(world.notifier.rang.contains("low"))
    }

    /// The app was ended with the answer kept: it holds again only once the pump has spoken.
    @Test func afterARestartALowRingsUntilThePumpSpeaks() async {
        let world = await world()
        await world.tell(.pump(pump(at: world.clock.now)))
        #expect(world.logic.alerts.ringSettings.rings == [.pump])
        world.endAndMakeAgain()
        #expect(world.logic.alerts.ringSettings.rings.isEmpty)
        await world.start(SourceFacts(person: .yours, kind: .careLink))
        #expect(world.logic.own.rings == [.pump] && world.logic.alerts.ringSettings.rings.isEmpty)
        await fall(world, to: 62, pump: false)
        #expect(world.notifier.rang.contains("low"))
    }

    @Test func anOldPumpSilencesNothing() async {
        let world = await world()
        await world.tell(.pump(pump(at: world.clock.now.addingTimeInterval(-1800))))
        await fall(world, to: 62, pump: false)
        #expect(world.notifier.rang.contains("low"))
    }

    @Test func anotherPumpOrAnotherPersonsSilencesNothing() async {
        let other = await world(about: .medtrum)
        await other.tell(.pump(pump(at: other.clock.now)))
        #expect(other.logic.alerts.ringSettings.rings.isEmpty)
        await fall(other, to: 62, pump: true)
        #expect(other.notifier.rang.contains("low"))

        let theirs = await world()
        await theirs.tell(.pump(pump(at: theirs.clock.now)))
        await theirs.tell([.source(SourceFacts(person: .theirs, kind: .nightscout)), .history("ana")])
        await theirs.reading(110)
        await fall(theirs, to: 62, pump: true)
        #expect(theirs.notifier.rang.contains("low"))
    }

    /// Whose pump it is was never said, or it is someone else's: P1's hub shows none, and the chosen one alone is no yes.
    @Test func aPumpThatIsNotShownSilencesNothing() async {
        let world = await world(about: .medtrum, from: .dexcomShare)
        await world.tell([
            .pump(.none), .pumpUse(PumpFacts(pump: .medtrum, isAnswered: true, held: .notSaid, person: .yours)),
        ])
        #expect(world.logic.alerts.ringSettings.rings.isEmpty)
        await fall(world, to: 62, pump: false)
        #expect(world.notifier.rang.contains("low"))
    }

    /// iOS ends the app, or lets it sleep: by the time the low repeats the pump's data is old, so what iOS was given before rings.
    @Test func whatIOSRingsByItselfComesOnceThePumpsDataIsOld() async throws {
        let world = await world()
        await world.tell(.pump(pump(at: world.clock.now)))
        await fall(world, to: 62, pump: true)
        let heard = world.clock.now
        let stale = PumpFresh.staleAfterS(everyS: CareLinkPumpMap.info.everyS, delayS: CareLinkPumpMap.info.delayS)
        let lows = world.notifier.ahead.filter { if case .alert(let f, _) = $0.what { f.kind == .low } else { false } }
        #expect(!lows.isEmpty)
        #expect(lows.allSatisfy { $0.at >= heard.addingTimeInterval(TimeInterval(stale)) })
        // and as it was set, not as a notification beside the pump
        let first = try #require(lows.first)
        #expect(world.logic.alerts.ringSettings(at: first.at).rings.isEmpty)
        #expect(world.logic.alerts.ringSettings.rings == [.pump])
    }

    /// The pump speaks again without a reading: what iOS has is planned anew, or it would ring though the pump is heard.
    @Test func aPumpThatSpeaksMovesWhatIOSWasGiven() async throws {
        let world = await world()
        await world.tell(.pump(pump(at: world.clock.now)))
        world.clock.advance(by: 240)
        await fall(world, to: 62, pump: false)
        let before = try #require(world.notifier.ahead.first).at
        #expect(before <= world.clock.now.addingTimeInterval(300), "its data is old: the low repeats aloud")
        await world.tell(.pump(pump(at: world.clock.now)))
        let after = try #require(world.notifier.ahead.first).at
        #expect(after > world.clock.now.addingTimeInterval(300))
    }

    /// Planning anew takes back what iOS has, and it may keep the main thread waiting: the reading that came with the pump's word
    /// is judged first.
    @Test func theReadingComesBeforeAnyNewPlan() async {
        let world = await world()
        await world.tell(.pump(pump(at: world.clock.now)))
        await fall(world, to: 62, pump: true)
        await world.pass(minutes: 1)
        let now = world.clock.now
        var newest: [Date?] = []
        world.notifier.planned = { newest.append(world.logic.readings.newest?.t) }
        await world.tell([.pump(pump(at: now)), .readings([Reading(t: now, mgdl: 45)])])
        #expect(!newest.isEmpty && newest.allSatisfy { $0 == now })
        #expect(world.notifier.rang.contains("very_low"))
    }

    @Test func aPumpThatIsNeverReadHoldsAsLongAsItIsInUse() async {
        let world = await world(about: .tandem, from: .dexcomShare)
        #expect(world.logic.alerts.ringSettings.rings.isEmpty)
        await world.tell(.pumpUse(PumpFacts(pump: .tandem, isAnswered: true, person: .yours)))
        #expect(world.logic.alerts.ringSettings.rings == [.pump])
        await world.tell(.pumpUse(PumpFacts(isAnswered: true, person: .yours)))
        #expect(world.logic.own.rings.isEmpty, "no pump any more: it is asked again with the next one")
    }

    /// A Libre 3 that this iPhone reads itself is no pump's: none can ring for this glucose, so a low rings here and home doesn't
    /// ask. The answer is kept, and counts again with a glucose that the pump gets too.
    @Test func withItsOwnSensorNoPumpRingsForALow() async {
        let world = await world(about: .tandem, from: .dexcomShare)
        let care = world.logic.parts.pump.care
        await world.tell(.pumpUse(PumpFacts(pump: .tandem, isAnswered: true, person: .yours)))
        #expect(world.logic.alerts.ringSettings.rings == [.pump])
        await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        #expect(world.logic.alerts.ringSettings.rings.isEmpty && care.alarmPump == nil)
        await fall(world, to: 62, pump: false)
        #expect(world.notifier.rang.contains("low"))
        await world.logic.settled()
        #expect(world.logic.own.rings == [.pump] && world.logic.own.ringsPump == PumpSystem.tandem.rawValue)

        await world.tell(.source(SourceFacts(person: .yours, kind: .dexcomShare)))
        #expect(world.logic.alerts.ringSettings.rings == [.pump])

        // nobody answered: with one's own sensor home doesn't ask, with the other glucose it does
        var rules = world.logic.own
        (rules.rings, rules.ringsPump) = ([], "")
        _ = await world.logic.set(alerts: rules)
        #expect(care.asksWhereAlertsRing(world.logic.own))
        await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        #expect(!care.asksWhereAlertsRing(world.logic.own))
    }

    /// A Dexcom G7 that this iPhone reads itself is heard by a Tandem or an Omnipod 5 too: the answer counts, and stays.
    @Test func withADexcomOfItsOwnTheAnswerCounts() async {
        let world = await world(about: .tandem, from: .dexcomShare)
        let care = world.logic.parts.pump.care
        await world.tell(.pumpUse(PumpFacts(pump: .tandem, isAnswered: true, person: .yours)))
        let own = SourceFacts(person: .yours, kind: .sensor, pairing: .paired, otherSensor: .dexcomG7)
        await world.tell(.source(own))
        #expect(world.logic.alerts.ringSettings.rings == [.pump] && care.alarmPump == .tandem && !care.isSensorHere)
        await world.logic.settled()
        #expect(world.logic.own.rings == [.pump] && world.logic.own.ringsPump == PumpSystem.tandem.rawValue)

        // back to a Libre 3 it doesn't count, and with the G7 again it does
        await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        #expect(world.logic.alerts.ringSettings.rings.isEmpty && care.alarmPump == nil)
        await world.tell(.source(own))
        #expect(world.logic.alerts.ringSettings.rings == [.pump])

        // nobody answered: home asks
        var rules = world.logic.own
        (rules.rings, rules.ringsPump) = ([], "")
        _ = await world.logic.set(alerts: rules)
        #expect(care.asksWhereAlertsRing(world.logic.own))
    }

    /// One's own glucose from one's own other phone: that one rings by its own answer, this one as it is set.
    @Test func onASecondPhoneNoPumpRingsInstead() async {
        let world = await world(from: .careLink)
        await world.tell(.pump(pump(at: world.clock.now)))
        #expect(world.logic.alerts.ringSettings.rings == [.pump])
        await world.tell(.source(SourceFacts(person: .yours, kind: .sukrara)))
        #expect(world.logic.alerts.ringSettings.rings.isEmpty)
    }

    // MARK: asked first

    /// Whether the page asks before `rings` takes the place of `old`; without a question it must be kept.
    private func asks(_ old: Set<AlertRinger>, _ rings: Set<AlertRinger>, low: AlertRule? = nil) async -> Quieter? {
        let model = DebugScene.pump.model()
        var rules = model.alerts.rules
        rules.rings = old
        if let low { rules[.low] = low }
        rules.night = NightSettings()
        #expect(await model.set(alerts: rules) == nil)
        let draft = AlertsDraft(model)
        var new = rules
        new.rings = rings
        draft.change(to: new, by: .rings)
        let asked = draft.asked
        for _ in 0..<20 { await Task.yield() }
        if asked != nil { #expect(model.alerts.rules.rings == old, "nothing is kept before the yes") }
        return asked?.what
    }

    @Test func lowsWithoutASoundAreAskedFirst() async {
        for old: Set<AlertRinger> in [[], [.sukrara], [.pump, .sukrara]] {
            #expect(await asks(old, [.pump])?.lowsByPump == .silent)
            #expect(await asks(old, [.app])?.lowsByPump == .silent)
        }
        // beside the pump one that is a notification still comes as one; from the pump alone to its app alone nothing gets quieter
        #expect(await asks([], [.pump, .sukrara]) == nil)
        #expect(await asks([.pump], [.pump, .app]) == nil)
        #expect(await asks([.pump], []) == nil)
        var off = AlertRule.defaults(.low)
        off.on = false
        #expect(await asks([], [.pump], low: off) == nil)
    }

    /// Beside Sukrara the pump takes the alarm from a low: in silent mode and a Focus it isn't heard then.
    @Test func aLowThatLosesItsAlarmToThePumpIsAskedFirst() async {
        var alarm = AlertRule.defaults(.low)
        alarm.alarm = true
        for rings: Set<AlertRinger> in [[.pump, .sukrara], [.app, .sukrara]] {
            #expect(await asks([], rings, low: alarm) == Quieter(losses: [], lowsByPump: .notification))
        }
        // it was a notification beside the other one already
        #expect(await asks([.app, .sukrara], [.pump, .app, .sukrara], low: alarm) == nil)
        #expect(await asks([.pump], [.pump, .sukrara], low: alarm) == nil)
        alarm.on = false
        #expect(await asks([], [.pump, .sukrara], low: alarm) == nil)
    }

    /// Only at night like an alarm: asked as well. Where iOS allows no alarms there is none to lose.
    @Test func anAlarmOfTheNightIsAskedToo() {
        var old = AlertSettings()
        old.night = old.nightOrDay
        old.night.on = true
        old[.low].alarm = false
        old.night[.low].alarm = true
        var new = old
        new.rings = [.pump, .sukrara]
        #expect(Quieter.from(old, to: new, alarmsAllowed: true)?.lowsByPump == .notification)
        #expect(Quieter.from(old, to: new, alarmsAllowed: false) == nil)
    }

    /// Who rings for a low then; and nothing that isn't so for this pump and these alerts.
    @Test func theQuestionSaysWhoRingsThen() throws {
        func text(_ pump: PumpSystem, _ rings: Set<AlertRinger> = [.pump], veryLow: Bool = true) throws -> String {
            var old = AlertSettings()
            old.night = NightSettings()
            old[.low].alarm = true
            old[.veryLow].on = veryLow
            var new = old
            (new.rings, new.ringsPump) = (rings, pump.rawValue)
            let what = try #require(Quieter.from(old, to: new, alarmsAllowed: true))
            #expect(what.losses.isEmpty && !what.allOff && what.lowWaits == nil)
            return Words.text(AlertsDraft.Asked(by: .rings, what: what, before: old, rules: new))
        }
        let read = try text(.miniMed)
        #expect(read.contains("without a sound") && read.contains("a very low") == false && read.contains("A very low"))
        #expect(read.contains("data stops, every alert rings"))
        for unread in [PumpSystem.tandem, .tandemMobi, .other] {
            let said = try text(unread)
            #expect(!said.contains("data stops") && said.contains("can’t read this pump"))
        }
        #expect(try text(.miniMed, veryLow: false).contains("a very low makes no sound either"))
        let beside = try text(.miniMed, [.pump, .sukrara])
        #expect(beside.contains("as a notification") && beside.contains("A very low still rings"))
        #expect(try !text(.miniMed, [.pump, .sukrara], veryLow: false).contains("still rings"))
    }

    /// The page of a low says that only the pump rings for it, and *Try It* makes no sound then; the very low's as before.
    @Test func theLowsOwnPageSaysThatThePumpRings() {
        var rules = AlertSettings()
        rules[.low].alarm = true
        rules[.veryLow].alarm = true
        func reach(_ kind: AlertKind, _ preset: RingPreset) -> Reach {
            rules.reach(kind, atNight: false, alarmsAllowed: true, by: preset)
        }
        #expect(
            reach(.low, .quiet) == .silent && reach(.low, .beside) == .notification && reach(.low, .asSet) == .alarm)
        for preset in [RingPreset.quiet, .beside] {
            #expect(reach(.veryLow, preset) == .alarm)
            #expect(Words.byPump(.veryLow, rules, preset) == nil && Words.byPump(.low, rules, preset) != nil)
            #expect(rules.asItComes(.veryLow, by: preset) == rules)
        }
        #expect(rules.asItComes(.low, by: .quiet).soundPack(for: .low) == "none")
        #expect(rules.asItComes(.low, by: .beside) == rules && Words.byPump(.low, rules, .asSet) == nil)
        // and never on the wrist
        let wrist = WristAlerts(rules, alarmsAllowed: true, by: .quiet)
        #expect(!(wrist.byDay + wrist.atNight).contains(.low))
    }
}
