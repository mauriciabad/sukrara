// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFAudio
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// Nine in the evening, UTC: the real hub, rules, notifier and center over a made-up iOS, with the real sound files. What a
/// page sets goes in by `Logic` alone, and what comes out is what iOS holds.
final class Evening {
    static let nine = Date(timeIntervalSince1970: 1_800_000_000 + 13 * 3600)
    static let utc = TimeZone(identifier: "UTC")!
    static let sounds = URL(filePath: #filePath).appending(path: "../../../../../contracts/alerts/sounds/mac")
        .standardized

    let clock = FakeClock(Evening.nine, steady: true)
    /// Where the person is.
    var zone = Evening.utc
    /// Where iOS says that the clock or the time zone was changed.
    let changes = NotificationCenter()
    let ios: MadeUpIOS
    let home = URL.temporaryDirectory.appending(path: "evening-" + UUID().uuidString, directoryHint: .isDirectory)
    private(set) var logic: LiveLogic!
    private(set) var seen = Seen()
    private(set) var center: PhoneCenter!
    private(set) var notifier: Notifier!
    /// The real screens' model in the place of `seen`.
    private(set) var model: AppModel?
    private let hasModel: Bool
    private var desk = HandDesk()
    private var source: [SourceNews] = []

    var paths: SukraraPaths { SukraraPaths(home: home) }

    init(
        _ source: [SourceNews] = [
            .source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me"),
        ], hasModel: Bool = false
    )
        async
    {
        self.hasModel = hasModel
        ios = MadeUpIOS(clock)
        self.source = source
        await launch()
    }

    isolated deinit { try? FileManager.default.removeItem(at: home) }

    /// iOS starts the app, also after it ended it.
    func launch() async {
        center = PhoneCenter(system: ios, clock: clock, store: BookFile(paths: paths), patience: 0.05)
        weak var made: LiveLogic?
        let files = LiveFiles(paths: paths)
        let kept = files.loadAlertSettings()
        notifier = Notifier(
            center: center, sounds: SoundLibrary(source: Self.sounds, paths: paths), text: AlertText(language: .en),
            clock: clock, throughFocus: { true }, zone: { [unowned self] in zone }
        ) { made?.alerts.ringSettings(at: $0) ?? kept }
        desk = HandDesk()
        seen = Seen()
        logic = LiveLogic(
            desk: desk, files: files, notifier: notifier, outside: nil, clock: clock, wake: HandWake(),
            zone: { [unowned self] in zone }, changes: changes)
        made = logic
        logic.partsPatience = 60
        logic.alerts.plansAhead = true
        if hasModel {
            model = AppModel(logic: logic, phone: UnconnectedPhone()) { [clock] in clock.now }
        } else {
            let seen = seen
            logic.start { seen.take($0) }
        }
        await settled()
        await tell(source)
    }

    func settled() async {
        await logic.settled()
        await center.settled()
    }

    func tell(_ news: [SourceNews]) async {
        for one in news {
            desk.tell(one)
            await settled()
        }
    }

    func read(_ mgdl: Int) async {
        await tell([.answered(clock.now), .readings([Reading(t: clock.now, mgdl: mgdl, sensorRate: 0)])])
    }

    func pass(minutes: Double) {
        for _ in 0..<Int(minutes * 60) {
            clock.advance(by: 1)
            ios.pass()
        }
    }

    func log(_ kind: Treatment.Kind, _ amount: Double) async {
        let now = clock.now.timeIntervalSince1970
        _ = await logic.log([Treatment(k: kind, a: amount, t: Int64(now), u: Int64(now * 1000), o: .phone)])
        await settled()
    }

    /// What a page does with the settings it shows.
    /// `before`: what of the outcome (its second) isn't as it was set.
    func set(
        _ change: (inout AlertSettings) -> Void,
        before compare: (inout AlertSettings, AlertSettings) -> Void = { _, _ in }
    ) async {
        var rules = seen.alerts.rules
        change(&rules)
        #expect(await logic.set(alerts: rules).isDone)
        await settled()
        compare(&rules, seen.alerts.rules)
        #expect(seen.alerts.rules == rules)
    }

    /// The minutes from now on at which iOS would ring `title` (or *Low · eat more*) by a notification that sounds.
    func planned(_ title: String) -> [Int] {
        ios.toCome.values.filter { $0.request.content.title.hasPrefix(title) && $0.request.content.sound != nil }
            .map { minutes($0.at) }.sorted()
    }
    /// The same by the system's alarm.
    func alarms(_ title: String) -> [Int] {
        ios.alarmsToCome.values.filter { $0.title.hasPrefix(title) }.map { minutes($0.at) }.sorted()
    }
    private func minutes(_ at: Date) -> Int { Int((at.timeIntervalSince(clock.now) / 60).rounded()) }

    /// The files iOS was given for what is to come of `title`, by either way; "" = its own sound, "-" = none.
    func files(_ title: String) -> Set<String> {
        let notes = ios.toCome.values.map(\.request.content).filter { $0.title.hasPrefix(title) }
            .map { $0.userInfo[Notifier.soundKey] as? String ?? ($0.sound == nil ? "-" : "") }
        return Set(notes + ios.alarmsToCome.values.filter { $0.title.hasPrefix(title) }.map { $0.sound ?? "" })
    }
}

@MainActor @Suite struct EveningTests {
    // MARK: the night

