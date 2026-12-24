// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol

import app.mauri.sukrara.protocol.event.AlertCodec
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.InvalidPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `alert` event's content (PROTOCOL-v2 "Alerts") with #39's escalation: `esc` on a very low's fire, `answered`. */
class AlertCodecTest {
    private val fire = AlertPayload("a1", "very_low", fire = true, at = 100, t = 90, sgv = 52, rate = null, threshold = 55.0, n = 2, tr = 0)

    @Test fun anEscalatedFireAndItsAnswerRoundTrip() {
        val escalated = fire.copy(esc = 5)
        assertEquals(escalated, AlertCodec.decode(AlertCodec.encode(escalated)))
        assertTrue("\"esc\":5" in AlertCodec.encode(escalated))
        assertFalse("esc" in AlertCodec.encode(fire))
        val answered = fire.copy(fire = false, answered = true, t = null, sgv = null, threshold = null)
        val back = AlertCodec.decode(AlertCodec.encode(answered))
        assertTrue(back.answered && !back.fire)
        assertEquals("answered", back.state)
        assertNull(AlertCodec.decode(AlertCodec.encode(fire.copy(fire = false))).esc)
        assertThrows(InvalidPayload::class.java) {
            AlertCodec.decode("""{"v":${Wire.V},"type":"alert","id":"a1","k":"very_low","state":"escalate","at":1}""")
        }
    }

    /** docs/56: a low nobody can date crosses the wire as one (a follower must not take it for a reading). */
    @Test fun aNumberOfUnknownAgeSaysSo() {
        val held = fire.copy(held = true)
        assertEquals(held, AlertCodec.decode(AlertCodec.encode(held)))
        assertTrue("\"held\":true" in AlertCodec.encode(held))
        assertFalse("held" in AlertCodec.encode(fire))
        // one the wearer's rules made no alert of, and a low the Dexcom app still shows after its 15 min
        val alone = held.copy(fire = false, alone = true)
        assertTrue("\"state\":\"held\"" in AlertCodec.encode(alone))
        assertEquals(alone, AlertCodec.decode(AlertCodec.encode(alone)))
        val still = fire.copy(still = true)
        assertEquals(still, AlertCodec.decode(AlertCodec.encode(still)))
        assertFalse("still" in AlertCodec.encode(fire))
    }

    /**
     * #195: the wearer's silent show crosses the wire as `show` (the app maps its alert events through this codec both
     * ways: an unknown state was dropped on the wearer and refused on the follower).
     */
    @Test fun aSilentShowRoundTrips() {
        val json =
            """{"v":${Wire.V},"type":"alert","id":"s1","k":"low","state":"show","at":100,"t":90,"sgv":66,"r":-0.5,"th":70,"n":1,"tr":0}"""
        val show = AlertCodec.decode(json)
        assertTrue(show.show && !show.fire && !show.answered)
        assertEquals("show", show.state)
        assertTrue("\"state\":\"show\"" in AlertCodec.encode(show))
        assertEquals(show, AlertCodec.decode(AlertCodec.encode(show)))
        assertEquals("clear", AlertCodec.decode(AlertCodec.encode(show.copy(show = false))).state)
    }
}
