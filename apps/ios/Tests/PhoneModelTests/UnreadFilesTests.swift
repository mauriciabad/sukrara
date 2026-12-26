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
