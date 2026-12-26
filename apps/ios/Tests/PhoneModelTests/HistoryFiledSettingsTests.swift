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

/// What the sheet of a settings file says of each setting.
struct HistoryFiledSettingsTests {
    private func read(_ settings: OwnSettings, over now: OwnSettings = OwnSettings()) throws -> SettingsFile.Found {
        try SettingsFile.read(SettingsFile.write(settings, app: "1"), over: now)
    }

    /// Nothing a file changes goes unnamed: each setting that it carries has a line, and each line another name.
    @Test func everySettingHasItsLine() throws {
        var all = OwnSettings()
        (all.uploadsEvery, all.libreViewEvery) = (15, 60)
        // only in the file once somebody has chosen
        all.look.watchOpensOn = .number
        let found = try read(all)
        #expect(Set(found.used) == SettingsFile.ids)
        let filed = FiledSettings(found, over: all)
        for id in found.used {
            let prefix = id == "alerts.on" ? "alerts." : id
            #expect(filed.lines.contains { $0.id.hasPrefix(prefix) }, "\(id) has no line in the sheet")
        }
        #expect(Set(filed.lines.map(\.id)).count == filed.lines.count)
        #expect(filed.lines.allSatisfy { !$0.name.isEmpty && !$0.then.isEmpty })
        #expect(Set(filed.lines.map(\.name)).count == filed.lines.count)
        #expect(filed.changed.isEmpty && filed.left.isEmpty)
    }

    /// Whatever one setting is changed to, one line at least says so.
    @Test func aChangeIsSaid() throws {
        func changed(_ change: (inout OwnSettings) -> Void) throws -> [String] {
            var new = OwnSettings()
            (new.uploadsEvery, new.libreViewEvery) = (0, 5)
            let now = new
            change(&new)
            #expect(new != now)
            return FiledSettings(try read(new, over: now), over: now).changed.map(\.id)
        }
        #expect(try changed { $0.look.unit = .mmol }.contains("general.unit"))
        #expect(try changed { $0.look.config.countdownHours = 4 } == ["sensor.countdownHours"])
        #expect(try changed { $0.look.config.hours = 6 } == ["graph.hours"])
        #expect(try changed { $0.look.watchOpensOn = .number } == ["watch.opensOn"])
        #expect(try changed { $0.look.place.sensor = false } == ["graph.sensorTime.place"])
        #expect(try changed { $0.alerts[.low].threshold = 80 } == ["alerts.low"])
        #expect(try changed { $0.alerts[.low].repeatMin = 60 } == ["alerts.low"])
        #expect(try changed { $0.alerts.persistence.lowMin = 10 } == ["alerts.wait.low"])
        #expect(try changed { $0.alerts.notificationActions.backMgdl = 20 } == ["alerts.back.by"])
        #expect(try changed { $0.alerts.muteAfterCarbs.min = 25 } == ["alerts.mute.afterCarbs"])
        #expect(try changed { $0.alerts.sensorEnded = false } == ["alerts.sensorEnded"])
        #expect(try changed { $0.sensorEnd.evening = false } == ["sensor.reminders.evening"])
        #expect(try changed { $0.sensorEnd.set([.init(hours: 5)]) } == ["sensor.reminders"])
        #expect(try changed { $0.pens.offer = 48 } == ["pens.offer"])
        #expect(try changed { $0.pump.sets = [MySet(id: "minimed-quick-set", days: 3)] } == ["pump.sets"])
        #expect(try changed { $0.pump.reminders.daily = false } == ["pump.setReminders.daily"])
        #expect(try changed { $0.uploadsEvery = 30 } == ["sharing.nostrInterval"])
        #expect(try changed { $0.libreViewEvery = 60 } == ["apps.libreviewInterval"])
    }

    /// What Android has and an iPhone doesn't take is named by what it is about, never as something of an unknown version.
    @Test func whatStaysOutIsSaidWithItsReason() throws {
        var stores: [String: [String: Any]] = ["odd": ["one": 1], "graph": ["graphHours": "six"]]
        var expected = 0
        for row in SettingsSpec.settings where !SettingsFile.ids.contains(row.id) && !row.id.hasPrefix("alerts.") {
            let at = row.android.split(separator: ":", maxSplits: 1).map(String.init)
            guard at.count == 2 else { continue }
            stores[at[0], default: [:]][String(at[1].prefix { $0 != "," })] = "x"
            expected += 1
        }
        let file = try JSONSerialization.data(withJSONObject: [
            "kind": SettingsFile.kind, "v": 1, "settings": stores,
        ])
        let found = try SettingsFile.read(file, over: OwnSettings())
        #expect(found.settings == OwnSettings() && found.used.isEmpty)
        #expect(found.broken == ["graph.hours"] && found.unknown == 1)
        #expect(found.stays.count == expected)
        let left = Dictionary(
            uniqueKeysWithValues: FiledSettings(found, over: OwnSettings()).left.map { ($0.area, $0.count) })
        #expect(left[.broken] == 1 && left[.unknown] == 1)
        for area in [FiledSettings.Area.own, .statusBar, .lockScreen, .car, .updates, .apps, .pens, .pump, .graph] {
            #expect(left[area] ?? 0 > 0, "\(area)")
        }
        #expect(left.values.reduce(0, +) == found.unused)
    }
}
