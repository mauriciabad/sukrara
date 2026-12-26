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

    /// Kept before there was the switch: on, as for somebody who installs it now.
    @Test func theSwitchIsKept() throws {
        let before = try JSONDecoder().decode(KeptSharing.self, from: Data(#"{"isOn":true}"#.utf8))
        #expect(before.nearby == nil)
        let off = try JSONDecoder().decode(KeptSharing.self, from: JSONEncoder().encode(KeptSharing(nearby: false)))
        #expect(off.nearby == false)
    }
}
