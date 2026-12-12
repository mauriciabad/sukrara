// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** The language of MiniMed's quoted words (docs/51 "States and exits": TalkBack reads them in MiniMed's language). */
class MiniMedLanguageTest {
    private val words = MiniMedVocabulary(emptySet(), emptySet(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

    private val v =
        LoadedVocabulary(
            "pkg",
            1,
            emptyMap(),
            words,
            emptyMap(),
            translated = listOf("es", "de", "fr"),
            layout = true,
            messageLangs =
                mapOf(
                    "calentamiento" to listOf("es"),
                    "warm-up" to listOf(""),
                    "calibration" to listOf("", "fr"),
                ),
        )

    private val german = listOf(Locale.GERMANY)
    private val french = listOf(Locale.FRANCE, Locale.UK)

    @Test
    fun `a message is in the language whose words it is, whatever the phone's`() {
        assertEquals("es", v.language("Calentamiento", german))
        assertEquals("en", v.language("Warm-up", german))
    }

    @Test
    fun `words several languages share are the phone's when it is one of them`() {
        assertEquals("fr", v.language("Calibration", french))
        assertEquals("en", v.language("Calibration", german))
    }

    @Test
    fun `a message no word matches (a number in it) is the phone's language MiniMed carries, else English`() {
        assertEquals("de", v.language("Aufwärmen 1 Std. 20 Min.", german))
        assertEquals("en", v.language("Escalfament 1 h 20 min", listOf(Locale.forLanguageTag("ca-ES"))))
    }
}
