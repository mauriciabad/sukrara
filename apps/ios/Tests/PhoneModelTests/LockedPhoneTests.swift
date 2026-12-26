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

/// A locked iPhone. A reading of the sensor wakes Sukrara, and iOS gives it little of the processor: every turn of the main thread
/// takes seconds, what iOS answers is heard a turn later, a call that keeps the main thread waiting for iOS costs as much as a turn
/// (`MadeUpIOS.waits`), and when the time in the background is over nothing of Sukrara's runs until the next reading. The whole way is
/// the real one, from the source's word to what iOS was given; only iOS and the source are made up.
///
/// Whoever puts something in front of an alert, or of what rings after it, turns a test of these red: they give Sukrara the one turn
/// in which the reading is judged, and none after.
private final class LockedPhone {
    let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_000), steady: true)
    let ios: MadeUpIOS
    private let home = URL.temporaryDirectory.appending(
        path: "locked-" + UUID().uuidString, directoryHint: .isDirectory)
    private var desk = HandDesk()
    private var wake = HandWake()
    private var center: PhoneCenter!
    private(set) var logic: LiveLogic!
    /// How long each turn of the main thread takes now, in seconds.
    static let turn: TimeInterval = 5

    /// `source`: what the desk says first; nil = this iPhone's own sensor.
    init(byAlarm: Bool = true, _ settings: AlertSettings = AlertSettings(), source: [SourceNews]? = nil) async {
        ios = MadeUpIOS(clock)
        ios.alarmsAllowed = byAlarm
        try? StoreFiles.write(
            settings.encoded(), to: LiveFiles(paths: SukraraPaths(home: home)).alertSettings)
        launch()
        // the desk begins once what was kept is read: a word from before is lost
        await awake()
        for news in source
            ?? [.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")]
        {
            await awake(news)
        }
        ios.answersLater = true
    }

    /// iOS starts Sukrara, also after it ended it. Nothing of it has run yet.
    func launch() {
        (desk, wake) = (HandDesk(), HandWake())
        let paths = SukraraPaths(home: home)
        let files = LiveFiles(paths: paths)
        center = PhoneCenter(system: ios, clock: clock, store: BookFile(paths: paths))
        weak var made: LiveLogic?
        let kept = files.loadAlertSettings()
        let utc = TimeZone(identifier: "UTC")!
        let notifier = Notifier(
            center: center, sounds: nil, text: AlertText(language: .en), clock: clock, throughFocus: { true },
            zone: { utc }
        ) { made?.alerts.ringSettings(at: $0) ?? kept }
        logic = LiveLogic(
            desk: desk, files: files, notifier: notifier, outside: nil, clock: clock, wake: wake, zone: { utc })
        made = logic
        logic.partsPatience = 60
        logic.alerts.plansAhead = true
        logic.start { _ in }
    }

    isolated deinit { try? FileManager.default.removeItem(at: home) }

    /// There is all the time in the world: everything Sukrara wants to do gets done.
    func awake(_ news: SourceNews...) async {
        news.forEach(desk.tell)
        await logic.settled()
        await center.settled()
    }

    func reads(_ mgdl: Int) async { await awake(.answered(clock.now), .readings([reading(mgdl)])) }

    func reading(_ mgdl: Int) -> Reading { Reading(t: clock.now, mgdl: mgdl, sensorRate: 0) }

    /// Woken for `news`, for that many turns. Then it stands still.
    func wakes(turns: Int, _ news: SourceNews...) async {
        news.forEach(desk.tell)
        ios.waits = Self.turn
        await slowly(turns)
        ios.waits = 0
    }

    func tells(_ news: SourceNews...) { tells(news) }
    func tells(_ news: [SourceNews]) { news.forEach(desk.tell) }

    func slowly(_ turns: Int, each seconds: TimeInterval = turn) async {
        for _ in 0..<turns {
            await Task.yield()
            clock.advance(by: seconds)
            ios.pass()
        }
    }

    /// Sukrara's own timer, if it is due: iOS lets an app that was just woken run what it slept through.
    func timer() { if let at = wake.at, at <= clock.now { wake.ring() } }

    /// *Stop* on the alarm: iOS silences it and tells Sukrara.
    func stopAlarm() {
        let rang = ios.ringing.values.sorted { $0.at < $1.at }.map(\.id)
        ios.ringing = [:]
        for id in rang { center.alarmAnswered(id, by: logic.alerts) }
        logic.alerts.tick()
    }

    /// Nothing of Sukrara's runs; iOS goes on.
    func still(minutes: Double) {
        for _ in 0..<Int(minutes * 60) {
            clock.advance(by: 1)
            ios.pass()
        }
    }

    /// What sounded since `then`, each with its minute.
    func sounded(since then: Date) -> [String] {
        zip(ios.sounded, ios.soundedAt).filter { $1 >= then }.map { what, at in
            "\(Int((at.timeIntervalSince(then) / 60).rounded())) \(what)"
        }
    }

    /// When iOS was given the first alert whose title begins with `what`, seconds after `then`.
    func given(_ what: String, after then: Date) -> TimeInterval? {
        ios.given.first { $0.what.hasPrefix(what) && $0.at >= then }?.at.timeIntervalSince(then)
    }

    var alarms: [Date] { ios.alarmsToCome.values.map(\.at).sorted() }
    var shown: [String] { ios.delivered.values.map(\.title).sorted() }
}

