// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// SPEC §1 "The first night" (#405): the shared cases, over the iPhone's own settings as they are stored.
@Test func everyCaseOfTheFirstNight() throws {
    let (cases, faults) = try FirstNight.run { own, theirs in
        own.inUse(from: .wearer, wearer: try #require(WearerSettings(json: #"{"alerts":\#(theirs)}"#, wearer: "Ana")))
    }
    #expect(cases >= 30)
    #expect(faults == [])
}
