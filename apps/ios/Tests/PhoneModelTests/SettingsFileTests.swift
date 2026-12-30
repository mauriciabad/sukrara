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

/// A settings file makes no alert quieter unsaid, and takes nothing back that was chosen while it waited.
@Suite(.serialized)
struct SettingsFileTests {
    private let engines = HandEngines()
    private let world: LiveWorld
    private let folder = URL.temporaryDirectory.appending(
        path: "settings-\(UUID().uuidString)", directoryHint: .isDirectory)

    init() throws {
        world = LiveWorld(shares: engines.shares)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    }

    /// Both alerts that keep a person safe ring like an alarm.
    private static let loud: AlertSettings = {
        var rules = AlertSettings()
        rules[.noData].alarm = true
        return rules
    }()

    /// The app of somebody with a sensor, or of somebody who follows Ana by her settings.
    private func app(follows: Bool = false, _ own: AlertSettings = loud, hers: AlertSettings = AlertSettings())
        async throws -> AppModel
    {
        let model = AppModel(
            logic: world.logic, phone: UnconnectedPhone(), clock: { [clock = world.clock] in clock.now })
        await world.logic.settled()
        world.logic.cameToFront()
        if follows {
            await world.tell([
                .source(SourceFacts(person: .theirs, kind: .sukrara)), .history("Ana"),
                .link(LinkFacts(state: .following)), .wearer(self.hers(hers)),
            ])
        } else {
            await world.tell([.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        }
        try await world.logic.set(alerts: own).get()
        await model.readPhone()
        return model
    }

    /// Ana's settings as they come from her phone.
    private func hers(_ alerts: AlertSettings) -> FollowerSnapshot {
        var snapshot = FollowerSnapshot.empty
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"alerts":\#(String(decoding: alerts.encoded(), as: UTF8.self))}"#)
        return snapshot
    }

    private func opened(_ data: Data, _ model: AppModel) async throws -> SettingsFile.Found {
        let file = folder.appending(path: "\(UUID().uuidString).json")
        try data.write(to: file)
        model.open(file: file)
        return try await found(model)
    }

    private func found(_ model: AppModel) async throws -> SettingsFile.Found {
        for _ in 0..<500 {
            if case .asksSettings(let found) = model.fileDesk?.incoming?.stage { return found }
            try await Task.sleep(for: .milliseconds(10))
        }
        throw ImportRefusal.unreadable
    }

    /// Another phone's settings: these with `change`.
    private func file(_ rules: AlertSettings = loud, _ change: (inout OwnSettings) -> Void) throws -> Data {
        var settings = OwnSettings()
        settings.alerts = rules
        change(&settings)
        return try SettingsFile.write(settings, app: "x")
    }

    // MARK: what gets quieter

    enum Silence: CaseIterable {
        case allOff, veryLowNoAlarm, noSound, noReadingsOff, noReadingsNoAlarm

        func callAsFunction(_ rules: inout AlertSettings) {
            switch self {
            case .allOff: rules.on = false
            case .veryLowNoAlarm: rules[.veryLow].alarm = false
            case .noSound: rules.sounds.pack = "none"
            case .noReadingsOff: rules[.noData].on = false
            case .noReadingsNoAlarm: rules[.noData].alarm = false
            }
        }

        /// A line each, by the alert's name.
        var titles: [String] {
            switch self {
            case .allOff: ["All Alerts: Off"]
            case .veryLowNoAlarm: ["Very Low: No Alarm"]
            case .noSound: ["Very Low: No Sound", "No Readings: No Sound"]
            case .noReadingsOff: ["No Readings: Off"]
            case .noReadingsNoAlarm: ["No Readings: No Alarm"]
            }
        }
    }

    /// On a follower's iPhone too, whose levels are the followed person's: how an alert rings, whether any does and all
    /// of no readings are its own, and the file's from the yes on. The sheet says so before, by the alert's name.
    @Test(arguments: Silence.allCases, [false, true]) func itSaysWhatItSilences(_ silence: Silence, follows: Bool)
        async throws
    {
        let model = try await app(follows: follows)
        let before = world.logic.alerts.settings
        let found = try await opened(try file { silence(&$0.alerts) }, model)
        let asked = model.quieter(with: found.settings).asked
        #expect(asked.map { Words.file($0).map(\.title) } == silence.titles)
        await model.shownFile?.takeSettings()
        // what was said is what holds now
        let now = world.logic.alerts.settings
        #expect(Quieter.from(before, to: now, alarmsAllowed: true) == asked?.what && asked != nil)
    }

    /// Nothing is said when nothing gets quieter, nor when the alerts were off before.
    @Test(arguments: [false, true]) func nothingIsSaidForNothing(follows: Bool) async throws {
        let model = try await app(follows: follows)
        #expect(model.quieter(with: try await opened(try file { _ in }, model).settings).isEmpty)
        let louder = try file {
            $0.alerts[.low].threshold = 80
            $0.alerts[.high].threshold = 160
            $0.alerts[.low].alarm = true
            $0.alerts[.high].repeatMin = 5
            $0.alerts.muteAfterInsulin.on = false
            $0.alerts.muteAfterCarbs.min = 10
            $0.sensorEnd.set($0.sensorEnd.reminders + [.init(days: 5, minute: 600)])
        }
        #expect(model.quieter(with: try await opened(louder, model).settings).isEmpty)
        var off = Self.loud
        off.on = false
        try await world.logic.set(alerts: off).get()
        let alsoOff = try file { $0.alerts = off }
        #expect(model.quieter(with: try await opened(alsoOff, model).settings).isEmpty)
    }

    /// Every one of an iPhone's settings of the alerts, made quieter alone, has a line of its own.
    @Test func everySettingThatIsQuieterIsSaid() {
        var old = Self.loud
        for kind in AlertKind.allCases { old[kind].on = true }
        old.turnNight(on: true)
        func said(_ change: (inout AlertSettings) -> Void) -> [String] {
            var new = old
            change(&new)
            #expect(QuieterWay.all(new, to: old).isEmpty, "the way back is louder")
            return QuieterWay.all(old, to: new).map {
                let change = Words.change($0, .mgdl)
                return "\(Words.name($0)): \(change.then), now \(change.now ?? "")"
            }
        }
        for kind in AlertKind.allCases {
            let quieter = kind == .veryLow || kind == .low ? -5.0 : 5
            let name = Words.alert(kind)
            for atNight in [false, true] {
                let who = atNight ? "\(name) at Night" : "\(name) by Day"
                #expect(said { $0[kind, atNight: atNight].threshold += quieter }.map { $0.hasPrefix(who) } == [true])
                let rarer = said { $0[kind, atNight: atNight].repeatMin = 0 }
                #expect(rarer == ["\(who): Once, now \(Words.repeats(short: old[kind].repeatMin, isFirst: true))"])
                #expect(said { $0[kind, atNight: atNight].repeatMin += 1 }.count == 1)
                if old[kind].alarm {
                    let shown = said { $0[kind, atNight: atNight].alarm = false }
                    #expect(shown == ["\(who): Notification, now Alarm"])
                }
                // a very low is never off at night, whatever is set
                let off = said { $0[kind, atNight: atNight].on = false }
                #expect(off.map { $0.hasPrefix("\(who): Off, now ") } == (atNight && kind == .veryLow ? [] : [true]))
            }
            #expect(
                said { $0.sounds.kinds[kind.rawValue] = "none" }.map { $0.hasPrefix("\(name): No Sound") } == [true])
        }
        for mute in AutomaticMute.allCases {
            #expect(said { $0[keyPath: mute.rule].min += 5 }.map { $0.hasPrefix(Words.title(mute)) } == [true])
            old[keyPath: mute.rule].on = false
            #expect(said { $0[keyPath: mute.rule].on = true }.map { $0.hasSuffix("now Off") } == [true])
        }
        // the button that was pressed before the file lasts longer too: the next low comes without a word
        #expect(said { $0.notificationActions.muteMin = 120 } == ["Mute For: 2 h, now 30 min"])
        #expect(said { $0.notificationActions.relaxMin = 60 } == ["Repeat Less: Every: 1 h, now 30 min"])
        #expect(said { $0.notificationActions.backMgdl = 20 } == ["Back in Range By: 20 mg/dL, now 10 mg/dL"])
        #expect(said { $0.notificationActions.backMin = 30 } == ["Back in Range For: 30 min, now 10 min"])
        // the night is as the day but for one: its end gives only that one its day's rule back
        old[.low, atNight: true].threshold = 75
        #expect(said { $0.turnNight(on: false) } == ["Low at Night: Below 70 mg/dL, now Below 75 mg/dL"])
        old[.low, atNight: true].threshold = 65
        let hours = "Low, \(Words.time(ofDay: 7 * 60))–\(Words.time(ofDay: 9 * 60))"
        #expect(said { $0.night.to = 9 * 60 } == ["\(hours): Below 65 mg/dL, now Below 70 mg/dL"])
        // several of one alert are one line
        let all = said {
            $0[.low].threshold = 60
            $0[.low].repeatMin = 30
        }
        #expect(all == ["Low by Day: Below 60 mg/dL · every 30 min, now Below 70 mg/dL · every 5 min"])
    }

    @Test func fewerReminders() throws {
        let old = SensorEndSettings()
        // all there is of them: one that is added has to be compared as well
        let parts = try JSONSerialization.jsonObject(with: JSONEncoder().encode(old)) as? [String: Any]
        #expect(parts?.keys.sorted() == ["endedRepeatHours", "evening", "reminders"])
        func isSaid(_ change: (inout SensorEndSettings) -> Void) -> Bool {
            var new = old
            change(&new)
            return !QuieterWay.all(old, to: new).isEmpty
        }
        #expect(!isSaid { _ in } && !isSaid { $0.set($0.reminders + [.init(hours: 3)]) })
        #expect(isSaid { $0.set([]) } && isSaid { $0.evening = false } && isSaid { $0.endedRepeatHours = 0 })
        #expect(isSaid { $0.endedRepeatHours += 1 } && !isSaid { $0.endedRepeatHours -= 1 })
        // its hours are the reminders' too, on or off
        func waits(_ from: Int, _ to: Int) -> Bool {
            var night = NightSettings()
            (night.from, night.to) = (from, to)
            return !QuieterWay.all(NightSettings(), to: night).isEmpty
        }
        #expect(!waits(22 * 60, 7 * 60) && !waits(23 * 60, 6 * 60) && !waits(0, 0))
        #expect(waits(22 * 60, 9 * 60) && waits(21 * 60, 6 * 60))
    }

    /// A follower's levels wait: they are said as such, and nothing of them holds.
    @Test func aFollowersLevelsWait() async throws {
        let model = try await app(follows: true)
        let before = world.logic.alerts.settings
        let found = try await opened(
            try file {
                $0.alerts[.low].threshold = 60
                $0.alerts[.veryLow].on = false
                $0.alerts.muteAfterInsulin.min = 120
            }, model)
        let quieter = model.quieter(with: found.settings)
        #expect(quieter.asked == nil && quieter.ways.isEmpty)
        #expect(quieter.later.map(\.when) == [.ownSettings])
        #expect(quieter.later.first?.ways.map(Words.name) == ["Very Low", "Low", "Mute Highs After Insulin"])
        await model.shownFile?.takeSettings()
        #expect(world.logic.alerts.settings == before)
        // and once its own apply they do, as was said
        var own = world.logic.alerts.settings
        own.source = .own
        try await world.logic.set(alerts: own).get()
        #expect(world.logic.alerts.settings[.low].threshold == 60)
    }

    /// How the two that keep a person safe come at night is this iPhone's own, also while its night is off: they are quieter
    /// from the night on in which Ana turns hers on, and nothing is touched here then. The sheet says so before.
    @Test func herNightComesLater() async throws {
        let model = try await app(follows: true)
        let before = world.logic.alerts.settings
        let found = try await opened(
            try file {
                $0.alerts.changeNight(.veryLow) { $0.alarm = false }
                $0.alerts.changeNight(.noData) { $0.on = false }
            }, model)
        #expect(!found.settings.alerts.night.on)
        let quieter = model.quieter(with: found.settings)
        #expect(quieter.asked == nil && quieter.ways.isEmpty)
        #expect(quieter.later.map(\.when) == [.turnedOn])
        #expect(quieter.later.first?.ways.map(Words.name) == ["Very Low at Night", "No Readings at Night"])
        await model.shownFile?.takeSettings()
        #expect(world.logic.alerts.settings[.veryLow] == before[.veryLow])

        var night = AlertSettings()
        night.turnNight(on: true)
        await world.tell([.wearer(hers(night))])
        let now = world.logic.alerts.settings
        #expect(now.night.on)
        #expect(now.reach(.veryLow, atNight: true, alarmsAllowed: true) == .notification)
        #expect(now.reach(.noData, atNight: true, alarmsAllowed: true) == .off)
    }

    /// And Ana's next very low rings after such a file as before it; it is silent only after the one that said so.
    @Test(arguments: [false, true]) func theNextVeryLowRings(allOff: Bool) async throws {
        let model = try await app(follows: true)
        let change = { (new: inout OwnSettings) in
            if allOff { new.alerts.on = false } else { new.alerts[.veryLow].on = false }
        }
        let found = try await opened(try file(Self.loud, change), model)
        #expect((model.quieter(with: found.settings).asked != nil) == allOff)
        await model.shownFile?.takeSettings()
        let now = Int(world.clock.now.timeIntervalSince1970)
        let low =
            #"{"v":\#(Wire.version),"type":"alert","id":"a","k":"very_low","state":"fire","at":\#(now),"t":\#(now),"sgv":50,"th":55}"#
        await world.tell([.wearerAlert(try AlertPayload.decode(low))])
        #expect(world.notifier.rang == (allOff ? [] : ["very_low"]))
    }

    /// The phone of a follower who chose your settings alerts by the file's from the yes on, and by the old ones after *Put
    /// Back*: both say so before. Nothing is said for what only this iPhone does.
    @Test func yourFollowersGetThemToo() async throws {
        let model = try await app()
        func sent() throws -> AlertSettings {
            let text = try #require(engines.engine.settings?.alerts)
            return try JSONDecoder().decode(AlertSettings.self, from: Data(text.utf8))
        }
        let found = try await opened(try file { $0.alerts[.low].threshold = 60 }, model)
        #expect(!model.reachesFollowers(found.settings), "nobody follows")
        engines.isFollowed()
        #expect(model.reachesFollowers(found.settings))
        await model.shownFile?.takeSettings()
        #expect(try sent()[.low].threshold == 60)
        let desk = try #require(model.fileDesk)
        #expect(model.reachesFollowers(try #require(desk.old)))
        try await desk.putBack().get()
        #expect(try sent()[.low].threshold == 70)

        let onlyHere = try file {
            $0.look.unit = .mmol
            $0.alerts[.low].alarm = true
            $0.alerts.sounds.pack = "none"
            $0.alerts[.noData].on = false
        }
        #expect(!model.reachesFollowers(try await opened(onlyHere, model).settings))
        let changes: [(inout AlertSettings) -> Void] = [
            { $0.on = false }, { $0[.veryLow].on = false }, { $0[.high].repeatMin = 60 }, { $0.night.on = true },
            { $0.muteAfterCarbs.min = 60 },
        ]
        for change in changes {
            let found = try await opened(try file { change(&$0.alerts) }, model)
            #expect(model.reachesFollowers(found.settings))
        }
        // somebody else's glucose is read here now: nothing goes out
        engines.isFollowed(.notYours)
        #expect(!model.reachesFollowers(found.settings))
    }

    /// All of them off: a phone that goes by your settings gets no low either. Its owner has touched nothing, so the sheet
    /// says it here.
    @Test func allOffIsAlsoOffForYourFollowers() async throws {
        let model = try await app()
        engines.isFollowed()
        let off = try file { $0.alerts.on = false }
        let found = try await opened(off, model)
        #expect(model.reachesFollowers(found.settings))
        #expect(
            Words.followersToo(areOn: found.settings.alerts.on).title
                == "Your followers get no low or high alerts either")
        await world.reading(110)
        await model.shownFile?.takeSettings()
        engines.engine.clearLines()
        await world.pass(minutes: 5)
        await world.reading(50)
        #expect(engines.engine.alerts.isEmpty && world.notifier.rang.isEmpty)
        try await #require(model.fileDesk).putBack().get()
        #expect(engines.engine.alerts.map(\.kind) == ["very_low"] && world.notifier.rang == ["very_low"])
    }

