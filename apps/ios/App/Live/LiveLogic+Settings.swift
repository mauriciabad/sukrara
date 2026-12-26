// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `SettingsAsks` (Model/Logic+Settings.swift).

/// Settings, first start, help: in the hub.
final class SettingsPart: HubPart, SettingsAsks {
    private unowned let hub: LiveLogic
    private let door: SettingsDoor
    private let file: JSONFileStore<KeptSettings>
    /// What the person says of a sensor whose source doesn't say all of it, and what that one said.
    private(set) var sensor = SensorChoices()
    private let sensorFile: JSONFileStore<SensorChoices>
    private var writing: Task<Void, Never>?

    init(_ hub: LiveLogic, _ door: SettingsDoor) {
        (self.hub, self.door) = (hub, door)
        file = hub.files.store("settings", hub.clock)
        sensorFile = hub.files.store("sensor-life", hub.clock)
        door.hub = self
    }

    func begin() async {
        door.tell(crash: ReportFiles(hub.files.paths).crash)
        door.tell(await file.load() ?? KeptSettings())
        sensor = await sensorFile.load() ?? SensorChoices()
        door.tell(sensor)
    }

    /// The source of the glucose that is open said it: before the hub takes the sensor from here.
    func heard(sensor said: SensorInfo?) {
        var now = sensor
        now.hear(said, of: hub.history?.id)
        guard now != sensor else { return }
        sensor = now
        door.tell(now)
        // kept so that another length can be taken before the source speaks again
        write { [sensorFile, now] in try? await sensorFile.save(now) }
    }

    func set(sensor change: (inout SensorChoices) -> Void) async -> Answer {
        var new = sensor
        // never heard of here (the app is newer than what is kept): the hub's is as the source said it
        if new.of != hub.history?.id { new.hear(hub.sensor, of: hub.history?.id) }
        change(&new)
        await writing?.value
        do { try await sensorFile.save(new) } catch { return .failure(.notStored) }
        sensor = new
        door.tell(new)
        hub.applySensorChoices()
        return .success(())
    }

    func filesAgain() async {
        if let was = await file.back() {
            door.tell(.joined(was, door.kept))
            await file.taken()
        }
        if let was = await sensorFile.back() {
            sensor = .joined(was, sensor)
            await sensorFile.taken()
            door.tell(sensor)
            hub.applySensorChoices()
        }
    }

    /// In the order it was changed. A full disk loses it: then it is asked once more.
    func keep(_ kept: KeptSettings) { write { [file] in try? await file.save(kept) } }

    private func write(_ work: @escaping @Sendable () async -> Void) {
        let before = writing
        writing = Task {
            await before?.value
            await work()
        }
    }

    func wentAway() async { await writing?.value }

    func reconnect() { hub.lookAtRelays() }

    func stored() async -> StoredHere {
        guard let files = hub.history?.files else { return StoredHere() }
        let all = (try? await files.readings.load(since: .distantPast)) ?? []
        return StoredHere(readings: all.count, since: all.first?.t)
    }
}
