// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare
import Testing

/// The `alert` event's content (PROTOCOL-v2 "Alerts"), with #39's escalation: `esc` on a very low's `fire` and the
/// `answered` state.
@Suite(.endsInTime) struct AlertPayloadTests {
    @Test func anEscalatedFireAndItsAnswerAreRead() throws {
        let fire = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"a1","k":"very_low","state":"fire","at":100,"t":90,"sgv":52,"th":55,"n":2,"tr":0,"esc":5}"#
        )
        #expect(fire.fires && fire.esc == 5 && !fire.answered && fire.count == 2)
        let plain = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"a1","k":"very_low","state":"fire","at":100,"n":1}"#)
        #expect(plain.esc == nil)
        let answered = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"a1","k":"very_low","state":"answered","at":160}"#)
        #expect(answered.answered && !answered.fires && answered.esc == nil)
        #expect(!fire.held)
        #expect(throws: PayloadError.self) {
            try AlertPayload.decode(#"{"v":5,"type":"alert","id":"a1","k":"very_low","state":"escalate","at":1}"#)
        }
    }

    /// SPEC §4 `held`: the number is one of unknown age, `t` its post's time.
    @Test func aNumberOfUnknownAgeIsRead() throws {
        let held = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"h1","k":"very_low","state":"fire","at":100,"t":90,"sgv":52,"th":55,"n":1,"held":true}"#
        )
        #expect(held.held && held.fires && held.t == 90 && held.sgv == 52 && !held.still && !held.alone)
        // one the wearer's rules made no alert of, and a low that is still shown after its 15 min
        let alone = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"h2","k":"low","state":"held","at":100,"t":90,"sgv":75,"held":true}"#)
        #expect(alone.alone && alone.held && !alone.fires && !alone.shows)
        let still = try AlertPayload.decode(
            #"{"v":5,"type":"alert","id":"h3","k":"very_low","state":"fire","at":1300,"t":90,"sgv":39,"th":55,"n":5,"still":true}"#
        )
        #expect(still.still && !still.held)
    }
}