    /// Off until somebody turns it on: the night rings as the day.
    @Test func theNightIsAsTheDayByDefault() async {
        let world = await Evening()
        #expect(!world.seen.alerts.rules.night.on && world.seen.alerts.nightUntil == nil)
        await world.read(200)
        // rings at once, and every 15 min until the readings are old
        #expect(world.planned("High") == [15])
    }

    /// Turning them on changes nothing yet: what was chosen for the day is there at night too, until the night is changed.
    @Test func theNightBeginsAsTheDayIs() async {
        let world = await Evening()
        await world.set {
            $0[.low].alarm = true
            $0[.high].threshold = 240
            $0.night.from = 21 * 60
        }
        await world.read(65)
        world.pass(minutes: 1)
        // the first rings by the alarm; those of the next quarter of an hour are notifications of an alert like an alarm
        func toCome() -> [String] {
            world.ios.toCome.values.map {
                "\($0.request.content.title) \($0.at) \($0.request.content.userInfo[Notifier.alarmKey] ?? "-")"
            }.sorted() + world.ios.alarmsToCome.values.map { "\($0.title) \($0.at)" }.sorted()
        }
        let before = toCome()
        #expect(world.ios.ringing.values.map(\.title) == ["Low"])
        #expect(before.contains { $0.hasPrefix("Low") && $0.hasSuffix("low") }, "\(before)")
        await world.set { $0.turnNight(on: true) }
        #expect(world.seen.alerts.nightUntil != nil)
        #expect(world.seen.alerts.rules.night[.high].threshold == 240)
        #expect(toCome() == before)
        // from then on it is its own, also after off and on
        await world.set { $0.night[.high].threshold = 300 }
        await world.set { $0.turnNight(on: false) }
        await world.set { $0.turnNight(on: true) }
        #expect(world.seen.alerts.rules.night[.high].threshold == 300)
        #expect(world.seen.alerts.rules[.high].threshold == 240)
    }

    /// Its own levels, also for what iOS holds already, and only in its hours.
    @Test func aHighOfTheEveningIsNoneAtNight() async {
        let world = await Evening()
        world.pass(minutes: 50)
        await world.read(200)
        world.pass(minutes: 1)
        #expect(world.planned("High") == [14])
        await world.set {
            $0.night.on = true
            $0.night[.high].threshold = 250
        }
        #expect(world.planned("High").isEmpty)
        // the night begins later: the ring is back, once
        await world.set { $0.night.from = 23 * 60 }
        #expect(world.planned("High") == [14])
    }

    @Test func anAlertCanRingLikeAnAlarmOnlyAtNight() async {
        let world = await Evening()
        await world.set {
            $0.night.on = true
            $0.night[.low].alarm = true
        }
        world.pass(minutes: 52)
        await world.read(65)
        world.pass(minutes: 1)
        // the next are due at 21:57 and 22:02
        #expect(world.alarms("Low").allSatisfy { $0 >= 7 } && !world.alarms("Low").isEmpty)
        #expect(world.planned("Low").contains(4))
        await world.set { $0.night[.low].alarm = false }
        #expect(world.alarms("Low").isEmpty)
    }

