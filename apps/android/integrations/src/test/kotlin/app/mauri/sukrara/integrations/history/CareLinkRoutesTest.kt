// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * One pump through every route at once (#315): MiniMed Mobile's notification, CareLink's live answers and CareLink's
 * reports each tell the same readings, boluses and meals on their own clock, and Sukrara holds each of them once
 * ([PumpWorld], made up). The routes come in any order, with the pump's clock off, set by hand, or on another zone.
 */
class CareLinkRoutesTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val now = Instant.parse("2026-12-14T18:00:00Z")
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun ago(hours: Double) = now.minusSeconds((hours * 3600).toLong())

    /** Three days with the boluses that went wrong: a slow one, two equal ones 4 minutes apart, one over midnight. */
    private fun world(
        pumpS: Long = 3600,
        changes: List<Pair<Instant, Long>> = emptyList(),
        phone: ZoneId = madrid,
        before: Pair<ZoneId, Instant>? = null,
    ) = PumpWorld(now, phone, pumpS, changes, phoneBefore = before).apply {
        boluses += PumpWorld.Bolus(ago(60.0), 2.0, lasts = 45, carbs = 12)
        boluses += PumpWorld.Bolus(ago(40.0), 4.0, lasts = 160, carbs = 30)
        boluses += PumpWorld.Bolus(Instant.parse("2026-12-13T22:57:00Z"), 3.3, lasts = 480)
        // the wizard's row minutes before the bolus, the delivered row 19 minutes after (a public 780G export)
        boluses += PumpWorld.Bolus(ago(18.0), 5.1, lasts = 1125, carbs = 35, wizardBefore = 199)
        boluses += PumpWorld.Bolus(ago(16.0), 0.6, source = "CLOSED_LOOP_AUTO_BOLUS")
        boluses += PumpWorld.Bolus(ago(13.5), 1.0, source = "MANUAL")
        boluses += PumpWorld.Bolus(ago(13.5).plusSeconds(240), 1.0, source = "MANUAL")
        boluses += PumpWorld.Bolus(ago(11.0), 2.4, lasts = 499, carbs = 15)
        boluses += PumpWorld.Bolus(ago(7.0), 6.5, lasts = 215, carbs = 55)
    }

    /** Runs [routes], checks everything is there once, then that importing the same again changes nothing. */
    private fun once(
        name: String,
        w: PumpWorld,
        slack: Long = 90,
        routes: suspend PumpWorld.() -> Unit,
    ) = runBlocking {
        w.routes()
        assertEquals(name, emptyList<String>(), w.problems(slack))
        val again = w.import(w.report()) as ImportState.Done
        assertEquals("$name: again", 0 to 0, again.tally.added to again.tally.corrected)
        assertEquals("$name: again", emptyList<String>(), w.problems(slack))
    }

    @Test
    fun `the pump's clock minutes off the phone's - notification, live and report, in any order`() {
        for (off in listOf(0L, 30, 60, 90, 120, 150, 180, 240, 300, 420, 540, 600, 720, 900, -30, -60, -90, -150, -180, -420, -600)) {
            // what CareLink alone brings is as far off as the pump's own clock, but there once
            val slack = 150 + abs(off)
            once("$off s off, live first", world(3600 + off), slack) {
                answer()
                notification()
                import(report())
            }
            once("$off s off, the notification first", world(3600 + off), slack) {
                notification(careLinkPhase = false)
                answer()
                import(report())
            }
            once("$off s off, the report first", world(3600 + off), slack) {
                notification(careLinkPhase = false)
                import(report())
                answer()
                import(report())
            }
        }
    }

    @Test
    fun `the report alone, on the readings the notification left`() {
        for (off in listOf(0L, 150, 420, -420, 3600)) {
            once("$off s off", world(3600 + off)) {
                notification(careLinkPhase = false)
                import(report())
            }
        }
    }

    @Test
    fun `a pump set ahead of the phone loses nothing - CareLink's answer is placed at its right times`() =
        runBlocking {
            for (off in listOf(240L, 330, 420, 600, 1320)) {
                val w = world(3600 + off)
                w.answer()
                assertEquals("$off s", 0, w.clocks.doubtUntilS)
                assertTrue("$off s: ${w.stored.all.size} readings", w.stored.all.size >= 286)
                val late =
                    w.stored.all.count { r ->
                        w.readings.none {
                            abs(it.first.epochSecond - r.t.epochSecond) <= 60 &&
                                it.second == r.mgdl
                        }
                    }
                assertEquals("$off s", 0, late)
            }
        }

    @Test
    fun `windows sharing a day, a bolus over its midnight and a report cut there`() {
        once("windows", world()) {
            answer()
            import(report(first = LocalDate.parse("2026-12-14")))
            import(report(last = LocalDate.parse("2026-12-14")))
        }
    }

    @Test
    fun `the pump set by hand - an hour back, an hour forward, seven minutes back, followed live or not`() {
        for (change in listOf(-3600L, 3600, -420)) {
            for (hours in listOf(5.0, 9.0, 30.0)) {
                val slack = if (change == -420L) 570L else 150L
                val at = listOf(ago(hours) to change)
                once("$change s, $hours h ago, followed", world(3600, at), slack) {
                    answer(ago(hours + 1))
                    answer()
                    import(report())
                }
                // the live answer can't tell the hour it has twice, so it places nothing until the next one: neither
                // does a report that doesn't reach those readings yet (docs/51 "Clocks"); asked again later, it does
                val fresh = world(3600, at)
                val early =
                    runBlocking {
                        fresh.answer()
                        fresh.import(fresh.report()) as ImportState.Done
                    }
                if (early.tally.noClock > 0) {
                    assertEquals(0, early.tally.added)
                } else {
                    once("$change s, $hours h ago, a fresh sign-in", fresh, slack) {}
                }
                once("$change s, $hours h ago, followed, CareLink rewrote the stamps", world(3600, at), slack) {
                    answer(ago(hours + 1))
                    answer(rewritten = true)
                    import(report())
                }
                once("$change s, $hours h ago, the report alone", world(3600, at), slack) { import(report()) }
            }
        }
    }

    @Test
    fun `a trip - the phone an hour back, the pump not yet, then set`() {
        val nicosia = ZoneId.of("Asia/Nicosia")
        once("the pump still on the old zone", world(7200, before = nicosia to ago(8.0)), 150) {
            answer(ago(9.0))
            answer()
            import(report())
        }
        once("the pump set 5 h after", world(3600, listOf(ago(3.0) to -3600L), before = nicosia to ago(8.0)), 150) {
            answer(ago(9.0))
            answer(ago(4.0))
            answer()
            import(report())
        }
    }

    @Test
    fun `daylight saving - the phone by itself at 1 UTC, the pump by hand in the morning, or never`() {
        val autumn = Instant.parse("2026-10-25T18:00:00Z")

        fun world(
            pumpS: Long,
            changes: List<Pair<Instant, Long>>,
        ) = PumpWorld(autumn, madrid, pumpS, changes).apply {
            boluses += PumpWorld.Bolus(autumn.minusSeconds(40 * 3600), 4.0, carbs = 30)
            boluses += PumpWorld.Bolus(autumn.minusSeconds(18 * 3600), 1.5)
            boluses += PumpWorld.Bolus(autumn.minusSeconds(6 * 3600), 3.0, carbs = 45)
        }
        once("by hand at 8 UTC", world(3600, listOf(Instant.parse("2026-10-25T08:00:00Z") to -3600L)), 150) {
            answer(autumn.minusSeconds(20 * 3600))
            answer(autumn.minusSeconds(11 * 3600))
            answer()
            import(report())
        }
        once("never", world(7200, emptyList()), 150) {
            answer(autumn.minusSeconds(20 * 3600))
            answer()
            import(report())
        }
    }

    @Test
    fun `the channel's state lost, its answer placed a minute off the second time`() {
        once("the state lost", world(), 150) {
            answer(ago(1.0), phoneOff = 29)
            forget()
            answer(phoneOff = 31)
            import(report())
        }
    }

    @Test
    fun `an import an earlier version placed an hour or minutes off is put right by importing again`() {
        for (off in listOf(3600L, -3600, 420, 7200)) {
            once("$off s", world(), 150) {
                notification(from = ago(20.0))
                misplaced(report(), off)
                assertTrue(problems(150).isNotEmpty())
                answer()
                val done = import(report()) as ImportState.Done
                assertTrue("$off s: corrected ${done.tally}", done.tally.corrected > 0)
            }
        }
    }

    @Test
    fun `readings an earlier version stored twice, minutes apart, are once again after importing`() {
        once("the pump 150 s ahead", world(3750), 240) {
            notification(careLinkPhase = false)
            // CareLink's copy of every reading between the notification's: no rule stopped it before
            val twice =
                readings.filter { it.first > ago(30.0) }.map { (t, v) ->
                    Reading(Instant.ofEpochSecond((t.epochSecond + 150) / 60 * 60), v, null, SourceId.CareLink)
                }
            stored.addImported(twice)
            assertTrue(problems(240).isNotEmpty())
            answer()
            import(report())
        }
    }

    @Test
    fun `a report whose clock can't be told is left out where it contradicts what is here, never doubled`() =
        runBlocking {
            // a curve that repeats every 3 hours lines up with itself at every one of them, and the pump is 2 h off
            val w = PumpWorld(now, madrid, 3 * 3600L, curve = { t -> (130 + 70 * Math.sin(2 * Math.PI * t / 10_800)).toInt() })
            w.boluses += PumpWorld.Bolus(ago(7.0), 6.5, carbs = 55)
            w.notification(careLinkPhase = false)
            val before = w.stored.all
            val done = w.import(w.report()) as ImportState.Done
            assertEquals(0, done.tally.added)
            assertTrue(done.tally.noClock > 0)
            assertEquals(before, w.stored.all)
            assertTrue(w.log.all.isEmpty())
        }
}
