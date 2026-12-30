// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What a person can ask for beside another phone.
extension AppModel {
    /// iOS asks once; whoever refused it changes it in Settings.
    func allowBluetooth() async {
        await device.askForBluetooth()
        await readPhone()
        await logic.nearby.bluetoothAllowed()
        logic.sharing.bluetoothAllowed()
    }

    // MARK: Following

    func search(nearby isOn: Bool) async { await logic.nearby.search(nearby: isOn) }

    func ask(_ phone: PhoneNearby, whose: Whose, as name: String) async -> Problem? {
        // begun, it is finished, as `join`
        problem(.follow, await Task { await logic.nearby.join(nearby: phone, whose: whose, as: name) }.value)
    }

    func compared(isSame: Bool) async -> Problem? {
        problem(isSame ? .follow : .stopFollowing, await Task { await logic.nearby.compared(isSame: isSame) }.value)
    }

    // MARK: Sharing

    func set(sharingNearby isOn: Bool) async -> Problem? {
        problem(.sharing, await logic.sharing.set(nearby: isOn))
    }

    /// `name`: how your followers see you, when it was never said.
    func pairNearby(name: String?) async -> Problem? {
        if let name, let problem = await set(me: Me(name: name)) { return problem }
        return problem(.inviteSomeone, await logic.sharing.pairNearby())
    }

    func endPairing() async { await logic.sharing.endPairing() }
}

nonisolated extension SharingNearby {
    /// A follower's device, for the list: connected now, or near before.
    struct Row: Equatable, Identifiable, Sendable {
        var id: String
        var name: String
        var isMac: Bool?
        var isConnected: Bool { isMac != nil }
    }

    /// As Android lists them (`NearbyDevices.rows`): who is connected, then who was near before, by name. Only who follows now.
    func rows(_ followers: [Follower]) -> [Row] {
        let connected = devices.enumerated().compactMap { n, device in
            followers.first { $0.id == device.follower }.map {
                Row(id: "\(n) \($0.id)", name: $0.name, isMac: device.isMac)
            }
        }
        let near = Set(devices.map(\.follower))
        let away = followers.filter { known.contains($0.id) && !near.contains($0.id) }
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
            .map { Row(id: $0.id, name: $0.name) }
        return connected + away
    }
}
