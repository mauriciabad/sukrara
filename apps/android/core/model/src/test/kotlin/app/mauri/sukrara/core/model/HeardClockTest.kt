// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToLong
import kotlin.random.Random

/** contracts/sources/clock.json: this device's clock, put right by the readings that come from elsewhere (#396). */
class HeardClockTest {
    private val zero = Instant.parse("2026-12-26T12:00:00Z")

    private fun at(min: Double) = zero.plusMillis((min * 60_000).roundToLong())

    @Test fun contract() {
        val cases = Json.parseToJsonElement(Contracts.file("sources/clock.json").readText()).jsonObject.getValue("cases")
        val failed = cases.jsonArray.flatMap { run(it.jsonObject) }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    private fun run(case: JsonObject): List<String> {
        var m = 0.0
        var off = 0.0
        val device =
            object : Clock {
                override val zone: ZoneId = ZoneOffset.UTC

                override fun now() = at(m + off)
            }
        val clock = HeardClock(device) { (m * 60_000).roundToLong() }
        return case.getValue("steps").jsonArray.map { it.jsonObject }.mapNotNull { s ->
            fun num(key: String) = s[key]?.jsonPrimitive?.double
            m = num("m") ?: error("no m")
            num("clock")?.let { off = it }
            if ("forget" in s) clock.forget()
            s["own"]?.let { clock.stamps(it.jsonPrimitive.boolean) }
            num("stored")?.let { clock.stored(at(it)) }
            num("served")?.let { clock.served(at(it)) }
            s["heard"]?.let { h -> clock.heard((h as? JsonArray ?: listOf(h)).map { at(it.jsonPrimitive.double) }) }
            num("live")?.let { clock.heard(at(it), live = true) }
            val want = at(num("now") ?: error("no now")) to num("behind")
            val got = clock.now() to clock.behind?.let { it.toMillis() / 60_000.0 }
            if (want == got) null else "${case["name"]} at $m: want $want, got $got"
        }
    }

    /** This device and the wearer's phone, over Bluetooth alone unless [served]. Minutes: [m] = the right time, [off] = this clock less that. */
    private inner class Pair {
        var m = 0
        var off = 0
        private val ms = { m * 60_000L }
        val clock =
            HeardClock(
                object : Clock {
                    override val zone: ZoneId = ZoneOffset.UTC

                    override fun now() = at((m + off).toDouble())
                },
                ms,
            )
        val ahead = TakenAhead(clock, ms)

        /** In minute [m] a reading of [from] minutes from now comes. Whether others are left out than before. */
        fun hears(
            m: Int,
            from: Int = 0,
        ): Boolean {
            this.m = m
            val t = at((m + from).toDouble())
            clock.heard(t, live = true)
            return ahead.took(if (t <= clock.now() + TakenAhead.LIMIT) listOf(reading(m + from)) else emptyList())
        }
    }

    private fun reading(
        min: Int,
        mgdl: Int = 100,
    ) = Reading(at(min.toDouble()), mgdl, null, SourceId.Relay)

    /**
     * Bluetooth alone, the wearer's clock 12 min ahead for ten readings, then right: those ten are left out from the first right one on,
     * what came before them and after stays, and nothing else moves.
     */
    @Test fun `what a clock ahead had dated is left out`() {
        val p = Pair()
        for (m in 0..2) assertFalse(p.hears(m))
        for (m in 3..12) assertFalse(p.hears(m, 12))
        assertTrue(p.hears(13))
        assertEquals((15..24).map { at(it.toDouble()) }.toSet(), p.ahead.out)
        // told again it stays out; another one at its time counts
        assertFalse(p.ahead.took(listOf(reading(15))))
        p.m = 15
        assertTrue(p.ahead.took(listOf(reading(15, 62))))
        assertFalse(at(15.0) in p.ahead.out)
    }

    /**
     * This device's clock is behind and nobody but the wearer's phone says so. A message as late as that clock is behind passes for a right
     * one of now (over 5 min), and what came before for wrong: the next one in time brings all back. A few minutes behind it changes
     * nothing, and nothing is left out of a day of readings.
     */
    @Test fun `a late word takes nothing away for good`() {
        for (behind in listOf(3, 40)) {
            val p = Pair()
            p.off = -behind
            for (m in 0..599) p.hears(m)
            assertEquals(emptySet<Instant>(), p.ahead.out)
            p.hears(600, -behind)
            if (behind == 3) assertEquals(emptySet<Instant>(), p.ahead.out)
            p.hears(601)
            assertEquals("$behind min behind", emptySet<Instant>(), p.ahead.out)
            // put right by hand: nothing goes either, a late one after it or not
            p.off = 0
            p.hears(605, -3)
            p.hears(606)
            assertEquals("$behind min behind, then put right", emptySet<Instant>(), p.ahead.out)
        }
    }

    /**
     * Thousands of made-up days. **With this device's clock right** (the wearer's up to 5 min off, late and repeated messages, a server or
     * none, a history, a clock moved ahead and back by hand) no reading is ever left out. With it behind by anything, only for as long as
     * nobody has said the time since.
     */
    @Test fun `no right reading is left out`() {
        val dice = Random(396)
        for (day in 0 until 4000) {
            val p = Pair()
            val isRight = day % 2 == 0
            val hasServer = dice.nextBoolean()
            val dated = if (isRight) dice.nextInt(11) - 5 else 0
            if (!isRight) p.off = -dice.nextInt(180)
            p.ahead.took((-300 until 0).map { reading(it * 5) })
            for (m in 1..80) {
                p.m = m
                if (hasServer && dice.nextInt(5) == 0) p.clock.served(at(m.toDouble()))
                if (!isRight && dice.nextInt(40) == 0) p.off = if (dice.nextBoolean()) 0 else -dice.nextInt(180)
                // set ahead by hand and back: right again before the next word
                if (isRight && dice.nextInt(40) == 0) {
                    p.off = 60
                    p.ahead.took(emptyList())
                    p.off = 0
                }
                val late = if (dice.nextInt(4) == 0) dice.nextInt(60) else 0
                p.hears(m, dated - late)
                if (isRight || late == 0) assertEquals("day $day, minute $m", emptySet<Instant>(), p.ahead.out)
            }
        }
    }
}
