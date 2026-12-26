// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Testing

@testable import PhoneModel

/// Bluetooth to the phone of whoever is followed, as the screens hear of it. The whole way is in NearbyWayTests.
struct NearbyTests {
    private func following(_ nearby: NearbyState?, relays: Int?) -> FollowerSnapshot {
        var s = FollowerSnapshot.empty
        s.link = .following(wearer: "Ana", canWrite: false)
        s.identity = "ana"
        (s.nearby, s.relaysConnected) = (nearby, relays)
        return s
    }

    @Test func withoutInternetTheirPhoneBesideThisOneIsEnough() {
        let near = following(.connected(phone: "x"), relays: 0)
        #expect(near.why(at: .now, online: false).state != .offline)
        #expect(near.linkFacts(at: .now, me: nil, opened: nil).path == .nearby)
        #expect(near.linkFacts(at: .now, me: nil, opened: nil).nearby.state == .connected)
        // looking for it isn't having it
        #expect(following(.searching, relays: 0).why(at: .now, online: false).state == .offline)
    }

    @Test func theCodeIsThereUntilItWasCompared() {
        var s = following(.searching, relays: 1)
        s.link = .requested(code: "4821", wearer: "Ana", pairing: .init(code: "482913", confirmed: false))
        let facts = s.linkFacts(at: .now, me: nil, opened: nil)
        // the four digits are of a link; beside their phone it is these
        #expect(facts.state == .requested(code: nil))
        #expect(facts.nearby.code == .init(digits: "482913", isSame: false))
        s.link = .requested(code: "4821", wearer: "Ana", pairing: nil)
        #expect(s.nearbyFacts.code == nil)
    }

    /// An iPhone that shares already never opens the radio by itself: what it costs in a night isn't measured.
    @Test func overBluetoothIsOffUntilItIsAskedFor() async {
        let engines = HandEngines()
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        engines.isFollowed()
        await world.logic.settled()
        #expect(engines.engine.isNearby == false)
        #expect(await world.logic.sharing.set(nearby: true).isDone)
        world.endAndMakeAgain()
        await world.start()
        #expect(engines.engine.isNearby == true)
    }

    /// iOS ends an app that offers itself over Bluetooth in a mode its Info.plist doesn't name: both builds name the same ones, but
    /// for the pushes, which only a debug build may ask for.
    @Test func bothBuildsNameTheSameBackgroundModes() throws {
        let config = URL(filePath: #filePath).appending(path: "../../../Config").standardizedFileURL
        func modes(_ file: String) throws -> Set<String> {
            let data = try Data(contentsOf: config.appending(path: file))
            let all = try PropertyListSerialization.propertyList(from: data, format: nil) as? [String: Any]
            return Set(try #require(all?["UIBackgroundModes"] as? [String]))
        }
        #expect(try modes("App-Info.plist").contains("bluetooth-peripheral"))
        #expect(try modes("Debug-Info.plist") == modes("App-Info.plist").union(["remote-notification"]))
    }

    /// Kept before there was the switch: never asked for, so off.
    @Test func theSwitchIsKept() throws {
        let before = try JSONDecoder().decode(KeptSharing.self, from: Data(#"{"isOn":true}"#.utf8))
        #expect(before.nearby == nil)
        let off = try JSONDecoder().decode(KeptSharing.self, from: JSONEncoder().encode(KeptSharing(nearby: false)))
        #expect(off.nearby == false)
    }
}