@MainActor @Suite struct LockedPhoneTests {
    /// One turn, then nobody hears of Sukrara again: the very low has rung, its repeats ring in their minutes and *No data* after them,
    /// as with all the time in the world.
    @Test(arguments: [110, 65], [true, false])
    func aVeryLowAndWhatFollowsNeedOneTurn(_ before: Int, _ byAlarm: Bool) async {
        var heard: [[String]] = []
        for isLocked in [false, true] {
            let p = await LockedPhone(byAlarm: byAlarm)
            await p.reads(before)
            p.still(minutes: 1)
            let then = p.clock.now
            if isLocked {
                await p.wakes(turns: 1, .answered(p.clock.now), .readings([p.reading(50)]))
            } else {
                await p.reads(50)
            }
            p.still(minutes: 90)
            heard.append(p.sounded(since: then))
        }
        #expect(heard[1] == heard[0])
        #expect(heard[0].filter { $0.contains("Very low") }.count == 4, "\(heard[0])")
        #expect(heard[0].contains { $0.contains("No data") } && !heard[0].contains { $0.hasSuffix(" Low") })
    }

    /// iOS rang the repeat of a low, or *No data*, with Sukrara asleep. The next reading is a very low: it doesn't wait for the clearing
    /// up of that ring. Sukrara's own timer may come first, a turn before the reading or in the same.
    @Test(arguments: [(65, 5 * 60 + 20), (65, 5 * 60 + 40), (110, 20 * 60 + 20)], [nil, 0, 1])
    func aVeryLowDoesntWaitForARingThatWasPlanned(_ before: (mgdl: Int, asleep: Int), _ timer: Int?) async {
        for byAlarm in [true, false] {
            let p = await LockedPhone(byAlarm: byAlarm)
            await p.reads(before.mgdl)
            p.still(minutes: Double(before.asleep) / 60)
            let then = p.clock.now
            #expect(p.ios.soundedAt.contains { $0 > then.addingTimeInterval(-60) })
            if let timer {
                p.ios.waits = LockedPhone.turn
                p.timer()
                await p.slowly(timer)
            }
            let told = p.clock.now
            await p.wakes(turns: 1, .answered(told), .readings([p.reading(50)]))
            #expect(p.given("Very low", after: told) == 0)
            #expect(p.sounded(since: then) == ["0 \(byAlarm ? "alarm" : "notification") Very low"])
            #expect(p.shown == ["Very low"])
            // what was asked about the older ring is answered now, and changes nothing
            await p.slowly(6)
            #expect(p.shown == ["Very low"])
            p.still(minutes: 12)
            let rang = p.sounded(since: then).filter { $0.contains("Very low") }
            #expect(rang.count == 3 && p.sounded(since: then).count == 3, "\(p.sounded(since: then))")
        }
    }

