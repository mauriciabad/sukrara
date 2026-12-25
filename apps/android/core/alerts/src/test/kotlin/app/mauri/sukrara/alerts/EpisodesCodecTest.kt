// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The persisted [AlertState]: every field survives the JSON, a restored engine goes on without re-alerting. */
class EpisodesCodecTest {
    private val t0 = 1_760_000_040L

    @Test fun engineMemoryRoundTripsAndResumesWithoutReAlerting() {
        val s = AlertSettings()
        val e = AlertEngine { "x" }
        e.reading(AlertReading(t0, 200, -0.5), s, t0)
        e.evaluate(s, Doses(), t0)
        e.mute(AlertKind.LOW, 30, t0)
        e.relax(AlertKind.HIGH, s)
        e.muteAll(t0 + 3600, t0)
        e.evaluate(s, Doses(), t0)
        val state = AlertState(role = AlertRole.WEARER, local = e.snapshot())
        val back = AlertStateCodec.decode(AlertStateCodec.encode(state))!!
        assertEquals(AlertStateCodec.encode(state), AlertStateCodec.encode(back))
        assertEquals(e.snapshot().snoozes, back.local.snoozes)
        assertEquals(t0 + 3600, back.local.muteAllUntil)

        val restored = AlertEngine { "y" }
        val shown = restored.restore(back.local, s, t0 + 60)
        assertTrue(shown.up.isEmpty() && shown.over.isEmpty()) // muted by Mute all: nothing was showing
        restored.reading(AlertReading(t0 + 60, 200, -0.5), s, t0 + 60)
        assertTrue(restored.evaluate(s, Doses(), t0 + 60).none { it is RuleAction.Fire })
        assertEquals(t0 + 3600, restored.allMuted(t0 + 60))
    }

    /** A low that is up lasts as long as its glucose can alert, however short its repeat; then its notification goes (#406). */
    @Test fun anAlertThatWasUpLastsAsLongAsItsGlucose() {
        val s = AlertSettings()
        val e = AlertEngine { "x" }
        e.reading(AlertReading(t0, 60), s, t0)
        e.evaluate(s, Doses(), t0)
        for ((minutes, lasts) in listOf(1 to true, 6 to true, 15 to true, 16 to false)) {
            val back = AlertEngine().restore(e.snapshot(), s, t0 + minutes * 60)
            val (there, gone) = if (lasts) back.up to back.over else back.over to back.up
            assertEquals("$minutes min", listOf(AlertKind.LOW), there.map { it.kind })
            assertTrue("$minutes min", gone.isEmpty())
        }
    }

    /** One that nothing shows is over after its repeat, whatever its glucose: nothing is left to take away. */
    @Test fun episodesOverByNowAreDropped() {
        val s = AlertSettings()
        val e = AlertEngine { "x" }
        e.reading(AlertReading(t0, 60), s, t0)
        e.muteAll(t0 + 3600, t0)
        e.evaluate(s, Doses(), t0)
        for ((minutes, open) in listOf(4 to 1, 6 to 0)) {
            val after = AlertEngine()
            val back = after.restore(e.snapshot(), s, t0 + minutes * 60)
            assertTrue(back.up.isEmpty() && back.over.isEmpty())
            assertEquals("$minutes min", open, after.episodes().size)
        }
    }

    @Test fun garbageIsNull() {
        assertNull(AlertStateCodec.decode(""))
        assertNull(AlertStateCodec.decode("{\"v\":1}"))
        assertNull(AlertStateCodec.decode("not json"))
    }
}
