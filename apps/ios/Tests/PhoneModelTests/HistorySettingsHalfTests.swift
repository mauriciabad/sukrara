// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// A settings file goes into a file for each part of the app, one after the other. Whatever happens in between, all of it holds or none.
@Suite(.serialized)
struct HistorySettingsHalfTests {
    private let world = LiveWorld()
    private var live: URL {
        SukraraPaths(home: world.home).appSupport.appending(path: "live", directoryHint: .isDirectory)
    }
    private var half: URL { live.appending(path: "settings-half.json") }
    private var isHalf: Bool { FileManager.default.fileExists(atPath: half.path) }

    /// Another value in every part that a file has, and the lows quieter.
    private func quieter(_ old: OwnSettings) -> OwnSettings {
        var new = old
        new.pump.clockPrompt.toggle()
        new.pens.offer += 1
        new.alerts[.low].threshold = 60
        new.alerts[.high].on = false
        new.look.unit = old.look.unit == .mmol ? .mgdl : .mmol
        new.sensorEnd.evening.toggle()
        return new
    }

    /// All files of the settings as they are now.
    private func files() throws -> [String: Data] {
        let all = try FileManager.default.contentsOfDirectory(at: live, includingPropertiesForKeys: nil)
        return Dictionary(
            uniqueKeysWithValues: all.filter { $0.pathExtension == "json" }.compactMap { url in
                (try? Data(contentsOf: url)).map { (url.lastPathComponent, $0) }
            })
    }

    /// Nothing can be kept at `name`, neither the new nor the old.
    private func refuse(_ name: String, _ refuses: Bool) throws {
        let (fm, url) = (FileManager.default, live.appending(path: name))
        try? fm.removeItem(at: url)
        guard refuses else { return }
        try fm.createDirectory(at: url.appending(path: "full"), withIntermediateDirectories: true)
    }

    /// The app is ended after one, two, … of the files are written: the next start has all of them as they were.
    @Test func endedInTheMiddleItIsAsBefore() async throws {
        await world.start()
        var first = world.logic.ownSettings
        // each has its file
        first.pump.clockApartMin += 1
        first.pens.cluster += 1
        first.alerts[.low].threshold = 75
        first.look.config.hours = 6
        first.sensorEnd.endedRepeatHours += 1
        try await world.logic.set(first).get()
        let old = world.logic.ownSettings
        #expect(old == first)
        let before = try files()
        let new = quieter(old)
        // what is on the disk while they change: seen where the last one can't be kept
        try refuse("sensor-end.json", true)
        await #expect(throws: Refusal.notStored) { try await world.logic.set(new).get() }
        let kept = try Data(contentsOf: half)
        try refuse("sensor-end.json", false)
        world.endAndMakeAgain()
        await world.start()
        #expect(world.logic.ownSettings == old)
        try await world.logic.set(new).get()
        #expect(world.logic.ownSettings == new && !isHalf)
        let after = try files()
        let changed = ["pump-care.json", "pens.json", "alerts.json", "look.json", "sensor-end.json"]
        for name in changed { #expect(before[name] != nil && before[name] != after[name], "\(name)") }

        for written in 0...changed.count {
            for (name, data) in before { try data.write(to: live.appending(path: name)) }
            for name in changed.prefix(written) { try after[name]?.write(to: live.appending(path: name)) }
            try kept.write(to: half)
            world.endAndMakeAgain()
            // the rules begin before anything is awaited
            #expect(world.logic.ownSettings.alerts == old.alerts, "\(written) written")
            await world.start()
            #expect(world.logic.ownSettings == old, "\(written) written")
            #expect(!isHalf)
            world.endAndMakeAgain()
            await world.start()
            #expect(world.logic.ownSettings == old, "\(written) written, one start later")
        }
    }

    /// The disk is full in the middle, and still is for what was before: it is said that nothing was kept, the rules go by the old
    /// ones, and what is changed by hand afterwards isn't lost when they come back.
    @Test func aFullDiskLeavesNoHalf() async throws {
        await world.start()
        let old = world.logic.ownSettings
        try refuse("sensor-end.json", true)
        await #expect(throws: Refusal.notStored) { try await world.logic.set(quieter(old)).get() }
        #expect(world.logic.ownSettings == old)
        #expect(isHalf)
        var louder = world.logic.ownSettings.alerts
        louder[.low].threshold = 90
        await #expect(throws: Refusal.notStored) { try await world.logic.set(alerts: louder).get() }
        #expect(world.logic.ownSettings == old)
        try refuse("sensor-end.json", false)
        try await world.logic.set(alerts: louder).get()
        #expect(!isHalf)
        world.endAndMakeAgain()
        await world.start()
        #expect(world.logic.ownSettings.alerts == louder)
        #expect(world.logic.ownSettings.look == old.look)
    }

    /// Not even begun where the old ones can't be kept first.
    @Test func withoutRoomForTheOldOnesNothingBegins() async throws {
        await world.start()
        let old = world.logic.ownSettings
        try refuse("settings-half.json", true)
        await #expect(throws: Refusal.notStored) { try await world.logic.set(quieter(old)).get() }
        #expect(world.logic.ownSettings == old)
        try refuse("settings-half.json", false)
        world.endAndMakeAgain()
        await world.start()
        #expect(world.logic.ownSettings == old)
    }

    /// Settings that the start put back itself aren't offered back once more.
    @Test func whatIsBackIsNotOfferedAgain() async throws {
        await world.start()
        let desk = try #require(world.logic.fileDesk)
        let old = desk.settings
        let file = live.appending(path: "taken.txt")
        try SettingsFile.write(quieter(old), app: "x").write(to: file)
        let found = try await desk.readSettings(file)
        try refuse("sensor-end.json", true)
        await #expect(throws: Refusal.notStored) { try await desk.take(found).get() }
        // as if the app had been ended there: the old ones are kept for *Put Back* too
        try JSONEncoder().encode(SettingsBefore(at: world.clock.now, settings: old)).write(
            to: live.appending(path: "settings-before.json"))
        try refuse("sensor-end.json", false)
        world.endAndMakeAgain()
        await world.start()
        let anew = try #require(world.logic.fileDesk)
        await anew.look()
        #expect(anew.before == nil && anew.settings == old)
    }
}
