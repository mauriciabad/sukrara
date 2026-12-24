// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import Testing

@testable import SukraraApp

/// Settings › Source acts on click (#267): an online source not set up yet waits for its Connect, the one in use keeps
/// running meanwhile; anything else applies at once.
@Suite struct SourceChoiceTests {
    @Test func anOnlineSourceNotSetUpSwitchesOnlyOnceItConnects() {
        #expect(SourceChoiceModel.switchesWhenConnected(picked: .libreLinkUp, running: .nightscout, connected: false))
        #expect(SourceChoiceModel.switchesWhenConnected(picked: .nightscout, running: .sukrara, connected: false))
        #expect(SourceChoiceModel.switchesWhenConnected(picked: .dexcomShare, running: .sukrara, connected: false))
        // set up already: picking it is connecting it
        #expect(!SourceChoiceModel.switchesWhenConnected(picked: .libreLinkUp, running: .nightscout, connected: true))
    }

    @Test func theOneInUseAFirstPickAndTheOthersApplyAtOnce() {
        #expect(!SourceChoiceModel.switchesWhenConnected(picked: .nightscout, running: .nightscout, connected: false))
        #expect(!SourceChoiceModel.switchesWhenConnected(picked: .nightscout, running: nil, connected: false))
        #expect(!SourceChoiceModel.switchesWhenConnected(picked: .lanJuggluco, running: .nightscout, connected: false))
    }

    /// #392: only the other person's answer connects another Sukrara; the source that reads goes on until then.
    @Test func anotherSukraraWaitsForTheirAnswerWhileASourceReads() {
        #expect(SourceChoiceModel.switchesWhenConnected(picked: .sukrara, running: .libreLinkUp, connected: false))
        #expect(
            !SourceChoiceModel.switchesWhenConnected(
                picked: .sukrara, running: .libreLinkUp, connected: false, reads: false))
        #expect(!SourceChoiceModel.switchesWhenConnected(picked: .sukrara, running: .libreLinkUp, connected: true))
    }
}