    @Test func theNightRepeatsByItsOwnRuleAndCanBeOffButForAVeryLow() async {
        let world = await Evening()
        await world.set {
            $0.night.on = true
            $0.night.from = 21 * 60
            $0.night[.low].repeatMin = 10
        }
        await world.read(65)
        #expect(world.planned("Low") == [10])
        #expect(world.seen.alerts.nightUntil == Evening.nine.addingTimeInterval(10 * 3600))
        await world.set { $0.night[.low].on = false }
        #expect(world.planned("Low").isEmpty)
        // whatever is stored
        await world.set { $0.night.rules[.veryLow]?.on = false }
        world.pass(minutes: 1)
        await world.read(50)
        #expect(!world.alarms("Very low").isEmpty || !world.planned("Very low").isEmpty)
    }

    /// What is planned for a whole night goes by the rule in force at each ring: over both edges of the night and midnight,
    /// for a night that begins after midnight, in another time zone, with the clock put back, and after a restart.
    @Test func whatIsPlannedGoesByTheNightItFallsIn() async {
        let world = await Evening()
        await world.set {
            $0[.noData].alarm = true
            $0.night.on = true
            $0.night[.noData] = AlertRule(on: false, threshold: 20, repeatMin: 60)
        }
        await world.read(110)
        /// Every ring of *No data*, by a notification or an alarm, minutes from 21:00 on.
        func rings() -> [Int] {
            let gone = Int((world.clock.now.timeIntervalSince(Evening.nine) / 60).rounded())
            return Set(world.planned("No data") + world.alarms("No data")).map { $0 + gone }.sorted()
        }
        func quiet(_ night: Range<Int>, _ line: Int = #line) {
            let all = rings()
            #expect(all.first == 20 && all.contains { $0 >= night.upperBound }, "line \(line): \(all)")
            #expect(all.allSatisfy { !night.contains($0) }, "line \(line): \(all)")
        }
        quiet(60..<600)
        // half past midnight to 6:00
        await world.set { ($0.night.from, $0.night.to) = (30, 6 * 60) }
        quiet(210..<540)
        #expect(rings().contains { (60..<210).contains($0) })
        let before = rings()
        await world.launch()
        #expect(rings() == before)
        // two hours further east the same night comes two hours sooner, as soon as iOS says so
        world.zone = TimeZone(secondsFromGMT: 2 * 3600)!
        world.changes.post(name: .NSSystemTimeZoneDidChange, object: nil)
        await world.settled()
        quiet(90..<420)
        // the clock put back an hour: the minutes that pass until the first ring are the same, the night's an hour later
        world.zone = Evening.utc
        world.clock.set(forward: -3600)
        world.changes.post(name: .NSSystemClockDidChange, object: nil)
        await world.settled()
        let back = Set(world.planned("No data") + world.alarms("No data")).sorted()
        #expect(back.first == 20, "\(back)")
        #expect(back.allSatisfy { !(270..<600).contains($0) } && back.contains { $0 >= 600 }, "\(back)")
    }

    /// Sukrara slept through the change of the time zone: iOS says it as soon as it runs again, for whatever it runs, and
    /// without a word of it the next look or the person's own puts it right.
    @Test(arguments: 0..<3) func aNewTimeZoneMovesTheNight(way: Int) async {
        let world = await Evening()
        await world.set {
            $0[.noData] = AlertRule(on: true, threshold: 20, repeatMin: 30, alarm: true)
            $0.night.on = true
            ($0.night.from, $0.night.to) = (22 * 60, 7 * 60)
            $0.night[.noData] = AlertRule(on: true, threshold: 20, repeatMin: 60)
        }
        await world.read(110)
        // from 21:20 until 22:00 it rings like an alarm; asleep nobody hears a notification
        func before(_ minutes: Int) -> [Int] { world.alarms("No data").filter { $0 < minutes } }
        #expect(before(600) == [20, 50])
        world.pass(minutes: 1)
        // six hours further west it is three in the afternoon: awake for hours, and it goes on ringing like one
        world.zone = TimeZone(secondsFromGMT: -6 * 3600)!
        #expect(before(599) == [19, 49])
        switch way {
        case 0: world.changes.post(name: .NSSystemTimeZoneDidChange, object: nil)
        case 1: await world.logic.wake(atMost: 0.05)
        default: world.logic.cameToFront()
        }
        await world.settled()
        #expect(before(420) == Array(stride(from: 19, to: 420, by: 30)))
        // back at night there: from 22:00 on, seven hours later, a notification again
        #expect(world.alarms("No data") == before(420))
    }

