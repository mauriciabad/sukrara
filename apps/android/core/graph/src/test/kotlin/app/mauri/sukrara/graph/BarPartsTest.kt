// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.graph.stats.GlucosePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** What the status bar says (#315): one source for the chip, the module's text and the settings' pictures. */
class BarPartsTest {
    private val now = 1_800_000_000L
    private val locales = listOf(Locale.US, Locale.forLanguageTag("es-ES"))

    private fun look(
        mgdl: Int,
        ageS: Long = 30,
        unit: GlucoseUnit = GlucoseUnit.MGDL,
        rate: Double = 1.2,
    ) = GlucoseCard.face(GlucosePoint(now - ageS, mgdl, rate, TrendAngle.step(rate)), now, null, CardSurface.STATUS_HOOK, unit)

    private val arrow = "\u200A" + BarParts.SIGN

    @Test fun theOrdersOfTheText() {
        val l = look(212)
        val u = BarInsulin(6.2)
        assertEquals("212$arrow", BarParts.of(l, u, BarText.GLUCOSE, locale = Locale.US).text)
        assertEquals("212$arrow 6.2u", BarParts.of(l, u, BarText.WITH_INSULIN, locale = Locale.US).text)
        assertEquals("6.2u 212$arrow", BarParts.of(l, u, BarText.INSULIN_FIRST, locale = Locale.US).text)
        assertEquals("a pump that sends none", "212$arrow", BarParts.of(l, null, BarText.WITH_INSULIN).text)
        assertEquals("no data from it now", "212$arrow –", BarParts.of(l, BarInsulin(null), BarText.WITH_INSULIN).text)
        // no readings: their sign in the glucose's place, the rest right after it
        assertEquals(BarParts.SIGN + " 6,2u", BarParts.of(look(212, ageS = 25 * 60), u, BarText.WITH_INSULIN, locale = locales[1]).text)
        // a number of arrows has none when steady: nothing stands there
        val steady = BarParts.of(look(112, rate = 0.1), u, BarText.WITH_INSULIN, ArrowStyle.STACKED, Locale.US)
        assertEquals("112 6.2u", steady.text)
    }

    @Test fun oldNumbersAreStruck() {
        val old = BarParts.of(look(212, ageS = 6 * 60), BarInsulin(6.2, old = true), BarText.WITH_INSULIN, locale = Locale.US)
        assertEquals(
            listOf(
                BarParts.Word("212", struck = true),
                BarParts.Sign(BarParts.Mark.RING),
                BarParts.Word("6.2u", struck = true, insulin = true),
            ),
            old.parts,
        )
    }

    @Test fun activeInsulinHasOneDecimalAlways() {
        assertEquals(
            listOf("0.0u", "0.4u", "0.3u", "2.0u", "12.5u", "−0.3u", "0.0u"),
            listOf(0.0, 0.4, 0.25, 2.0, 12.5, -0.3, -0.04).map { BarParts.units(it, Locale.US) },
        )
        assertEquals("–", BarParts.units(null))
    }

    @Test fun theChip() {
        assertEquals("124", BarParts.chip("124", null))
        assertEquals("124 2.4u", BarParts.chip("124", BarInsulin(2.4), Locale.US))
        assertEquals("a chip can't strike", "124 –", BarParts.chip("124", BarInsulin(2.4, old = true)))
        assertEquals("888 88.8u", BarParts.chipWidest(GlucoseUnit.MGDL, BarInsulin(2.4), Locale.US))
        assertEquals("88,8 88,8u", BarParts.chipWidest(GlucoseUnit.MMOL, BarInsulin(2.4), locales[1]))
    }

    /** Every glucose with every active insulin, in both units and languages: never wider than the widest, never a gap. */
    @Test fun noTextIsWiderThanTheWidestNorHasAGap() {
        // digits as wide as each other, the signs of a number narrower
        fun width(s: String) =
            s.sumOf { c ->
                if (c.isLetterOrDigit()) {
                    10L
                } else if (c ==
                    BarParts.SIGN[0]
                ) {
                    14L
                } else if (c == '–') {
                    10L
                } else {
                    4L
                }
            }

        val insulin = (0..300).map { BarInsulin(it / 10.0) } + BarInsulin(null) + BarInsulin(3.3, old = true)
        for (unit in GlucoseUnit.entries) {
            for (locale in locales) {
                for (shows in BarText.entries) {
                    for (mgdl in 39..501) {
                        val u = insulin[mgdl % insulin.size]
                        for (age in listOf(30L, 6 * 60L, 25 * 60L)) {
                            val text = BarParts.of(look(mgdl, age, unit), u, shows, locale = locale).text
                            assertTrue("$text is wider", width(text) <= width(BarParts.widest(unit, u, shows, locale).text))
                            assertFalse("[$text]", Regex("[ \u200A]{2}|^[ \u200A]|[ \u200A]$").containsMatchIn(text))
                        }
                    }
                }
            }
        }
        for (u in insulin) assertTrue(width(BarParts.units(u.units)) <= width("88.8u"))
    }
}