    /// The file's own low alerts at once: its settings are in use, so nothing is said to be waiting, and nothing offers
    /// not to import it. The way back is there.
    @Test(arguments: [75, 110]) func theFilesOwnAlertLeavesNoFileWaiting(glucose: Int) async throws {
        let model = try await app()
        await world.reading(glucose)
        _ = try await opened(try file { $0.alerts[.low].threshold = 80 }, model)
        await model.shownFile?.takeSettings()
        let desk = try #require(model.fileDesk)
        #expect(world.notifier.rang == (glucose == 75 ? ["low"] : []))
        #expect(world.logic.alerts.settings[.low].threshold == 80 && desk.before != nil)
        // without an alert the sheet stays, with its *Undo*
        #expect((desk.incoming == nil) == (glucose == 75) && !desk.isAside)
    }

    /// An alert comes while the yes is being done: the sheet makes room, and *Don't Import* isn't offered for what is already
    /// on its way.
    @Test func whatIsBeingTakenIsNotWaiting() async throws {
        let model = try await app()
        await world.reading(110)
        _ = try await opened(try file { $0.look.unit = .mmol }, model)
        let desk = try #require(model.fileDesk)
        let run = try #require(model.shownFile)
        let taking = Task { await run.takeSettings() }
        while !run.isBusy, !run.isDone { await Task.yield() }
        #expect(run.isBusy)
        desk.stepAside()
        #expect(desk.isAside && desk.waiting == nil && model.shownFile == nil)
        await taking.value
        #expect(desk.incoming == nil && !desk.isAside && desk.settings.look.unit == .mmol)
    }

