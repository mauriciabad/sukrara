// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// What this iPhone keeps is there and can't be read for a while (#426): the glucose and its alerts go on, and nothing is lost.
struct UnreadFilesTests {
    private func live(_ world: LiveWorld) -> URL {
        SukraraPaths(home: world.home).appSupport.appending(path: "live", directoryHint: .isDirectory)
    }

    private func lock(_ files: [URL], _ on: Bool) throws {
        for url in files {
            try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: url.path)
        }
    }

    /// An evening with a reading, carbs and a low of one's own at 80, then the app is ended and nothing of it can be read.
    private func locked() async throws -> (LiveWorld, [URL]) {
        let world = LiveWorld()
        await world.start()
        var mine = world.seen.alerts.rules
        mine[.low].threshold = 80
        #expect(await world.logic.set(alerts: mine).isDone)
        await world.reading(100, minutesAgo: 9)
        #expect(await world.logic.log([world.entry(.carbs, 30, minutesAgo: 200)]).isDone)
        let files =
            ["source.json", "alerts.json"].map { live(world).appending(path: $0) }
            + ["readings.csv", "state.json"].map { world.readingsFolder.appending(path: $0) }
        try lock(files, true)
        #expect(
            !LiveFiles(paths: SukraraPaths(home: world.home)).isLocked, "only before the first unlock the app waits")
        world.endAndMakeAgain()
        await world.start()
        return (world, files)
    }

    private func has(_ world: LiveWorld, _ values: [Int], _ what: Comment) {
        #expect(world.seen.values == values, what)
        #expect(world.seen.log.entries.map(\.a).sorted() == [15, 30], what)
        #expect(world.logic.alerts.settings[.low].threshold == 80, what)
    }

    @Test func itGoesOnAndJoinsInTheSameRun() async throws {
        let (world, files) = try await locked()
        let before = world.notifier.rang.count
        await world.reading(60)
        #expect(world.notifier.rang.count > before, "a low rings all the same")
        #expect(await world.logic.log([world.entry(.carbs, 15)]).isDone)
        #expect(world.seen.values == [60])
        await world.logic.lookAgain()
        #expect(!world.seen.cannotReadFile, "nobody is told of a moment")

        try lock(files, false)
        world.clock.advance(by: 60)
        let rang = world.notifier.rang
        await world.logic.lookAgain()
        has(world, [100, 60], "in the same run")
        #expect(world.notifier.rang == rang, "nothing rings for it")
        await world.reading(62)
        world.endAndMakeAgain()
        await world.start()
        has(world, [100, 60, 62], "after a restart")
        #expect(
            try FileManager.default.subpathsOfDirectory(atPath: live(world).path).allSatisfy {
                !$0.contains(".meanwhile-")
            })
    }

    @Test func theAppEndsMeanwhile() async throws {
        let (world, files) = try await locked()
        await world.reading(60)
        #expect(await world.logic.log([world.entry(.carbs, 15)]).isDone)
        world.endAndMakeAgain()
        await world.start()
        #expect(world.seen.values == [60])
        await world.logic.lookAgain()
        #expect(world.seen.cannotReadFile, "still so at the next start")
        try lock(files, false)
        world.endAndMakeAgain()
        await world.start()
        has(world, [100, 60], "at the start that can read them")
        await world.logic.lookAgain()
        #expect(!world.seen.cannotReadFile)
    }

    @Test func thePersonHearsOfItWhenItLasts() async throws {
        let (world, files) = try await locked()
        world.clock.advance(by: 6 * 60)
        await world.reading(110)
        await world.logic.lookAgain()
        #expect(world.seen.cannotReadFile)
        try lock(files, false)
        world.clock.advance(by: 11)
        await world.logic.lookAgain()
        #expect(!world.seen.cannotReadFile)
    }

    /// With every file read there is nothing to look at, so nothing stands before a reading when iOS wakes the app for a moment.
    @Test func nothingIsLookedAtWhenAllWasRead() async throws {
        let world = LiveWorld()
        await world.start()
        await world.reading(100)
        let files = LiveFiles(paths: SukraraPaths(home: world.home))
        #expect(!files.hasUnread)
        let (locked, urls) = try await locked()
        let theirs = LiveFiles(paths: SukraraPaths(home: locked.home))
        #expect(theirs.hasUnread && theirs.hasUnread)
        try lock(urls, false)
        locked.clock.advance(by: 11)
        await locked.logic.lookAgain()
        _ = theirs.hasUnread
        #expect(!theirs.hasUnread, "once more after it was read, then no more")
    }

    /// Neither the hub nor the desk knows at the start what is read. The hub's file comes back first: their glucose shows and *No Readings*
    /// counts, also if the desk goes on saying nothing; and the desk's word later is about the same person: what was muted stays muted,
    /// and the low that is up doesn't ring anew.
    @Test(arguments: [false, true]) func theSamePersonIsNoOtherOne(_ deskSaysIt: Bool) async throws {
        let world = LiveWorld()
        await world.start()
        await world.reading(60)
        _ = await world.logic.mute(.high, minutes: 480)
        let quiets = world.seen.alerts.quiets
        #expect(world.notifier.rang.contains("low") && !quiets.isEmpty)
        let file = live(world).appending(path: "source.json")
        try lock([file], true)
        world.endAndMakeAgain()
        let seen = world.seen
        world.logic.start { seen.take($0) }
        await world.logic.settled()
        #expect(world.seen.values.isEmpty)
        try lock([file], false)
        world.clock.advance(by: 11)
        let rang = world.notifier.rang
        await world.logic.lookAgain()
        #expect(world.seen.values == [60] && world.seen.isReady)
        if deskSaysIt {
            await world.tell([
                .source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me"),
            ])
            #expect(world.seen.values == [60])
        }
        #expect(world.notifier.rang == rang && world.seen.alerts.quiets == quiets)
        await world.pass(minutes: 30)
        #expect(world.notifier.rang.contains("no_data"))
    }

    // MARK: whether it goes to followers

    private let engines = HandEngines()

    /// Berta follows, sharing is `isOn`, then the app is ended and `source.json` can't be read, or is `damaged`; the app starts again.
    /// `older`: what the Keychain has instead, for it refused the last choice.
    private func shares(
        _ isOn: Bool, hasCopy: Bool, damaged: Bool = false, older: KeptSharing? = nil
    ) async throws -> (LiveWorld, URL) {
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        engines.isFollowed()
        #expect(await world.logic.sharing.set(name: "Ana").isDone)
        #expect(await world.logic.sharing.set(on: isOn).isDone)
        await world.reading(100, minutesAgo: 9)
        let file = live(world).appending(path: "source.json")
        if !hasCopy { for one in LiveShare.accounts { engines.secrets.delete(account: one) } }
        if let older { LiveShare.keepCopy(older, in: engines.secrets) }
        if damaged { try Data("{broken".utf8).write(to: file) } else { try lock([file], true) }
        await starts(world)
        return (world, file)
    }

    /// iOS starts the app again, and a reading comes.
    private func starts(_ world: LiveWorld) async {
        world.endAndMakeAgain()
        await world.start()
        engines.isFollowed()
        await world.reading(110)
    }

    /// What the engine was told of the switch since the start.
    private var switched: [String] {
        engines.engine.lines.filter { $0.hasPrefix("goes on") || ["on", "off"].contains($0) }
    }

    /// Off stays off, and on stays on, by the second copy: from the first moment, before any glucose.
    @Test(arguments: [false, true], [false, true])
    func sharingGoesOnAsChosen(_ isOn: Bool, _ damaged: Bool) async throws {
        let (world, file) = try await shares(isOn, hasCopy: true, damaged: damaged)
        let word = "goes on \(isOn ? "on" : "off") Ana"
        #expect(engines.engine.lines.first == word)
        #expect(!world.seen.sharing.isUnknown)
        if !damaged {
            try lock([file], false)
            world.clock.advance(by: 11)
            await world.logic.lookAgain()
        }
        #expect(switched == [word])
        await starts(world)
        #expect(switched == [word])
    }

    /// Nothing says it: nothing goes out, the person can read why, and it is as chosen once the file can be read.
    @Test(arguments: [false, true], [false, true])
    func sharingIsOffWhileNobodyKnows(_ isOn: Bool, _ endsMeanwhile: Bool) async throws {
        let (world, file) = try await shares(isOn, hasCopy: false)
        #expect(switched == ["goes on off -"] && world.seen.sharing.isUnknown)
        if endsMeanwhile {
            await starts(world)
            #expect(switched == ["goes on off -"] && world.seen.sharing.isUnknown, "still so at the next start")
        }
        try lock([file], false)
        world.clock.advance(by: 11)
        await world.logic.lookAgain()
        #expect(switched == ["goes on off -", "goes on \(isOn ? "on" : "off") Ana"])
        #expect(!world.seen.sharing.isUnknown)
        await starts(world)
        #expect(switched == ["goes on \(isOn ? "on" : "off") Ana"])
    }

    /// The person's word counts from then on, whatever the file had.
    @Test(arguments: [false, true], [false, true])
    func thePersonSaysItMeanwhile(_ isOn: Bool, _ damaged: Bool) async throws {
        let (world, file) = try await shares(!isOn, hasCopy: false, damaged: damaged)
        await starts(world)
        #expect(switched == ["goes on off -"] && world.seen.sharing.isUnknown)
        #expect(await world.logic.sharing.set(on: isOn).isDone)
        #expect(!world.seen.sharing.isUnknown)
        if !damaged { try lock([file], false) }
        world.clock.advance(by: 11)
        await world.logic.lookAgain()
        await starts(world)
        #expect(switched.count == 1 && switched[0].hasPrefix("goes on \(isOn ? "on" : "off")"))
    }

    /// Sharing chosen before there was a second copy has one after the next start.
    @Test func anOlderChoiceGetsItsCopy() async throws {
        let (world, file) = try await shares(false, hasCopy: false)
        try lock([file], false)
        await starts(world)
        try lock([file], true)
        await starts(world)
        #expect(switched == ["goes on off Ana"])
        try lock([file], false)
    }

    /// Following ended while the file couldn't be read: whoever was followed isn't back with the file.
    @Test func whoIsReadNoMoreDoesntComeBack() {
        var kept = KeptSource()
        (kept.source, kept.history) = (SourceFacts(person: .theirs, kind: .sukrara), "ana")
        #expect(KeptSource.joined(kept, KeptSource()).history == "ana", "nothing was said yet")
        var now = KeptSource()
        now.isSaid = true
        #expect(KeptSource.joined(kept, now).history == nil)
        #expect(KeptSource.joined(kept, now).source.kind == nil)
    }

    /// iOS says it with another error than for a locked file: it counts as locked too, unless something says that the iPhone was
    /// unlocked since it was started.
    @Test func anUnreadFileCountsAsLockedUnlessTheIPhoneWasSurelyUnlocked() async throws {
        let (world, _) = try await locked()
        let files = LiveFiles(paths: SukraraPaths(home: world.home))
        #expect(!files.isLocked)
        try lock([files.unlocked], true)
        #expect(files.isLocked)
        // an app of before had no such file
        try FileManager.default.removeItem(at: files.unlocked)
        #expect(!files.isLocked)
    }

    /// The app ends before anything was written in the place of a damaged file: that nobody knows holds at the next start too.
    @Test(arguments: [false, true]) func aDamagedFileIsNoFirstStart(_ hasCopy: Bool) async throws {
        let (world, file) = try await shares(false, hasCopy: hasCopy, damaged: true)
        try? FileManager.default.removeItem(at: file)
        await starts(world)
        #expect(switched == ["goes on off \(hasCopy ? "Ana" : "-")"] && world.seen.sharing.isUnknown == !hasCopy)
    }

    /// The Keychain refused the last choice: the file has it, and counts once it can be read. What the person says meanwhile does more.
    @Test(arguments: [false, true]) func anOlderCopyDoesntBeatTheFile(_ saysItMeanwhile: Bool) async throws {
        var older = KeptSharing()
        older.name = "Ana"
        let (world, file) = try await shares(false, hasCopy: true, older: older)
        #expect(switched == ["goes on on Ana"])
        if saysItMeanwhile { #expect(await world.logic.sharing.set(on: true).isDone) }
        try lock([file], false)
        world.clock.advance(by: 11)
        await world.logic.lookAgain()
        #expect(switched.last?.contains("off") == !saysItMeanwhile)
        await starts(world)
        #expect(switched == ["goes on \(saysItMeanwhile ? "on" : "off") Ana"])
    }

    // MARK: the parts' own files

    private func file(_ world: LiveWorld, _ name: String) -> URL { live(world).appending(path: name + ".json") }

    /// What is set meanwhile and what was before are one once the files can be read, in the same run and after a restart.
    @Test func thePartsJoinTheirs() async throws {
        let world = LiveWorld()
        await world.start()
        let (doors, parts) = (world.logic.doors, world.logic.parts)
        doors.settings.close(.night)
        #expect(await parts.running.say(.h2))
        var pens = PenSettings()
        pens.primeBelow += 1
        #expect(await parts.pens.set(pens) == nil)
        #expect(await parts.pump.care.set(sets: [MySet(id: "own-a", days: 3, name: "A")]).isDone)
        await parts.settings.wentAway()
        let files = ["settings", "running", "pens", "pump-care"].map { file(world, $0) }
        try lock(files, true)
        world.endAndMakeAgain()
        await world.start()
        let now = world.logic.doors
        #expect(now.settings.kept.closed.isEmpty && now.running.sayUnlooked == .off)
        now.settings.close(.widget)
        await world.logic.parts.settings.wentAway()
        #expect(await world.logic.parts.pump.care.set(clockPrompt: false).isDone)
        try lock(files, false)
        world.clock.advance(by: 11)
        func has(_ what: Comment) {
            let (doors, care) = (world.logic.doors, world.logic.parts.pump.care)
            #expect(doors.settings.kept.closed == ["night", "widget"], what)
            #expect(doors.running.sayUnlooked == .h2 && doors.pens.settings == pens, what)
            #expect(care.kept.sets.map(\.id) == ["own-a"] && !care.kept.clockPrompt, what)
        }
        await world.logic.lookAgain()
        await world.logic.partsLooked()
        has("in the same run")
        world.endAndMakeAgain()
        await world.start()
        has("after a restart")
    }

    /// A file's settings were half taken when the app was ended, and that can't be read at the start: those of before come back all the
    /// same, but for what the person changed since.
    @Test func halfASettingsFileComesBackLate() async throws {
        let world = LiveWorld()
        await world.start()
        let before = world.logic.ownSettings
        var quieter = before
        quieter.alerts[.low].threshold = 60
        quieter.look.config.hours = 12
        #expect(await world.logic.set(quieter).isDone)
        let half = file(world, "settings-half")
        try StoreFiles.write(try JSONEncoder().encode(before), to: half)
        try lock([half], true)
        world.endAndMakeAgain()
        await world.start()
        #expect(world.logic.own[.low].threshold == 60)
        var mine = world.logic.own
        mine[.high].threshold = 220
        #expect(await world.logic.set(alerts: mine).isDone)
        try lock([half], false)
        world.clock.advance(by: 11)
        await world.logic.lookAgain()
        await world.logic.partsLooked()
        #expect(world.logic.own[.low].threshold == before.alerts[.low].threshold)
        #expect(world.logic.own[.high].threshold == 220 && world.logic.ownSettings.look == before.look)
        #expect(!FileManager.default.fileExists(atPath: half.path))
        world.endAndMakeAgain()
        await world.start()
        #expect(world.logic.own[.low].threshold == before.alerts[.low].threshold)
        #expect(world.logic.own[.high].threshold == 220)
    }

    /// Health is on, and its file can't be read: nothing goes in meanwhile, and all that came does afterwards.
    @Test func healthGoesOnOnceItsFileCanBeRead() async throws {
        let (world, health) = (LiveWorld(), HandHealth())
        world.logic.parts.health.store = health
        await world.start()
        #expect(await world.logic.doors.health.set(on: true).isDone)
        await world.reading(120)
        await world.logic.parts.health.writer?.settled()
        try lock([file(world, "health")], true)
        world.endAndMakeAgain()
        world.logic.parts.health.store = health
        await world.start()
        world.clock.advance(by: 300)
        await world.reading(118)
        await world.logic.parts.health.writer?.settled()
        #expect(health.glucose == [120])
        try lock([file(world, "health")], false)
        world.clock.advance(by: 11)
        await world.logic.lookAgain()
        await world.logic.partsLooked()
        await world.logic.parts.health.writer?.settled()
        #expect(health.glucose == [120, 118])
        #expect(world.logic.doors.health.facts?.isOn == true)
    }

    /// The pump they chose isn't written over by what is said meanwhile.
    @Test func thePumpThatWasChosenComesBack() throws {
        let url = URL.temporaryDirectory.appending(path: "pump-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(at: url) }
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let whose = WhosePump(shown: "ana", same: true)
        var file = KeptFile<PumpChoice>.json(url)
        try file.save(PumpChoice(pump: "tandem"), now: now)
        try lock([url], true)
        var next = KeptFile<PumpChoice>.json(url)
        let unread = next.read(now: now)
        #expect(unread == nil)
        try next.save(PumpChoice(whose: ["x": whose]), now: now)
        try lock([url], false)
        let isBack = next.look(now: now.addingTimeInterval(11))
        #expect(isBack)
        var last = KeptFile<PumpChoice>.json(url)
        let both = last.read(now: now)
        #expect(both == PumpChoice(pump: "tandem", whose: ["x": whose]))
    }

    /// What was chosen while the settings couldn't be read counts, and the rest is as it was.
    @Test func settingsChangedMeanwhile() throws {
        var kept = AlertSettings()
        kept[.low].threshold = 80
        kept[.high].threshold = 200
        var now = AlertSettings()
        now[.high].threshold = 220
        let both = AlertSettings.joined(kept, now)
        #expect(both[.low].threshold == 80 && both[.high].threshold == 220)
        #expect(AlertSettings.joined(kept, AlertSettings()) == kept)
        #expect(AlertSettings.joined(both, now) == both)
    }
}
