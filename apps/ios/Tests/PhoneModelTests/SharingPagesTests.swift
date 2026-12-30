// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import Testing

@testable import PhoneModel

/// What the pages about who follows you say.
struct SharingPagesTests {
    private func rules(_ change: (inout AlertSettings) -> Void) -> AlertSettings {
        var rules = AlertSettings()
        change(&rules)
        return rules
    }

    @Test func theRowSaysAfterHowLong() {
        #expect(Words.noAnswer(AlertSettings()) == "After 5 min")
        #expect(Words.noAnswer(rules { $0.escalation.min = 20 }) == "After 20 min")
        #expect(Words.noAnswer(rules { $0.escalation.on = false }) == "Off")
        #expect(Words.noAnswer(rules { $0.on = false }) == "Off")
    }

    @Test func itSaysWhenNobodyWouldBeTold() {
        let berta = Follower(id: "a", name: "Berta", since: .now, canAdd: false)
        #expect(Words.nobodyToTell(nil) == nil)
        #expect(Words.nobodyToTell(SharingFacts(state: .never)) == "Nobody follows you yet")
        #expect(Words.nobodyToTell(SharingFacts(state: .sharing)) == "Nobody follows you now")
        #expect(Words.nobodyToTell(SharingFacts(state: .sharing, followers: [berta])) == nil)
        #expect(Words.nobodyToTell(SharingFacts(state: .sharing, isOn: false, followers: [berta])) != nil)
    }
}