    /// Mute All ends by its time while a file is looked at: the low that rings then is not under it.
    @Test func aMuteThatEndsMakesRoom() async throws {
        let model = try await app()
        #expect(await model.muteAll(.until(world.clock.now.addingTimeInterval(600))) == nil)
        await world.reading(50)
        _ = try await opened(try file { $0.look.unit = .mmol }, model)
        #expect(model.shownFile != nil && world.notifier.rang.isEmpty, "nothing rings: it needn't wait")
        await world.pass(minutes: 5)
        await world.reading(50)
        #expect(model.shownFile != nil)
        await world.pass(minutes: 6)
        #expect(world.notifier.rang == ["very_low"])
        #expect(model.shownFile == nil && model.fileDesk?.isAside == true)
    }

    /// Each phone's own: where the alarms ring, and by whose settings a follower alerts. The rest has its page here and comes along.
    @Test func whereAlarmsRingStays() async throws {
        let model = try await app()
        let found = try await opened(
            try file {
                $0.alerts.persistence.lowMin = 15
                $0.alerts.pump = []
                $0.alerts.sensorEnded = false
                $0.alerts.highCheck = false
                $0.alerts.notificationActions.muteMin = 120
                $0.alerts.rings = [.pump]
                $0.alerts[.high].threshold = 200
            }, model)
        var expected = Self.loud
        expected.source = found.settings.alerts.source
        expected[.high].threshold = 200
        expected.persistence.lowMin = 15
        (expected.pump, expected.sensorEnded, expected.highCheck) = ([], false, false)
        expected.notificationActions.muteMin = 120
        #expect(found.settings.alerts == expected)
        #expect(found.stays == ["alerts.rings"])
        // and what of it is quieter is named before
        let quieter = model.quieter(with: found.settings)
        let named = quieter.ways.map(\.what)
        #expect(named.contains(.sensorEnded) && named.contains(.highCheck) && named.contains(.pressed(.mute)))
        // by its own line, and not a second time under it
        #expect(quieter.asked.map { Words.file($0).map(\.title) } == ["Low: Later"] && !named.contains(.waits(.low)))
        #expect(named.contains(.pumpAlarms(Self.loud.pump)))
    }

