// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// The history and the settings as files, through the real hub.
@Suite(.serialized)
struct FilesTests {
    private let world = LiveWorld()
    private let folder = URL.temporaryDirectory.appending(
        path: "files-\(UUID().uuidString)", directoryHint: .isDirectory)

    init() throws { try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true) }

    private var now: Date { world.clock.now }

    /// A LibreView file in this Mac's time zone: a reading every 5 minutes from `from` to `to` minutes ago, and what
    /// `rows` adds.
    private func libreView(from: Int, to: Int, value: Int = 150, rows: [String] = []) throws -> URL {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "yyyy-MM-dd HH:mm"
        let header = GlucoseCsv.header(.mgdl).prefix(19).joined(separator: ",")
        let glucose = stride(from: from, through: to, by: -5).map { ago in
            "Libre,a,\(format.string(from: now.addingTimeInterval(-Double(ago) * 60))),0,\(value)"
                + String(repeating: ",", count: 14)
        }
        let file = folder.appending(path: "\(UUID().uuidString).csv")
        try Data((["Glucose Data,x", header] + glucose + rows).map { $0 + "\r\n" }.joined().utf8).write(to: file)
        return file
    }

    private func dose(minutesAgo: Int, _ units: String) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "yyyy-MM-dd HH:mm"
        let at = format.string(from: now.addingTimeInterval(-Double(minutesAgo) * 60))
        return "Libre,a,\(at),4,,,,\(units),,,,,,,,,,,"
    }

    private func start() async throws -> FileDesk {
        world.start()
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history("sensor")])
        return try #require(world.logic.fileDesk)
    }

    @Test func fillsTheGapsAndIsShown() async throws {
        let desk = try await start()
        await world.reading(100, minutesAgo: 60)
        await world.reading(110, minutesAgo: 0)
        let found = try await desk.read(try libreView(from: 180, to: 5, rows: [dose(minutesAgo: 90, "4.5")])) { _ in }
        // the last 15 minutes are the sensor's, and at 60 its own reading
        #expect(found.about.readings == 33)
        #expect(found.about.alreadyHere == 1)
        #expect(found.about.tooNew == 2)
        #expect(found.about.entries == 1)
        // nothing of it is there before the yes
        #expect(world.seen.values == [100, 110])
        guard case .success = await desk.add(found) else { return #expect(Bool(false)) }
        #expect(world.seen.values.count == 35)
        #expect(world.seen.values.last == 110)
        #expect(world.seen.log.entries.map(\.a) == [4.5])
        #expect(desk.imports.map(\.readings) == [33])
        // the same file again: nothing new
        let again = try await desk.read(try libreView(from: 180, to: 5, rows: [dose(minutesAgo: 90, "4.5")])) { _ in }
        #expect(again.about.isEmpty)
        await desk.drop(again)
        // and all of it goes again
        guard case .success = await desk.remove(found.about.id) else { return #expect(Bool(false)) }
        #expect(world.seen.values == [100, 110])
        #expect(world.seen.log.entries.isEmpty)
    }

    /// A low of 40 minutes ago, and insulin before a high of now: neither rings, mutes nor ends anything.
    @Test func neverChangesAnAlert() async throws {
        let desk = try await start()
        await world.reading(300, minutesAgo: 0)
        let before = world.seen.alerts, rung = world.notifier.lines
        let low = try await desk.read(
            try libreView(from: 120, to: 20, value: 45, rows: [dose(minutesAgo: 30, "6")])
        ) { _ in }
        #expect(low.about.readings > 0 && low.about.entries == 1)
        _ = await desk.add(low)
        #expect(world.notifier.lines == rung)
        #expect(world.seen.alerts == before)
        #expect(world.seen.values.last == 300)
        await world.pass(minutes: 1)
        #expect(world.notifier.lines.count == rung.count)
    }

    @Test func staysAfterARestartAndWhatIsChangedToo() async throws {
        let desk = try await start()
        await world.reading(100)
        let found = try await desk.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        _ = await desk.add(found)
        var entry = try #require(world.seen.log.entries.first)
        entry.del = true
        entry.u = Int64(now.timeIntervalSince1970 * 1000) + 5
        guard case .success = await world.logic.log([entry]) else { return #expect(Bool(false)) }
        // read, and never said yes to
        _ = try await desk.read(try libreView(from: 600, to: 500)) { _ in }
        world.endAndMakeAgain()
        world.start()
        await world.logic.settled()
        #expect(world.seen.values.count == 22)
        #expect(world.seen.log.entries.allSatisfy(\.del))
        let anew = try #require(world.logic.fileDesk)
        await anew.look()
        #expect(anew.imports.count == 1)
        // deleted stays deleted
        let again = try await anew.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        #expect(again.about.isEmpty)
    }

    @Test func onlyOnesOwn() async throws {
        world.start()
        await world.logic.settled()
        let desk = try #require(world.logic.fileDesk)
        #expect(desk.refusal == .noSource)
        await world.tell([.source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("ana")])
        #expect(desk.refusal == .theirs)
        await #expect(throws: ImportRefusal.theirs) {
            try await desk.read(try self.libreView(from: 60, to: 20)) { _ in }
        }
    }

    @Test func whatIsNoGlucoseFile() async throws {
        let desk = try await start()
        let file = folder.appending(path: "other.csv")
        try Data("name,amount\nrent,800\n".utf8).write(to: file)
        await #expect(throws: ImportRefusal.notGlucoseData) { try await desk.read(file) { _ in } }
        let run = ImportRun(file, desk)
        run.start()
        for _ in 0..<200 where run.stage == .reading(0) { try await Task.sleep(for: .milliseconds(10)) }
        #expect(run.stage == .refused(.notGlucoseData))
    }

    /// Everything goes out, the imported too, in the bytes the other apps write; and comes back as nothing new.
    @Test func exportsAll() async throws {
        let desk = try await start()
        await world.reading(100, minutesAgo: 6)
        _ = await desk.add(
            try await desk.read(try libreView(from: 90 * 1440, to: 89 * 1440, rows: [dose(minutesAgo: 90, "4")])) { _ in
            })
        let made = try await desk.export(.all) { _ in }
        #expect(made.readings == 290)
        #expect(made.treatments == 1)
        let text = try String(contentsOf: made.file, encoding: .utf8)
        #expect(text.components(separatedBy: "\r\n").count == 290 + 1 + 3)
        #expect(made.file.lastPathComponent.hasPrefix("sukrara-glucose-"))
        #expect(try await desk.read(made.file) { _ in }.about.isEmpty)
        let report = try #require(await desk.report(days: 90))
        #expect(!report.empty)
    }

    // MARK: the settings

    /// Every setting this iPhone keeps is in the file, or the contract says why not; and Android's own file comes in.
    @Test func settings() throws {
        let contract = try #require(
            try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("settings/settings-file.json")))
                as? [String: Any])
        let kept = Set(try #require(contract["kept"] as? [String]))
        let schema = try #require(
            try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("settings/settings.json")))
                as? [String: Any])
        for row in try #require(schema["settings"] as? [[String: Any]]) {
            guard let id = row["id"] as? String, row["iphone"] is [String: Any], row["type"] as? String != "secret",
                !id.hasPrefix("alerts.")
            else { continue }
            #expect(SettingsFile.ids.contains(id) != kept.contains(id), "\(id)")
        }

        let android = try JSONSerialization.data(withJSONObject: try #require(contract["android"]))
        let found = try SettingsFile.read(android, over: OwnSettings())
        #expect(found.count == 16)
        #expect(found.unused == 2)
        #expect(found.settings.look.unit == .mmol)
        #expect(found.settings.look.config.bands.low == 75)
        #expect(found.settings.look.config.hours == 6)
        #expect(found.settings.look.config.metricsShown == 2)
        #expect(!found.settings.look.config.side)
        #expect(found.settings.alerts[.low].threshold == 80)
        #expect(!found.settings.alerts[.high].on)
        #expect(
            found.settings.sensorEnd.reminders == [.init(days: 2, minute: 600), .init(days: 0, minute: 0, hours: 6)])
        #expect(!found.settings.sensorEnd.evening)

        // written here and read again it is the same, and has the same places
        let ours = try SettingsFile.write(found.settings, app: "0.1.0")
        #expect(try SettingsFile.read(ours, over: OwnSettings()).settings == found.settings)
        let places = { (data: Data) throws -> Set<String> in
            let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
            let stores = try #require(root["settings"] as? [String: [String: Any]])
            return Set(stores.flatMap { store, values in values.keys.map { "\(store):\($0)" } })
        }
        #expect(try places(ours).isSubset(of: places(android)))
        #expect(throws: ImportRefusal.notSettings) {
            try SettingsFile.read(Data("{\"a\":1}".utf8), over: OwnSettings())
        }
    }

    @Test func takesSettingsAndTheOldOnesBack() async throws {
        let desk = try await start()
        var new = desk.settings
        new.look.unit = .mmol
        new.alerts.alerts[.low]?.threshold = 80
        let file = folder.appending(path: "settings.json")
        try SettingsFile.write(new, app: "x").write(to: file)
        let run = ImportRun(file, desk)
        let old = desk.settings
        run.start()
        for _ in 0..<200 where run.stage == .reading(0) { try await Task.sleep(for: .milliseconds(10)) }
        await run.takeSettings()
        #expect(desk.settings == new)
        await run.undo()
        #expect(desk.settings == old)
        #expect(run.stage == .over)
    }
}