    /// The first night, as the owner's table has it: what rings like an alarm by day does at night too.
    @Test func theFirstNight() async {
        let world = await Evening()
        // the first start's page with *Ring Like an Alarm*, and its two switches as they are
        await world.set { for kind in [AlertKind.low, .veryLow, .noData] { $0[kind].alarm = true } }
        await world.set {
            $0.night.from = 21 * 60
            $0.turnNight(on: true)
        }
        await world.read(65)
        #expect(!world.alarms("Low").isEmpty)
        #expect(world.alarms("No data").contains { $0 < 600 })
        world.pass(minutes: 1)
        await world.read(50)
        world.pass(minutes: 1)
        #expect(world.ios.ringing.values.map(\.title) == ["Very low"])
    }

    // MARK: quiet by itself

    @Test func insulinQuietsAHighForAsLongAsIsSet() async {
        let world = await Evening()
        await world.read(200)
        world.pass(minutes: 1)
        await world.log(.rapid, 2)
        #expect(world.planned("High").isEmpty)
        // the readings go on, high: it comes when the hour is over
        func after(_ minutes: Int) async -> Int? {
            for minute in 0..<minutes {
                let before = world.ios.sounded.count
                world.pass(minutes: 1)
                await world.read(200)
                if world.ios.sounded.count > before { return minute + 1 }
            }
            return nil
        }
        #expect(await after(20) == nil)
        await world.set { $0.muteAfterInsulin.min = 30 }
        // iOS has it for its minute already
        #expect(world.planned("High").first == 10)
        await world.set { $0.muteAfterInsulin.min = 60 }
        #expect(!world.planned("High").contains(10))
        #expect(await after(45) == 40)
    }

    @Test func carbsQuietALowUnlessThatIsOff() async {
        let world = await Evening()
        await world.read(65)
        world.pass(minutes: 1)
        await world.log(.carbs, 15)
        // by then the reading is too old to ring by
        #expect(world.planned("Low").isEmpty)
        await world.set { $0.muteAfterCarbs.min = 10 }
        #expect(world.planned("Low").first == 10)
        // off, the carbs don't change when it repeats: 5 min after the first
        await world.set { $0.muteAfterCarbs.on = false }
        #expect(world.planned("Low").first == 4)
    }

    // MARK: the sounds

    /// Every choice, for an alert that rings like an alarm and for one that is a notification: what is planned already takes
    /// it at once, at the same minutes, and iOS finds the file.
    @Test func whatIsPlannedTakesTheChosenSoundAtOnce() async throws {
        let world = await Evening()
        await world.set {
            $0.sounds.shuffle = false
            $0[.noData].alarm = true
        }
        await world.read(65)
        world.pass(minutes: 1)
        let (low, noData) = (world.planned("Low"), world.alarms("No data"))
        #expect(!low.isEmpty && !noData.isEmpty)
        for choice in SoundChoice.all {
            await world.set {
                $0.sounds.kinds["low"] = choice
                $0.sounds.kinds["no_data"] = choice
            }
            switch choice {
            case "none":
                // an alarm always sounds: it only shows
                #expect(world.alarms("No data").isEmpty && world.planned("No data").isEmpty)
                #expect(world.files("No data") == ["-"] && world.files("Low") == ["-"])
            case "system":
                #expect(world.files("No data") == [""] && world.files("Low") == [""])
                #expect(world.planned("Low") == low && world.alarms("No data") == noData)
            default:
                #expect(world.files("Low") == ["app.mauri.sukrara.\(choice)_low_1.caf"])
                #expect(world.files("No data") == ["app.mauri.sukrara.\(choice)_no_data_1.caf"])
                #expect(world.planned("Low") == low && world.alarms("No data") == noData)
                for file in world.files("Low").union(world.files("No data")) {
                    let there = world.home.appending(path: "Library/Sounds/\(file)")
                    #expect(FileManager.default.fileExists(atPath: there.path), "\(file)")
                }
            }
        }
        #expect(world.ios.sounded == ["notification Low"])
    }