    /// Whether a very low without an answer is told, here and to the followers, has a page: a file changes it, and says so before.
    @Test func aVeryLowNobodyAnswers() async throws {
        let model = try await app()
        func said(_ change: (inout EscalationSettings) -> Void) async throws -> [String] {
            let found = try await opened(try file { change(&$0.alerts.escalation) }, model)
            return model.quieter(with: found.settings).ways.map {
                let change = Words.change($0, .mgdl)
                return "\(Words.name($0)): \(change.then), now \(change.now ?? "")"
            }
        }
        #expect(try await said { $0.min = 10 } == ["Tell My Followers: After 10 min, now After 5 min"])
        #expect(try await said { $0.on = false } == ["Tell My Followers: Off, now After 5 min"])
        #expect(try await said { $0.follow = false } == ["Tell Me When They Don't Answer: Off, now On"])
        await model.shownFile?.takeSettings()
        #expect(world.logic.alerts.settings.escalation == EscalationSettings(follow: false))
        // the way back is louder
        #expect(try await said { _ in } == [])
    }

    /// *Upload Interval* comes with a file, stays with one that hasn't it, and is put back.
    @Test func theUploadInterval() async throws {
        let model = try await app()
        #expect(await world.logic.sharing.set(every: 5).isDone)
        _ = try await opened(try file { _ in }, model)
        await model.shownFile?.takeSettings()
        #expect(model.sharing?.every == 5 && engines.engine.every == 5)
        let found = try await opened(try file { $0.uploadsEvery = 30 }, model)
        #expect(found.settings.uploadsEvery == 30)
        await model.shownFile?.takeSettings()
        #expect(model.sharing?.every == 30 && engines.engine.every == 30)
        #expect(try await #require(model.fileDesk).putBack().isDone)
        #expect(model.sharing?.every == 5 && engines.engine.every == 5)
    }