    /// *Low* and *No data* ring like an alarm too. One rings, or iOS rang it with Sukrara asleep: the very low that takes its place is
    /// with iOS before that one is ended, and before iOS is asked anything of it. In the same turn it is silent.
    @Test(arguments: [(65, 60), (65, 320), (65, 340), (110, 1220)] as [(mgdl: Int, asleep: Int)])
    func aVeryLowDoesntWaitForAnAlarmThatGoes(_ before: (mgdl: Int, asleep: Int)) async {
        var settings = AlertSettings()
        settings[.low].alarm = true
        settings[.noData].alarm = true
        let p = await LockedPhone(settings)
        await p.reads(before.mgdl)
        p.still(minutes: Double(before.asleep) / 60)
        #expect(!p.ios.ringing.isEmpty)
        let then = p.clock.now
        await p.wakes(turns: 1, .answered(then), .readings([p.reading(50)]))
        #expect(p.given("Very low", after: then) == 0)
        #expect(p.ios.ringing.values.map(\.title) == ["Very low"], "\(p.ios.ringing.values.map(\.title))")
        await p.slowly(6)
        #expect(p.shown == ["Very low"], "\(p.shown)")
        p.still(minutes: 18)
        #expect(p.sounded(since: then).allSatisfy { $0.hasSuffix("Very low") }, "\(p.sounded(since: then))")
    }

    /// A child's glucose from an account: another name came with the very low, and carbs, which take back the repeats of the low before
    /// it. None of it is written, and nothing taken back, before the alert is with iOS.
    @Test(arguments: [true, false]) func anAccountsVeryLowDoesntWaitForWhatCameWithIt(_ byAlarm: Bool) async {
        let p = await LockedPhone(
            byAlarm: byAlarm,
            source: [.source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("Ana"), .name("Ana")])
        await p.reads(65)
        #expect(p.ios.toCome.values.contains { $0.request.content.title == "Low" })
        p.still(minutes: 1)
        let then = p.clock.now
        let t = Int64(then.timeIntervalSince1970)
        let carbs = Treatment(k: .carbs, a: 15, t: t - 30, u: t * 1000, o: .phone)
        await p.wakes(
            turns: 1, .name("Anna"), .treatments(LogFacts(entries: [carbs])), .readings([p.reading(50)]),
            .answered(then))
        #expect(p.given("Very low", after: then) == 0)
        #expect(!p.ios.toCome.values.contains { $0.request.content.title == "Low" })
        await p.awake()
        #expect(p.shown == ["Very low · eat more"], "\(p.shown)")
    }