    /// The alarm that rings now has the sound chosen for it.
    @Test func aVeryLowRingsWithItsSound() async {
        let world = await Evening()
        await world.set {
            $0.sounds.pack = "soft"
            $0.sounds.kinds["very_low"] = "arcade"
        }
        await world.read(50)
        let given = world.ios.alarmsToCome.values.compactMap(\.sound)
        #expect(!given.isEmpty && given.allSatisfy { $0.hasPrefix("app.mauri.sukrara.arcade_very_low_") }, "\(given)")
        // the one without a sound of its own has the pack's
        #expect(world.files("No data").allSatisfy { $0.hasPrefix("app.mauri.sukrara.soft_no_data_") })
        world.pass(minutes: 1)
        await world.set { $0.sounds.kinds["very_low"] = nil }
        #expect(world.files("Very low").allSatisfy { $0.hasPrefix("app.mauri.sukrara.soft_very_low_") })
    }

    /// iOS plays at most 30 seconds of a file, and only of some formats (UNNotificationSound); a longer one, or another,
    /// becomes its own sound.
    @Test func everySoundIsOneThatIOSPlays() throws {
        let files = try FileManager.default.contentsOfDirectory(at: Evening.sounds, includingPropertiesForKeys: nil)
        let names = Set(files.map { $0.deletingPathExtension().lastPathComponent })
        for pack in SoundChoice.all where SoundChoice.isOurs(pack) {
            for kind in AlertKind.allCases {
                for n in 1...SoundLibrary.variants { #expect(names.contains("\(pack)_\(kind.rawValue)_\(n)")) }
            }
        }
        for file in files {
            let audio = try AVAudioFile(forReading: file)
            #expect(Double(audio.length) / audio.fileFormat.sampleRate < 30)
            #expect(audio.fileFormat.streamDescription.pointee.mFormatID == kAudioFormatAppleIMA4)
        }
    }

    /// *Play* plays what would ring: another one each time only where the alert does so too.
    @Test func playIsWhatWouldRing() {
        var numbers = SystemRandomNumberGenerator()
        for _ in 0..<20 {
            #expect(SoundChoice.file("kart", .low, shuffles: false, last: 1, using: &numbers) == "kart_low_1")
            let next = SoundChoice.file("kart", .low, shuffles: true, last: 1, using: &numbers)
            #expect(next == "kart_low_2" || next == "kart_low_3")
        }
        #expect(SoundChoice.file("system", .low, shuffles: true, last: nil, using: &numbers) == nil)
        #expect(SoundChoice.file("none", .low, shuffles: true, last: nil, using: &numbers) == nil)
    }

    // MARK: kept

    @Test func everythingIsThereAfterARestart() async {
        let world = await Evening()
        var set = AlertSettings()
        await world.set {
            $0.night.on = true
            $0.night.from = 21 * 60
            $0.night.to = 6 * 60 + 30
            for kind in AlertKind.allCases {
                $0.night[kind].on = kind != .high
                $0.night[kind].alarm = kind == .low
                $0.night[kind].repeatMin = 30
            }
            $0.night[.low].threshold = 80
            for mute in AutomaticMute.allCases {
                $0[keyPath: mute.rule].on = mute != .risingLow
                $0[keyPath: mute.rule].min = mute.minutes.max
            }
            $0.sounds = AlertSoundSettings(pack: "kart", kinds: ["low": "arcade", "high": "none"], shuffle: false)
            set = $0
        }
        for _ in 0..<2 {
            #expect(world.logic.alerts.settings == set)
            #expect(world.seen.alerts.rules == set)
            await world.launch()
        }
        // by the night's rule of the low, with its sound
        await world.read(75)
        #expect(world.ios.alarmsToCome.values.map(\.title).contains("Low"))
        #expect(world.files("Low").allSatisfy { $0 == "app.mauri.sukrara.arcade_low_1.caf" })
    }

    /// Following with the wearer's settings: their night and their mutes rule and can't be changed here, one's own stay kept;
    /// how it rings and with which sound is this iPhone's.
    @Test func theWearersNightRulesAndTheSoundIsOnesOwn() async {
        var hers = AlertSettings()
        hers.night.on = true
        hers.night.from = 21 * 60
        hers.night[.low].threshold = 60
        hers.muteAfterCarbs.min = 45
        hers.sounds.pack = "soft"
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        let world = await Evening([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
            .link(LinkFacts(state: .following)), .wearer(snapshot),
        ])
        #expect(world.seen.alerts.mirroring)
        let rules = world.seen.alerts.rules
        #expect(rules.night.on && rules.night.from == 21 * 60 && rules.night[.low].threshold == 60)
        #expect(rules.muteAfterCarbs.min == 45 && rules.sounds.pack == "quest")
        #expect(world.seen.alerts.nightUntil != nil)
        await world.set {
            $0.sounds.kinds["low"] = "kart"
            $0.night[.low].alarm = true
        }
        let kept = LiveFiles(paths: world.paths).loadAlertSettings()
        #expect(!kept.night.on && kept.muteAfterCarbs.min == 15)
        #expect(kept.sounds.kinds == ["low": "kart"] && kept.night[.low].alarm)
    }

    /// Their night is on and none was ever set here: a low and *No Readings* ring as was chosen on this iPhone, also after
    /// something else was changed; one that was set here stays.
    @Test func aFollowersNightRingsAsWasChosenHere() async throws {
        var hers = AlertSettings()
        hers.night.on = true
        hers.night.from = 21 * 60
        hers.night[.low].threshold = 65
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        let world = await Evening([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
            .link(LinkFacts(state: .following)), .wearer(snapshot),
        ])
        await world.set {
            $0[.low].alarm = true
            $0[.noData] = AlertRule(on: true, threshold: 45, repeatMin: 30, alarm: true)
        } before: {
            $0.night = $1.night
        }
        func night() -> NightSettings { world.seen.alerts.rules.night }
        #expect(night()[.low] == AlertRule(on: true, threshold: 65, repeatMin: 5, alarm: true))
        #expect(night()[.noData] == AlertRule(on: true, threshold: 45, repeatMin: 30, alarm: true))
        // their phone says a low, at 21:00
        await world.read(60)
        let now = Int(world.clock.now.timeIntervalSince1970)
        let low =
            #"{"v":\#(Wire.version),"type":"alert","id":"low-1","k":"low","state":"fire","at":\#(now),"t":\#(now),"sgv":60,"th":65}"#
        await world.tell([.wearerAlert(try AlertPayload.decode(low))])
        #expect(world.alarms("Low") == [0], "\(world.ios.sounded)")
        // another sound sets no night: the next choice for the day still counts at night
        await world.set { $0.sounds.kinds["low"] = "kart" }
        #expect(LiveFiles(paths: world.paths).loadAlertSettings().night == NightSettings())
        await world.set {
            $0[.low].alarm = false
        } before: {
            $0.night = $1.night
        }
        #expect(!night()[.low].alarm)
        await world.launch()
        #expect(!night()[.low].alarm && night()[.noData].alarm)
        // chosen for the night, it is the night's own
        await world.set { $0.night[.low].alarm = true }
        await world.set { $0[.low].alarm = false }
        #expect(night()[.low].alarm && night()[.low].threshold == 65)
    }

    /// A low that rings like an alarm by day here, made quiet for the night: the night is then just the standard, and still the
    /// night's own, also after a restart. The day chosen again doesn't bring the alarm back.
    @Test func aFollowersLowMadeQuietForTheNightStaysQuiet() async throws {
        var hers = AlertSettings()
        hers.turnNight(on: true)
        hers.night.from = 21 * 60
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        let world = await Evening([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
            .link(LinkFacts(state: .following)), .wearer(snapshot),
        ])
        await world.set {
            $0[.low].alarm = true
        } before: {
            $0.night = $1.night
        }
        func night() -> NightSettings { world.seen.alerts.rules.night }
        #expect(night()[.low].alarm)
        await world.set { $0.night[.low].alarm = false }
        #expect(!night()[.low].alarm)
        #expect(LiveFiles(paths: world.paths).loadAlertSettings().night.set == true)
        await world.launch()
        #expect(!night()[.low].alarm && world.seen.alerts.rules[.low].alarm)
        await world.set { $0[.low].alarm = false }
        await world.set { $0[.low].alarm = true }
        #expect(!night()[.low].alarm && night()[.veryLow].alarm)
    }

    /// A night that was set here keeps its own levels, also when they are the standard: a change to it while the followed person's
    /// levels apply takes none from one's own day.
    @Test func aChangeInTheirNightKeepsTheLevelsOfOnesOwn() async {
        var hers = AlertSettings()
        hers.turnNight(on: true)
        hers.night.from = 21 * 60
        hers.night[.low].threshold = 60
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: hers.encoded(), as: UTF8.self))}"#)
        let world = await Evening([
            .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
            .link(LinkFacts(state: .following)), .wearer(snapshot),
        ])
        func own() -> NightSettings { LiveFiles(paths: world.paths).loadAlertSettings().night }
        // a night of one's own, and all in it is the standard
        await world.set {
            $0[.low].alarm = true
        } before: {
            $0.night = $1.night
        }
        await world.set { $0.night[.low].alarm = false }
        #expect(own().set == true && own()[.low].threshold == 70)
        // by one's own settings the day gets another level
        await world.set {
            $0.source = .own
        } before: {
            $0 = $1
        }
        await world.set { $0[.low].threshold = 65 }
        await world.set {
            $0.source = .wearer
        } before: {
            $0 = $1
        }
        #expect(world.seen.alerts.rules.night[.low].threshold == 60)
        await world.set { $0.night[.low].alarm = true }
        #expect(own()[.low] == AlertRule(on: true, threshold: 70, repeatMin: 5, alarm: true))
        // and with one's own again, that is the night
        await world.set {
            $0.source = .own
        } before: {
            $0 = $1
        }
        await world.set { $0.turnNight(on: true) }
        #expect(world.seen.alerts.rules.night[.low].threshold == 70 && world.seen.alerts.rules[.low].threshold == 65)
    }

    // MARK: what the pages say

    @Test func aPageSaysWhatRingsAtNightAndHow() {
        var rules = AlertSettings()
        func at(_ kind: AlertKind, night: Bool = true, allowed: Bool = true) -> Reach {
            rules.reach(kind, atNight: night, alarmsAllowed: allowed)
        }
        // the night is as the day
        #expect(at(.veryLow) == .alarm && at(.low) == .notification && at(.fallingFast) == .off)
        #expect(at(.veryLow, allowed: false) == .notification)
        rules.night.on = true
        rules.night[.low].alarm = true
        rules.night[.high].on = false
        #expect(at(.low) == .alarm && at(.low, night: false) == .notification)
        #expect(at(.high) == .off && at(.high, night: false) == .notification)
        #expect(!rules.silencesVeryLow)
        rules.sounds.pack = "none"
        #expect(rules.silencesVeryLow && at(.veryLow) == .silent)
        rules.sounds.kinds["very_low"] = "quest"
        #expect(!rules.silencesVeryLow && at(.veryLow) == .alarm)
        rules.sounds.kinds["very_low"] = "none"
        #expect(rules.silencesVeryLow && at(.veryLow) == .silent)
        rules.on = false
        #expect(at(.low) == .off)
        #expect(Words.howItRings(day: .off, night: .off) == nil)
        #expect(Words.howItRings(day: .off, night: .alarm) == Words.howItRings(day: .alarm, night: .alarm))
        #expect(
            Words.howItRings(day: .notification, night: .alarm) != Words.howItRings(day: .alarm, night: .notification))
    }

    /// Home says every how many minutes an alert repeats: at night by the night's rule.
    @Test func homeSaysTheNightsRepeat() {
        var alerts = AlertFacts()
        alerts.active = [.init(kind: .low, firedAt: .now)]
        (alerts.rules.night.on, alerts.rules.night.from, alerts.rules.night.to) = (true, 0, 1439)
        alerts.rules.night[.low].repeatMin = 20
        var phone = PhoneFacts()
        (phone.notifications, phone.alarms, phone.bluetooth) = (.allowed, .allowed, .allowed)
        let blocks = HomeBlock.of(
            why: WhyFacts(), alerts: alerts, phone: phone,
            source: SourceFacts(person: .yours, kind: .sensor, pairing: .paired), treatments: [], oneTap: nil,
            logsInOneTap: false, now: Calendar.current.startOfDay(for: .now).addingTimeInterval(12 * 3600))
        #expect(
            blocks.contains {
                if case .alert(.low, everyMin: 20, _, _) = $0 { true } else { false }
            }, "\(blocks)")
    }
}