    // MARK: what was changed meanwhile

    /// An alert keeps the file waiting, and the person sets that alert right before looking at it: a file that says
    /// nothing of alerts changes none, shown again or not.
    @Test(arguments: [true, false]) func itTakesNothingBack(isShownAgain: Bool) async throws {
        let model = try await app()
        await world.reading(50)
        let graphOnly = Data(
            #"{"kind":"sukrara-settings","v":1,"settings":{"graph":{"bandLow":75}}}"#.utf8)
        _ = try await opened(graphOnly, model)
        #expect(model.fileDesk?.isAside == true)
        var rules = Self.loud
        rules[.low].threshold = 80
        try await world.logic.set(alerts: rules).get()
        if isShownAgain {
            model.fileDesk?.show()
            let found = try await found(model)
            #expect(found.settings.alerts[.low].threshold == 80 && !found.hasAlerts)
        }
        await model.fileDesk?.incoming?.takeSettings()
        let now = try #require(model.fileDesk).settings
        #expect(now.alerts[.low].threshold == 80 && now.look.config.bands.low == 75)
        #expect(world.logic.alerts.settings[.low].threshold == 80)
    }

    /// *Put Back* a month later: by whose settings a follower alerts is no file's to change, nor the way back from one.
    @Test func puttingBackKeepsWhatNoFileHadChanged() async throws {
        let model = try await app(follows: true)
        _ = try await opened(try file { $0.alerts[.low].threshold = 60 }, model)
        await model.shownFile?.takeSettings()
        var own = world.logic.alerts.settings
        own.source = .own
        try await world.logic.set(alerts: own).get()
        let desk = try #require(model.fileDesk)
        #expect(desk.settings.alerts.source == .own && desk.settings.alerts[.low].threshold == 60)
        try await desk.putBack().get()
        #expect(desk.settings.alerts.source == .own)
        #expect(desk.settings.alerts[.low].threshold == 70)
    }

    // MARK: files nobody's app wrote

    /// Hundreds of levels would take more stack than a thread has.
    @Test func aDeepOne() async throws {
        let desk = try #require(try await app().fileDesk)
        for deep in [
            String(repeating: #"{"alerts":"#, count: 500) + "1" + String(repeating: "}", count: 500),
            String(repeating: "[", count: 400) + String(repeating: "]", count: 400),
        ] {
            let file = folder.appending(path: "deep.json")
            let text =
                #"{"kind":"sukrara-settings","v":1,"settings":{"alerts":{"alerts":{"on":false,"x":"# + deep + "}}}}"
            try Data(text.utf8).write(to: file)
            await #expect(throws: ImportRefusal.notSettings) { _ = try await desk.readSettings(file) }
        }
        // brackets in a text are none
        let file = folder.appending(path: "flat.json")
        let text = #"{"kind":"sukrara-settings","v":1,"app":"\"[[[[[[[[[[[[[[[[[[[[[[[[[[[","settings":{}}"#
        try Data(text.utf8).write(to: file)
        #expect(try await desk.readSettings(file).count == 0)
    }
}