    /// Following another Sukrara, by one's own rules or by theirs: the same. What is over of theirs goes in the next turn.
    @Test(arguments: [AlertSource.own, .wearer]) func aFollowedPersonsVeryLowDoesntWait(_ rules: AlertSource)
        async throws
    {
        var settings = AlertSettings()
        settings.source = rules
        settings[.low].alarm = true
        var hers = FollowerSnapshot.empty
        hers.wearerSettings = MirroredSettings(u: 1, json: #"{"alerts":{}}"#)
        let p = await LockedPhone(
            settings,
            source: [
                .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
                .link(LinkFacts(state: .following)), .wearer(hers),
            ])
        func theirs(_ kind: String, _ state: String, _ mgdl: Int) throws -> SourceNews {
            let now = Int(p.clock.now.timeIntervalSince1970)
            return .wearerAlert(
                try AlertPayload.decode(
                    #"{"v":\#(Wire.version),"type":"alert","id":"\#(kind)","k":"\#(kind)","state":"\#(state)","at":\#(now),"t":\#(now),"sgv":\#(mgdl),"th":\#(mgdl + 1)}"#
                ))
        }
        await p.reads(65)
        if rules == .wearer { await p.awake(try theirs("low", "fire", 65)) }
        p.still(minutes: 1)
        #expect(p.ios.ringing.values.map(\.title) == ["Low"])
        let then = p.clock.now
        hers.wearerSettings = MirroredSettings(u: 2, json: #"{"alerts":{}}"#)
        let reading: [SourceNews] = [
            .name("Ana"), .treatments(LogFacts()), .readings([p.reading(50)]), .answered(then),
        ]
        let alerts = rules == .wearer ? [try theirs("low", "clear", 50), try theirs("very_low", "fire", 50)] : []
        p.tells(alerts + reading)
        await p.wakes(turns: 1, .wearer(hers))
        #expect(p.given("Very low", after: then) == 0)
        await p.wakes(turns: 1)
        #expect(p.ios.ringing.values.map(\.title) == ["Very low"])
        // theirs is over, and nothing comes with it
        guard rules == .wearer else { return }
        await p.awake()
        await p.wakes(turns: 2, try theirs("very_low", "clear", 90))
        #expect(p.ios.ringing.isEmpty && p.shown.isEmpty, "\(p.ios.ringing.values.map(\.title)) \(p.shown)")
    }

    /// Alarms were just forbidden, and their very low comes without a reading: it sounds in the turn that tells it.
    @Test func aFollowedPersonsAlertAloneSoundsWhenAlarmsWereForbidden() async throws {
        var settings = AlertSettings()
        settings.source = .wearer
        var hers = FollowerSnapshot.empty
        hers.wearerSettings = MirroredSettings(u: 1, json: #"{"alerts":{}}"#)
        let p = await LockedPhone(
            settings,
            source: [
                .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
                .link(LinkFacts(state: .following)), .wearer(hers),
            ])
        await p.reads(110)
        p.still(minutes: 1)
        (p.ios.alarmsAllowed, p.ios.sounded) = (false, [])
        let now = Int(p.clock.now.timeIntervalSince1970)
        let alert = try AlertPayload.decode(
            #"{"v":\#(Wire.version),"type":"alert","id":"very_low","k":"very_low","state":"fire","at":\#(now),"t":\#(now),"sgv":50,"th":54}"#
        )
        await p.wakes(turns: 1, .wearerAlert(alert))
        #expect(p.ios.sounded == ["notification Very low"], "\(p.ios.sounded)")
    }

    /// iOS ended Sukrara and starts it again with a low that is up: what waits in iOS is right, and nothing of it is taken back, not
    /// even for a moment.
    @Test(arguments: [65, 50], [true, false]) func aStartTakesNothingBack(_ mgdl: Int, _ byAlarm: Bool) async {
        let p = await LockedPhone(byAlarm: byAlarm)
        await p.reads(mgdl)
        p.still(minutes: 2)
        let (waited, alarms) = (Set(p.ios.toCome.keys), p.alarms)
        (p.ios.asked, p.ios.answersLater) = ([], false)
        let ended = p.ios.alarmsEnded
        p.launch()
        await p.awake()
        #expect(p.ios.asked.isEmpty && p.ios.alarmsEnded == ended, "\(p.ios.asked)")
        #expect(
            Set(p.ios.toCome.keys) == waited && p.alarms == alarms,
            "\(waited.count) \(p.ios.toCome.values.map { ($0.request.identifier, $0.at) }) \(waited)")
    }

    /// The repeat falls due as a reading comes. Sukrara asks whether it still waits, iOS says yes and rings it a moment later: nothing
    /// of it stays on the Lock Screen once the low is over.
    @Test func aRepeatThatRingsWhileItIsAskedAboutDoesntStay() async {
        let p = await LockedPhone(byAlarm: false)
        await p.reads(65)
        p.clock.advance(by: 5 * 60)
        p.tells(.answered(p.clock.now), .readings([p.reading(64)]))
        await p.slowly(1, each: 0.5)
        await p.awake()
        #expect(p.shown == ["Low"])
        p.still(minutes: 1)
        await p.reads(110)
        #expect(p.shown.isEmpty, "\(p.shown)")
    }

    /// The low is over, and Sukrara gets the one turn: its repeats don't ring, and *No data* once, at its time.
    @Test(arguments: [65, 50]) func aLowThatIsOverDoesntRingAgain(_ low: Int) async {
        let p = await LockedPhone()
        await p.reads(low)
        p.still(minutes: 2)
        let then = p.clock.now
        await p.wakes(turns: 1, .answered(p.clock.now), .readings([p.reading(110)]))
        #expect(p.shown.isEmpty && p.ios.ringing.isEmpty)
        p.still(minutes: 45)
        #expect(p.sounded(since: then) == ["20 notification No data"])
    }

    /// Muted on the Lock Screen: nothing of the low rings in that time, whatever Sukrara still gets to do.
    @Test func aMutedLowDoesntRingAgain() async {
        let p = await LockedPhone()
        await p.reads(50)
        p.still(minutes: 2)
        let then = p.clock.now
        p.logic.alerts.perform(.mute(.low, minutes: 30))
        p.still(minutes: 15)
        #expect(p.sounded(since: then).isEmpty && p.ios.ringing.isEmpty)
    }

    /// The person answers the repeat that iOS rang with Sukrara asleep. What the answer changes stays on the Lock Screen: what is heard
    /// later about that ring neither takes it away nor puts the older words in its place.
    @Test(arguments: [20, 40]) func anAnswerToARingThatWasPlannedStays(_ secondsAfter: Int) async {
        let p = await LockedPhone(byAlarm: false)
        await p.reads(65)
        p.still(minutes: 5 + Double(secondsAfter) / 60)
        p.logic.alerts.perform(.remindLess(.low))
        await p.slowly(6)
        #expect(p.shown == ["Low"])
        #expect(p.ios.delivered.values.map(\.categoryIdentifier) == [AlertNotificationIDs.alertRelaxedCategory])
    }

    /// Hours of made-up readings and answers, on an iPhone that does everything it wants to and on one that stands still after a turn or
    /// two each time: the same rings at the same times, and in the end the same on the Lock Screen.
    @Test(arguments: 0..<10) func aSlowPhoneRingsAsAFastOne(_ seed: Int) async {
        var numbers = SeededNumbers(Date(timeIntervalSince1970: Double(seed)))
        let (fast, slow) = (await LockedPhone(byAlarm: seed % 2 == 0), await LockedPhone(byAlarm: seed % 2 == 0))
        for step in 0..<30 {
            let minutes =
                Double(
                    [20, 40, 60, 60, 60, 60, 120, 290, 299, 301, 320, 340, 910, 1230].randomElement(using: &numbers)!)
                / 60
            let mgdl = [110, 110, 65, 64, 50, 50, 48, 200, 260].randomElement(using: &numbers)!
            let what = Int.random(in: 0..<10, using: &numbers)
            let turns = Int.random(in: 1...3, using: &numbers)
            for p in [fast, slow] {
                p.still(minutes: minutes)
                switch what {
                case 0: p.logic.alerts.perform(.mute(.low, minutes: 30))
                case 1: p.logic.alerts.perform(.remindLess(.low))
                case 2: p.logic.alerts.perform(.unmute(.low))
                case 3: p.timer()
                case 4: p.stopAlarm()
                default: p.tells(.answered(p.clock.now), .readings([p.reading(mgdl)]))
                }
                if p === fast { await p.awake() } else { await p.slowly(turns, each: 0) }
            }
            #expect(
                slow.sounded(since: .distantPast) == fast.sounded(since: .distantPast), "step \(step): \(what) \(mgdl)")
            guard slow.ios.sounded == fast.ios.sounded else { return }
        }
        await slow.awake()
        await fast.awake()
        #expect(slow.shown == fast.shown)
        #expect(Set(slow.ios.toCome.keys) == Set(fast.ios.toCome.keys))
        #expect(slow.alarms == fast.alarms)
    }

    /// Each thing given to iOS takes its time too: a reading gives it the plan once, not once for each thing the rules hear with it.
    @Test func aReadingGivesThePlanOnce() async {
        let p = await LockedPhone()
        for mgdl in [110, 65, 50, 49, 90] {
            p.still(minutes: 1)
            p.ios.asked = []
            await p.reads(mgdl)
            #expect(p.ios.asked.filter { $0 == "plan" }.count == p.ios.toCome.count, "\(mgdl)")
        }
    }

    /// A sensor past its end, and one whose start iOS learns more exactly: what is written about it waits for the alert.
    @Test(arguments: [true, false]) func nothingIsWrittenBeforeTheAlert(_ isOver: Bool) async {
        let p = await LockedPhone()
        func sensor(startsLater seconds: Double) -> SensorInfo {
            let start = p.clock.now.timeIntervalSince1970 - (isOver ? 15 : 3) * 86_400 + seconds
            return SensorInfo(start: start, end: start + 14 * 86_400, warmupEnd: start + 3600, renew: .here)
        }
        await p.awake(.sensor(sensor(startsLater: 0)))
        await p.reads(110)
        p.still(minutes: 1)
        await p.wakes(
            turns: 1, .sensor(sensor(startsLater: 45)), .answered(p.clock.now), .readings([p.reading(50)]))
        #expect(p.ios.sounded.last == "alarm Very low")
    }
}
