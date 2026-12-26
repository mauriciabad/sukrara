// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import Testing

@testable import PhoneModel

/// The hub: what comes from a source reaches the rules, the screens and the disk, and nothing is lost or mixed.
struct LiveLogicTests {
    @Test func aLowRingsAndIsShown() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(65)
        #expect(world.notifier.rang == ["low"])
        #expect(world.seen.isReady)
        #expect(world.seen.values == [65])
        #expect(world.seen.alerts.active.map(\.kind) == [.low])
        #expect(world.seen.alerts.card.status == .needed(.low))
    }

    /// The widgets, the Live Activity and the sensor's reminders take seconds on a busy iPhone, and a reading never comes alone: the
    /// rules have judged it before any of them is told, and they are told once, of all that came.
    @Test func aLowRingsBeforeItIsShownOutside() async {
        let outside = ShownOutside()
        let world = LiveWorld(outside: outside)
        await world.start()
        await world.reading(118)
        world.clock.advance(by: 60)
        var rungByThen: [[String]] = []
        outside.told = { _ in rungByThen.append(world.notifier.rang) }
        let t = world.clock.now.timeIntervalSince1970
        let sensor = SensorInfo(start: t - 86_400, end: t + 86_400, warmupEnd: t - 82_800, renew: .here)
        await world.tell([
            .why(WhyFacts()), .answered(world.clock.now), .sensor(sensor),
            .readings([Reading(t: world.clock.now, mgdl: 50)]),
        ])
        #expect(rungByThen == [["very_low"]])
        #expect(outside.last?.newest?.mgdl == 50 && outside.last?.sensor == sensor)
        #expect(world.held.open == 0)
        // and what the person does shows at once
        outside.told = { rungByThen.append([$0.alerts.quiets.isEmpty ? "loud" : "muted"]) }
        _ = await world.logic.mute(.low, minutes: 30)
        #expect(rungByThen.last == ["muted"])
    }

    @Test func carbsQuietALowAndDeletingThemRingsAgain() async throws {
        let world = LiveWorld()
        await world.start()
        await world.reading(65)
        var carbs = world.entry(.carbs, 15)
        #expect(await world.logic.log([carbs]).isDone)
        let quiet = try #require(world.seen.alerts.quiet(.low, at: world.clock.now))
        guard case .treatment(.carbs, let at, let until) = quiet.reason else { return #expect(Bool(false)) }
        #expect(Int64(at.timeIntervalSince1970) == carbs.t)
        #expect(until.timeIntervalSince(at) == 15 * 60)
        await world.pass(minutes: 6)
        #expect(world.notifier.rang == ["low"])
        carbs.del = true
        carbs.u += 1
        #expect(await world.logic.log([carbs]).isDone)
        #expect(world.notifier.rang == ["low", "low"])
    }

    @Test func insulinQuietsAHighForAnHour() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(240)
        #expect(await world.logic.log([world.entry(.rapid, 2)]).isDone)
        for _ in 0..<11 {
            await world.pass(minutes: 5)
            await world.reading(240)
        }
        #expect(world.notifier.rang == ["high"])
        await world.pass(minutes: 6)
        #expect(world.notifier.rang == ["high", "high"])
    }

    @Test func aSourceThatFallsSilentRingsNoDataWhenDue() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        let due = AlertSettings()[.noData].threshold
        await world.pass(minutes: due - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    @Test func aSourceThatNeverAnswersRingsNoDataToo() async {
        let world = LiveWorld()
        await world.start()
        await world.pass(minutes: AlertSettings()[.noData].threshold + 1)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// SPEC §1 "A source that must be asked": only the iPhone's own sensor wakes it, so only its *No data* waits in iOS.
    @Test(arguments: PhoneModel.SourceKind.allCases)
    func noDataWaitsInIOSOnlyForTheIPhonesOwnSensor(_ kind: PhoneModel.SourceKind) async {
        let world = LiveWorld()
        world.logic.alerts.plansAhead = true
        await world.start(SourceFacts(person: .yours, kind: kind, pairing: .paired))
        if kind == .sukrara { await world.tell(.wearer(.empty)) }
        await world.reading(120)
        await world.logic.wentAway()
        #expect(world.notifier.aheadKinds == (kind == .sensor ? ["no_data"] : []))
        await world.reading(50)
        #expect(world.notifier.aheadKinds.contains("no_data") == (kind == .sensor))
        // the repeats of a low stay with iOS; those of someone followed are the wearer's own
        if kind != .sukrara { #expect(world.notifier.aheadKinds.contains("very_low")) }
        // the app is ended and started again: the same
        world.endAndMakeAgain()
        world.logic.alerts.plansAhead = true
        await world.start(SourceFacts(person: .yours, kind: kind, pairing: .paired))
        #expect(world.notifier.aheadKinds.contains("no_data") == (kind == .sensor))
    }

    @Test func anAccountIsAskedAfterTheIPhoneSleptBeforeNoDataRings() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .libreLinkUp))
        await world.reading(120)
        await world.logic.wentAway()
        world.clock.advance(by: 3 * 3600)
        world.logic.cameToFront()
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 1.1)
        #expect(world.notifier.rang == ["no_data"])
    }

    @Test func anAccountThatAnswersAfterASleepRingsNothing() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .libreLinkUp))
        await world.reading(120)
        await world.logic.wentAway()
        world.clock.advance(by: 3 * 3600)
        world.logic.cameToFront()
        world.clock.advance(by: 4)
        await world.reading(118)
        await world.pass(minutes: AlertSettings()[.noData].threshold - 1)
        #expect(world.notifier.rang.isEmpty)
        // open, and silent: it rings when due
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// A night of iOS's short wakes with the service down rings nothing: twenty seconds are too few to ask in.
    @Test func shortWakesInTheBackgroundRingNoNoData() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .nightscout))
        await world.reading(120)
        await world.logic.wentAway()
        for _ in 0..<20 {
            world.clock.advance(by: 25 * 60)
            await world.logic.wake(atMost: 0)
        }
        #expect(world.notifier.rang.isEmpty)
        // a low found by such a wake rings
        world.clock.advance(by: 25 * 60)
        await world.reading(50)
        #expect(world.notifier.rang == ["very_low"])
    }

    /// iOS's moment while the iPhone lies idle may take minutes, and the rules wait two for an answer. In a night with the service
    /// down or their phone off none of these moments is long enough to ask in, for whatever must be asked.
    @Test(arguments: PhoneModel.SourceKind.allCases.filter { $0 != .sensor })
    func theMomentsOfAnIdleIPhoneRingNoNoData(_ kind: PhoneModel.SourceKind) async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .theirs, kind: kind))
        await world.reading(120)
        await world.logic.wentAway()
        world.desk.during = { [unowned world] in await world.pass(minutes: world.desk.given / 60) }
        for _ in 0..<20 {
            world.clock.advance(by: 25 * 60)
            await world.logic.wakeWhileIdle()
        }
        #expect(world.notifier.rang.isEmpty)
        // a low found in one rings
        world.desk.during = { [unowned world] in
            world.desk.tell(.readings([Reading(t: world.clock.now, mgdl: 50)]))
        }
        world.clock.advance(by: 25 * 60)
        await world.logic.wakeWhileIdle()
        // (of somebody followed their own phone says it)
        #expect(world.notifier.rang == (kind == .sukrara ? [] : ["very_low"]))
    }

    /// Two calls of the iPhone's own sensor fit in it, also when iOS started Sukrara for it and nobody has said yet what is read.
    @Test func theIPhonesOwnSensorGetsTheWholeIdleMoment() async {
        let world = LiveWorld()
        await world.start(opens: false)
        await world.logic.wakeWhileIdle()
        #expect(world.desk.given >= 120)
        world.endAndMakeAgain()
        world.logic.start { _ in }
        world.desk.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        world.desk.tell(.history("me"))
        await world.logic.wakeWhileIdle()
        #expect(world.desk.given >= 120)
    }

    /// The sensor wakes the app by itself: the time in the pocket counts.
    @Test func theIPhonesOwnSensorRingsNoDataInThePocket() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        await world.logic.wentAway()
        await world.pass(minutes: AlertSettings()[.noData].threshold + 1)
        #expect(world.notifier.rang == ["no_data"])
    }

    @Test func nobodysGlucoseNeverRingsNoData() async {
        let world = LiveWorld()
        await world.start(SourceFacts(), nil)
        await world.pass(minutes: 600)
        #expect(world.notifier.rang.isEmpty)
        #expect(world.seen.isReady)
    }

    /// Everything is there again, before the source has said a word; what rang doesn't ring again.
    @Test func everythingIsKeptOverARestart() async {
        let world = LiveWorld()
        await world.start()
        await world.tell(.sensor(SensorInfo(start: 1_799_900_000, end: 1_801_000_000, warmupEnd: 1_799_903_600)))
        await world.reading(130, minutesAgo: 5)
        await world.reading(65)
        _ = await world.logic.log([world.entry(.note, 0)])
        _ = await world.logic.mute(.high, minutes: 60)
        _ = await world.logic.repeatLess(.low)
        _ = await world.logic.muteAll(.until(world.clock.now.addingTimeInterval(1800)))
        var rules = AlertSettings()
        rules[.high].threshold = 200
        _ = await world.logic.set(alerts: rules)
        _ = await world.logic.set(look: LookFacts(unit: .mmol))
        world.notifier.clearLines()

        world.endAndMakeAgain()
        world.clock.advance(by: 30)
        let seen = world.seen
        var look = LookFacts()
        world.logic.start {
            seen.take($0)
            if case .look(let it) = $0 { look = it }
        }
        await world.logic.settled()
        #expect(seen.values == [130, 65])
        #expect(seen.sensorEnd == 1_801_000_000)
        #expect(seen.log.entries.count == 1)
        #expect(seen.source.kind == .sensor)
        #expect(seen.alerts.rules[.high].threshold == 200)
        #expect(look.unit == .mmol)
        #expect(seen.alerts.quiet(.high, at: world.clock.now) != nil)
        #expect(seen.alerts.relaxed[.low] == AlertSettings().notificationActions.relaxMin)
        #expect(seen.alerts.muteAll != nil)
        #expect(world.notifier.rang.isEmpty)
        #expect(seen.isReady)
    }

    /// No data goes on counting from the last reading, whatever the app did meanwhile.
    /// The sensor forgets a reading only once it is on the disk: iOS may end the app at any step before.
    @Test func aReadingIsForgottenByTheSensorOnlyOnceItIsOnTheDisk() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(110, minutesAgo: 1)
        var stored = 0
        // told, and not handled yet: ended here it was never stored
        world.desk.tell(.readings([Reading(t: world.clock.now, mgdl: 108)]))
        world.desk.tell(.stored { stored += 1 })
        #expect(stored == 0)
        await world.logic.settled()
        #expect(stored == 1)
        // what was said to be stored is there after the end of the app, and the source is told so
        world.endAndMakeAgain()
        await world.start()
        #expect(world.seen.values == [110, 108])
        #expect(await world.desk.newest("me") == world.clock.now)
        #expect(await world.desk.newest("someone else") == nil)
    }

    /// A full disk: the sensor is asked again after a restart, until a later reading takes the ones before along.
    @Test func whatTheDiskRefusesIsNotForgotten() async throws {
        let world = LiveWorld()
        await world.start()
        await world.reading(110, minutesAgo: 3)
        var stored: [Int] = []
        let folder = world.readingsFolder
        try world.refuseWrites(in: folder, true)
        for (n, ago) in [(1, 2.0), (2, 1.0)] {
            await world.reading(100 + n, minutesAgo: ago)
            await world.tell(.stored { stored.append(n) })
        }
        #expect(stored.isEmpty)
        #expect(world.seen.values == [110, 101, 102], "shown and judged all the same")
        try world.refuseWrites(in: folder, false)
        await world.reading(103)
        await world.tell(.stored { stored.append(3) })
        #expect(stored == [3])
        world.endAndMakeAgain()
        await world.start()
        #expect(world.seen.values == [110, 101, 102, 103])
    }

    /// Following with *Settings from* the wearer, a change on this iPhone leaves one's own levels as they were.
    @Test func aChangeWhileFollowingKeepsOnesOwnLevels() async throws {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .sensor, pairing: .paired))
        var mine = AlertSettings()
        mine[.low].threshold = 80
        mine.source = .wearer
        _ = await world.logic.set(alerts: mine)
        await world.tell([.source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana")])
        var hers = AlertSettings()
        hers[.low].threshold = 65
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        await world.tell([.link(LinkFacts(state: .following)), .wearer(snapshot)])
        _ = await world.logic.set(
            alerts: {
                var s = mine
                s.source = .wearer
                return s
            }())
        #expect(world.logic.alerts.settings[.low].threshold == 65)
        // the page shows hers, and *Sounds* is changed
        var page = world.logic.alerts.settings
        page.sounds.shuffle.toggle()
        #expect(await world.logic.set(alerts: page).isDone)
        #expect(world.logic.alerts.settings[.low].threshold == 65)
        let kept = LiveFiles(paths: SukraraPaths(home: world.home)).loadAlertSettings()
        #expect(kept[.low].threshold == 80)
        #expect(kept.sounds.shuffle == page.sounds.shuffle)
    }

    /// One's own: a low at 80, and a night with one at 75.
    private func withOnesOwnLevels() async -> (LiveWorld, () -> AlertSettings) {
        let world = LiveWorld()
        await world.start()
        var mine = world.seen.alerts.rules
        mine[.low].threshold = 80
        mine.turnNight(on: true)
        mine.night[.low].threshold = 75
        #expect(await world.logic.set(alerts: mine).isDone)
        return (world, { LiveFiles(paths: SukraraPaths(home: world.home)).loadAlertSettings() })
    }

    private func isOwn(_ rules: AlertSettings) -> Bool {
        rules[.low].threshold == 80 && rules.night.on && rules.night[.low].threshold == 75
    }

    enum Reply: CaseIterable { case allowed, refused, cancelled }

    /// Asked to follow, and nothing else gives glucose: Sukrara's standard stands in for their levels, and the pages say whose
    /// they are. Whatever is changed meanwhile, one's own levels and night stay, and are there again afterwards.
    @Test(arguments: Reply.allCases) func aChangeWhileARequestWaitsKeepsOnesOwnLevels(_ reply: Reply) async {
        let (world, kept) = await withOnesOwnLevels()
        #expect(isOwn(world.seen.alerts.rules) && !world.seen.alerts.settingsFromThem)
        // the sensor was forgotten: one's own rules still
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history(nil)])
        #expect(isOwn(world.seen.alerts.rules) && !world.seen.alerts.settingsFromThem)
        let source = SourceFacts(person: .theirs, kind: .sukrara)
        await world.tell([.source(source), .link(LinkFacts(state: .requested(code: "4821")))])

        /// Every page is changed; what isn't greyed there is this iPhone's.
        func change() async {
            #expect(world.seen.alerts.settingsFromThem)
            var page = world.seen.alerts.rules
            page.sounds.shuffle.toggle()
            page[.low].alarm.toggle()
            page[.noData].threshold += 5
            page[.low].threshold = 60
            page.muteAfterCarbs.min = 45
            #expect(await world.logic.set(alerts: page).isDone)
            #expect(isOwn(kept()) && kept().muteAfterCarbs.min == 15 && kept().source == .wearer)
            #expect(kept().sounds == page.sounds && kept()[.low].alarm == page[.low].alarm)
            #expect(kept()[.noData] == page[.noData] && kept().night.set == true)
            // and what the page shows then
            #expect(world.seen.alerts.rules[.low].threshold != 60)
            #expect(world.seen.alerts.rules[.noData] == page[.noData])
        }
        await change()
        #expect(world.seen.alerts.rules[.low].threshold == 70 && !world.seen.alerts.rules.night.on)
        // the app ends and starts again, still without an answer
        world.endAndMakeAgain()
        await world.start(source, nil)
        await world.tell(.link(LinkFacts(state: .requested(code: "4821"))))
        await change()

        switch reply {
        case .allowed:
            var hers = AlertSettings()
            hers[.low].threshold = 65
            var snapshot = FollowerSnapshot.empty
            snapshot.wearerSettings = MirroredSettings(
                u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
            await world.tell([.history("Ana"), .link(LinkFacts(state: .following))])
            await change()
            await world.tell(.wearer(snapshot))
            #expect(world.seen.alerts.rules[.low].threshold == 65)
            await change()
            // *This iPhone*
            var page = world.seen.alerts.rules
            page.source = .own
            #expect(await world.logic.set(alerts: page).isDone)
        case .refused:
            await world.tell(.link(LinkFacts(state: .declined)))
            await change()
            var page = world.seen.alerts.rules
            page.source = .own
            #expect(await world.logic.set(alerts: page).isDone)
        case .cancelled:
            await world.tell([.source(SourceFacts()), .history(nil), .link(LinkFacts())])
        }
        // one's own again, and now a change is about them
        #expect(isOwn(world.seen.alerts.rules) && !world.seen.alerts.settingsFromThem)
        var page = world.seen.alerts.rules
        page[.low].threshold = 85
        page.night[.low].threshold = 78
        #expect(await world.logic.set(alerts: page).isDone)
        #expect(kept()[.low].threshold == 85 && kept().night[.low].threshold == 78)
        #expect(world.seen.alerts.rules[.low].threshold == 85)
    }

    /// The same beside a sensor of one's own, which goes on until they answer: all of it is one's own.
    @Test func aRequestBesideOnesOwnSensorLeavesTheLevelsOnesOwn() async {
        let (world, kept) = await withOnesOwnLevels()
        await world.tell([
            .source(
                SourceFacts(
                    person: .yours, kind: .sensor, pairing: .paired, next: .sukrara, nextPerson: .theirs)),
            .link(LinkFacts(state: .requested(code: "4821"))),
        ])
        var page = world.seen.alerts.rules
        #expect(isOwn(page) && !world.seen.alerts.settingsFromThem)
        page[.low].threshold = 72
        #expect(await world.logic.set(alerts: page).isDone)
        #expect(kept()[.low].threshold == 72 && kept().source == .wearer)
        #expect(world.seen.alerts.rules[.low].threshold == 72)
    }

    /// The next source is there and its glucose isn't: the page still shows whose rules were in force, and that decides.
    @Test func aChangeWhileTheSourceChanges() async {
        let (world, kept) = await withOnesOwnLevels()
        // from one's own sensor to somebody's: one's own levels show
        await world.tell(.source(SourceFacts(person: .theirs, kind: .sukrara)))
        var page = world.seen.alerts.rules
        #expect(isOwn(page))
        page.sounds.shuffle.toggle()
        #expect(await world.logic.set(alerts: page).isDone)
        #expect(isOwn(kept()) && kept().source == .wearer, "nobody chose This iPhone")
        // and back: theirs show
        var hers = AlertSettings()
        hers[.low].threshold = 65
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        await world.tell([.history("Ana"), .link(LinkFacts(state: .following)), .wearer(snapshot)])
        await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        page = world.seen.alerts.rules
        #expect(page[.low].threshold == 65)
        page.sounds.shuffle.toggle()
        #expect(await world.logic.set(alerts: page).isDone)
        #expect(isOwn(kept()) && kept().sounds == page.sounds)
        await world.tell(.history("me"))
        #expect(isOwn(world.seen.alerts.rules))
    }

    /// Nobody's glucose, or another person's by now: nothing was stored.
    @Test func withoutAHistoryNothingCountsAsStored() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .sensor, pairing: .none), nil)
        await world.tell([.readings([Reading(t: world.clock.now, mgdl: 90)]), .stored { Issue.record("not stored") }])
    }

    /// *Forget This Sensor*: home goes on showing what it left, also when opened again, and nothing rings about it. The next
    /// glucose takes its place; the same person's sensor brings it back.
    @Test func aForgottenSensorsReadingsStayInSight() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120, minutesAgo: 1)
        await world.reading(50)
        #expect(await world.logic.log([Treatment(k: .carbs, a: 15, t: 1_800_000_000, u: 1, o: .phone)]).isDone)
        #expect(!world.seen.alerts.active.isEmpty)
        let rang = world.notifier.rang.count
        let forgotten = SourceFacts(person: .yours, kind: .sensor)
        await world.tell([.source(forgotten), .history(nil)])
        for _ in 0..<2 {
            #expect(world.seen.values == [120, 50])
            #expect(world.seen.log.entries.map(\.a) == [15])
            #expect(world.seen.alerts.active.isEmpty)
            await world.pass(minutes: 60)
            #expect(world.notifier.rang.count == rang)
            world.endAndMakeAgain()
            await world.start(forgotten, nil)
        }
        await world.tell([.source(SourceFacts(person: .yours, kind: .libreLinkUp)), .history("account")])
        #expect(world.seen.values.isEmpty)
        #expect(world.seen.log.entries.isEmpty)
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        #expect(world.seen.values == [120, 50])
    }

    @Test func aRestartDoesNotPutNoDataOff() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        let due = AlertSettings()[.noData].threshold
        for _ in 0..<4 {
            world.endAndMakeAgain()
            await world.start()
            await world.pass(minutes: due / 5)
        }
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: due / 5 + 3)
        #expect(world.notifier.rang == ["no_data"])
    }

    // MARK: scanned again

    /// The sensor was let go, its readings are kept, and it is scanned again: No Readings counts from the scan, not from the last
    /// reading of before (SPEC §1 "The source's start"). It rang in the second of the scan, and then not for an hour.
    private func forgottenAndScanned(after minutes: Double, last mgdl: Int = 120) async -> LiveWorld {
        let world = LiveWorld()
        world.logic.alerts.plansAhead = true
        await world.start()
        await world.reading(mgdl)
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history(nil)])
        #expect(world.notifier.ahead.isEmpty)
        world.notifier.clearLines()
        await world.pass(minutes: minutes)
        #expect(world.notifier.rang.isEmpty)
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        return world
    }

    @Test(arguments: [16, 60, 3 * 24 * 60] as [Double]) func scannedAgainNoReadingsCountsFromTheScan(
        after minutes: Double
    ) async {
        let world = await forgottenAndScanned(after: minutes)
        let scan = world.clock.now
        let nd = AlertSettings()[.noData]
        #expect(world.notifier.rang.isEmpty && world.seen.values == [120])
        // and so it waits in iOS, which rings it also with Sukrara asleep
        #expect(world.notifier.ahead.first?.at == scan.addingTimeInterval(nd.threshold * 60))
        await world.pass(minutes: nd.threshold - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
        await world.pass(minutes: Double(nd.repeatMin))
        #expect(world.notifier.rang == ["no_data", "no_data"])
    }

    /// From the first reading on they count from the readings.
    @Test func afterTheFirstReadingNoReadingsCountsFromIt() async {
        let world = await forgottenAndScanned(after: 60)
        let nd = AlertSettings()[.noData]
        await world.pass(minutes: 10)
        await world.reading(120)
        #expect(world.notifier.ahead.first?.at == world.clock.now.addingTimeInterval(nd.threshold * 60))
        await world.pass(minutes: nd.threshold - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// iOS ends Sukrara while the sensor is still being looked for, and starts it again: it goes on counting from the scan.
    @Test(arguments: [1, 3]) func endedBeforeTheFirstReadingItCountsFromTheScan(times: Int) async {
        let world = await forgottenAndScanned(after: 60)
        let scan = world.clock.now
        let nd = AlertSettings()[.noData]
        for _ in 1...times {
            await world.pass(minutes: 4)
            world.endAndMakeAgain()
            world.logic.alerts.plansAhead = true
            await world.start()
            #expect(world.notifier.rang.isEmpty)
            #expect(world.notifier.ahead.first?.at == scan.addingTimeInterval(nd.threshold * 60))
        }
        await world.pass(minutes: nd.threshold - 4 * Double(times) - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// A low of a moment ago still rings when the sensor is scanned again: it is of now.
    @Test func scannedAgainInALow() async {
        let world = await forgottenAndScanned(after: 5, last: 50)
        #expect(world.notifier.rang == ["very_low"])
    }

    /// *Scan Again*, or a sensor that already runs in the place of one that ended: what this iPhone knew of the sensor goes on, for
    /// nothing was forgotten. No Readings counts from the scan all the same (SPEC §1).
    private func scannedAgain(_ world: LiveWorld, runningSince hours: Double = 48) async {
        let start = world.clock.now.timeIntervalSince1970 - hours * 3600
        await world.tell([
            .scanned, .sensor(SensorInfo(start: start, end: start + 14 * 86_400, warmupEnd: start + 3600)),
        ])
    }

    /// Read until `minutes` ago.
    private func silent(for minutes: Double, last mgdl: Int = 120, _ rules: AlertSettings = AlertSettings()) async
        -> LiveWorld
    {
        let world = LiveWorld()
        world.logic.alerts.plansAhead = true
        await world.start()
        #expect(await world.logic.set(alerts: rules).isDone)
        await world.reading(mgdl)
        await world.pass(minutes: minutes)
        return world
    }

    private func expectNoReadings(
        _ world: LiveWorld, from scan: Date, _ nd: AlertRule = AlertSettings()[.noData],
        _ place: SourceLocation = #_sourceLocation
    ) async {
        // so it waits in iOS, and nothing of the rhythm of before
        let planned = world.notifier.ahead.filter {
            if case .alert(let f, _) = $0.what { f.kind == .noData } else { false }
        }
        #expect(
            planned.prefix(2).map(\.at)
                == [0, 1].map {
                    scan.addingTimeInterval(nd.threshold * 60 + Double($0 * nd.repeatMin) * 60)
                }, sourceLocation: place)
        world.notifier.clearLines()
        await world.pass(minutes: nd.threshold - 1)
        #expect(world.notifier.rang.isEmpty, sourceLocation: place)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"], sourceLocation: place)
        await world.pass(minutes: Double(nd.repeatMin) - 2)
        #expect(world.notifier.rang == ["no_data"], sourceLocation: place)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data", "no_data"], sourceLocation: place)
    }

    /// Before it had rung, just after, late in the hour, and after days.
    @Test(arguments: [1, 14, 19, 21, 75, 3 * 24 * 60] as [Double]) func scannedAgainWithoutForgetting(
        after minutes: Double
    ) async {
        let world = await silent(for: minutes)
        #expect(world.seen.alerts.active.isEmpty == (minutes < 20))
        world.notifier.clearLines()
        await scannedAgain(world)
        #expect(world.notifier.rang.isEmpty)
        #expect(world.notifier.lines.contains("-no_data") == (minutes >= 20))
        #expect(world.seen.alerts.active.isEmpty)
        #expect(world.seen.values == [120])
        await expectNoReadings(world, from: world.clock.now)
    }

    /// The one before had ended, and nothing rang since; the next one was started by another app long ago.
    @Test(arguments: [30, 600] as [Double]) func aRunningSensorAfterOneThatEnded(for minutes: Double) async {
        let world = LiveWorld()
        world.logic.alerts.plansAhead = true
        await world.start()
        let now = world.clock.now.timeIntervalSince1970
        let life = SensorInfo(
            start: now - 14 * 86_400, end: now + 60, warmupEnd: now - 14 * 86_400 + 3600, endedAt: now + 60)
        await world.tell(.sensor(life))
        await world.reading(120)
        await world.pass(minutes: minutes)
        #expect(world.notifier.rang.isEmpty)
        await scannedAgain(world)
        #expect(world.notifier.rang.isEmpty)
        await expectNoReadings(world, from: world.clock.now)
    }

    /// One that this scan started: quiet until its warm-up is over, as before.
    @Test func scannedAgainANewSensorWarmsUp() async {
        let world = await silent(for: 75)
        world.notifier.clearLines()
        await scannedAgain(world, runningSince: 0)
        await world.pass(minutes: 74)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// iOS ends Sukrara while the sensor is looked for: it goes on counting from the scan, also with a reading of just before it.
    @Test(arguments: [10, 75] as [Double]) func scannedAgainAndEnded(after minutes: Double) async {
        let world = await silent(for: minutes)
        await scannedAgain(world)
        let scan = world.clock.now
        for _ in 1...3 {
            await world.pass(minutes: 3)
            world.endAndMakeAgain()
            world.logic.alerts.plansAhead = true
            await world.start()
            world.notifier.clearLines()
        }
        #expect(world.notifier.ahead.first?.at == scan.addingTimeInterval(AlertSettings()[.noData].threshold * 60))
        await world.pass(minutes: 10)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// The person muted No Readings for two hours, or everything: a scan is no reading, and takes neither back.
    @Test(arguments: [false, true], [false, true]) func scannedAgainTheMutesStay(all: Bool, isEnded: Bool) async {
        let world = await silent(for: 25)
        let end = world.clock.now.addingTimeInterval(120 * 60)
        if all {
            _ = await world.logic.muteAll(.until(end))
        } else {
            _ = await world.logic.mute(.noData, minutes: 120)
        }
        await world.pass(minutes: 10)
        world.notifier.clearLines()
        await scannedAgain(world)
        if isEnded {
            await world.pass(minutes: 5)
            world.endAndMakeAgain()
            await world.start()
        }
        #expect(
            all
                ? world.seen.alerts.muteAll == .until(end)
                : world.logic.alerts.ui.quiets.contains { $0.side == .noData })
        await world.pass(minutes: end.timeIntervalSince(world.clock.now) / 60 - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// *Repeat Less* too: every 30 min and not every 10, from the ring after the scan on.
    @Test func scannedAgainRepeatLessStays() async {
        var rules = AlertSettings()
        rules[.noData].repeatMin = 10
        let world = await silent(for: 25, rules)
        #expect(rules.notificationActions.relaxMin == 30)
        _ = await world.logic.repeatLess(.noData)
        await scannedAgain(world)
        world.notifier.clearLines()
        await world.pass(minutes: 21)
        #expect(world.notifier.rang == ["no_data"])
        await world.pass(minutes: 28)
        #expect(world.notifier.rang == ["no_data"])
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data", "no_data"])
    }

    /// The first reading ends the mute as a reading always does, and No Readings counts from it.
    @Test func scannedAgainTheFirstReadingCounts() async {
        let world = await silent(for: 75)
        await scannedAgain(world)
        await world.pass(minutes: 8)
        await world.reading(120)
        await expectNoReadings(world, from: world.clock.now)
    }

    /// A low that rings goes on in its own rhythm; one that No Readings had taken the place of doesn't come back with a scan.
    @Test func scannedAgainNoOtherAlertChanges() async {
        for isScanned in [false, true] {
            let world = await silent(for: 0, last: 50)
            await world.pass(minutes: 2)
            if isScanned { await scannedAgain(world) }
            await world.pass(minutes: 13)
            let rule = AlertSettings()[.veryLow]
            #expect(world.notifier.rang.count == 1 + 15 / rule.repeatMin && Set(world.notifier.rang) == ["very_low"])
        }
        var rules = AlertSettings()
        rules[.noData].threshold = 10
        let world = await silent(for: 12, last: 50, rules)
        #expect(world.notifier.rang.last == "no_data")
        world.notifier.clearLines()
        await scannedAgain(world)
        await expectNoReadings(world, from: world.clock.now, rules[.noData])
    }

    /// With No Readings at 10 min a very low rings on until No Readings takes its place, and that is 10 min after the scan: how old
    /// the reading was at the scan decides whether the low is still of now.
    @Test func scannedAgainAVeryLowRingsUntilNoReadings() async {
        var rules = AlertSettings()
        rules[.noData].threshold = 10
        let world = await silent(for: 3, last: 50, rules)
        #expect(world.notifier.rang == ["very_low"])
        await scannedAgain(world)
        await world.pass(minutes: 9)
        #expect(rules[.veryLow].repeatMin == 5)
        #expect(world.notifier.rang == ["very_low", "very_low", "very_low"])
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["very_low", "very_low", "very_low", "no_data"])
        #expect(world.notifier.lines.contains("-level"))
    }

    /// iOS starts Sukrara again after the scan and before the first value, later than No Readings would have rung without the scan:
    /// the very low that is up goes on in its rhythm all the same, in iOS's plan too.
    @Test func scannedAgainAndEndedAVeryLowRingsOn() async {
        var rules = AlertSettings()
        rules[.noData].threshold = 10
        let world = await silent(for: 8, last: 50, rules)
        let low = world.clock.now.addingTimeInterval(-8 * 60)
        await scannedAgain(world)
        await world.pass(minutes: 3)
        #expect(world.notifier.rang == ["very_low", "very_low", "very_low"])
        world.endAndMakeAgain()
        world.logic.alerts.plansAhead = true
        await world.start()
        #expect(world.notifier.rang.count == 3)
        #expect(world.notifier.ahead.prefix(2).map(\.at) == [15, 18].map { low.addingTimeInterval($0 * 60) })
        world.notifier.clearLines()
        await world.pass(minutes: 5)
        #expect(world.notifier.rang == ["very_low"])
        await world.pass(minutes: 3)
        #expect(world.notifier.rang == ["very_low", "no_data"])
    }

    /// The same once No Readings had taken its place: it doesn't come back with the scan, nor with the start after it.
    @Test func scannedAgainAndEndedAVeryLowThatWasOverStaysOver() async {
        var rules = AlertSettings()
        rules[.noData].threshold = 10
        let world = await silent(for: 12, last: 50, rules)
        #expect(world.notifier.rang.last == "no_data")
        await scannedAgain(world)
        let scan = world.clock.now
        await world.pass(minutes: 2)
        world.notifier.clearLines()
        world.endAndMakeAgain()
        world.logic.alerts.plansAhead = true
        await world.start()
        #expect(world.notifier.lines.isEmpty && world.seen.alerts.active.isEmpty)
        #expect(world.notifier.ahead.first?.at == scan.addingTimeInterval(10 * 60))
        await world.pass(minutes: 9)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// Forgotten and scanned again within 15 min, with No Readings under 15: the last reading of before never rings it, not for a
    /// moment before the scan's own word is told either.
    @Test(arguments: [120, 50]) func forgottenAndScannedWithinTheQuarter(last mgdl: Int) async {
        var rules = AlertSettings()
        rules[.noData].threshold = 5
        let world = LiveWorld()
        world.logic.alerts.plansAhead = true
        await world.start()
        #expect(await world.logic.set(alerts: rules).isDone)
        await world.reading(mgdl)
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history(nil)])
        world.notifier.clearLines()
        await world.pass(minutes: 10)
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        #expect(world.notifier.rang.isEmpty)
        await scannedAgain(world)
        #expect(world.notifier.rang.isEmpty)
        await expectNoReadings(world, from: world.clock.now, rules[.noData])
    }

    /// The values a sensor hands over before its first live one end 16 to 20 min ago: newer than what this iPhone had, but not of
    /// the time since the scan. Only one taken since then is the first reading.
    @Test func scannedAgainTheSensorsOldValuesAreNoFirstReading() async {
        var rules = AlertSettings()
        rules[.noData].threshold = 15
        let world = await silent(for: 40, rules)
        await scannedAgain(world)
        world.notifier.clearLines()
        await world.tell([
            .answered(world.clock.now),
            .readings([32, 27, 22, 17].map { Reading(t: world.clock.now.addingTimeInterval(-$0 * 60), mgdl: 118) }),
        ])
        #expect(world.seen.values == [120, 118, 118, 118, 118])
        await world.pass(minutes: 14)
        #expect(world.notifier.rang.isEmpty)
        await world.reading(119)
        await expectNoReadings(world, from: world.clock.now, rules[.noData])
    }

    /// Another source in its place: from its start, too.
    @Test func anotherSourceAfterTheSensorCountsFromItsStart() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history(nil)])
        await world.pass(minutes: 60)
        await world.tell([.source(SourceFacts(person: .yours, kind: .libreLinkUp)), .history("me")])
        await world.pass(minutes: AlertSettings()[.noData].threshold - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// An account, a site or a person chosen again, `minutes` after the last reading, which this iPhone has kept.
    private func chosenAgain(
        _ kind: PhoneModel.SourceKind, _ person: Whose, after minutes: Double, last mgdl: Int = 120
    )
        async -> (LiveWorld, kept: Reading)
    {
        let world = LiveWorld()
        await world.start(SourceFacts(person: person, kind: kind), "them")
        // a followed Sukrara's readings wait for whose alerts ring
        let settings: [SourceNews] = kind == .sukrara ? [.wearer(.empty)] : []
        await world.tell(settings)
        let kept = Reading(t: world.clock.now, mgdl: mgdl)
        await world.tell([.readings([kept]), .answered(world.clock.now)])
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history(nil)])
        world.notifier.clearLines()
        await world.pass(minutes: minutes)
        await world.tell([.source(SourceFacts(person: person, kind: kind)), .history("them")] + settings)
        #expect(world.notifier.rang.isEmpty && world.seen.values == [mgdl])
        return (world, kept)
    }

    /// *Only old readings come, and no data alerts at once* (`other.txt`, #354): also when they are the very ones this iPhone kept.
    @Test(arguments: [.libreLinkUp, .dexcomShare, .nightscout] as [PhoneModel.SourceKind], [Whose.yours, .theirs])
    func chosenAgainWithNothingNewer(_ kind: PhoneModel.SourceKind, _ person: Whose) async {
        let (world, kept) = await chosenAgain(kind, person, after: 60)
        // what it had stored itself is told before it was asked: no answer yet
        await world.tell(.readings([kept]))
        await world.pass(minutes: 1)
        #expect(world.notifier.rang.isEmpty)
        await world.tell([.readings([kept]), .answered(world.clock.now)])
        #expect(world.notifier.rang == ["no_data"])
        // the same said again and again, a minute later each time, rings nothing more
        for _ in 1...3 {
            await world.pass(minutes: 1)
            await world.tell([.readings([kept]), .answered(world.clock.now)])
        }
        #expect(world.notifier.rang == ["no_data"])
        await world.pass(minutes: Double(AlertSettings()[.noData].repeatMin))
        #expect(world.notifier.rang == ["no_data", "no_data"])
    }

    /// Without an answer it counts from the choice, also when what it says is an answer of before the choice.
    @Test func chosenAgainWithoutAnAnswer() async {
        let (world, kept) = await chosenAgain(.nightscout, .yours, after: 60)
        await world.tell([.readings([kept]), .answered(world.clock.now.addingTimeInterval(-600))])
        await world.pass(minutes: AlertSettings()[.noData].threshold - 1)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// Something newer, or a last reading that isn't old: as ever, and a low of before doesn't ring anew for it.
    @Test func chosenAgainWithReadingsThatCount() async {
        for (isNewer, mgdl) in [(true, 120), (false, 120), (false, 50)] {
            let (world, kept) = await chosenAgain(.libreLinkUp, .yours, after: isNewer ? 60 : 10, last: mgdl)
            let new = isNewer ? Reading(t: world.clock.now, mgdl: mgdl) : kept
            await world.tell([.readings([kept, new]), .answered(world.clock.now)])
            await world.pass(minutes: isNewer ? 19 : 9)
            #expect(world.notifier.rang.isEmpty)
            await world.pass(minutes: 2)
            #expect(world.notifier.rang == ["no_data"])
        }
    }

    /// A followed phone's status and its hours are messages of their own: a status alone says that it is there, and the hours may
    /// come a moment later. Without any No Readings rings two minutes after it.
    @Test(arguments: [true, false]) func followedAgainItsWordComesBeforeItsHours(hoursCome: Bool) async {
        let (world, kept) = await chosenAgain(.sukrara, .theirs, after: 60)
        await world.tell([.readings([kept]), .answered(world.clock.now)])
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 1)
        if hoursCome {
            let new = (0...55).map { Reading(t: kept.t.addingTimeInterval(Double($0 + 5) * 60), mgdl: 120) }
            await world.tell([.answered(world.clock.now), .readings(new)])
            #expect(world.notifier.rang.isEmpty)
            await world.pass(minutes: 18)
            #expect(world.notifier.rang.isEmpty)
        } else {
            await world.pass(minutes: 1.1)
            #expect(world.notifier.rang == ["no_data"])
        }
    }

    /// The account's sensor has ended, and it says so: nothing is missing.
    @Test func chosenAgainWithAnEndedSensor() async {
        let (world, kept) = await chosenAgain(.libreLinkUp, .yours, after: 60)
        let now = world.clock.now.timeIntervalSince1970
        let ended = SensorInfo(start: now - 14 * 86_400, end: now - 3000, warmupEnd: now - 13 * 86_400)
        await world.tell([.sensor(ended), .readings([kept]), .answered(world.clock.now)])
        #expect(!world.notifier.rang.contains("no_data"))
    }

    /// iOS ended Sukrara before the account answered.
    @Test func chosenAgainAndEnded() async {
        let (world, kept) = await chosenAgain(.dexcomShare, .theirs, after: 60)
        await world.pass(minutes: 2)
        world.endAndMakeAgain()
        await world.start(SourceFacts(person: .theirs, kind: .dexcomShare), "them")
        #expect(world.notifier.rang.isEmpty)
        await world.tell([.readings([kept]), .answered(world.clock.now)])
        #expect(world.notifier.rang == ["no_data"])
    }

    /// This iPhone's own sensor tells old readings again when it fills a gap: that is no answer, and the scan's 20 minutes go on.
    @Test func whatTheSensorTellsAgainIsNoFirstReading() async {
        let world = await silent(for: 75)
        let kept = Reading(t: world.clock.now.addingTimeInterval(-75 * 60), mgdl: 120)
        await scannedAgain(world)
        await world.pass(minutes: 1)
        await world.tell([.answered(world.clock.now), .readings([kept])])
        world.notifier.clearLines()
        await world.pass(minutes: 18)
        #expect(world.notifier.rang.isEmpty)
        await world.pass(minutes: 2)
        #expect(world.notifier.rang == ["no_data"])
    }

    /// Another person's glucose: nothing of the one before is shown, counted or muted, and it is all there on coming back.
    /// Older than what is told: with their trends, as if they had been told, and of nobody else.
    @Test func farDaysAreReadFromTheStoreWhenAskedFor() async throws {
        let world = LiveWorld()
        await world.start()
        let now = world.clock.now
        let days = (0...(100 * 288)).map { i in
            Reading(t: now.addingTimeInterval(Double(i - 100 * 288) * 300), mgdl: 120 + Int(40 * sin(Double(i) / 9)))
        }
        await world.tell([.answered(now), .readings(days)])
        #expect(world.seen.glucose.history == "me")
        let first = try #require(await world.logic.oldestReading(of: "me"))
        #expect(first == days.first?.t)
        // told: the last 31 days
        #expect(world.seen.values.count == 31 * 288 + 1)
        let (from, to) = (now.addingTimeInterval(-98 * 86_400), now.addingTimeInterval(-90 * 86_400))
        let far = await world.logic.readings(of: "me", from: from, to: to)
        #expect(far.count == 8 * 288 && far.first?.t == from.timeIntervalSince1970)
        let whole = TrendRate.annotate(days, LookFacts().config.usedTrend).filter { $0.t >= from && $0.t < to }
        #expect(far == whole.map(GraphReading.init))
        #expect(await world.logic.readings(of: "you", from: from, to: to).isEmpty)
        #expect(await world.logic.oldestReading(of: "you") == nil)
    }

    @Test func twoPeopleNeverMix() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(65)
        _ = await world.logic.log([world.entry(.carbs, 15)])
        _ = await world.logic.muteAll(.untilTurnedOff)
        await world.tell(.source(SourceFacts(person: .theirs, kind: .libreLinkUp)))
        await world.tell(.history("ana"))
        #expect(world.seen.values.isEmpty)
        #expect(world.seen.log.entries.isEmpty)
        #expect(world.seen.alerts.muteAll == nil)
        #expect(world.seen.alerts.active.isEmpty)
        #expect(world.seen.glucose.whose == .theirs)
        world.notifier.clearLines()
        await world.reading(60)
        #expect(world.notifier.rang == ["low"])
        #expect(world.seen.values == [60])
        await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
        await world.tell(.history("me"))
        #expect(world.seen.values == [65])
        #expect(world.seen.log.entries.map(\.a) == [15])
    }

    @Test func aLateReadingOfTheOneBeforeGoesNowhere() async {
        let world = LiveWorld()
        await world.start(SourceFacts(), nil)
        await world.reading(60)
        #expect(world.seen.values.isEmpty)
        #expect(world.notifier.rang.isEmpty)
    }

    @Test func severalEntriesAreKeptTogetherOrNotAtAll() async throws {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        #expect(await world.logic.log([world.entry(.rapid, 3), world.entry(.carbs, 40)]).isDone)
        #expect(world.seen.log.entries.count == 2)
        // the disk refuses
        let folder = world.home.appending(path: "Library/Application Support/app.mauri.sukrara/live/histories")
        let mine = try #require(
            try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).first)
        try FileManager.default.setAttributes([.posixPermissions: 0o500], ofItemAtPath: mine.path)
        defer { try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: mine.path) }
        #expect(await world.logic.log([world.entry(.rapid, 1), world.entry(.carbs, 5)]).refusal == .notStored)
        #expect(world.seen.log.entries.count == 2)
    }

    @Test func whatTheSourceBroughtCantBeChangedHere() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .nightscout), "site")
        var theirs = world.entry(.rapid, 4)
        await world.tell(.treatments(LogFacts(entries: [theirs], locks: [theirs.id: .nightscout])))
        await world.reading(240)
        // but it quiets like any other
        #expect(world.seen.alerts.quiet(.high, at: world.clock.now) != nil)
        theirs.del = true
        theirs.u += 1
        #expect(await world.logic.log([theirs]).refusal == .notAllowed)
    }

    @Test func aCorrectedReadingIsJudgedAndASecondTimeIsNot() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(75)
        await world.reading(66)
        await world.reading(66)
        #expect(world.seen.values == [66])
        #expect(world.notifier.rang == ["low"])
    }

    @Test func aGapIsFilledInOrder() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(100, minutesAgo: 10)
        await world.reading(110)
        let t = world.clock.now.timeIntervalSince1970
        await world.tell(
            .readings([6.0, 2, 8, 4].map { Reading(t: Date(timeIntervalSince1970: t - $0 * 60), mgdl: 100 + Int($0)) }))
        #expect(world.seen.values == [100, 108, 106, 104, 102, 110])
        #expect(await world.desk.newest("me") == Date(timeIntervalSince1970: t))
    }

    @Test func aSensorThatEndedKeepsNoDataQuiet() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        let now = world.clock.now.timeIntervalSince1970
        await world.tell(
            .sensor(SensorInfo(start: now - 14 * 86_400, end: now + 60, warmupEnd: now - 14 * 86_400 + 3600)))
        await world.pass(minutes: 120)
        #expect(world.notifier.rang.isEmpty)
    }

    @Test func aMuteEndsAndTheLowRings() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(65)
        _ = await world.logic.mute(.low, minutes: 10)
        #expect(world.seen.alerts.quiet(.low, at: world.clock.now)?.reason != nil)
        #expect(world.seen.alerts.quiet(.veryLow, at: world.clock.now)?.reason != nil)
        await world.pass(minutes: 5)
        await world.reading(64)
        #expect(world.notifier.rang == ["low"])
        await world.pass(minutes: 6)
        #expect(world.notifier.rang == ["low", "low"])
        _ = await world.logic.mute(.low, minutes: 60)
        _ = await world.logic.unmute(.low)
        #expect(world.notifier.rang == ["low", "low", "low"])
    }
}

extension Answer {
    var isDone: Bool { if case .success = self { true } else { false } }
    var refusal: Refusal? { if case .failure(let why) = self { why } else { nil } }
}
