// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The pump in the text places (docs/50 "Live Update, the chip, Android 16, the Mac menu bar"; `GlucoseCard.pumpGlance`
 * and `liveMetrics`): active insulin labelled with its rate, a bolus's count, old and lost data; slot 2's state as a
 * countdown when it ends and a stopwatch when it doesn't, with phrase labels and Android's semantic tones; insulin first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpGlanceTest {
    private val now = Scenes.NOW
    private val en = Scenes.words(Locale.ENGLISH)
    private val es = Scenes.words(Locale.forLanguageTag("es"))

    private fun card(
        ageS: Long = 60,
        iob: Double? = 2.4,
        rate: Double? = 0.85,
        flow: PumpFlow = PumpFlow.Flowing,
        states: List<PumpCard.State> = emptyList(),
        bolus: PumpCard.Bolus? = null,
        extended: PumpCard.Extended? = null,
    ) = PumpCard(
        t = now - ageS,
        iob = iob,
        rate = rate,
        flow = flow,
        states = states,
        bolus = bolus,
        extended = extended,
        stale = 600,
        lost = 3600,
    )

    private fun glance(
        p: PumpCard,
        w: CardWords = en,
    ) = GlucoseCard.pumpGlance(p, now, w, GlucoseUnit.MGDL)!!

    @Test fun `active insulin labelled with its rate, 0u per hour while still, the bolus's count`() {
        assertEquals("2.4u" to "0.85u/h", glance(card()).let { it.iob to it.label })
        assertEquals("0u/h", glance(card(flow = PumpFlow.Paused)).label)
        assertEquals("0u/h", glance(card(flow = PumpFlow.Holding)).label)
        assertEquals("Active insulin", glance(card(rate = null)).label)
        assertEquals("4.0 of 6.5u", glance(card(bolus = PumpCard.Bolus(4.0, 6.5))).label)
        assertEquals("4,0 de 6,5u", glance(card(bolus = PumpCard.Bolus(4.0, 6.5)), es).label)
        assertEquals("Active insulin 2.4 units", glance(card()).spoken)
    }

    @Test fun `old data keeps its number with its age, lost data says so, and neither shows a state`() {
        val paused = listOf(PumpCard.State(OverrideKind.Paused, since = now - 1800))
        val old = glance(card(ageS = 22 * 60, states = paused))
        assertEquals(PumpGlance.Fresh.OLD, old.fresh)
        assertEquals("2.4u" to "22m ago", old.iob to old.label)
        assertTrue(old.struck)
        assertNull(old.state)
        assertEquals("Active insulin 2.4 units, old pump data", old.spoken)
        val lost = glance(card(ageS = 2 * 3600, states = paused))
        assertEquals("--" to "No pump data", lost.iob to lost.label)
        assertNull(lost.beside)
        assertEquals("Sin datos", glance(card(ageS = 2 * 3600), es).label)
        assertNull("iLet sends no active insulin", glance(card().copy(sendsIob = false)).iob)
    }

    @Test fun `a state that ends counts down, one that doesn't counts up, each with its phrase and tone`() {
        fun state(
            kind: OverrideKind,
            since: Long? = now - 1800,
            end: Long? = null,
            name: String? = null,
            target: Double? = null,
        ) = glance(card(states = listOf(PumpCard.State(kind, since, end, name, target)))).state!!
        state(OverrideKind.Paused, end = now + 1200).let {
            assertEquals(now + 1200, it.at)
            assertTrue(it.countdown)
            assertEquals("Resumes in", it.label)
            assertEquals(PumpGlance.Tone.PLAIN, it.tone)
        }
        state(OverrideKind.Paused).let {
            assertEquals(now - 1800, it.at)
            assertFalse(it.countdown)
            assertEquals("Suspended", it.label)
        }
        state(OverrideKind.Stopped).let {
            assertEquals("Stopped for" to PumpGlance.Tone.DANGER, it.label to it.tone)
            assertEquals("Pump stopped", it.line)
        }
        assertEquals(PumpGlance.Tone.DANGER, state(OverrideKind.PauseOver).tone)
        state(OverrideKind.Less, end = now + 2520, name = "Temp Target", target = 150.0).let {
            assertEquals(PumpGlance.Tone.INFO, it.tone)
            // too long for a third of the card: the bare phrase, and the title names it
            assertEquals("Ends in" to false, it.label to it.named)
            assertEquals("Temp Target 150", it.line)
            assertEquals("Temp Target", it.word)
        }
        assertEquals("Ends in", state(OverrideKind.Less, end = now + 600).label)
        // no name sent: what it does, too long here too
        assertEquals("On for" to false, state(OverrideKind.Less).let { it.label to it.named })
        assertEquals("Less insulin", state(OverrideKind.Less).word)
        assertEquals(PumpGlance.Tone.CAUTION, state(OverrideKind.More, end = now + 600, name = "Boost").tone)
        assertEquals("Boost ends in", state(OverrideKind.More, end = now + 600, name = "Boost").label)
        assertEquals("Sleep for", state(OverrideKind.Sleep).label)
        // her own long name: the bare phrase, never another mode's word
        assertEquals("On for", state(OverrideKind.Less, name = "Half marathon training").label)
        assertEquals("Manual for", state(OverrideKind.Manual).label)
        // Spanish
        val es =
            glance(card(states = listOf(PumpCard.State(OverrideKind.Paused, now - 1800, now + 1200))), es).state!!
        assertEquals("Se reanuda en", es.label)
    }

    @Test fun `a state's timer turns into the chronometer from an hour, and a count-up says when`() {
        val open = glance(card(states = listOf(PumpCard.State(OverrideKind.Paused, since = now - 50 * 60)))).state!!
        assertFalse(open.long(now))
        assertEquals(now + 10 * 60, open.longAt(now))
        assertTrue(open.long(now + 10 * 60))
        val ends = glance(card(states = listOf(PumpCard.State(OverrideKind.Less, now - 60, now + 80 * 60)))).state!!
        assertTrue(ends.long(now))
        assertNull("a countdown under an hour keeps its chronometer until the next post", ends.longAt(now))
    }

    @Test fun `the Live Update's metrics - insulin first, the state as a timer, a bolus in the insulin's label`() {
        val p =
            card(
                states =
                    listOf(
                        PumpCard.State(OverrideKind.Bolus),
                        PumpCard.State(OverrideKind.Less, now - 600, now + 1800),
                    ),
                bolus = PumpCard.Bolus(1.0, 3.0),
            )
        val model = Scenes.model(Scenes.day(125, swing = 30), en).copy(pump = p)
        val metrics = GlucoseCard.liveMetrics(model, notificationCardStyle(GraphConfig()), 3)
        assertEquals(LiveMetric("2.4u", "1.0 of 3u"), metrics[0])
        assertEquals(LiveMetric(null, "Ends in", now + 1800, true, PumpGlance.Tone.INFO, state = true), metrics[1])
        assertTrue(
            "a pump state is never said twice: ${metrics.drop(2)}",
            metrics.drop(2).none { it.state || it.label.contains("xercise") },
        )
        // without a pump: the slots as words, as before
        val plain = Scenes.model(Scenes.day(125, swing = 30), en)
        assertEquals(
            GlucoseCard.slotTexts(plain, notificationCardStyle(GraphConfig()), 2).map { (v, l) -> LiveMetric(v, l) },
            GlucoseCard.liveMetrics(plain, notificationCardStyle(GraphConfig()), 2),
        )
    }
}
