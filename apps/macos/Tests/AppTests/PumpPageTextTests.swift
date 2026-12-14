// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Testing

@testable import SukraraApp

/// The Pump page names each source as Android's does (feature/home `sourceLine`): one name per source.
@Suite struct PumpPageTextTests {
    @Test func everySourceHasAndroidsName() {
        #expect(PumpPageText.source("minimed") == "CareLink")
        #expect(PumpPageText.source("nightscout") == "Nightscout")
        #expect(PumpPageText.source("nightscout:0a1b2c3d") == "Nightscout")
        #expect(PumpPageText.source("medtrum") == "Medtrum EasyView")
        #expect(PumpPageText.source("sukrara") == "Sukrara")
        #expect(PumpPageText.source("tidepool") == "Tidepool")
        #expect(PumpPageText.source("tandem-source") == "Tandem Source")
        #expect(PumpPageText.source("unknown-one") == "unknown-one")
    }
}
