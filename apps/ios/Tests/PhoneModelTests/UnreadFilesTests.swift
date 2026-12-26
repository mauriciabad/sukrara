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

    // MARK: whether it goes to followers

    private let engines = HandEngines()

    /// Berta follows, sharing is `isOn`, then the app is ended and `source.json` can't be read, or is `damaged`; the app starts again.
    private func shares(_ isOn: Bool, hasCopy: Bool, damaged: Bool = false) async throws -> (LiveWorld, URL) {
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        engines.isFollowed()
        #expect(await world.logic.sharing.set(name: "Ana").isDone)
        #expect(await world.logic.sharing.set(on: isOn).isDone)
        await world.reading(100, minutesAgo: 9)
        let file = live(world).appending(path: "source.json")
        if !hasCopy { for one in LiveShare.accounts { engines.secrets.delete(account: one) } }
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
